"""Slideshow: the frame picks its own photos on a schedule.

Modes:
  off       only shows what the app sends
  album     random photos from one album
  memories  "on this day": photos taken on today's date in earlier years
  random    random photos from the whole library
"""

import json
import logging
import os
import random
import tempfile
import threading
import time
from collections import deque
from dataclasses import asdict, dataclass, field
from datetime import date, datetime, timedelta

from immich import MissingPermissions, forbidden

log = logging.getLogger("slideshow")

MODES = ("off", "album", "memories", "random")
INTERVALS = (15, 30, 60, 180, 360, 720, 1440)  # minutes; e-paper shouldn't refresh constantly


@dataclass
class SlideshowSettings:
    mode: str = "off"
    album_id: str | None = None
    interval_minutes: int = 60
    # Quiet hours (local time, 0-23): no changes from quiet_start until quiet_end. None = off.
    quiet_start: int | None = None
    quiet_end: int | None = None
    # Skip screenshots and OCR-detected documents in random/memories modes (T-088). Off by
    # default: "no camera EXIF" also matches photos received through messengers (T-093).
    filter_photos: bool = False
    # Prefer AI-picked frame-worthy photos in random/memories modes when available (T-090).
    best_only: bool = False

    @staticmethod
    def from_dict(d: dict) -> "SlideshowSettings":
        s = SlideshowSettings(
            mode=d.get("mode", "off"),
            album_id=d.get("album_id") or None,
            interval_minutes=int(d.get("interval_minutes", 60)),
            quiet_start=d.get("quiet_start"),
            quiet_end=d.get("quiet_end"),
            filter_photos=bool(d.get("filter_photos", False)),
            best_only=bool(d.get("best_only", False)),
        )
        s.validate()
        return s

    def validate(self):
        if self.mode not in MODES:
            raise ValueError(f"mode must be one of {', '.join(MODES)}")
        if self.mode == "album" and not self.album_id:
            raise ValueError("album mode needs album_id")
        if self.interval_minutes not in INTERVALS:
            raise ValueError(f"interval_minutes must be one of {INTERVALS}")
        quiet = (self.quiet_start, self.quiet_end)
        if (quiet[0] is None) != (quiet[1] is None):
            raise ValueError("set both quiet_start and quiet_end, or neither")
        for h in quiet:
            if h is not None and not (isinstance(h, int) and 0 <= h <= 23):
                raise ValueError("quiet hours must be whole hours 0-23")


def in_quiet_hours(s: SlideshowSettings, now: datetime) -> bool:
    if s.quiet_start is None or s.quiet_start == s.quiet_end:
        return False
    h = now.hour
    if s.quiet_start < s.quiet_end:
        return s.quiet_start <= h < s.quiet_end
    return h >= s.quiet_start or h < s.quiet_end  # wraps midnight, e.g. 22 -> 7


def quiet_end_after(s: SlideshowSettings, now: datetime) -> datetime:
    """When the current quiet period ends."""
    end = now.replace(hour=s.quiet_end, minute=0, second=0, microsecond=0)
    return end if end > now else end + timedelta(days=1)


def on_this_day_ranges(today: date, years_back: int = 30):
    """(after, before) ISO ranges covering today's date in each earlier year."""
    for years in range(1, years_back + 1):
        year = today.year - years
        try:
            day = today.replace(year=year)
        except ValueError:  # 29 February in a non-leap year
            day = date(year, 2, 28)
        yield day.isoformat() + "T00:00:00.000Z", (day + timedelta(days=1)).isoformat() + "T00:00:00.000Z"


class SettingsStore:
    """Slideshow settings persisted as JSON, so they survive restarts."""

    def __init__(self, path: str):
        self.path = path

    def load(self) -> SlideshowSettings:
        try:
            with open(self.path) as f:
                return SlideshowSettings.from_dict(json.load(f))
        except FileNotFoundError:
            return SlideshowSettings()
        except (ValueError, OSError) as e:
            log.warning("Ignoring invalid %s: %s", self.path, e)
            return SlideshowSettings()

    def save(self, s: SlideshowSettings):
        directory = os.path.dirname(os.path.abspath(self.path))
        fd, tmp = tempfile.mkstemp(dir=directory, suffix=".tmp")
        with os.fdopen(fd, "w") as f:
            json.dump(asdict(s), f, indent=2)
        os.replace(tmp, self.path)  # atomic


