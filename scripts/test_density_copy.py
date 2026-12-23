import shutil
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
        self.layout = self.dimension / "unbound-sections.json"
        self.identity = self.dimension / "unbound-coordinate-identity"
        self.layout.write_text('{"format":4,"bottomY":-2032,"height":4064}\n')
        self.identity.write_text("2\n")
        self.owner = self.dimension / "unbound-storage-owner"
        (self.source / "level.dat").write_bytes(b"level")
        (self.source / "session.lock").write_bytes(b"lock")

    def copy(self, *keys):
        with patch.object(density_copy, "CREATOR", density_copy.digest(self.jar)):
            density_copy.copy_world(self.source, self.dest, self.jar, keys or [self.key])

    def nested_dimension(self, suffix):
        child = self.dimension / suffix
        (child / "unbound-slabs-v4").mkdir(parents=True)
        (child / self.layout.name).write_bytes(self.layout.read_bytes())
        (child / self.identity.name).write_bytes(self.identity.read_bytes())
        return child

    def test_nested_store_conflicts_stop_both_orders_before_copy(self):
        for suffix in ("data", "region/lower", "entities", "poi/deep", "unbound-slabs-v4/region/mine",
                       "unbound-return-values", "unbound-frame-values.tmp/child", "unbound-gateway-links"):
            child = self.nested_dimension(suffix)
            key = self.key + "/" + suffix
            for index, keys in enumerate(((self.key, key), (key, self.key))):
                with self.subTest(keys=keys):
                    self.dest = self.source.parent / f"copy-{index}-{suffix.replace('/', '-')}"
                    with self.assertRaisesRegex(ValueError, "overlaps storage"):
                        self.copy(*keys)
                    self.assertFalse(self.dest.exists())
                    self.assertFalse((child / self.owner.name).exists())
                    self.assertEqual(self.payload.read_bytes(), b"edit")
            shutil.rmtree(child)

    def test_only_direct_children_of_confirmed_owners_reserve_store_names(self):
        # No dimension owns caves, so its region subtree is available for a dimension.
        keys = ["caves/region/deep", "caves/other", "upper"]
        paths = [self.nested_dimension(name) for name in keys]
        self.copy(*(self.key + "/" + name for name in keys), self.key)
        for path, name in zip(paths, keys):
            marker = self.dest / path.relative_to(self.source) / self.owner.name
            self.assertEqual(marker.read_text(), self.key + "/" + name + "\ndensity_v1 packaged_v11\n")
            self.assertFalse((path / self.owner.name).exists())

    def test_pending_player_returns_prevent_copy(self):
        temp = self.dimension / "unbound-returns.json.tmp"
        temp.write_bytes(b"interrupted")
        with self.assertRaisesRegex(ValueError, "interrupted storage"):
            self.copy()
        self.assertFalse(self.dest.exists())
        self.assertEqual(temp.read_bytes(), b"interrupted")

    def test_only_copy_gets_provenance_and_original_policies_survive(self):
        policy = b"pack:test/a\nnoise_v1 11 original\n{}\n"
        other = self.source / "dimensions/pack/test/a"
        (other / "unbound-slabs-v4").mkdir(parents=True)
        (other / self.layout.name).write_bytes(self.layout.read_bytes())
        (other / self.identity.name).write_bytes(self.identity.read_bytes())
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

    def test_mixed_native_payload_in_claimed_directory_stops_publication(self):
        # The vanilla startup dimension has its own regions outside the logical directory.
        native = self.source / "region/r.0.0.mca"
        native.parent.mkdir()
        native.write_bytes(b"startup")
        for kind in ("region", "poi", "entities"):
            path = self.dimension / kind / "nested"
            path.mkdir(parents=True)
            for filename in ("r.0.-1.mca", "c.0.-1.mcc"):
                payload = path / filename
                payload.write_bytes(b"native")
                with self.assertRaises(ValueError):
                    self.copy()
                self.assertFalse(self.dest.exists())
                self.assertEqual(payload.read_bytes(), b"native")
                payload.unlink()
        self.copy()
        self.assertEqual((self.dest / native.relative_to(self.source)).read_bytes(), b"startup")

    def test_legacy_and_section_layouts_keep_their_recorded_identity(self):
        self.payload.parents[1].rename(self.dimension / "unbound-sections-v2")
        for version in (2, 3):
            if version == 2:
                self.identity.unlink()
            else:
                self.identity.write_bytes(b"2\n")
            self.layout.write_text('{"format":%d,"bottomY":-64,"height":384}' % version)
            self.dest = self.source.parent / f"layout-{version}"
            self.copy()
            self.assertEqual((self.dest / self.layout.relative_to(self.source)).read_bytes(), self.layout.read_bytes())
        self.identity.unlink()
        self.layout.unlink()
        (self.dimension / "unbound-sections-v2").rename(self.dimension / "unbound-pager")
        self.dest = self.source.parent / "legacy"
        self.copy()
        self.assertFalse((self.dest / self.layout.relative_to(self.source)).exists())

    def test_registry_paths_are_not_provenance_records(self):
        key = "pack:zone/density_v1"
        directory = self.source / "dimensions/pack/zone/density_v1"
        directory.parent.mkdir(parents=True)
        self.dimension.rename(directory)
        owner = directory / self.owner.name
        policy = b"pack:zone/density_v1\nnoise_v1 11 minecraft:overworld fixed_v1 pack:density_v1\n{}\n"
        for suffix in (b"density_v1 logical\n", b"density_v2 unknown\n"):
            owner.write_bytes(policy + suffix)
            with self.assertRaises(ValueError):
                self.copy(key)
            self.assertFalse(self.dest.exists())
        owner.write_bytes(policy)
        self.copy(key)
        self.assertEqual((self.dest / owner.relative_to(self.source)).read_bytes(),
                         policy + b"density_v1 packaged_v11\n")
        self.assertEqual(owner.read_bytes(), policy)

    def test_published_release_never_adopts_later_policy_or_foreign_namespace(self):
        published = "eae9069bb1e3c5c698eb85c5b8c25ce01155c84b0163167c717f2c97c9ac21b4"
        with patch.object(density_copy, "digest", return_value=published):
            self.owner.write_text(self.key + "\nnoise_v1 11 later\n")
            with self.assertRaises(ValueError):
                density_copy.copy_world(self.source, self.dest, self.jar, [self.key])
            self.owner.unlink()
            foreign = self.source / "dimensions/other/overworld"
            foreign.parent.mkdir()
            self.dimension.rename(foreign)
            (foreign / self.owner.name).write_text("other:overworld\n")
            with self.assertRaises(ValueError):
                density_copy.copy_world(self.source, self.dest, self.jar, ["other:overworld"])
            (foreign / self.owner.name).unlink()
            foreign.rename(self.dimension)
            density_copy.copy_world(self.source, self.dest, self.jar, [self.key])
        self.assertEqual((self.dest / self.owner.relative_to(self.source)).read_text(),
                         self.key + "\ndensity_v1 packaged_v11\n")
        self.assertFalse(self.owner.exists())

    def test_conflicting_identity_window_or_recovery_never_publishes_metadata(self):
        for path, bad in ((self.layout, None), (self.identity, None), (self.identity, "1\n"),
                          (self.layout, '{"format":3,"bottomY":-2032,"height":4064}'),
                          (self.layout, '{"format":4,"bottomY":-2032,"height":4096}'),
                          (self.layout, '{"format":4,"bottomY":0,"height":15}'),
                          (self.layout, '{"format":4,"bottomY":false,"height":256}'),
                          (self.layout, '{"format":3,"format":4,"bottomY":0,"height":256}'),
                          (self.dimension / "unbound-rebase-journal.json", "{}"),
                          (self.dimension / "unbound-sections.json.tmp", "interrupted")):
            with self.subTest(path=path.name, bad=bad):
                saved = path.read_bytes() if path.exists() else None
                if bad is None:
                    path.unlink()
                else:
                    path.write_text(bad)
                with self.assertRaises(ValueError):
                    self.copy()
                self.assertFalse(self.dest.exists())
                if saved is None:
                    path.unlink()
                else:
                    path.write_bytes(saved)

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
