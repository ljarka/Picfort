"""Background worker orchestrating Photo AI scans, clustering, and Immich tagging."""

import logging
import os
import threading
import time
from dataclasses import dataclass
from datetime import datetime

import requests

from .albums import (
    ALBUM_MIN_PHOTOS,
    SIMILAR_MAX_DHASH_DIST,
    SIMILAR_MAX_GAP_SECONDS,
    SIMILAR_MAX_GROUP_SIZE,
    _fallback_best_asset,
    _similar_group_key,
    cluster_album_candidates,
    cluster_similar_photos,
    compute_dhash,
    downscale_for_compare,
)
from .clients import ImmichTagger, OllamaAnalyzer
from .rules import (
    FRAME_WORTHY_TAG,
    GONE_OWNER,
    MAX_ATTEMPTS,
    MAX_SCAN_PAGES,
    SERVER_LIBRARY,
    _env_int,
    in_active_hours,
    parse_active_hours,
    tags_for_insight,
)
from .store import PhotoAiStore

log = logging.getLogger("photo_ai")

@dataclass
class PhotoAiConfig:
    ollama_url: str = ""
    ollama_model: str = ""
    batch_size: int = 10
    interval_minutes: int = 30
    active_hours: tuple[int, int] | None = None
    tag_immich: bool = True

    @property
    def enabled(self) -> bool:
        return bool(self.ollama_url and self.ollama_model)

    @staticmethod
    def from_env() -> "PhotoAiConfig":
        return PhotoAiConfig(
            ollama_url=os.environ.get("OLLAMA_URL", "").strip(),
            ollama_model=os.environ.get("OLLAMA_MODEL", "").strip(),
            batch_size=_env_int("OLLAMA_BATCH_SIZE", 10),
            interval_minutes=_env_int("OLLAMA_INTERVAL_MINUTES", 30),
            active_hours=parse_active_hours(os.environ.get("OLLAMA_ACTIVE_HOURS", "")),
            tag_immich=os.environ.get("OLLAMA_TAG_IMMICH", "true").strip().lower() not in ("0", "false", "no"),
        )


@dataclass
class Library:
    """One Immich library the worker analyzes (T-104): the server's key, or a member's own key.

    `user_id` is None for the server library: it analyzes everything its key sees (its owner and
    partners in their timeline). A member library only picks assets that member owns.
    """

    key: str
    immich: object
    tagger: "ImmichTagger"
    user_id: str | None = None
    name: str = ""


SERVER_USER_RETRY_TTL = 60.0


