"""Deobfuscate R8 release stack frames with a release's `mapping.txt` (T-149, ADR 0021).

Release builds rename classes and set every source file to `r8-map-id-<id>`, so a crash frame
reads `mn8.<init>(r8-map-id-578d…:49)`. This module reads R8's mapping format (version 2.x) and
turns such frames back into `com.example.Foo.bar(Foo.kt:75)`, as Android SDK's `retrace` does:

- inlined methods: one minified line range maps to a stack of original frames (innermost first);
- `rewriteFrame`: R8 replaced a null check; on a `NullPointerException` drop the inner frames;
- `synthesized`: compiler-made frames (lambda bridges) are left out when a real frame remains;
- `outline` / `outlineCallsite`: shared code R8 moved into an outline method is shown at the
  call site it came from.

A mapping is ~100 MB, so `load_mapping` streams it once and keeps only the classes a set of
reports needs (plus each class's source file name, for frames inlined from other classes).
"""

import json
import re
from dataclasses import dataclass, field

MAP_ID_RE = re.compile(r"r8-map-id-([0-9a-f]{16,64})")
# `cls.method(location)`, as the app formats frames (CrashReport.kt `formatFrames`).
FRAME_RE = re.compile(r"^(?P<cls>[^\s()]+)\.(?P<meth>[^\s.()]+)\((?P<loc>[^()]*)\)$")
_MEMBER_RE = re.compile(
    r"^\s+(?:(?P<a>\d+):(?P<b>\d+):)?(?P<ret>\S+) (?P<name>[^\s(]+)\((?P<args>[^)]*)\)"
    r"(?::(?P<x>\d+)(?::(?P<y>\d+))?)? -> (?P<obf>\S+)$"
)
_THROWS_RE = re.compile(r"^throws\(L(?P<cls>[^;]+);\)$")
_REMOVE_INNER_RE = re.compile(r"^removeInnerFrames\((?P<n>\d+)\)$")


def find_map_id(report: dict) -> str | None:
    """The R8 map id of the build that sent [report], from any of its frames; None for debug builds."""
    for frames in [report.get("frames") or []] + [c.get("frames") or [] for c in report.get("causes") or []]:
        for frame in frames:
            m = MAP_ID_RE.search(frame)
            if m:
                return m.group(1)
    return None


def obfuscated_classes(report: dict) -> set[str]:
    """Class names of the report's frames that point into the R8 map (`…(r8-map-id-…)`)."""
    out = set()
    for frames in [report.get("frames") or []] + [c.get("frames") or [] for c in report.get("causes") or []]:
        for frame in frames:
            m = FRAME_RE.match(frame)
            if m and m.group("loc").startswith("r8-map-id-"):
                out.add(m.group("cls"))
    return out


@dataclass
class _Entry:
    index: int  # position in its class, to find runs of one inline stack
    a: int | None  # minified line range
    b: int | None
    cls: str  # original class of this (possibly inlined) method
    method: str
    x: int | None  # original line range
    y: int | None
    obf: str
    rewrite: list = field(default_factory=list)  # [(exception class, frames to remove)]
    synthesized: bool = False
    relative: bool = False  # written with a package-less class (R8's residual copy of a method)
    outline: bool = False
    callsite: dict | None = None  # outline position -> this method's minified line


@dataclass
class Mapping:
    map_id: str | None = None
    classes: dict = field(default_factory=dict)  # obfuscated -> original, wanted classes only
    members: dict = field(default_factory=dict)  # obfuscated class -> [_Entry]
    source_files: dict = field(default_factory=dict)  # original class -> file name, all classes
    synthesized_classes: set = field(default_factory=set)  # original names, all classes