@dataclass
class Picker:
    """Chooses the next photo, avoiding recent repeats."""

    immich: object
    photo_ai: object = None
    history: deque = field(default_factory=lambda: deque(maxlen=100))
    _memories: tuple = (None, None, [])  # (date, filter_photos, ids) cache for the day
    _documents: tuple = (None, frozenset())  # (date, ids) OCR document cache for the day
    _owners: tuple = (None, None)  # (date, set[str] | None) accessible owners cache for the day
    # A 403 on partners (partner.read missing): one warning and a dashboard line (T-140).
    permissions: MissingPermissions = field(default_factory=lambda: MissingPermissions(log))

    def next(self, s: SlideshowSettings, today: date) -> str | None:
        if s.mode == "album":
            candidates = self.immich.random_images(album_id=s.album_id)
        elif s.mode == "memories":
            candidates = self._filter_docs(self._on_this_day(today, s.filter_photos), s, today)
            if s.best_only:
                best = self._best_ids(today)
                if best:
                    best_set = set(best)
                    # No frame-worthy photo from this day: keep the day's photos, not random "best" ones.
                    candidates = [c for c in candidates if c in best_set] or candidates
            if not candidates:
                candidates = self._filter_docs(self._random(s), s, today)
        elif s.mode == "random":
            candidates = self._best_ids(today) if s.best_only else []
            if not candidates:
                candidates = self._filter_docs(self._random(s), s, today)
        else:
            return None
        candidates = self._without_sensitive(candidates)
        if not candidates:
            return None
        fresh = [c for c in candidates if c not in self.history]
        choice = random.choice(fresh or candidates)
        self.history.append(choice)
        return choice

    def _random(self, s: SlideshowSettings) -> list[str]:
        if not s.filter_photos:
            return self.immich.random_images(filter_photos=False)
        return self.immich.random_images(filter_photos=True, keep=self._ai_photos())

    def _ai_photos(self) -> set[str]:
        """Ids the photo AI saw as real photos: the AI's answer beats the EXIF/OCR guesses (T-099)."""
        if self.photo_ai is None:
            return set()
        try:
            return self.photo_ai.analyzed_photo_ids()
        except Exception as e:
            log.warning("Photo AI photo lookup failed: %s", e)
            return set()

    def _accessible_owners(self, today: date) -> set[str] | None:
        """Server key owner + their Immich partners, cached per day (T-108)."""
        cached_day, owners = self._owners
        if cached_day == today:
            return owners
        if not hasattr(self.immich, "me"):
            self._owners = (today, None)
            return None
        try:
            me = self.immich.me()
            owner_id = me.get("id") if isinstance(me, dict) else None
        except Exception as e:
            log.warning("Frame owner lookup failed: %s", e)
            return None
        if not owner_id:
            self._owners = (today, None)
            return None
        result = {owner_id}
        if hasattr(self.immich, "partners"):
            try:
                result |= set(self.immich.partners())
            except Exception as e:  # not cached: the next photo asks again
                if forbidden(e):
                    self.permissions.report("partner.read", "server key",
                                            "the frame's best photos skip partners' libraries")
                else:
                    log.warning("Frame partners lookup failed: %s", e)
                return result
            self.permissions.resolved("partner.read", "server key")
        self._owners = (today, result)
        return result

    def _best_ids(self, today: date) -> list[str]:
        if self.photo_ai is None:
            return []
        try:
            owners = self._accessible_owners(today)
            if owners is not None:
                return list(self.photo_ai.frame_worthy_ids(owners=owners))
            return list(self.photo_ai.frame_worthy_ids())
        except Exception as e:
            log.warning("Photo AI frame-worthy lookup failed: %s", e)
            return []

    def _without_sensitive(self, candidates: list[str]) -> list[str]:
        """Sensitive photos (ID cards, intimate moments) never reach the shared frame, whatever
        the mode or filter_photos (T-093)."""
        if self.photo_ai is None or not candidates:
            return candidates
        try:
            sensitive = self.photo_ai.sensitive_ids()
        except Exception as e:
            log.warning("Photo AI sensitive lookup failed: %s", e)
            return candidates
        return [c for c in candidates if c not in sensitive]

    def _filter_docs(self, candidates: list[str], s: SlideshowSettings, today: date) -> list[str]:
        if not s.filter_photos or not candidates:
            return candidates
        # An OCR hit (a sign, a T-shirt) the AI saw as a real photo stays (T-099).
        excluded = set(self._document_ids(today)) - self._ai_photos()
        if self.photo_ai is not None:
            try:
                excluded.update(self.photo_ai.slideshow_excluded_ids())
            except Exception as e:
                log.warning("Photo AI exclusion lookup failed: %s", e)
        return [c for c in candidates if c not in excluded] if excluded else candidates

    def _document_ids(self, today: date) -> frozenset[str]:
        cached_day, ids = self._documents
        if cached_day != today:
            try:
                ids = frozenset(self.immich.document_ids())
            except Exception as e:
                log.warning("Document OCR lookup failed: %s", e)
                ids = frozenset()
            self._documents = (today, ids)
        return ids

    def _on_this_day(self, today: date, filter_photos: bool) -> list[str]:
        cached_day, cached_filter, ids = self._memories
        if cached_day != today or cached_filter != filter_photos:
            ids = []
            keep = self._ai_photos() if filter_photos else set()
            for after, before in on_this_day_ranges(today):
                ids += self.immich.images_taken_between(after, before, filter_photos=filter_photos, keep=keep)
            self._memories = (today, filter_photos, ids)
        return ids


