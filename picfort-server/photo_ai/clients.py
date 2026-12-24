"""External clients for Photo AI: Ollama vision analyzer and Immich ai/* tagger."""

import base64
import json
import logging
import threading

import requests

from .albums import ALBUM_NAME_SCHEMA, SIMILAR_PICK_SCHEMA, downscale_for_compare
from .rules import (
    ALL_AI_TAGS,
    CATEGORIES,
    CLEANUP_TAGS,
    ISSUES,
    PHOTO_AI_PROMPT,
    PHOTO_AI_SCHEMA,
    tags_for_insight,
)

log = logging.getLogger("photo_ai")

# A normal answer is under 100 tokens; a model stuck repeating itself stops here, not at the timeout.
MAX_ANSWER_TOKENS = 600


class OllamaAnalyzer:
    """Calls local Ollama /api/chat with a vision model and strict JSON schema."""

    def __init__(self, base_url: str, model: str, timeout: float = 180.0):
        self.base_url = base_url.rstrip("/")
        self.model = model
        self.timeout = timeout
        self.session = requests.Session()

    def analyze(self, image_bytes: bytes) -> dict:
        img_b64 = base64.b64encode(image_bytes).decode("ascii")
        r = self.session.post(
            f"{self.base_url}/api/chat",
            json={
                "model": self.model,
                "stream": False,
                "think": False,
                "format": PHOTO_AI_SCHEMA,
                "options": {"num_predict": MAX_ANSWER_TOKENS},
                "messages": [{"role": "user", "content": PHOTO_AI_PROMPT, "images": [img_b64]}],
            },
            timeout=self.timeout,
        )
        r.raise_for_status()
        answer = r.json()
        if answer.get("done_reason") == "length":
            # Counted against this photo: a timeout would stop the batch as if Ollama were down.
            raise ValueError(f"the model did not finish its answer within {MAX_ANSWER_TOKENS} tokens")
        insight = json.loads(answer["message"]["content"])
        insight["issues"] = list(dict.fromkeys(insight.get("issues") or []))
        return insight

    def name_album(self, cluster: dict, scenes: list[str]) -> tuple[str, bool]:
        """Suggest a short, natural album title for a photo cluster (text-only, T-098)."""
        location = ", ".join(p for p in (cluster.get("city"), cluster.get("country")) if p) or "unknown location"
        scenes_text = "; ".join(scenes[:8]) if scenes else "no scene captions yet"
        prompt = (
            "Suggest a short, warm photo album title (2-5 words) for this cluster of family photos. "
            f"Location: {location}. Dates: {cluster['start_date']} to {cluster['end_date']}. "
            f"Photo count: {len(cluster['asset_ids'])}. Sample scenes: {scenes_text}. "
            "Set worth_album=true for trips, outings, holidays, birthdays or events; "
            "set worth_album=false only if it clearly looks like random mundane clutter."
        )
        r = self.session.post(
            f"{self.base_url}/api/chat",
            json={
                "model": self.model,
                "stream": False,
                "think": False,
                "format": ALBUM_NAME_SCHEMA,
                "messages": [{"role": "user", "content": prompt}],
            },
            timeout=60.0,
        )
        r.raise_for_status()
        parsed = json.loads(r.json()["message"]["content"])
        return str(parsed.get("title") or "").strip(), bool(parsed.get("worth_album", True))

    def pick_best_similar(self, previews: list[bytes], meta: list[dict] | None = None) -> tuple[bool, int, str]:
        """Compare 2..6 near-duplicate burst photos in one multi-image call and pick the best shot."""
        encoded = [base64.b64encode(downscale_for_compare(p)).decode("ascii") for p in previews]
        prompt = (
            f"You are shown {len(encoded)} family photos taken moments apart, indexed 0 to {len(encoded) - 1} in order. "
            "First decide if they are near-duplicate variants of the same shot/moment (same_moment=true) "
            "or genuinely different scenes/moments that should all be kept separately (same_moment=false). "
            "If same_moment is true, pick best_index (0-based): prefer sharp focus, open eyes, genuine smiles, "
            "better framing, and no cut-off faces. "
            "Give a short, helpful reason (<= 100 chars) explaining why that shot is best."
        )
        r = self.session.post(
            f"{self.base_url}/api/chat",
            json={
                "model": self.model,
                "stream": False,
                "think": False,
                "format": SIMILAR_PICK_SCHEMA,
                "messages": [{"role": "user", "content": prompt, "images": encoded}],
            },
            timeout=self.timeout,
        )
        r.raise_for_status()
        parsed = json.loads(r.json()["message"]["content"])
        same_moment = bool(parsed.get("same_moment", False))
        idx = int(parsed.get("best_index", 0))
        if idx < 0 or idx >= len(encoded):
            idx = 0
        reason = str(parsed.get("reason") or "").strip()[:160]
        return same_moment, idx, reason


