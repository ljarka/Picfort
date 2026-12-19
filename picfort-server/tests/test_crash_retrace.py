"""Tests for deobfuscating R8 release frames (T-149, ADR 0021)."""

import unittest

from crash_retrace import find_map_id, load_mapping, obfuscated_classes, retrace_frames, retrace_report

MAP_ID = "0123456789abcdef" * 4
AT = f"r8-map-id-{MAP_ID}"

MAPPING = f"""# compiler: R8
# compiler_version: 9.5.29
# min_api: 26
# pg_map_id: {MAP_ID}
# common_typos_disable
# {{"id":"com.android.tools.r8.mapping","version":"2.2"}}
com.github.ljarka.picfort.ui.init.SetupScreenKt -> a:
# {{"id":"sourceFile","fileName":"SetupScreen.kt"}}
    java.lang.String label -> a
      # {{"id":"com.android.tools.r8.residualsignature","signature":"Ljava/lang/String;"}}
    1:3:void SetupScreen(kotlin.jvm.functions.Function0):60:62 -> a
    4:6:com.example.Scanner com.example.Scanner.getClient(android.content.Context):12:12 -> b
    4:6:void lambda$scan(android.content.Context):75 -> b
      # {{"id":"com.android.tools.r8.rewriteFrame","conditions":["throws(Ljava/lang/NullPointerException;)"],"actions":["removeInnerFrames(1)"]}}
com.github.ljarka.picfort.ui.init.SetupScreenKt$$ExternalSyntheticLambda0 -> b:
# {{"id":"sourceFile","fileName":"R8$$SyntheticClass"}}
# {{"id":"com.android.tools.r8.synthesized"}}
    1:4:void com.github.ljarka.picfort.ui.init.SetupScreenKt.lambda$scan(android.content.Context):75:75 -> invoke
    1:4:void SetupScreenKt$$ExternalSyntheticLambda0.invoke():3 -> invoke
com.github.ljarka.picfort.data.Repo -> c:
# {{"id":"sourceFile","fileName":"Repo.kt"}}
    1:2:void load():30:30 -> a
    1:2:void zzq.load(Foo):0 -> a
    3:3:void save():0 -> b
com.example.Outline -> d:
    1:5:void outline0():0:0 -> a
      # {{"id":"com.android.tools.r8.outline"}}
com.github.ljarka.picfort.data.Caller -> e:
# {{"id":"sourceFile","fileName":"Caller.kt"}}
    1:1:void call():40:40 -> a
    5:5:void call():41:41 -> a
    10:10:void call():0:0 -> a
      # {{"id":"com.android.tools.r8.outlineCallsite","positions":{{"2":5}},"outline":"Ld;a()V"}}
com.example.util.StringsKt -> f:
    1:9:java.lang.String trimAll(java.lang.String):7:15 -> a
com.example.util.Helper$Inner -> g:
    3:3:void run():7:7 -> a
"""


def mapping(*classes):
    return load_mapping(MAPPING.splitlines(keepends=True), set(classes) or set("abcdefg"))


