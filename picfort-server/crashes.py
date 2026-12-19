"""Crash & ANR reports from family phones (T-116, ADR 0021).

Reports contain exception class names and stack frames only — never exception messages — and are
grouped by signature on the server dashboard. Retention is bounded (90 days / newest 500 rows).
Release builds send obfuscated frames; `crash_mappings.CrashRetracer` stores a readable copy next to
each report (T-149) and the dashboard groups and shows that copy.
"""

import json
import re
from contextlib import closing
from datetime import datetime, timedelta, timezone

from store import SqliteStore, StoreError, utc_now

APP_PACKAGE_PREFIX = "com.github.ljarka.picfort"
ALLOWED_KINDS = frozenset({"crash", "anr", "native"})
ALLOWED_REPORT_KEYS = frozenset({
    "time", "app_version", "version_code", "android", "device",
    "kind", "thread", "exception", "frames", "causes",
})
ALLOWED_CAUSE_KEYS = frozenset({"exception", "frames"})

MAX_REPORTS_PER_CALL = 20
MAX_REPORT_BYTES = 64 * 1024
MAX_FRAMES_PER_EXCEPTION = 60
MAX_CAUSES = 10
MAX_FRAME_LEN = 300
MAX_EXCEPTION_LEN = 200
MAX_SHORT_LEN = 128

RETENTION_DAYS = 90
RETENTION_MAX_ROWS = 500
DASHBOARD_MAX_GROUPS = 20

_LINE_RE = re.compile(r":\d+\)$")

# Exception names are class names (crash), "ANR" (anr), or signal names like "SIGSEGV" (native).
# Anything with ": ", whitespace beyond a short native signal code, or newlines looks like a message.
_CLASS_OR_SIGNAL_RE = re.compile(r"^[A-Za-z0-9_.$()/ -]{1,200}$")


def _check_short_str(value, field: str, *, required: bool = True, max_len: int = MAX_SHORT_LEN) -> str:
    if value is None:
        if required:
            raise StoreError(f"{field} is required")
        return ""
    if not isinstance(value, str):
        raise StoreError(f"{field} must be a string")
    s = value.strip()
    if required and not s:
        raise StoreError(f"{field} must not be empty")
    if len(s) > max_len or "\n" in s or "\r" in s:
        raise StoreError(f"{field} is invalid")
    return s


def _check_exception_name(value, field: str) -> str:
    if value is None or value == "":
        return ""
    if not isinstance(value, str):
        raise StoreError(f"{field} must be a string")
    s = value.strip()
    if len(s) > MAX_EXCEPTION_LEN or "\n" in s or "\r" in s or ": " in s:
        raise StoreError(f"{field} must be an exception class name without a message")
    # Native signals may look like "SIGSEGV (SEGV_MAPERR)" (at most one space); Java classes have none.
    if s.count(" ") > 1 or not _CLASS_OR_SIGNAL_RE.match(s):
        raise StoreError(f"{field} must be an exception class name without a message")
    return s


def _check_frames(value, field: str) -> list[str]:
    if value is None:
        return []
    if not isinstance(value, list):
        raise StoreError(f"{field} must be a list of strings")
    if len(value) > MAX_FRAMES_PER_EXCEPTION:
        raise StoreError(f"{field} may have at most {MAX_FRAMES_PER_EXCEPTION} entries")
    out = []
    for item in value:
        if not isinstance(item, str):
            raise StoreError(f"{field} entries must be strings")
        line = item.strip()
        if not line or len(line) > MAX_FRAME_LEN or "\n" in line or "\r" in line:
            raise StoreError(f"{field} contains an invalid frame")
        out.append(line)
    return out