class PhotoAiWorker:
    """Periodically analyzes unanalyzed Immich images via Ollama into PhotoAiStore."""

    def __init__(self, config: PhotoAiConfig, store: PhotoAiStore, immich, analyzer: OllamaAnalyzer,
                 tagger: ImmichTagger, now=datetime.now, client_factory=None, clock=time.monotonic,
                 ollama_lock=None):
        self.config = config
        self.store = store
        self.immich = immich
        self.analyzer = analyzer
        self.tagger = tagger
        self.now = now
        self.clock = clock
        # One Ollama, one analysis at a time: shared with the video AI worker (T-130).
        self._ollama_lock = ollama_lock if ollama_lock is not None else threading.Lock()
        # api_key -> Immich client for a member's library (T-104); None: members are not analyzed.
        self.client_factory = client_factory
        # Guards state shared with request threads (status, member keys, the server key's owner).
        self._lock = threading.Lock()
        self._running = False
        self._last_error: str | None = None
        self._stop = threading.Event()
        self._turn = 0
        self._member_clients: dict[str, tuple[object, ImmichTagger]] = {}
        self._server_user: dict | None = None
        self._server_user_resolved = False
        self._server_user_retry_at = 0.0

    @property
    def running(self) -> bool:
        with self._lock:
            return self._running

    @running.setter
    def running(self, value: bool):
        with self._lock:
            self._running = value

    @property
    def last_error(self) -> str | None:
        with self._lock:
            return self._last_error

    @last_error.setter
    def last_error(self, value: str | None):
        with self._lock:
            self._last_error = value

    def evict_member(self, user_id: str):
        """Drop cached client/tagger (holding the member's API key) from RAM when they opt out (T-108)."""
        with self._lock:
            self._member_clients.pop(user_id, None)

    def libraries(self) -> list[Library]:
        """The server library first, then every member who added a key in the app (T-104)."""
        libs = [Library(SERVER_LIBRARY, self.immich, self.tagger)]
        if self.client_factory is None:
            return libs
        for row in self.store.library_keys():
            with self._lock:
                cached = self._member_clients.get(row["user_id"])
                if cached is None or cached[0] is None or getattr(cached[0], "api_key", None) != row["api_key"]:
                    client = self.client_factory(row["api_key"])
                    cached = (client, ImmichTagger(client, enabled=self.config.tag_immich))
                    self._member_clients[row["user_id"]] = cached
            libs.append(Library(row["user_id"], cached[0], cached[1], row["user_id"], row["user_name"]))
        return libs

    def server_user(self) -> dict | None:
        """Whose library the server's own key is, {"id", "name"}.

        Cached permanently once resolved or on 401/403 (missing user.read); retried after
        SERVER_USER_RETRY_TTL on transient network/server errors (T-108).
        """
        now = self.clock()
        with self._lock:
            if self._server_user_resolved:
                return self._server_user
            if now < self._server_user_retry_at:
                return None
        # The network call runs outside the lock; a parallel caller at worst asks Immich twice.
        try:
            me = self.immich.me()
            user = me if isinstance(me, dict) and me.get("id") else None
            with self._lock:
                self._server_user = user
                self._server_user_resolved = True
            return user
        except requests.HTTPError as e:
            if e.response is not None and e.response.status_code in (401, 403):
                log.info("Can't tell whose library IMMICH_API_KEY is (%s); add user.read to see it", e)
                with self._lock:
                    self._server_user = None
                    self._server_user_resolved = True
            else:
                log.warning("Could not fetch IMMICH_API_KEY owner (%s); will retry", e)
                with self._lock:
                    self._server_user_retry_at = now + SERVER_USER_RETRY_TTL
            return None
        except Exception as e:
            log.warning("Could not fetch IMMICH_API_KEY owner (%s); will retry", e)
            with self._lock:
                self._server_user_retry_at = now + SERVER_USER_RETRY_TTL
            return None

    def server_user_id(self) -> str | None:
        user = self.server_user()
        return user["id"] if user else None

    def tagger_for_asset(self, asset_id: str) -> ImmichTagger:
        return self._tagger_for(self.store.owners_of([asset_id]).get(asset_id, ""), self.libraries())

    def tagger_for_owner(self, owner_id: str) -> ImmichTagger:
        return self._tagger_for(owner_id, self.libraries())

    def _tagger_for(self, owner_id: str, libs: list[Library]) -> ImmichTagger:
        """Only an asset's owner may tag it in Immich: their own key's tagger, else the server's."""
        for lib in libs:
            if lib.user_id and lib.user_id == owner_id:
                return lib.tagger
        return self.tagger

    def run_batch(self) -> int:
        """Analyze up to config.batch_size new images. Returns count analyzed.

        A failure tied to one photo (preview missing, invalid model JSON) is recorded and the
        batch moves on; after MAX_ATTEMPTS the photo is skipped. Ollama or Immich being
        unreachable stops the batch without blaming the photo (T-093). Waits for the shared
        Ollama lock so the video AI never analyzes at the same time (T-130).
        """
        if not self.config.enabled:
            return 0
        if not in_active_hours(self.config.active_hours, self.now()):
            return 0
        with self._ollama_lock:
            self.running = True
            analyzed = 0
            errors: list[str] = []
            libs = self.libraries()
            # One library per batch, in turn, so a second member doesn't wait for the first library (T-104).
            lib = libs[self._turn % len(libs)]
            self._turn += 1
            try:
                self.fill_unknown_owners()
                if lib.user_id:
                    self._tag_backlog(lib)
                todo = self._pick_unanalyzed(self.config.batch_size, lib)
                for asset_id, owner_id, taken_at in todo:
                    if self._stop.is_set():
                        break
                    preview_unreadable = False
                    try:
                        preview = lib.immich.preview_bytes(asset_id)
                        raw_dhash = compute_dhash(preview)
                        preview_unreadable = not raw_dhash
                        dhash = raw_dhash or "-"
                        insight = self.analyzer.analyze(preview)
                        tags = tags_for_insight(insight)
                    except (requests.ConnectionError, requests.Timeout):
                        raise  # the service is down, not this photo's fault
                    except Exception as e:
                        corrupted = preview_unreadable or (
                            isinstance(e, requests.HTTPError)
                            and e.response is not None
                            and e.response.status_code in (415, 422, 500)
                        )
                        attempts = self.store.record_failure(
                            asset_id, str(e), owner_id=owner_id or lib.user_id or "", corrupted=corrupted
                        )
                        if corrupted and attempts >= MAX_ATTEMPTS:
                            try:
                                self._tagger_for(owner_id or lib.user_id or "", libs).apply(
                                    asset_id, ["ai/cleanup/low-quality"]
                                )
                            except Exception as tag_err:
                                log.info("Photo AI: could not tag corrupted photo %s: %s", asset_id, tag_err)
                        log.warning("Photo AI analysis of %s failed (attempt %s/%s): %s",
                                    asset_id, attempts, MAX_ATTEMPTS, e)
                        errors.append(f"{asset_id}: {e}")
                        continue
                    applied = self._tagger_for(owner_id, libs).apply(asset_id, tags)
                    self.store.save(
                        asset_id, self.config.ollama_model, insight, applied,
                        owner_id=owner_id, dhash=dhash, taken_at=taken_at,
                    )
                    analyzed += 1
                if lib.user_id:
                    self.store.set_library_error(lib.user_id, errors[-1] if errors else "")
                try:
                    self.backfill_dhashes(lib)
                except Exception as e:  # never let the backfill cost this cycle its Similar groups or albums
                    log.warning("dHash backfill failed (%s library): %s", lib.name or lib.key, e)
                self.refresh_similar_groups(lib)
                today = self.now().date().isoformat()
                if self.store.last_album_scan_date() != today:
                    self.refresh_album_suggestions()
                    self.store.set_last_album_scan_date(today)
                self.last_error = errors[-1] if errors else None
            except Exception as e:
                log.warning("Photo AI batch failed (%s library): %s", lib.name or lib.key, e)
                self.last_error = str(e)
                if lib.user_id:
                    self.store.set_library_error(lib.user_id, str(e))
            finally:
                self.running = False
        return analyzed

    def fill_unknown_owners(self, limit: int = 50) -> int:
        """Asks Immich who owns photos analyzed before T-104 recorded owners, a few at a time."""
        if not hasattr(self.immich, "asset_owner"):
            return 0
        owners: dict[str, str] = {}
        for asset_id in self.store.unknown_owner_ids(limit):
            try:
                owners[asset_id] = self.immich.asset_owner(asset_id) or GONE_OWNER
            except requests.HTTPError as e:
                if e.response is None or e.response.status_code not in (400, 404):
                    raise
                # Gone from Immich (deleted): marked so the queue moves on instead of asking forever.
                owners[asset_id] = GONE_OWNER
        self.store.fill_owners(owners)
        return len(owners)

    def _tag_backlog(self, lib: Library, limit: int = 60) -> int:
        """Tags a member's photos analyzed before their key arrived (through a partner's key)."""
        done = 0
        for row in self.store.untagged_for_owner(lib.user_id, limit):
            tags = tags_for_insight(row)
            applied = lib.tagger.apply(row["asset_id"], tags) if tags else []
            if applied:
                self.store.set_tags_applied(row["asset_id"], applied)
                done += 1
        return done

    def refresh_album_suggestions(self, max_pages: int = 5) -> int:
        """Cluster unassigned Immich photos by location/date and name new clusters via Ollama (T-098, T-108)."""
        if not hasattr(self.immich, "unassigned_images"):
            return 0
        owner_id = self.server_user_id() or ""
        if owner_id:
            self.store.claim_unowned_album_suggestions(owner_id)
        items: list[dict] = []
        for page in range(1, max_pages + 1):
            batch, has_next = self.immich.unassigned_images(page=page, size=100)
            items.extend(batch)
            if not has_next or not batch:
                break
        if owner_id:
            items = [a for a in items if a.get("ownerId") in (None, "", owner_id)]
        clusters = cluster_album_candidates(items)
        known = self.store.known_album_keys(owner_id=owner_id)
        added = 0
        for cluster in clusters:
            if cluster["cluster_key"] in known:
                continue
            scenes = self.store.scenes_for(cluster["asset_ids"])
            title, worth = cluster["fallback_title"], True
            if hasattr(self.analyzer, "name_album"):
                try:
                    suggested, worth = self.analyzer.name_album(cluster, scenes)
                    if suggested:
                        title = suggested
                except Exception as e:
                    log.warning("Album naming failed for %s: %s", cluster["cluster_key"], e)
            if not worth:
                continue
            cover = self.store.best_cover(cluster["asset_ids"]) or cluster["asset_ids"][0]
            self.store.save_album_suggestion(cluster, title, cover, owner_id=owner_id)
            added += 1
        return added

    def backfill_dhashes(self, lib: Library | None = None, limit: int = 80, max_pages: int = 10) -> int:
        """Compute dHash + taken_at for already-analyzed photos (no Ollama call) so Similar works retroactively."""
        lib = lib or Library(SERVER_LIBRARY, self.immich, self.tagger)
        owner_id = lib.user_id or self.server_user_id() or ""
        if not owner_id or not hasattr(lib.immich, "preview_bytes"):
            return 0
        if not self.store.has_unhashed(owner_id):
            return 0  # everything already hashed: don't page through Immich every cycle
        filled = 0
        page = self.store.dhash_scan_page(lib.key)
        scanned = 0
        has_next = True
        while has_next and filled < limit and scanned < max_pages and not self._stop.is_set():
            items, has_next = lib.immich.recent_images(page=page, size=100)
            scanned += 1
            if not items:
                break
            taken = {
                a["id"]: (a.get("localDateTime") or a.get("fileCreatedAt") or "")
                for a in items
                if "id" in a
                and (a.get("localDateTime") or a.get("fileCreatedAt"))
                and (a.get("ownerId") in (None, "", owner_id))
            }
            missing = self.store.unhashed_ids(owner_id, list(taken))
            for aid in taken:
                if filled >= limit or self._stop.is_set():
                    break
                if aid not in missing:
                    continue
                try:
                    preview = lib.immich.preview_bytes(aid)
                    dhash = compute_dhash(preview) or "-"
                except requests.HTTPError as e:
                    if e.response is not None and e.response.status_code in (400, 404):
                        dhash = "-"
                    else:
                        raise
                except Exception:
                    dhash = "-"
                self.store.fill_dhash(aid, dhash, taken.get(aid, ""))
                filled += 1
            if filled >= limit:
                break
            page += 1
        self.store.set_dhash_scan_page(page if has_next else 1, lib.key)
        return filled

    def refresh_similar_groups(self, lib: Library | None = None, max_new: int = 10) -> int:
        """Detect near-duplicate bursts for one library and pick each group's best shot via Vision LLM."""
        lib = lib or Library(SERVER_LIBRARY, self.immich, self.tagger)
        owner_id = lib.user_id or self.server_user_id() or ""
        if not owner_id:
            return 0
        rows = self.store.recent_hashed_photos(owner_id)
        if len(rows) < 2:
            return 0
        groups = cluster_similar_photos(rows)
        known = self.store.known_similar_group_keys(owner_id)
        added = 0
        for group in groups:
            if self._stop.is_set() or added >= max_new:
                break
            if group["group_key"] in known:
                continue
            asset_ids = group["asset_ids"]
            same_moment = True
            best_asset_id = _fallback_best_asset(group["rows"])
            reason = "Highest photo quality in this burst"
            if hasattr(self.analyzer, "pick_best_similar") and hasattr(lib.immich, "preview_bytes"):
                try:
                    previews = [lib.immich.preview_bytes(aid) for aid in asset_ids]
                    same_moment, best_idx, ai_reason = self.analyzer.pick_best_similar(previews, group["rows"])
                    best_asset_id = asset_ids[best_idx]
                    if ai_reason:
                        reason = ai_reason
                except Exception as e:
                    log.warning("Similar-photo AI comparison failed for %s: %s", group["group_key"], e)
            self.store.save_similar_group(
                group_key=group["group_key"],
                owner_id=owner_id,
                asset_ids=asset_ids,
                best_asset_id=best_asset_id,
                reason=reason if same_moment else "",
                taken_at=group["taken_at"],
                status="pending" if same_moment else "not_similar",
            )
            if same_moment:
                added += 1
        return added

    def _pick_unanalyzed(self, limit: int, lib: Library | None = None) -> list[tuple[str, str, str]]:
        """(asset_id, owner_id, taken_at) to analyze. Newest page first (fresh uploads), then a deep scan
        resumed from the stored page, so libraries larger than MAX_SCAN_PAGES pages are covered
        over several batches (T-093). A member library only takes that member's assets (T-104)."""
        lib = lib or Library(SERVER_LIBRARY, self.immich, self.tagger)
        chosen: list[tuple[str, str, str]] = []
        chosen_ids: set[str] = set()

        def take(page: int) -> bool:
            items, has_next = lib.immich.recent_images(page=page, size=100)
            owners = {a["id"]: a.get("ownerId") or "" for a in items if "id" in a}
            taken = {a["id"]: (a.get("localDateTime") or a.get("fileCreatedAt") or "") for a in items if "id" in a}
            if lib.user_id:
                owners = {aid: o for aid, o in owners.items() if o == lib.user_id}
            ids = list(owners)
            seen = self.store.existing_ids(ids)
            # Rows analyzed before T-104 learn their owner, so the right key can tag them.
            self.store.fill_owners({aid: owners[aid] for aid in seen if owners[aid]})
            for aid in ids:
                if len(chosen) >= limit:
                    break
                if aid not in seen and aid not in chosen_ids:
                    chosen.append((aid, owners[aid], taken.get(aid, "")))
                    chosen_ids.add(aid)
            return has_next and bool(items)

        has_next = take(1)
        page = max(2, self.store.scan_page(lib.key))
        scanned = 1
        while has_next and len(chosen) < limit and scanned < MAX_SCAN_PAGES:
            has_next = take(page)
            scanned += 1
            if len(chosen) >= limit:
                break  # resume on this page: it may hold more unanalyzed photos
            page += 1
        # At the end of the library the next deep scan starts over from page 2.
        self.store.set_scan_page(page if has_next else 2, lib.key)
        return chosen

    def reconcile_best_tags(self) -> int:
        """Takes "Best" off photos tagged under an older, looser rule (T-103). Returns how many."""
        fixed = 0
        libs = self.libraries()
        stale = self.store.stale_best_tags()
        owners = self.store.owners_of([aid for aid, _ in stale])
        for asset_id, applied in stale:
            if self._tagger_for(owners.get(asset_id, ""), libs).remove_tag(asset_id, FRAME_WORTHY_TAG):
                self.store.set_tags_applied(asset_id, [t for t in applied if t != FRAME_WORTHY_TAG])
                fixed += 1
        if fixed:
            log.info("Photo AI: took ai/best/frame-worthy off %s photos that no longer qualify", fixed)
        return fixed

    def start(self):
        if not self.config.enabled:
            return
        log.info(
            "Photo AI worker enabled: model=%s batch=%s every %s min (Immich tagging=%s)",
            self.config.ollama_model, self.config.batch_size,
            self.config.interval_minutes, self.config.tag_immich,
        )

        def loop():
            # One bounded owner pass, so the Best clean-up below mostly untags with the right key;
            # the rest is backfilled a few per batch by run_batch(), so new photos are analyzed
            # right away instead of after a library-wide owner scan.
            try:
                self.fill_unknown_owners(limit=200)
            except Exception as e:
                log.warning("Photo AI owner backfill failed: %s", e)
            try:
                self.reconcile_best_tags()
            except Exception as e:
                log.warning("Photo AI best-tag cleanup failed: %s", e)
            while not self._stop.is_set():
                self.run_batch()
                self._stop.wait(timeout=self.config.interval_minutes * 60)

        threading.Thread(target=loop, daemon=True, name="photo-ai").start()
