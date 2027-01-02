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

    def test_binding_is_only_for_the_matching_clipboard_file(self):
        path = self.work / 'clipboard-inputs.txt'
        path.write_bytes(b'frozen')
        token = hashlib.sha256(path.read_bytes()).hexdigest()
        self.assertIn('-Dunbound.test.clipboardRun=' + token, rendered.command(self.work, binding=token))
        with self.assertRaises(ValueError):
            rendered.command(self.work, True, binding=token)
        path.write_bytes(b'stale')
        with self.assertRaises(ValueError):
            rendered.command(self.work, binding=token)

    def test_flight_requires_dedicated_helper_and_no_prior_readings(self):
        with self.assertRaises(ValueError):
            rendered.command(self.work, flight=True)
        path = self.work / 'launch.json'
        path.write_text(json.dumps(dict(json.loads(path.read_text()), flight=True)))
        args = rendered.command(self.work, flight=True)
        for name in ('playtest', 'travel', 'map'):
            self.assertIn(f'-Dunbound.perf.{name}=true', args)
        self.assertEqual(['-Xmx1024m'], [s for s in args if s.startswith('-Xmx')])
        for primary, flight in ((True, True), (True, False), (False, False)):
            with self.assertRaises(ValueError):
                rendered.command(self.work, primary, flight=flight)
        for name in ('travel-result.txt', 'travel-ticks.csv', 'map-result.txt', 'console.log', 'flight.json'):
            stale = self.work / name
            stale.touch()
            with self.assertRaises(ValueError):
                rendered.command(self.work, flight=True)
            stale.unlink()

    def test_stale_commit_with_identical_mods(self):
        self.manifest('b' * 40)
        with self.assertRaises(ValueError):
            rendered.command(self.work)

    def test_flight_requires_active_views_swaps_and_save(self):
        report = 'PASS distance=212.27'
        (self.work / 'travel-result.txt').write_text(report + '\n')
        (self.work / 'map-result.txt').write_text('PASS held map, M, default 200, higher slider 270, '
                'reopen 270, tracking, held up, ground, reopen 200\n')
        csv = ['stage,tick,interval_ns,work_ns']
        lines = ['UNBOUND_PLAY_SERVER 1', 'UNBOUND_PLAY_VIEW 100 2 23 8 8']
        previous = 'BOOT'
        for i, (stage, count) in enumerate((('SPAWN', 2), ('BEFORE', 200), ('TRAVEL', 1),
                                         ('AFTER', 200), ('NATIVE', 1), ('EXPLORE', 400))):
            lines.extend([f'UNBOUND_TRAVEL_REPLAY {previous} -> {stage}', f'UNBOUND_PLAY_STAGE {stage}',
                          f'UNBOUND_PLAY_FRAMES 1 2 {i} 40000000'])
            previous = stage
            for _ in range(count):
                lines.append(f'UNBOUND_PLAY_TICKS {len(csv)} 2,50000000,4000000')
                csv.append(f'{stage},{len(csv)},50000000,4000000')
        lines.extend(['UNBOUND_PLAY_STAGE DONE', 'UNBOUND_TRAVEL_REPLAY ' + report, 'Stopping server',
                      'ThreadedAnvilChunkStorage: All dimensions are saved'])
        (self.work / 'travel-ticks.csv').write_text('\n'.join(csv))
        path = self.work / 'console.log'
        text = '\n'.join(lines)
        path.write_text(text)
        parsed = rendered.flight_report(self.work)
        self.assertEqual(400, parsed['timing_by_stage']['EXPLORE']['ticks'])
        self.assertEqual(25, parsed['presentation_by_stage']['AFTER']['fps'])
        for old, new in [('All dimensions are saved', ''), ('23 8 8', '23 8 5'),
                         ('UNBOUND_PLAY_STAGE AFTER', 'UNBOUND_PLAY_STAGE TRAVEL'),
                         ('UNBOUND_PLAY_FRAMES 1 2 5', 'missing'), ('212.27', '12.7'),
                         ('UNBOUND_PLAY_SERVER 1', 'UNBOUND_PLAY_SERVER 2')]:
            with self.subTest(old=old), self.assertRaises(ValueError):
                path.write_text(text.replace(old, new))
                rendered.flight_report(self.work)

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