def validate_report(raw) -> dict:
    """Validate and normalize a single crash report; raises StoreError(400) on any violation."""
    if not isinstance(raw, dict):
        raise StoreError("Each report must be a JSON object")
    extra = set(raw.keys()) - ALLOWED_REPORT_KEYS
    if extra:
        raise StoreError(f"Unsupported report field(s): {', '.join(sorted(extra))}")
    serialized = json.dumps(raw, separators=(",", ":"))
    if len(serialized.encode("utf-8")) > MAX_REPORT_BYTES:
        raise StoreError(f"Report exceeds {MAX_REPORT_BYTES} bytes")

    kind = _check_short_str(raw.get("kind"), "kind", max_len=16)
    if kind not in ALLOWED_KINDS:
        raise StoreError(f"kind must be one of: {', '.join(sorted(ALLOWED_KINDS))}")

    version_code = raw.get("version_code")
    if isinstance(version_code, bool) or not isinstance(version_code, int) or version_code < 0:
        raise StoreError("version_code must be a non-negative integer")

    causes_raw = raw.get("causes")
    causes = []
    if causes_raw is not None:
        if not isinstance(causes_raw, list):
            raise StoreError("causes must be a list")
        if len(causes_raw) > MAX_CAUSES:
            raise StoreError(f"causes may have at most {MAX_CAUSES} entries")
        for idx, c in enumerate(causes_raw):
            if not isinstance(c, dict):
                raise StoreError(f"causes[{idx}] must be an object")
            c_extra = set(c.keys()) - ALLOWED_CAUSE_KEYS
            if c_extra:
                raise StoreError(f"Unsupported cause field(s): {', '.join(sorted(c_extra))}")
            causes.append({
                "exception": _check_exception_name(c.get("exception"), f"causes[{idx}].exception"),
                "frames": _check_frames(c.get("frames"), f"causes[{idx}].frames"),
            })

    return {
        "time": _check_short_str(raw.get("time"), "time", max_len=64),
        "app_version": _check_short_str(raw.get("app_version"), "app_version", max_len=64),
        "version_code": version_code,
        "android": _check_short_str(raw.get("android"), "android", max_len=64),
        "device": _check_short_str(raw.get("device"), "device", max_len=128),
        "kind": kind,
        "thread": _check_short_str(raw.get("thread"), "thread", required=False, max_len=128),
        "exception": _check_exception_name(raw.get("exception"), "exception"),
        "frames": _check_frames(raw.get("frames"), "frames"),
        "causes": causes,
    }


def compute_signature(report: dict) -> str:
    """Exception class + first frame in Picfort (else the first frame), without its line number.

    Without the line, one bug stays one group across releases even when its code moves.
    """
    exc = report.get("exception") or ""
    if not exc and report.get("causes"):
        exc = report["causes"][0].get("exception") or ""
    if not exc:
        exc = report.get("kind", "crash").upper()

    all_frames = list(report.get("frames") or [])
    for c in report.get("causes") or []:
        all_frames.extend(c.get("frames") or [])

    app_frame = next((f for f in all_frames if f.startswith(APP_PACKAGE_PREFIX)), None)
    chosen = _LINE_RE.sub(")", app_frame or (all_frames[0] if all_frames else ""))
    return f"{exc} @ {chosen}" if chosen else exc


def _flatten_frames(report: dict) -> list[str]:
    out = list(report.get("frames") or [])
    for c in report.get("causes") or []:
        exc = c.get("exception") or ""
        if exc:
            out.append(f"Caused by: {exc}")
        out.extend(c.get("frames") or [])
    return out


def _cutoff_iso(now_iso: str, days: int) -> str:
    dt = datetime.strptime(now_iso, "%Y-%m-%dT%H:%M:%SZ").replace(tzinfo=timezone.utc)
    return (dt - timedelta(days=days)).strftime("%Y-%m-%dT%H:%M:%SZ")


RETRACE_PENDING = "pending"  # a release build's report waiting for its mapping (T-149)
RETRACE_STATES = frozenset({RETRACE_PENDING, "ok", "plain", "no_mapping"})


