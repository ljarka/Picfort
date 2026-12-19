"""Readable crash traces on the dashboard (T-149, ADR 0021).

`CrashRetracer` runs in the background: for each new crash report from a release build it fetches
that release's R8 `mapping.txt` from GitHub (the release workflow attaches it), checks the map id,
keeps it gzipped under `CRASH_MAPPINGS_PATH` (the newest few) and stores the deobfuscated report
next to the original, regrouped by its readable signature.
"""

import gzip
import logging
import os
import re
import shutil
import tempfile
import threading
import time
import urllib.error
import urllib.request

from crash_retrace import find_map_id, load_mapping, obfuscated_classes, retrace_report

log = logging.getLogger("crashes")

DEFAULT_MAPPING_URL = "https://github.com/ljarka/Picfort/releases/download/{tag}/picfort-{tag}-mapping.txt"
MAX_MAPPINGS = 5
MAX_MAPPING_BYTES = 512 * 1024 * 1024
RETRY_AFTER_SECONDS = 30 * 60
# Release tags (release.yml runs on `v*`); `dev` builds are local and have no published mapping.
_TAG_RE = re.compile(r"^v\d+(\.\d+){0,3}[A-Za-z0-9._-]{0,32}$")
_MAP_ID_RE = re.compile(r"^[0-9a-f]{16,64}$")


class MappingUnavailable(Exception):
    """No mapping for a report now; `permanent` when retrying would not help (no such release)."""

    def __init__(self, message: str, permanent: bool):
        super().__init__(message)
        self.permanent = permanent