def load_mapping(lines, wanted: set[str]) -> Mapping:
    """Parse an R8 mapping from an iterable of text [lines], keeping members of [wanted] classes."""
    mp = Mapping()
    cur_orig = None  # original name of the class being read
    cur_obf = None  # its obfuscated name, if wanted
    entries = None
    last = None  # the entry the next indented `# {…}` line belongs to
    for line in lines:
        if not line or line == "\n":
            continue
        first = line[0]
        if first == "#":
            if cur_orig is None:
                if line.startswith("# pg_map_id:"):
                    mp.map_id = line.split(":", 1)[1].strip()
                continue
            meta = _meta(line)
            if meta is None:
                continue
            kind = meta.get("id")
            if kind == "sourceFile" and isinstance(meta.get("fileName"), str):
                mp.source_files[cur_orig] = meta["fileName"]
            elif kind == "com.android.tools.r8.synthesized":
                mp.synthesized_classes.add(cur_orig)
            continue
        if first != " ":
            sep = line.find(" -> ")
            if sep < 0:
                cur_orig = cur_obf = None
                continue
            cur_orig = line[:sep]
            obf = line[sep + 4:].rstrip().rstrip(":")
            last = None
            if obf in wanted:
                cur_obf = obf
                mp.classes[obf] = cur_orig
                entries = mp.members.setdefault(obf, [])
            else:
                cur_obf = None
            continue
        if cur_obf is None:
            continue
        stripped = line.lstrip()
        if stripped.startswith("#"):
            if last is not None:
                _attach(last, _meta(stripped))
            continue
        m = _MEMBER_RE.match(line)
        if not m:
            last = None  # a field
            continue
        name = m.group("name")
        dot = name.rfind(".")
        cls, method = (name[:dot], name[dot + 1:]) if dot > 0 else (cur_orig, name)
        relative = dot > 0 and "." not in cls
        if relative and "." in cur_orig:
            # A class without a package (synthetic classes) is in the current class's package.
            cls = cur_orig.rsplit(".", 1)[0] + "." + cls
        last = _Entry(
            index=len(entries),
            a=_int(m.group("a")), b=_int(m.group("b")),
            cls=cls, method=method,
            x=_int(m.group("x")), y=_int(m.group("y")),
            obf=m.group("obf"),
            relative=relative,
        )
        entries.append(last)
    return mp


def _int(s):
    return int(s) if s is not None else None


def _meta(line: str) -> dict | None:
    start = line.find("{")
    if start < 0:
        return None
    try:
        value = json.loads(line[start:])
    except ValueError:
        return None
    return value if isinstance(value, dict) else None


def _attach(entry: _Entry, meta: dict | None):
    if not meta:
        return
    kind = meta.get("id")
    if kind == "com.android.tools.r8.rewriteFrame":
        conditions = [_THROWS_RE.match(c) for c in meta.get("conditions") or [] if isinstance(c, str)]
        actions = [_REMOVE_INNER_RE.match(a) for a in meta.get("actions") or [] if isinstance(a, str)]
        for c in conditions:
            for a in actions:
                if c and a:
                    entry.rewrite.append((c.group("cls").replace("/", "."), int(a.group("n"))))
    elif kind == "com.android.tools.r8.synthesized":
        entry.synthesized = True
    elif kind == "com.android.tools.r8.outline":
        entry.outline = True
    elif kind == "com.android.tools.r8.outlineCallsite":
        positions = meta.get("positions")
        if isinstance(positions, dict):
            entry.callsite = {int(k): int(v) for k, v in positions.items()
                              if str(k).isdigit() and isinstance(v, int)}


def _candidates(entries: list, method: str, line: int | None) -> list[list]:
    """Inline stacks (innermost first) that minified [method] at [line] could stand for."""
    named = [e for e in entries if e.obf == method]
    if line is not None:
        ranged = [e for e in named if e.a is not None and e.a <= line <= e.b]
        if ranged:
            groups: list[list] = []
            for e in ranged:
                g = groups[-1] if groups else None
                if g and g[-1].index == e.index - 1 and (g[-1].a, g[-1].b) == (e.a, e.b):
                    g.append(e)
                else:
                    groups.append([e])
            return groups
    unranged = [[e] for e in named if e.a is None]
    if unranged:
        return unranged
    if line is None and named:
        # No line: any range of the method; R8's retrace lists them as alternatives.
        groups = []
        for e in named:
            g = groups[-1] if groups else None
            if g and g[-1].index == e.index - 1 and (g[-1].a, g[-1].b) == (e.a, e.b):
                g.append(e)
            else:
                groups.append([e])
        return groups
    return []


