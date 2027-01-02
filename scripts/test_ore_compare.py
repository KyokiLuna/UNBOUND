"""Prevent a partial replay or a Java fallback from passing the Zig comparison."""
import unittest
import xml.etree.ElementTree as ET

import ore_compare as oc


class OreComparisonTest(unittest.TestCase):
    def test_requires_two_real_engines_and_a_clean_shutdown(self):
        common = "Picked up JAVA_TOOL_OPTIONS: -Dunbound.test.oreSnapshots=true"
        saved = "\nThreadedAnvilChunkStorage: All dimensions are saved\nGame test server shutting down\n"
        loaded = "\nUNBOUND_ZIG_VEINS loaded /local/lib.so"
        ran = "\nUNBOUND_ZIG_VEINS first batch on Worker-1"
        oc.check_log(common + saved, False)
        enabled = common + " -Dunbound.zig.veins=/local/lib.so"
        oc.check_log(enabled + loaded + ran + saved, True)
        for start in (common, enabled + " -Dunbound.zig.veins=/local/lib.so",
                      enabled.replace("lib.so", "other.so")):
            with self.assertRaises(ValueError):
                oc.check_log(start + loaded + ran + saved, True)
        for log, zig in [(common + saved, True), (common + loaded + saved, True),
                         (common + ran + saved, True), (common + loaded + ran + saved, False),
                         (common + loaded + ran, True), (common + saved + "java.lang.OutOfMemoryError", False),
                         (loaded + ran + saved, True), (enabled + saved + loaded + ran, True)]:
            with self.assertRaises(ValueError):
                oc.check_log(log, zig)

    def test_late_native_work_cannot_stand_in_for_the_terrain_trial(self):
        summary = "\nUNBOUND_VERTICAL_FULL:overworld rock=100 air=400 ores=3"
        batch = "\nUNBOUND_ZIG_VEINS first batch on Worker-1"
        oc.check_terrain(batch + summary, True)
        oc.check_terrain(summary, False)
        for log in (batch, summary, summary + batch):
            with self.assertRaises(ValueError):
                oc.check_terrain(log, True)

    def test_requires_every_case_once_and_passing(self):
        def cases(names):
            root = ET.Element("testsuite")
            for name in names:
                ET.SubElement(root, "testcase", name="fixture." + name)
            return root
        expected = {"one", "two"}
        oc.check_cases(cases(["one", "two"]), expected)
        for names in (["one"], ["one", "one", "two"], ["one", "two", "three"]):
            with self.assertRaises(ValueError):
                oc.check_cases(cases(names), expected)
        for failure in ("skipped", "failure", "error"):
            root = cases(["one", "two"])
            ET.SubElement(root[1], failure)
            with self.assertRaises(ValueError):
                oc.check_cases(root, expected)

    def test_different_writer_pids_are_allowed_but_not_changed_coordinates_or_order(self):
        records = b"I owner\nP 3 64 4\nO 15 128 7\n"
        a = oc.patch(b"123\n" + records)
        self.assertEqual(a, oc.patch(b"124\n" + records))
        self.assertNotEqual(a, oc.patch(b"124\n" + records.replace(b"15", b"14")))
        self.assertNotEqual(a, oc.patch(b"124\nI owner\nO 15 128 7\nP 3 64 4\n"))
        for invalid in (b"", b"123\n", b"no pid\n" + records, b"123\nI owner\nP 3 64 4\n"):
            with self.assertRaises(ValueError):
                oc.patch(invalid)

    def test_equal_counts_do_not_hide_different_payloads(self):
        left = {"normal.nbt": b"abc", "extension-patch.txt": b"one"}
        oc.require_equal(left, left.copy())
        for bad in ({"normal.nbt": b"abc"}, dict(left, extra=b"x"),
                    {**left, "normal.nbt": b"abd"}, {**left, "extension-patch.txt": b"two"}):
            with self.assertRaises(ValueError):
                oc.require_equal(left, bad)