class MappingCache:
    """Release mappings by map id, downloaded once and kept gzipped (the newest [max_files])."""

    def __init__(self, directory: str, url_template: str = DEFAULT_MAPPING_URL, max_files: int = MAX_MAPPINGS,
                 opener=urllib.request.urlopen, clock=time.monotonic):
        self.directory = directory
        self.url_template = url_template
        self.max_files = max_files
        self._open = opener
        self._clock = clock
        self._failed: dict[str, tuple[float, MappingUnavailable]] = {}  # map id -> (when, error)

    @staticmethod
    def from_env() -> "MappingCache":
        return MappingCache(
            os.environ.get("CRASH_MAPPINGS_PATH", "crash_mappings"),
            os.environ.get("CRASH_MAPPINGS_URL", DEFAULT_MAPPING_URL).strip(),
        )

    @property
    def enabled(self) -> bool:
        return bool(self.url_template)

    def path(self, map_id: str) -> str:
        return os.path.join(self.directory, f"{map_id}.txt.gz")

    def open(self, map_id: str, tag: str):
        """Text lines of the mapping for [map_id], downloading it from release [tag] if needed."""
        if not _MAP_ID_RE.match(map_id):
            raise MappingUnavailable("invalid map id", permanent=True)
        path = self.path(map_id)
        if not os.path.exists(path):
            failed = self._failed.get(map_id)
            if failed and (failed[1].permanent or self._clock() - failed[0] < RETRY_AFTER_SECONDS):
                raise failed[1]
            try:
                self._download(map_id, tag, path)
            except MappingUnavailable as e:
                self._failed[map_id] = (self._clock(), e)
                raise
            self._failed.pop(map_id, None)
            self._prune()
        os.utime(path)  # most recently used is kept longest
        return gzip.open(path, "rt", encoding="utf-8", errors="replace")

    def _download(self, map_id: str, tag: str, path: str):
        if not self.enabled:
            raise MappingUnavailable("mapping downloads are off (CRASH_MAPPINGS_URL is empty)", permanent=True)
        if not _TAG_RE.match(tag or ""):
            raise MappingUnavailable(f"app version {tag!r} is not a release", permanent=True)
        url = self.url_template.format(tag=tag)
        os.makedirs(self.directory, exist_ok=True)
        fd, tmp = tempfile.mkstemp(dir=self.directory, suffix=".part")
        os.close(fd)
        try:
            try:
                resp = self._open(url, timeout=60)
            except urllib.error.HTTPError as e:
                raise MappingUnavailable(f"no mapping for {tag} ({e.code})", permanent=e.code == 404) from e
            except (urllib.error.URLError, OSError) as e:
                raise MappingUnavailable(f"mapping download for {tag} failed: {e}", permanent=False) from e
            found_id = None
            size = 0
            with resp, gzip.open(tmp, "wb") as out:
                header = b""
                while True:
                    try:
                        chunk = resp.read(1024 * 1024)
                    except OSError as e:
                        raise MappingUnavailable(f"mapping download for {tag} failed: {e}", permanent=False) from e
                    if not chunk:
                        break
                    size += len(chunk)
                    if size > MAX_MAPPING_BYTES:
                        raise MappingUnavailable(f"mapping for {tag} is too large", permanent=True)
                    if found_id is None and len(header) < 64 * 1024:
                        header += chunk[:64 * 1024]
                        m = re.search(rb"^# pg_map_id: ([0-9a-f]+)", header, re.M)
                        if m:
                            found_id = m.group(1).decode()
                    out.write(chunk)
            if found_id != map_id:
                # The report says it is this release, but the build differs (a local build?).
                raise MappingUnavailable(f"mapping of {tag} is for another build", permanent=True)
            shutil.move(tmp, path)
            log.info("Crash mapping for %s downloaded (%d MB)", tag, size // (1024 * 1024))
        finally:
            if os.path.exists(tmp):
                os.remove(tmp)

    def _prune(self):
        files = [os.path.join(self.directory, f) for f in os.listdir(self.directory) if f.endswith(".txt.gz")]
        files.sort(key=os.path.getmtime, reverse=True)
        for old in files[self.max_files:]:
            try:
                os.remove(old)
            except OSError:
                pass


class CrashRetracer:
    """Deobfuscates pending crash reports in the background; `wake()` after new reports arrive."""

    def __init__(self, store, mappings: MappingCache, interval: float = 600):
        self.store = store
        self.mappings = mappings
        self.interval = interval
        self._wake = threading.Event()
        self.last_error: str | None = None

    def wake(self):
        self._wake.set()

    def run_once(self, limit: int = 50) -> int:
        """Retrace what can be retraced now; returns how many reports were settled."""
        rows = self.store.pending_retrace(limit)
        by_map: dict[str, list] = {}
        done = 0
        for row in rows:
            map_id = find_map_id(row["report"])
            if map_id is None:
                self.store.save_retrace(row["id"], "plain", None)  # a debug build: already readable
                done += 1
            else:
                by_map.setdefault(map_id, []).append(row)
        for map_id, group in by_map.items():
            tag = group[0]["app_version"]
            try:
                with self.mappings.open(map_id, tag) as lines:
                    wanted = set().union(*(obfuscated_classes(r["report"]) for r in group))
                    mapping = load_mapping(lines, wanted)
            except MappingUnavailable as e:
                self.last_error = str(e)
                if e.permanent:
                    for row in group:
                        self.store.save_retrace(row["id"], "no_mapping", None)
                        done += 1
                else:
                    log.info("Crash retrace postponed: %s", e)
                continue
            except (OSError, EOFError) as e:  # a damaged cached file: fetch it again next time
                self.last_error = f"mapping file for {tag} unreadable: {e}"
                try:
                    os.remove(self.mappings.path(map_id))
                except OSError:
                    pass
                continue
            for row in group:
                self.store.save_retrace(row["id"], "ok", retrace_report(mapping, row["report"]))
                done += 1
            self.last_error = None
        return done

    def start(self):
        def loop():
            while True:
                try:
                    while self.run_once():
                        pass
                except Exception as e:  # never let the thread die
                    self.last_error = str(e)
                    log.warning("Crash retrace failed: %s", e)
                self._wake.wait(self.interval)
                self._wake.clear()

        threading.Thread(target=loop, name="crash-retrace", daemon=True).start()
