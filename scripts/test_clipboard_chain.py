"""Controls for joining actual restart, packaged and private-display evidence."""
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

import clipboard_chain as chain


class ChainTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name)
        self.work = self.root / 'coordinate-chain-test'
        self.work.mkdir()
        self.reports = self.work / 'gametest-example'
        self.reports.mkdir()
        self.launch = self.work / 'gametest-example-launch'
        self.launch.mkdir()
        self.current = {'sha': 'revision', 'jar': 'jar', 'classes': 'one', 'sources': 'sources'}
        self.start = patch.object(chain, 'build', side_effect=lambda: dict(self.current))
        self.start.start()
        self.addCleanup(self.start.stop)
        self.archive = {'board-1.nether': 'pose', 'GAMETEST_JUNIT.xml': 'pass'}
        self.inputs = patch.object(chain.packaged, 'inputs', side_effect=lambda _: dict(self.archive))
        self.inputs.start()
        self.addCleanup(self.inputs.stop)
        self.binding = chain.begin(self.work)
        self.entry = self.launch / 'classpath.args'
        self.entry.write_text('original')
        self.plan = {'frozen_inputs': {str(self.entry): chain.digest(self.entry)}}
        for name in ('GAMETEST_RUN', 'P5_1', 'P5_2', 'M4'):
            (self.work / (name + '.log')).write_text('gate')
        for phase in ('write', 'verify'):
            for file in ('console.log', 'launch.json', 'gameplay-command.json'):
                (self.launch / f'{phase}-{file}').write_text(phase)

    def lifetime(self, phase, action=lambda: None):
        with chain.lifetime(self.launch, phase, self.binding, self.plan):
            action()

    def complete(self):
        self.lifetime('write')
        self.lifetime('verify')
        chain.seal(self.work, self.binding)

    def test_stale_missing_reordered_or_partial_lifetimes(self):
        with self.assertRaises(ValueError):
            self.lifetime('verify')
        with self.assertRaises(ValueError):
            with chain.lifetime(self.launch, 'write', 'wrong', self.plan):
                self.fail('accepted the wrong run')
        with self.assertRaises(InterruptedError):
            self.lifetime('write', lambda: (_ for _ in ()).throw(InterruptedError()))
        with self.assertRaises((OSError, ValueError)):
            chain.seal(self.work, self.binding)
        self.assertFalse((self.work / 'server.json').exists())

    def test_class_and_input_changes_during_gameplay(self):
        with self.assertRaises(ValueError):
            self.lifetime('write', lambda: self.current.update(classes='different'))
        self.current.update(classes='one')
        with self.assertRaises(ValueError):
            self.lifetime('write', lambda: self.entry.write_text('replacement'))

    def test_refuse_changed_selected_build_reports_and_duplicates(self):
        self.complete()
        self.assertEqual(self.reports, chain.require_server(self.work))
        for key in self.current:
            with patch.dict(self.current, {key: 'altered'}), self.assertRaises(ValueError):
                chain.require_server(self.work)
        with patch.dict(self.archive, {'board-1.nether': 'different'}), self.assertRaises(ValueError):
            chain.require_server(self.work)
        for path in (self.launch / 'write-console.log', self.entry, self.work / 'GAMETEST_RUN.log',
                     self.work / 'build.json', self.launch / 'verify-bound.json'):
            original = path.read_bytes()
            path.write_bytes(original + b' ')
            with self.assertRaises(ValueError, msg=path.name):
                chain.require_server(self.work)
            path.write_bytes(original)
        with self.assertRaises((OSError, ValueError)):
            self.lifetime('write')
        (self.work / 'gametest-second').mkdir()
        with self.assertRaises(ValueError):
            chain.require_server(self.work)

    def test_no_summary_after_failed_gate(self):
        with patch.object(chain, 'run_checks', return_value=False):
            with self.assertRaises(RuntimeError):
                chain.server(self.work / 'second')
        self.assertFalse((self.work / 'second/server.json').exists())

    def test_require_effective_gametest_classpath(self):
        paths = [str(chain.ROOT / 'build' / kind / name) for name in ('gametest', 'main')
                 for kind in ('classes/java', 'resources')]
        self.entry.write_text('-classpath\n' + ':'.join(paths))
        plan = dict(classpath=paths, frozen_inputs={str(self.entry): chain.digest(self.entry)})
        args = ['java', '@' + str(self.entry)]
        chain.require_classpath(plan, args)
        for invalid in [[], args * 2, args + ['-cp', 'other'], ['java', '@other']]:
            with self.assertRaises(ValueError):
                chain.require_classpath(plan, invalid)
        self.entry.write_text('-classpath\n' + ':'.join(paths[1:]))
        with self.assertRaises(ValueError):
            chain.require_classpath(plan, args)

    def test_readers_require_correct_order_and_unchanged_files(self):
        self.complete()
        result = self.work / 'reader'
        result.mkdir()
        evidence = result / 'inputs.json'
        evidence.write_text('original')
        with patch.object(chain, 'run_packaged', return_value=[evidence]), \
                patch.object(chain, 'run_native', return_value=[evidence]) as native:
            with self.assertRaises(FileNotFoundError):
                chain.reader(self.work, 'native')
            chain.reader(self.work, 'package')
            evidence.write_text('substitution')
            with self.assertRaises(ValueError):
                chain.reader(self.work, 'native')
            native.assert_not_called()
            evidence.write_text('original')
            native.side_effect = InterruptedError()
            with self.assertRaises(InterruptedError):
                chain.reader(self.work, 'native')
            self.assertFalse((self.work / 'native.json').exists())
            native.side_effect = None
            chain.reader(self.work, 'native')
            self.assertTrue((self.work / 'native.json').exists())

    def test_changed_server_archive_during_reader_never_publishes(self):
        self.complete()
        def change(*args):
            self.archive['board-1.nether'] = 'substitution'
            return [self.entry]
        with patch.object(chain, 'run_packaged', side_effect=change), self.assertRaises(ValueError):
            chain.reader(self.work, 'package')
        self.assertFalse((self.work / 'package.json').exists())