class CrashStore(SqliteStore):
    SCHEMA_VERSION = 2
    NAME = "crashes"
    # v2 (T-149): the readable copy of a release report; NULL status = not looked at yet.
    MIGRATIONS = {
        1: [
            "ALTER TABLE crash_reports ADD COLUMN retraced TEXT",
            "ALTER TABLE crash_reports ADD COLUMN retrace_status TEXT",
        ],
    }
    SCHEMA = """
    CREATE TABLE crash_reports (
      id INTEGER PRIMARY KEY AUTOINCREMENT,
      received_at TEXT NOT NULL,
      user_id TEXT NOT NULL,
      kind TEXT NOT NULL,
      signature TEXT NOT NULL,
      app_version TEXT NOT NULL,
      version_code INTEGER NOT NULL,
      android TEXT NOT NULL,
      device TEXT NOT NULL,
      report TEXT NOT NULL,
      retraced TEXT,
      retrace_status TEXT
    );
    CREATE INDEX idx_crash_reports_received_at ON crash_reports(received_at);
    CREATE INDEX idx_crash_reports_signature ON crash_reports(signature);
    """

    def __init__(self, db_path: str, clock=utc_now):
        super().__init__(db_path, clock=clock)

    def add_batch(self, user_id: str, reports: list) -> int:
        if not isinstance(reports, list):
            raise StoreError("reports must be a list")
        if len(reports) > MAX_REPORTS_PER_CALL:
            raise StoreError(f"At most {MAX_REPORTS_PER_CALL} reports per call")
        normalized = [validate_report(r) for r in reports]
        if not normalized:
            return 0
        now = self.clock()
        cutoff = _cutoff_iso(now, RETENTION_DAYS)
        with closing(self.connect()) as conn, conn:
            for r in normalized:
                sig = compute_signature(r)
                conn.execute(
                    """
                    INSERT INTO crash_reports
                      (received_at, user_id, kind, signature, app_version, version_code, android, device, report,
                       retrace_status)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """,
                    (
                        now,
                        user_id,
                        r["kind"],
                        sig,
                        r["app_version"],
                        r["version_code"],
                        r["android"],
                        r["device"],
                        json.dumps(r, separators=(",", ":")),
                        RETRACE_PENDING,
                    ),
                )
            conn.execute("DELETE FROM crash_reports WHERE received_at < ?", (cutoff,))
            conn.execute(
                """
                DELETE FROM crash_reports
                WHERE id NOT IN (
                  SELECT id FROM crash_reports ORDER BY id DESC LIMIT ?
                )
                """,
                (RETENTION_MAX_ROWS,),
            )
        return len(normalized)

    def pending_retrace(self, limit: int = 50) -> list[dict]:
        """Reports not deobfuscated yet, oldest first: id, app_version and the parsed report."""
        with closing(self.connect()) as conn:
            rows = conn.execute(
                """
                SELECT id, app_version, report FROM crash_reports
                WHERE retrace_status IS NULL OR retrace_status = ?
                ORDER BY id LIMIT ?
                """,
                (RETRACE_PENDING, limit),
            ).fetchall()
        out = []
        for row in rows:
            try:
                report = json.loads(row["report"])
            except ValueError:
                report = {}
            out.append({"id": row["id"], "app_version": row["app_version"], "report": report})
        return out

    def save_retrace(self, report_id: int, status: str, retraced: dict | None):
        """Settle one report: its readable copy (if any) and the signature it is grouped by now."""
        if status not in RETRACE_STATES:
            raise ValueError(f"unknown retrace status {status!r}")
        with closing(self.connect()) as conn, conn:
            row = conn.execute("SELECT report FROM crash_reports WHERE id = ?", (report_id,)).fetchone()
            if row is None:
                return  # dropped by retention meanwhile
            try:
                original = json.loads(row["report"])
            except ValueError:
                original = {}
            conn.execute(
                "UPDATE crash_reports SET retrace_status = ?, retraced = ?, signature = ? WHERE id = ?",
                (
                    status,
                    json.dumps(retraced, separators=(",", ":")) if retraced is not None else None,
                    compute_signature(retraced if retraced is not None else original),
                    report_id,
                ),
            )

    def dashboard_groups(self, limit: int = DASHBOARD_MAX_GROUPS) -> list[dict]:
        """Top crash groups, newest first, for `/dashboard/data`."""
        with closing(self.connect()) as conn:
            rows = conn.execute(
                """
                SELECT id, received_at, kind, signature, app_version, device, report, retraced, retrace_status
                FROM crash_reports
                ORDER BY received_at DESC, id DESC
                """
            ).fetchall()

        groups: dict[str, dict] = {}
        for row in rows:
            sig = row["signature"]
            g = groups.get(sig)
            if g is None:
                try:
                    parsed = json.loads(row["retraced"] or row["report"])
                except ValueError:
                    parsed = {}
                groups[sig] = {
                    "signature": sig,
                    "kind": row["kind"],
                    "count": 1,
                    "last_seen": row["received_at"],
                    "_versions": {row["app_version"]},
                    "_devices": {row["device"]},
                    "latest_frames": _flatten_frames(parsed),
                    # The latest report's header, so a copied trace says what and which build.
                    "latest": {
                        "exception": parsed.get("exception") or "",
                        "app_version": row["app_version"],
                        "device": row["device"],
                        "time": parsed.get("time") or "",
                        "retrace": row["retrace_status"] or RETRACE_PENDING,
                    },
                }
            else:
                g["count"] += 1
                g["_versions"].add(row["app_version"])
                g["_devices"].add(row["device"])

        result = []
        for g in list(groups.values())[:limit]:
            result.append({
                "signature": g["signature"],
                "kind": g["kind"],
                "count": g["count"],
                "last_seen": g["last_seen"],
                "app_versions": sorted(g["_versions"]),
                "devices": sorted(g["_devices"]),
                "latest_frames": g["latest_frames"],
                "latest": g["latest"],
            })
        return result
