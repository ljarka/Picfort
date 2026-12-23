"""Small Immich API client used by the slideshow."""

import logging
import threading

import requests

log = logging.getLogger("immich")

# What `ImmichClient.check` finds (T-086), reported in /status as "immich" and logged at start.
IMMICH_OK = "ok"
IMMICH_UNREACHABLE = "unreachable"  # nothing answers at IMMICH_URL
IMMICH_NOT_IMMICH = "not_immich"  # something answers, but not Immich
IMMICH_KEY_REJECTED = "key_rejected"  # Immich refuses IMMICH_API_KEY, or it lacks album.read

# OCR keywords used to identify receipts and documents in Immich (T-088).
DOCUMENT_OCR_TERMS = ("PARAGON", "NIP", "FAKTURA", "SUMA PLN", "VAT", "UMOWA", "PESEL")


def is_likely_non_photo(asset: dict) -> bool:
    """True for screenshots and saved images without camera EXIF (unless faces are recognized)."""
    if asset.get("people"):
        return False
    name = (asset.get("originalFileName") or "").lower()
    if "screenshot" in name:
        return True
    exif = asset.get("exifInfo") or {}
    return not (exif.get("make") or exif.get("model"))


def forbidden(error: Exception) -> bool:
    """True when Immich refused the call with 403: the key lacks a permission."""
    response = getattr(error, "response", None)
    return isinstance(error, requests.HTTPError) and response is not None and response.status_code == 403


class MissingPermission(Exception):
    """Immich answered 403: the key lacks `permission` (T-140)."""

    def __init__(self, permission: str):
        super().__init__(f"the Immich key lacks {permission}")
        self.permission = permission


class MissingPermissions:
    """Immich key permissions found missing (403), each logged once until a call works again (T-140).

    `problems()` feeds the dashboard, so one missing permission is one line, not a warning per photo.
    """

    def __init__(self, logger: logging.Logger):
        self._log = logger
        self._lock = threading.Lock()
        self._missing: dict[tuple[str, str], str] = {}  # (permission, owner) -> dashboard text

    def report(self, permission: str, library: str, effect: str, owner: str = ""):
        """`library` names the key on the dashboard; `owner` (a member's user id) lets the app ask
        about its own key (T-141). Without it the library name is the key."""
        text = f"The Immich key ({library}) lacks {permission}: {effect}"
        key = (permission, owner or library)
        with self._lock:
            new = key not in self._missing
            self._missing[key] = text
        if new:
            self._log.warning("%s", text)

    def resolved(self, permission: str, library: str, owner: str = ""):
        with self._lock:
            self._missing.pop((permission, owner or library), None)

    def problems(self) -> list[str]:
        with self._lock:
            return sorted(self._missing.values())

    def missing_for(self, owner: str) -> list[str]:
        """Permissions one member's key was refused (T-141)."""
        with self._lock:
            return sorted(p for p, o in self._missing if o == owner)

    def forget_owner(self, owner: str):
        """A member replaced or removed their key: its old refusals no longer apply (T-141)."""
        with self._lock:
            for key in [k for k in self._missing if k[1] == owner]:
                del self._missing[key]


