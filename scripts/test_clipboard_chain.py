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
        self.enterContext(patch.object(chain.units, 'manifest', side_effect=lambda _, token: dict(build=token)))
        chain.publish(self.work/'units.json', dict(build=self.binding))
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

    def selections(self):
        for name in chain.native.SELECTIONS:
            path = self.reports / name
            path.write_bytes(b'cmd\nx\ny\nz')
            self.archive[name] = chain.digest(path)
        self.complete()

    def test_client_inputs_freeze_original_order_and_every_byte(self):
        self.selections()
        frozen = chain.selection_bytes(self.reports, self.archive, 'a' * 64)
        self.assertEqual(frozen.splitlines()[1::5], [n.encode() for n in chain.native.SELECTIONS])
        path = self.reports / 'board-1.nether'
        path.write_bytes(b'cmd\nx\ny\nz\n')
        with self.assertRaises(ValueError):
            chain.selection_bytes(self.reports, self.archive, 'a' * 64)
        self.archive[path.name] = chain.digest(path)
        with self.assertRaises(ValueError):
            chain.selection_bytes(self.reports, self.archive, 'a' * 64)

    def test_no_render_without_both_readers(self):
        self.selections()
        with patch.object(chain.stage, 'stage') as stage:
            with self.assertRaises(FileNotFoundError):
                chain.render(self.work)
            stage.assert_not_called()

    def prepare_readers(self):
        from clipboard import rendered, run
        from test_clipboard_replay import ClipboardReplayTest

        self.selections()
        self.enterContext(patch.object(chain.stage, 'BASE', self.root))
        self.enterContext(patch.object(chain.native, 'sources', return_value={'reader': 'digest'}))
        parser = self.root / 'packaged-coordinates-control'
        parser.mkdir()
        packaged = chain.packaged
        sources = ['jar', chain.digest(packaged.FIXTURE), chain.digest(Path(packaged.__file__)),
                   chain.digest(Path(packaged.board.__file__)), chain.digest(Path(packaged.receipts.__file__))]
        chain.publish(parser / 'inputs.json', self.archive)
        chain.publish(parser / 'verified.json', packaged.verification(sources, self.reports))
        (parser / 'compile.log').touch()
        (parser / 'negative.log').write_text('AssertionError: board-1 wrong scaled destination')
        (parser / 'read.log').write_text(packaged.SUCCESS)
        with patch.object(chain, 'run_packaged', return_value=list(parser.iterdir())):
            chain.reader(self.work, 'package')

        def native(reports, folder, display, launch):
            import xml.etree.ElementTree as tree
            for name in self.archive:
                path = folder / 'server' / name
                path.parent.mkdir(exist_ok=True)
                path.write_text('dummy')
            chain.publish(folder / 'inputs.json', dict(reports=str(reports), inputs=self.archive,
                          sources=chain.native.sources(), nonce='1' * 32))
            token = chain.digest(folder / 'inputs.json')
            xml = folder / 'xml' / ('TEST-' + chain.native.SUITE + '.xml')
            xml.parent.mkdir()
            suite = tree.Element('testsuite', name=chain.native.SUITE, tests='1', failures='0', errors='0', skipped='0')
            tree.SubElement(suite, 'testcase', name=chain.native.METHOD, classname=chain.native.SUITE)
            tree.SubElement(suite, 'system-out').text = '\n'.join(
                [*chain.native.MARKERS, *chain.native.REQUIRED, 'Independent X11 run ' + token])
            tree.ElementTree(suite).write(xml)
            (folder / 'gradle.log').touch()
            chain.publish(folder / 'verified.json', dict(scope='named X11 diagnostic only', selections=52,
                          inputs_sha256=token, xml_sha256=chain.digest(xml)))

        with patch.object(chain.native, 'replay', native):
            chain.reader(self.work, 'native')

        def client(folder, env, *, binding):
            fixture = ClipboardReplayTest()
            marker = 'UNBOUND_CLIPBOARD server selections 52 fields 208 run ' + binding + '\n'
            log = fixture.console(fixture.receipt).replace(fixture.returned, fixture.returned + marker)
            (folder / 'rendered.log').write_text(log)
            (folder / 'clipboard-result.txt').write_text(fixture.receipt)
            return 1000

        self.folder = self.root / 'package-fixture'
        self.folder.mkdir()
        (self.folder / 'launch.json').write_text('{}')
        self.enterContext(patch.object(chain.stage, 'stage', return_value=self.folder))
        self.enterContext(patch.object(rendered, 'verify_package'))
        self.enterContext(patch.object(run, 'private_display', lambda callback: callback({})))
        return self.enterContext(patch.object(rendered, 'replay', side_effect=client))

    def test_verify_rechecks_the_entire_chain(self):
        self.prepare_readers()
        chain.render(self.work)
        chain.verify(self.work)
        with self.assertRaises(FileExistsError):
            chain.render(self.work)
        for path in (self.folder / 'clipboard-inputs.txt', self.folder / 'rendered.log', self.folder / 'launch.json',
                     self.root / 'packaged-coordinates-control/negative.log', self.work / 'package.json',
                     next(self.work.glob('native-clipboard-*/xml/*.xml')), self.reports / 'board-4.nether'):
            with self.subTest(path=path):
                saved = path.read_bytes()
                path.write_bytes(saved + b' ')
                with self.assertRaises(ValueError):
                    chain.verify(self.work)
                path.write_bytes(saved)

    def test_render_interruption_or_changed_native_evidence_cannot_publish(self):
        replay = self.prepare_readers()
        replay.side_effect = InterruptedError()
        with self.assertRaises(InterruptedError):
            chain.render(self.work)
        self.assertFalse((self.work / 'rendered.json').exists())
        next(self.work.glob('native-clipboard-*/gradle.log')).write_text('stale')
        with self.assertRaises(ValueError):
            chain.render(self.work)
        replay.assert_called_once()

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
                     self.work / 'build.json', self.work / 'units.json', self.launch / 'verify-bound.json'):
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

    def test_unit_receipt_cannot_be_rebound_between_server_lifetimes(self):
        self.lifetime('write')
        new = dict(build=self.binding, other='new')
        (self.work/'units.json').write_text(chain.json.dumps(new))
        with patch.object(chain.units, 'manifest', return_value=new):
            self.assertTrue(chain.units.require(self.work, self.binding))
            with self.assertRaises(ValueError):
                self.lifetime('verify')
        self.assertFalse((self.launch/'verify-bound.json').exists())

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