class RetraceTests(unittest.TestCase):
    def test_reads_map_id_and_only_wanted_classes(self):
        mp = mapping("a")
        self.assertEqual(MAP_ID, mp.map_id)
        self.assertEqual({"a"}, set(mp.members))
        # Source files are kept for every class: inlined frames name other classes.
        self.assertEqual("Repo.kt", mp.source_files["com.github.ljarka.picfort.data.Repo"])

    def test_renamed_class_and_line_inside_a_range(self):
        self.assertEqual(
            ["com.github.ljarka.picfort.ui.init.SetupScreenKt.SetupScreen(SetupScreen.kt:61)"],
            retrace_frames(mapping(), [f"a.a({AT}:2)"]),
        )

    def test_inlined_methods_expand_innermost_first(self):
        self.assertEqual(
            [
                "com.example.Scanner.getClient(Scanner.java:12)",
                "com.github.ljarka.picfort.ui.init.SetupScreenKt.lambda$scan(SetupScreen.kt:75)",
            ],
            retrace_frames(mapping(), [f"a.b({AT}:5)"], "java.lang.IllegalStateException"),
        )

    def test_null_pointer_rewrite_drops_inner_frames_of_the_top_frame_only(self):
        mp = mapping()
        npe = "java.lang.NullPointerException"
        self.assertEqual(
            ["com.github.ljarka.picfort.ui.init.SetupScreenKt.lambda$scan(SetupScreen.kt:75)"],
            retrace_frames(mp, [f"a.b({AT}:5)"], npe),
        )
        # Lower in the stack the call really happened: both frames stay.
        self.assertEqual(3, len(retrace_frames(mp, [f"a.a({AT}:1)", f"a.b({AT}:5)"], npe)))

    def test_synthesized_frames_are_left_out(self):
        self.assertEqual(
            ["com.github.ljarka.picfort.ui.init.SetupScreenKt.lambda$scan(SetupScreen.kt:75)"],
            retrace_frames(mapping(), [f"b.invoke({AT}:2)"]),
        )

    def test_residual_copy_at_line_zero_is_left_out_but_plain_line_zero_kept(self):
        mp = mapping()
        self.assertEqual(["com.github.ljarka.picfort.data.Repo.load(Repo.kt:30)"],
                         retrace_frames(mp, [f"c.a({AT}:1)"]))
        self.assertEqual(["com.github.ljarka.picfort.data.Repo.save(Repo.kt)"],
                         retrace_frames(mp, [f"c.b({AT}:3)"]))

    def test_outline_frame_is_shown_at_its_call_site(self):
        self.assertEqual(
            ["com.github.ljarka.picfort.data.Caller.call(Caller.kt:41)", "android.os.Looper.loop(Looper.java:222)"],
            retrace_frames(mapping(), [f"d.a({AT}:2)", f"e.a({AT}:10)", "android.os.Looper.loop(Looper.java:222)"]),
        )

    def test_file_name_guessed_like_retrace_without_source_file(self):
        mp = mapping()
        self.assertEqual(["com.example.util.StringsKt.trimAll(Strings.kt:9)"], retrace_frames(mp, [f"f.a({AT}:3)"]))
        self.assertEqual(["com.example.util.Helper$Inner.run(Helper.java:7)"], retrace_frames(mp, [f"g.a({AT}:3)"]))

    def test_frames_outside_the_map_stay_as_they_are(self):
        frames = [
            "android.view.View.performClick(View.java:7)",
            "java.lang.reflect.Method.invoke(Native Method)",
            f"zz.a({AT}:3)",  # class not in this mapping
            f"a.zz({AT}:3)",  # method not in this class
        ]
        out = retrace_frames(mapping(), frames)
        self.assertEqual(frames[:3], out[:3])
        self.assertEqual(f"com.github.ljarka.picfort.ui.init.SetupScreenKt.zz({AT}:3)", out[3])

    def test_report_with_causes(self):
        report = {
            "exception": "java.lang.RuntimeException",
            "frames": [f"a.a({AT}:3)", "android.os.Handler.dispatchMessage(Handler.java:107)"],
            "causes": [{"exception": "java.lang.NullPointerException", "frames": [f"a.b({AT}:4)"]}],
            "device": "Pixel",
        }
        self.assertEqual(MAP_ID, find_map_id(report))
        self.assertEqual({"a"}, obfuscated_classes(report))
        out = retrace_report(mapping(*obfuscated_classes(report)), report)
        self.assertEqual("com.github.ljarka.picfort.ui.init.SetupScreenKt.SetupScreen(SetupScreen.kt:62)",
                         out["frames"][0])
        self.assertEqual(["com.github.ljarka.picfort.ui.init.SetupScreenKt.lambda$scan(SetupScreen.kt:75)"],
                         out["causes"][0]["frames"])
        self.assertEqual("Pixel", out["device"])
        self.assertEqual(f"a.a({AT}:3)", report["frames"][0])  # the original is untouched

    def test_debug_build_has_no_map_id(self):
        self.assertIsNone(find_map_id({"frames": ["com.github.ljarka.picfort.A.b(A.kt:1)"], "causes": []}))


if __name__ == "__main__":
    unittest.main()
