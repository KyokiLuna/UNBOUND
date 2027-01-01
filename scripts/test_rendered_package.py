"""Negative controls for the production artifact used by both private replays."""
import hashlib
import json
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

from clipboard import rendered


class RenderedPackageTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        root = Path(temp.name).resolve()
        self.work = root / 'build/gates/phase5/package-fixture'
        self.mods = self.work / 'mods'
        self.mods.mkdir(parents=True)
        self.jar = root / 'build/libs/minecraft-unbound-test.jar'
        self.jar.parent.mkdir()
        self.jar.write_bytes(b'candidate')
        for name in (self.jar.name, 'unbound-review.jar', 'fabric-api-test.jar',
                     'sodium-fabric-test.jar', 'iris-test.jar'):
            (self.mods / name).write_bytes(b'candidate')
        self.enterContext(patch.object(rendered, 'ROOT', root))
        self.enterContext(patch.object(rendered.subprocess, 'check_output', return_value='a' * 40 + '\n'))
        self.manifest()

    def manifest(self, commit='a' * 40):
        args = ['java', '-Xmx6g', '-cp', 'libraries', 'net.fabricmc.loader.impl.launch.knot.KnotClient',
                '--gameDir', str(self.work), '--accessToken', '0']
        hashes = {p.name: hashlib.sha256(p.read_bytes()).hexdigest() for p in self.mods.glob('*.jar')}
        (self.work / 'launch.json').write_text(json.dumps(dict(args=args, mods=hashes, source_sha=commit)))

    def test_current_build_supports_both_disposable_routes(self):
        for primary, key in ((True, 'primary'), (False, 'clipboard')):
            self.assertIn(f'-Dunbound.test.{key}=true', rendered.command(self.work, primary))

    def test_stale_commit_with_identical_mods(self):
        self.manifest('b' * 40)
        with self.assertRaises(ValueError):
            rendered.command(self.work)

    def test_consistent_manifest_for_a_different_build(self):
        (self.mods / self.jar.name).write_bytes(b'old package')
        self.manifest()
        with self.assertRaises(ValueError):
            rendered.command(self.work, True)

    def test_missing_or_ambiguous_roles_even_if_manifest_matches(self):
        for jar in list(self.mods.glob('*.jar')):
            with self.subTest(name=jar.name):
                jar.unlink()
                self.manifest()
                with self.assertRaises(ValueError):
                    rendered.command(self.work)
                jar.write_bytes(b'candidate')
        (self.mods / 'iris-duplicate.jar').write_bytes(b'duplicate')
        self.manifest()
        with self.assertRaises(ValueError):
            rendered.command(self.work)