class Slideshow:
    """Background thread that changes the photo every interval (outside quiet hours)."""

    def __init__(self, store: SettingsStore, picker: Picker, show, clock=time.time, now=None):
        self.store = store
        self.picker = picker
        self.show = show  # show(asset_id) -> True if it was displayed or accepted
        self.clock = clock
        self.now = now or (lambda: datetime.fromtimestamp(self.clock()))
        self.settings = store.load()
        self.last_change = clock()
        self.last_error = None
        self._wake = threading.Event()
        self._lock = threading.Lock()

    # -- called from HTTP handlers -------------------------------------------------

    def update(self, s: SlideshowSettings):
        with self._lock:
            changed = (s.mode, s.album_id) != (self.settings.mode, self.settings.album_id)
            self.settings = s
            self.store.save(s)
            if changed and s.mode != "off":
                self.last_change = 0  # show something from the new source right away
        self._wake.set()

    def photo_changed(self):
        """Something was shown (e.g. sent from the app): give it a full interval."""
        with self._lock:
            self.last_change = self.clock()

    def skip(self):
        """Show the next photo now."""
        with self._lock:
            self.last_change = 0
        self._wake.set()

    def next_change_at(self) -> float | None:
        """Unix time of the next automatic change, or None when the slideshow is off."""
        with self._lock:
            s = self.settings
            if s.mode == "off":
                return None
            due = max(self.last_change + s.interval_minutes * 60, self.clock())
        due_dt = datetime.fromtimestamp(due)
        if in_quiet_hours(s, due_dt):
            return quiet_end_after(s, due_dt).timestamp()
        return due

    # -- background thread ---------------------------------------------------------

    def tick(self) -> float:
        """Advance if due. Returns how many seconds to sleep before the next check."""
        with self._lock:
            s = self.settings
            if s.mode == "off":
                return 3600
            due = self.last_change + s.interval_minutes * 60
            wait = due - self.clock()
            if wait > 0:
                return min(wait, 300)
            if in_quiet_hours(s, self.now()):
                return 300
        try:
            asset_id = self.picker.next(s, self.now().date())
            if asset_id is None:
                self.last_error = "No photos found for this slideshow"
                return 600
            if self.show(asset_id):
                self.photo_changed()
                self.last_error = None
                return 1
            return 30  # frame busy or too soon: try again shortly
        except Exception as e:  # Immich down, network, …: keep running
            log.warning("Slideshow step failed: %s", e)
            self.last_error = str(e)
            return 300

    def run_forever(self):
        while True:
            delay = self.tick()
            self._wake.wait(timeout=delay)
            self._wake.clear()

    def start(self):
        threading.Thread(target=self.run_forever, daemon=True, name="slideshow").start()
