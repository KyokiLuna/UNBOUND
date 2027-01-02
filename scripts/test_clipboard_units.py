from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch
import xml.etree.ElementTree as ET
from clipboard import units


class BoundUnitTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.work = Path(temp.name)
        self.folder = self.work/'units'
        (self.folder/'xml').mkdir(parents=True)
        self.suite = 'dev.kyoki.unbound.spatial.CoordinatePasteTest'
        self.enterContext(patch.object(units, 'suites', return_value={self.suite: ['copy']}))
        self.path = self.folder/'xml'/f'TEST-{self.suite}.xml'
        self.root = ET.Element('testsuite', name=self.suite, tests='1', errors='0', failures='0', skipped='0')
        ET.SubElement(self.root, 'testcase', name='copy()', classname=self.suite)
        self.stream = ET.SubElement(self.root, 'system-out')
        self.text = ('UNBOUND_COPY_WRITERS axis/tp/inspect [4637864, 4640976, 4641224]\n'
                     + 'UNBOUND_LARGE_COPY chars=1219082 write=4641672 paste=13635536 nanos=44883276\n'*3)
        self.write(self.text)

    def write(self, text):
        self.stream.text = text
        self.path.write_bytes(ET.tostring(self.root))

    def test_fail_closed_report(self):
        self.assertEqual({self.path.name}, set(units.reports(self.folder)))
        for bad in (self.text+self.text, self.text.split('\n', 1)[1], self.text.rsplit('\n', 2)[0],
                    self.text.replace('4641224', '5242880'), self.text.replace('1219082','1048576'),
                    self.text.replace('4641672','8388608'), self.text.replace('13635536','14000000')):
            self.write(bad)
            with self.assertRaises(ValueError):
                units.reports(self.folder)
        self.root[0].set('name', 'unrelated()')
        self.write(self.text)
        with self.assertRaises(ValueError):
            units.reports(self.folder)

    def test_missing_changed_or_extra_xml(self):
        receipt = units.reports(self.folder)
        self.write(self.text.replace('13635536','13635537'))
        self.assertNotEqual(receipt, units.reports(self.folder))
        duplicate = self.path.with_name('extra.xml')
        duplicate.write_bytes(self.path.read_bytes())
        with self.assertRaises(ValueError):
            units.reports(self.folder)
        duplicate.unlink()
        self.path.unlink()
        with self.assertRaises(ValueError):
            units.reports(self.folder)

    def test_no_fallback_to_shared_xml_on_bad_binding(self):
        import os
        import checks
        reports = self.work/'gametest-test'
        reports.mkdir()
        env = {'UNBOUND_CLIPBOARD_BUILD':'revision', 'UNBOUND_GAMETEST_REPORTS':str(reports)}
        with patch.dict(os.environ, env), patch.object(units, 'require', return_value='digest') as check:
            self.assertEqual(checks.PASS, checks.junit_passed(['CoordinatePasteTest']))
            self.assertEqual(checks.PASS, checks.junit_methods([self.suite, 'copy']))
            check.assert_called_with(self.work, 'revision')
            check.side_effect = ValueError('Wrong revision')
            with self.assertRaises(ValueError):
                checks.junit_passed(['CoordinatePasteTest'])

    def test_changed_summary_does_not_match_published_receipt(self):
        import clipboard_chain as chain
        token = 'one'
        with patch.object(units, 'manifest', side_effect=lambda work,key: dict(build=key,xml=units.reports(self.folder))):
            chain.publish(self.work/'units.json', units.manifest(self.work,token))
            self.assertTrue(units.require(self.work,token))
            with self.assertRaises(ValueError):
                units.require(self.work,'two')
            self.write(self.text.replace('44883276', '44883277'))
            with self.assertRaises(ValueError):
                units.require(self.work,token)