def _original_line(e: _Entry, line: int | None) -> int | None:
    if line is None:
        return e.x if e.x is not None and (e.y is None or e.x == e.y) else None
    if e.x is None:
        return line  # no original range: line numbers were kept
    if e.y is None:
        return e.x  # one original line, e.g. the call site of an inlined method
    if e.a is None:
        return line if e.x <= line <= e.y else e.x
    if e.x == e.y:
        return e.x
    return min(e.x + (line - e.a), e.y)


def _source_file(mp: Mapping, cls: str) -> str:
    if cls in mp.source_files:
        return mp.source_files[cls]
    simple = cls.split("$", 1)[0].rsplit(".", 1)[-1]
    # Kotlin file-level functions live in `FooKt`, compiled from Foo.kt (as R8's retrace guesses).
    if simple.endswith("Kt") and len(simple) > 2:
        return simple[:-2] + ".kt"
    return simple + ".java"


def _format(mp: Mapping, e: _Entry, line: int | None) -> str:
    original = _original_line(e, line)
    loc = _source_file(mp, e.cls)
    if original:
        loc = f"{loc}:{original}"
    return f"{e.cls}.{e.method}({loc})"


def _is_synthesized(mp: Mapping, e: _Entry) -> bool:
    return e.synthesized or e.cls in mp.synthesized_classes


def retrace_frames(mp: Mapping, frames: list[str], exception: str = "") -> list[str]:
    """Deobfuscate one exception's [frames]; frames outside the map stay as they are."""
    out: list[str] = []
    outline_line = None  # the line inside an outline, to look up at the next frame (its call site)
    for i, frame in enumerate(frames):
        m = FRAME_RE.match(frame)
        if not m or not m.group("loc").startswith("r8-map-id-") or m.group("cls") not in mp.members:
            out.append(frame)
            outline_line = None
            continue
        loc = m.group("loc")
        line = int(loc.rsplit(":", 1)[1]) if ":" in loc and loc.rsplit(":", 1)[1].isdigit() else None
        entries = mp.members[m.group("cls")]
        groups = _candidates(entries, m.group("meth"), line)
        if outline_line is not None:
            # This frame called an outline: map the outline's line to this method's own line.
            for g in groups:
                callsite = next((e.callsite for e in g if e.callsite), None)
                if callsite and outline_line in callsite:
                    line = callsite[outline_line]
                    groups = _candidates(entries, m.group("meth"), line)
                    break
            outline_line = None
        if not groups:
            out.append(f"{mp.classes.get(m.group('cls'), m.group('cls'))}.{m.group('meth')}({loc})")
            continue
        stack = groups[0]
        if any(e.outline for e in stack):
            outline_line = line
            continue  # shown at its call site instead
        if i == 0 and exception:
            # R8 turned a null check into a call on null: the inner frames were never there.
            remove = next((n for e in stack for exc, n in e.rewrite if exc == exception), 0)
            stack = stack[remove:] or stack
        kept = [e for e in stack if not _is_synthesized(mp, e)] or stack
        # R8 ends some inline stacks with the method's residual copy at line 0 (after merging a
        # class, or a bridge repeating the outer method): retrace leaves it out.
        kept = [e for j, e in enumerate(kept) if not (j and e.relative and e.x == 0 and e.y is None)]
        out.extend(_format(mp, e, line) for e in kept)
    return out


def retrace_report(mp: Mapping, report: dict) -> dict:
    """A copy of [report] with its frames and its causes' frames deobfuscated."""
    out = dict(report)
    out["frames"] = retrace_frames(mp, report.get("frames") or [], report.get("exception") or "")
    out["causes"] = [
        {**c, "frames": retrace_frames(mp, c.get("frames") or [], c.get("exception") or "")}
        for c in report.get("causes") or []
    ]
    return out
