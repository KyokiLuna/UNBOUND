import tempfile
import subprocess
import sys
import unittest
from pathlib import Path
from unittest.mock import patch

import density_copy


@unittest.skipUnless(sys.platform == "linux", "the offline tool uses Linux record locks")
class DensityCopyTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        root = Path(temp.name)
        self.source = root / "source"
        self.dest = root / "copy"
        self.jar = root / "creator.jar"
        self.jar.write_bytes(b"fixture")
        self.key = "unbound:overworld"
        self.dimension = self.source / "dimensions/unbound/overworld"
        self.payload = self.dimension / "unbound-slabs-v4/region/edit.ubr"
        self.payload.parent.mkdir(parents=True)
        self.payload.write_bytes(b"edit")
        self.owner = self.dimension / "unbound-storage-owner"
        (self.source / "level.dat").write_bytes(b"level")
        (self.source / "session.lock").write_bytes(b"lock")

    def copy(self, *keys):
        with patch.object(density_copy, "CREATOR", density_copy.digest(self.jar)):
            density_copy.copy_world(self.source, self.dest, self.jar, keys or [self.key])

    def test_only_copy_gets_provenance_and_original_policies_survive(self):
        policy = b"pack:test/a\nnoise_v1 11 original\n{}\n"
        other = self.source / "dimensions/pack/test/a"
        (other / "unbound-slabs-v4").mkdir(parents=True)
        marker = other / self.owner.name
        marker.write_bytes(policy)
        with self.assertRaises(ValueError):
            self.copy(self.key)
        self.assertFalse(self.dest.exists())
        self.copy(self.key, "pack:test/a")
        self.assertFalse(self.owner.exists())
        self.assertEqual(marker.read_bytes(), policy)
        for path, original in ((self.owner, b"unbound:overworld\n"), (marker, policy)):
            self.assertEqual((self.dest / path.relative_to(self.source)).read_bytes(),
                             original + b"density_v1 packaged_v11\n")
        clone = self.dest / self.payload.relative_to(self.source)
        self.assertEqual(clone.read_bytes(), b"edit")
        clone.write_bytes(b"changed")
        self.assertEqual(self.payload.read_bytes(), b"edit")
        self.assertEqual((self.dest / "level.dat").read_bytes(), b"level")
        self.assertFalse((self.dest / "session.lock").exists())
        with self.assertRaises(FileExistsError):
            self.copy()

    def test_reject_wrong_jar_wrong_owner_and_unverified_paths(self):
        with self.assertRaises(ValueError):
            density_copy.copy_world(self.source, self.dest, self.jar, [self.key])
        for value in ("other:overworld\n", self.key + "\ndensity_v1 logical\n", self.key + "\nnoise_v1 10 old\n"):
            self.owner.write_text(value)
            with self.assertRaises(ValueError):
                self.copy()
            self.assertEqual(self.owner.read_text(), value)
        self.owner.unlink()
        for key in ("unbound:../overworld", "unbound:/overworld", "unbound:overworld/", "missing:foreign"):
            with self.assertRaises(ValueError):
                self.copy(key)
        self.assertFalse(self.dest.exists())

    def test_missing_or_mixed_layout_cannot_identify_a_single_owner(self):
        (self.dimension / "unbound-pager").mkdir()
        with self.assertRaises(ValueError):
            self.copy()
        self.assertFalse(self.dest.exists())

    def test_interrupted_copy_has_no_playable_metadata(self):
        with patch.object(density_copy, "write_owner", side_effect=OSError("interruption")):
            with self.assertRaises(OSError):
                self.copy()
        self.assertFalse((self.dest / "level.dat").exists())
        self.assertFalse(self.owner.exists())
        self.assertEqual(self.payload.read_bytes(), b"edit")

    def test_no_symlinks_or_nested_destination(self):
        (self.source / "link").symlink_to(self.jar)
        with self.assertRaises(ValueError):
            self.copy()
        (self.source / "link").unlink()
        self.dest = self.source / "nested"
        with self.assertRaises(ValueError):
            self.copy()
        self.assertFalse(self.dest.exists())

    def test_live_world_lock_prevents_copy(self):
        code = ("import fcntl,sys; stream=open(sys.argv[1],'r+b'); "
                "fcntl.lockf(stream,fcntl.LOCK_EX); print('locked',flush=True); sys.stdin.read()")
        with subprocess.Popen([sys.executable, "-c", code, self.source / "session.lock"],
                              stdin=subprocess.PIPE, stdout=subprocess.PIPE) as holder:
            try:
                self.assertEqual(holder.stdout.readline(), b"locked\n")
                with self.assertRaises(BlockingIOError):
                    self.copy()
                self.assertFalse(self.dest.exists())
            finally:
                holder.stdin.close()
