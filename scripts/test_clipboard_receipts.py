"""Private X11 evidence controls. These tests never touch a real display."""
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch
import xml.etree.ElementTree as ET

import clipboard_receipts as replay


class NativeReplayTest(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name)
        self.report = self.root / 'report.xml'

    def write(self, token, lines, skipped=False):
        suite = ET.Element('testsuite', name=replay.SUITE, tests='1', failures='0', errors='0', skipped='0')
        case = ET.SubElement(suite, 'testcase', name=replay.METHOD, classname=replay.SUITE)
        if skipped:
            ET.SubElement(case, 'skipped')
        ET.SubElement(suite, 'system-out').text = '\n'.join(lines + ['Independent X11 run ' + token])
        ET.ElementTree(suite).write(self.report)

    def test_exact_run_only(self):
        markers = [f'Independent X11 {name} XYZ and axes, server receipts true'
                   for name in replay.SELECTIONS]
        self.assertEqual(52, len(set(markers)))
        lines = markers + list(replay.REQUIRED)
        with self.assertRaises(FileNotFoundError):
            replay.require_xml(self.report, 'current')
        self.write('current', lines)
        replay.require_xml(self.report, 'current')
        with self.assertRaises(ValueError):
            replay.require_xml(self.report, 'different-build')
        self.write('current', lines, skipped=True)
        with self.assertRaises(ValueError):
            replay.require_xml(self.report, 'current')
        for altered in (lines[:-1], lines[1:], lines + [markers[0]], [markers[1]] + lines[1:],
                        [markers[1], markers[0]] + lines[2:],
                        [markers[0].replace('true', 'false')] + lines[1:]):
            self.write('current', altered)
            with self.assertRaises(ValueError):
                replay.require_xml(self.report, 'current')

    def test_native_large_and_inspection_evidence_cannot_disappear(self):
        # Explicitly independent of the validator's expected lines.
        expected = [
            'Independent X11 large selection axis 2 characters 279304',
            'Independent X11 large selection axis -1 characters 279408',
            'Independent X11 large selection axis 2 characters 1217185',
            'Independent X11 large selection axis -1 characters 1217289',
            'Independent X11 stale placement and superseded block rejected, entity inspection characters 70325',
            'Independent X11 inspection with control characters and literal escapes 186',
            'Independent X11 inspection with control characters and literal escapes 70365',
        ]
        ordinary = list(replay.MARKERS) + [line for line in replay.REQUIRED if line not in expected]
        self.write('current', ordinary + expected)
        replay.require_xml(self.report, 'current')
        for i, marker in enumerate(expected):
            for replacement in ([], [marker, marker], [marker.rsplit(' ', 1)[0] + ' 1']):
                self.write('current', ordinary + expected[:i] + replacement + expected[i+1:])
                with self.subTest(index=i, replacement=replacement), self.assertRaises(ValueError):
                    replay.require_xml(self.report, 'current')

    def test_archive_and_source_changes_never_publish(self):
        reports = self.root / 'server'
        reports.mkdir()
        for name in replay.SELECTIONS:
            (reports / name).write_text(name)
        for name in ('GAMETEST_JUNIT_WRITE.xml', 'GAMETEST_JUNIT.xml', 'board-saved.gz',
                     'board-reopened.gz', 'tagged_board-saved.gz', 'tagged_board-reopened.gz'):
            (reports / name).touch()
        for index in range(8):
            for suffix in ('ticks', 'reopened-ticks'):
                (reports / f'Crossing{index}.{suffix}').touch()
        source = self.root / 'source'
        source.touch()

        def display(test):
            test(dict(UNBOUND_BOARD_RECEIPTS='wrong'))

        def launch(env, xml, log):
            self.assertEqual({str(work / 'server')}, {env[name] for name in replay.VARIABLES})
            self.report = xml / ('TEST-' + replay.SUITE + '.xml')
            xml.mkdir()
            self.write(env['UNBOUND_CLIPBOARD_RUN'], list(replay.MARKERS) + list(replay.REQUIRED))
            if where == 'interrupted':
                raise InterruptedError('child exited after writing the report')
            if change:
                with change.open('a') as stream:
                    stream.write('!')

        with patch.object(replay.signed, 'require_signed') as signed, patch.object(replay.board, 'require') as board, \
                patch.object(replay, 'sources', side_effect=lambda: {'source': replay.digest(source)}):
            for i, where in enumerate(('server', 'copy', 'ticks', 'reopened', 'source', 'interrupted', 'unchanged')):
                work = self.root / str(i)
                work.mkdir()
                change = {'server': reports / 'Crossing0.nether', 'copy': work / 'server/board-0.coordinates',
                          'ticks': reports / 'Crossing2.ticks', 'reopened': work / 'server/Crossing6.reopened-ticks',
                          'source': source, 'interrupted': None, 'unchanged': None}[where]
                if where != 'unchanged':
                    with self.assertRaises(InterruptedError if where == 'interrupted' else RuntimeError):
                        replay.replay(reports, work, display, launch)
                    self.assertFalse((work / 'verified.json').exists())
                else:
                    replay.replay(reports, work, display, launch)
                    self.assertTrue((work / 'verified.json').is_file())
                signed.assert_called_with(work / 'server')
                self.assertEqual(2 * (i + 1), board.call_count)

    def test_missing_archive_never_opens_the_clipboard(self):
        work = self.root / 'evidence'
        work.mkdir()
        with self.assertRaises(FileNotFoundError):
            replay.replay(self.root, work, self.fail, self.fail)
        self.assertFalse((work / 'verified.json').exists())