class ImmichClient:
    def __init__(self, base_url: str, api_key: str, timeout: float = 30.0):
        self.base_url = base_url.rstrip("/")
        self.api_key = api_key
        self.headers = {"x-api-key": api_key}
        self.timeout = timeout
        # One pooled session per client: TCP/TLS reuse across the many small API calls.
        self.session = requests.Session()

    def asset_owner(self, asset_id: str, timeout: float = 10.0) -> str:
        """The owner's user id of one asset (asset.read; T-104 fills owners of older analyses)."""
        r = self.session.get(f"{self.base_url}/api/assets/{asset_id}", headers=self.headers, timeout=timeout)
        r.raise_for_status()
        return r.json().get("ownerId") or ""

    def me(self, timeout: float = 5.0) -> dict:
        """The key's owner {"id", "name"} (needs user.read; T-104)."""
        r = self.session.get(f"{self.base_url}/api/users/me", headers=self.headers, timeout=timeout)
        r.raise_for_status()
        u = r.json()
        return {"id": u.get("id", ""), "name": u.get("name") or u.get("email") or ""}

    def partners(self, timeout: float = 10.0) -> set[str]:
        """Ids of users who share their library with this key's owner (T-108)."""
        r = self.session.get(
            f"{self.base_url}/api/partners",
            params={"direction": "shared-with"},
            headers=self.headers,
            timeout=timeout,
        )
        r.raise_for_status()
        return {p["id"] for p in r.json() if isinstance(p, dict) and p.get("id")}

    def _post(self, path: str, body: dict):
        r = self.session.post(f"{self.base_url}/api{path}", json=body, headers=self.headers, timeout=self.timeout)
        r.raise_for_status()
        return r.json()

    def random_images(self, size: int = 50, album_id: str | None = None, filter_photos: bool = False,
                      keep: set[str] | frozenset = frozenset()) -> list[str]:
        """Random photo ids, optionally from one album and filtered to camera photos.

        `keep`: ids the photo AI saw as real photos; they pass the filter's guesses (T-099).
        """
        body: dict = {"size": size, "type": "IMAGE"}
        if album_id:
            body["albumIds"] = [album_id]
        if filter_photos:
            body["withExif"] = True
            body["withPeople"] = True
        items = self._post("/search/random", body)
        if filter_photos:
            items = [a for a in items if a.get("id") in keep or not is_likely_non_photo(a)]
        return [a["id"] for a in items]

    def images_taken_between(self, after: str, before: str, size: int = 100, filter_photos: bool = False,
                             keep: set[str] | frozenset = frozenset()) -> list[str]:
        """Photo ids taken in [after, before) (ISO timestamps)."""
        body: dict = {"type": "IMAGE", "takenAfter": after, "takenBefore": before, "size": size}
        if filter_photos:
            body["withExif"] = True
            body["withPeople"] = True
        items = self._post("/search/metadata", body).get("assets", {}).get("items", [])
        if filter_photos:
            items = [a for a in items if a.get("id") in keep or not is_likely_non_photo(a)]
        return [a["id"] for a in items]

    def document_ids(self, terms: tuple[str, ...] = DOCUMENT_OCR_TERMS, size: int = 1000) -> set[str]:
        """Photo ids matching document/receipt OCR terms via Immich metadata search (T-088)."""
        ids: set[str] = set()
        for term in terms:
            try:
                body = {"ocr": term, "type": "IMAGE", "size": size}
                items = self._post("/search/metadata", body).get("assets", {}).get("items", [])
                ids.update(a["id"] for a in items if "id" in a)
            except requests.RequestException as e:
                log.warning("OCR document search for %r failed: %s", term, e)
                break
        return ids

    def albums(self) -> list[dict]:
        r = self.session.get(f"{self.base_url}/api/albums", headers=self.headers, timeout=self.timeout)
        r.raise_for_status()
        return [{"id": a["id"], "name": a.get("albumName", "")} for a in r.json()]

    def recent_images(self, page: int = 1, size: int = 100) -> tuple[list[dict], bool]:
        """Newest images from Immich metadata search, with whether another page exists (T-089)."""
        body = {"type": "IMAGE", "page": page, "size": size, "order": "desc"}
        assets = self._post("/search/metadata", body).get("assets", {})
        return assets.get("items", []), bool(assets.get("nextPage"))

    def unassigned_images(self, page: int = 1, size: int = 100) -> tuple[list[dict], bool]:
        """Newest images not in any album, with EXIF location metadata for album suggestions (T-098)."""
        body = {"type": "IMAGE", "isNotInAlbum": True, "withExif": True, "page": page, "size": size, "order": "desc"}
        assets = self._post("/search/metadata", body).get("assets", {})
        return assets.get("items", []), bool(assets.get("nextPage"))

    def recent_videos(self, page: int = 1, size: int = 100) -> tuple[list[dict], bool]:
        """Newest videos (with `duration`, `ownerId`), with whether another page exists (T-122)."""
        body = {"type": "VIDEO", "page": page, "size": size, "order": "desc"}
        assets = self._post("/search/metadata", body).get("assets", {})
        return assets.get("items", []), bool(assets.get("nextPage"))

    def asset_info(self, asset_id: str, timeout: float = 10.0) -> dict:
        """One asset with `exifInfo.description` (asset.read)."""
        r = self.session.get(f"{self.base_url}/api/assets/{asset_id}", headers=self.headers, timeout=timeout)
        r.raise_for_status()
        return r.json()

    def set_description(self, asset_id: str, text: str) -> None:
        """Writes the asset's description (asset.update; only the owner's key may, T-122)."""
        r = self.session.patch(f"{self.base_url}/api/assets/{asset_id}", json={"description": text},
                               headers=self.headers, timeout=self.timeout)
        r.raise_for_status()

    def download_video(self, asset_id: str, dest: str, original: bool = False, chunk: int = 1 << 20) -> None:
        """Streams Immich's transcoded playback video to `dest`; the original when there is none
        (T-122) or when asked, e.g. because the playback file can't be read (T-140)."""
        paths = [f"/api/assets/{asset_id}/original"]
        if not original:
            paths.insert(0, f"/api/assets/{asset_id}/video/playback")
        for path in paths:
            with self.session.get(f"{self.base_url}{path}", headers=self.headers, stream=True,
                                  timeout=(10, 120)) as r:
                if r.status_code in (400, 404) and path.endswith("/playback"):
                    continue
                r.raise_for_status()
                with open(dest, "wb") as f:
                    for block in r.iter_content(chunk):
                        f.write(block)
                return

    def preview_bytes(self, asset_id: str) -> bytes:
        """Preview JPEG bytes for an asset (smaller than original, ideal for Vision LLM, T-089)."""
        r = self.session.get(
            f"{self.base_url}/api/assets/{asset_id}/thumbnail",
            params={"size": "preview"},
            headers=self.headers,
            timeout=self.timeout,
        )
        r.raise_for_status()
        return r.content

    def people(self, size: int = 1000) -> list[dict]:
        """The key owner's named/unnamed people, for face reference embeddings (T-131)."""
        # Immich validates booleans as the strings "true"/"false"; requests would send "False".
        r = self.session.get(f"{self.base_url}/api/people", params={"size": size, "withHidden": "false"},
                             headers=self.headers, timeout=self.timeout)
        r.raise_for_status()
        body = r.json()
        people = body.get("people", []) if isinstance(body, dict) else body
        return [{"id": p["id"], "name": p.get("name") or ""} for p in people]

    def person_photos(self, person_id: str, size: int = 20) -> list[str]:
        """Ids of a person's newest photos, those with the fewest recognized people first (T-131)."""
        body = {"type": "IMAGE", "personIds": [person_id], "withPeople": True, "page": 1, "size": size, "order": "desc"}
        items = self._post("/search/metadata", body).get("assets", {}).get("items", [])
        return [a["id"] for a in sorted(items, key=lambda a: len(a.get("people") or []))]

    def face_boxes(self, asset_id: str, person_id: str) -> list[tuple[float, float, float, float]]:
        """Where [person_id]'s face is on a photo, as (x1, y1, x2, y2) fractions of its size (face.read)."""
        r = self.session.get(f"{self.base_url}/api/faces", params={"id": asset_id},
                             headers=self.headers, timeout=self.timeout)
        r.raise_for_status()
        return [(f["boundingBoxX1"] / f["imageWidth"], f["boundingBoxY1"] / f["imageHeight"],
                 f["boundingBoxX2"] / f["imageWidth"], f["boundingBoxY2"] / f["imageHeight"])
                for f in r.json()
                if (f.get("person") or {}).get("id") == person_id and f.get("imageWidth") and f.get("imageHeight")]

    def upsert_tags(self, names: list[str]) -> dict[str, str]:
        """Create/fetch hierarchical tags in Immich; returns {tag_value: tag_id} (T-089)."""
        r = self.session.put(f"{self.base_url}/api/tags", json={"tags": names}, headers=self.headers, timeout=self.timeout)
        r.raise_for_status()
        return {t["value"]: t["id"] for t in r.json() if "value" in t and "id" in t}

    def tag_assets(self, tag_ids: list[str], asset_ids: list[str]) -> None:
        """Assign tags to assets in Immich (requires tag.asset permission, T-089)."""
        if not tag_ids or not asset_ids:
            return
        r = self.session.put(
            f"{self.base_url}/api/tags/assets",
            json={"tagIds": tag_ids, "assetIds": asset_ids},
            headers=self.headers,
            timeout=self.timeout,
        )
        r.raise_for_status()

    def untag_asset(self, tag_id: str, asset_id: str) -> None:
        """Remove a tag from an asset in Immich (T-089)."""
        r = self.session.delete(
            f"{self.base_url}/api/tags/{tag_id}/assets",
            json={"ids": [asset_id]},
            headers=self.headers,
            timeout=self.timeout,
        )
        r.raise_for_status()

    def server_version(self, timeout: float = 3.0) -> str:
        """Immich's version, e.g. "v3.3.5" (public endpoint, T-095)."""
        r = self.session.get(f"{self.base_url}/api/server/version", headers=self.headers, timeout=timeout)
        r.raise_for_status()
        v = r.json()
        return f"v{v.get('major')}.{v.get('minor')}.{v.get('patch')}"

    def asset_statistics(self, timeout: float = 5.0) -> dict:
        """Library size {"images", "videos", "total"} (needs asset.statistics on the key, T-095)."""
        r = self.session.get(f"{self.base_url}/api/assets/statistics", headers=self.headers, timeout=timeout)
        r.raise_for_status()
        s = r.json()
        return {"images": s.get("images"), "videos": s.get("videos"), "total": s.get("total")}

    def check(self, timeout: float = 3.0) -> str:
        """Whether IMMICH_URL is Immich and accepts IMMICH_API_KEY; one of the IMMICH_* values."""
        try:
            ping = requests.get(f"{self.base_url}/api/server/ping", timeout=timeout)
        except requests.RequestException:
            return IMMICH_UNREACHABLE
        if ping.status_code != 200 or "pong" not in ping.text:
            return IMMICH_NOT_IMMICH
        try:
            albums = requests.get(f"{self.base_url}/api/albums", headers=self.headers, timeout=timeout)
        except requests.RequestException:
            return IMMICH_UNREACHABLE
        if albums.status_code in (401, 403):
            return IMMICH_KEY_REJECTED
        return IMMICH_OK


# What the server log says at start for each result: the problem and the fix.
IMMICH_CHECK_LOG = {
    IMMICH_OK: "Immich at %s: connected, the API key works.",
    IMMICH_UNREACHABLE: "Can't reach Immich at %s. Check IMMICH_URL in .env: inside Docker, "
                        "localhost is the container itself; use the machine's address (INSTALL.md, step 3).",
    IMMICH_NOT_IMMICH: "%s answers, but it isn't Immich. Check the address and port in IMMICH_URL "
                       "(Immich's default port is 2283).",
    IMMICH_KEY_REJECTED: "Immich at %s rejects IMMICH_API_KEY, or the key lacks album.read. "
                         "Create a new key with asset.read, asset.view, asset.download and album.read "
                         "(INSTALL.md, step 2).",
}