class ImmichTagger:
    """Mirrors `ai/*` tags to Immich; degrades gracefully if API key lacks tag.* permissions."""

    def __init__(self, immich, enabled: bool = True):
        self.immich = immich
        self.enabled = enabled
        self._tag_ids: dict[str, str] | None = None
        self._disabled_reason: str | None = None

    def _ensure_tags(self, extra: tuple[str, ...] = ()) -> dict[str, str] | None:
        if not self.enabled or self._disabled_reason:
            return None
        if self._tag_ids is not None and all(name in self._tag_ids for name in extra):
            return self._tag_ids
        try:
            names = list(dict.fromkeys([*ALL_AI_TAGS, *extra]))
            self._tag_ids = {**(self._tag_ids or {}), **self.immich.upsert_tags(names)}
            return self._tag_ids
        except requests.HTTPError as e:
            if e.response is not None and e.response.status_code in (401, 403):
                self._disabled_reason = "missing tag permissions"
                log.warning(
                    "Immich tagging disabled: IMMICH_API_KEY lacks tag.read, tag.create or tag.asset. "
                    "Insights are still saved locally in photo_ai.db."
                )
            else:
                log.warning("Immich tag setup failed: %s", e)
            return None
        except requests.RequestException as e:
            log.warning("Immich tag setup failed: %s", e)
            return None

    def _call_with_fresh_ids(self, action, extra: tuple[str, ...] = ()):
        """Runs `action(tag_map)`; if Immich rejects a cached tag id (someone deleted the tag,
        e.g. in Settings -> Timeline), re-creates the tags once and retries (T-093)."""
        tag_map = self._ensure_tags(extra)
        if not tag_map:
            return None
        try:
            return action(tag_map)
        except requests.HTTPError as e:
            if e.response is None or e.response.status_code not in (400, 404):
                raise
            log.info("Immich rejected a cached ai/* tag id (%s): re-creating tags", e.response.status_code)
            self._tag_ids = None
            tag_map = self._ensure_tags(extra)
            if not tag_map:
                return None
            return action(tag_map)

    def apply(self, asset_id: str, tag_names: list[str]) -> list[str]:
        if not tag_names:
            return []

        def tag(tag_map: dict[str, str]) -> list[str]:
            known = [name for name in tag_names if name in tag_map]
            if known:
                self.immich.tag_assets([tag_map[name] for name in known], [asset_id])
            return known

        try:
            # `extra` lets dynamic names (ai/person/<name>, T-131) be created on demand.
            return self._call_with_fresh_ids(tag, extra=tuple(tag_names)) or []
        except requests.RequestException as e:
            log.warning("Immich tagging failed for %s: %s", asset_id, e)
            return []

    def remove_named(self, asset_id: str, names: list[str]) -> bool:
        """Removes tags by value using the asset's current tag ids; never creates tags (T-131)."""
        if not self.enabled or not names:
            return False
        try:
            current = {t.get("value"): t.get("id") for t in self.immich.asset_info(asset_id).get("tags") or []}
            for name in names:
                tag_id = current.get(name)
                if tag_id:
                    self.immich.untag_asset(tag_id, asset_id)
            return True
        except requests.RequestException as e:
            log.warning("Immich untagging failed for %s: %s", asset_id, e)
            return False

    def remove_tag(self, asset_id: str, name: str) -> bool:
        """Takes one `ai/*` tag off an asset in Immich; True when done (or the tag doesn't exist)."""

        def untag(tag_map: dict[str, str]):
            if name in tag_map:
                self.immich.untag_asset(tag_map[name], asset_id)
            return True

        try:
            return bool(self._call_with_fresh_ids(untag))
        except requests.RequestException as e:
            log.warning("Immich untag %s failed for %s: %s", name, asset_id, e)
            return False

    def remove_cleanup_tags(self, asset_id: str, applied: list[str] | None = None) -> None:
        targets = [t for t in (applied or CLEANUP_TAGS) if t in CLEANUP_TAGS]
        for name in targets:
            def untag(tag_map: dict[str, str], name=name):
                if name in tag_map:
                    self.immich.untag_asset(tag_map[name], asset_id)

            try:
                self._call_with_fresh_ids(untag)
            except requests.RequestException as e:
                log.warning("Immich untag %s failed for %s: %s", name, asset_id, e)


