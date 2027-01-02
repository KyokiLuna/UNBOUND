"""Verify attribution of Linux smaps to a HotSpot heap reservation."""
import unittest
import heap_residency as hr


def mapping(low, high, rss, access='rw-p', path=''):
    return (f'{low:x}-{high:x} {access} 00000000 00:00 0 {path}\n'
            f'Size: {(high - low) // 1024} kB\nRss: {rss} kB\n'
            f'Pss: {rss} kB\nVmFlags: rd wr\n')


class HeapResidencyTest(unittest.TestCase):
    def test_reserved_pages_archived_heap_and_other_mappings(self):
        log = '[0.01s][debug][gc,heap,coops] Heap address: 0x00100000, size: 1 MB, Compressed Oops mode: 32-bit\n'
        maps = (mapping(0x1000, 0x3000, 4, path='[heap]') +
                mapping(0x100000, 0x150000, 160) +
                mapping(0x150000, 0x1ff000, 0, '---p') +
                mapping(0x1ff000, 0x200000, 4, path='/test/classes.jsa') +
                mapping(0x300000, 0x400000, 32, 'r-xp', '/libs/libveins.so'))
        result = hr.measure(log, maps, 1048576)
        self.assertEqual(result.heap_kib, 164)
        self.assertEqual(result.other_kib, 36)
        self.assertEqual(result.writable_kib, 324)
        for bad in ('', log + log, log.replace('size: 1', 'size: 2')):
            with self.assertRaises(ValueError):
                hr.measure(bad, maps, 1048576)

    def test_refuse_partial_or_unattributable_data(self):
        log = 'Heap address: 0x100000, size: 1 MB, Compressed Oops mode: 32-bit'
        full = mapping(0x100000, 0x200000, 8)
        for maps in ('', full + full, full.replace('Rss:', 'Unknown:'),
                     full.replace('Rss:', 'Rss: 8 kB\nRss:'),
                     full.replace('Rss: 8', 'Rss: 2048'), full.replace('Size: 1024', 'Size: 256'),
                     mapping(0xff000, 0x200000, 12), mapping(0x100000, 0x201000, 12),
                     mapping(0x100000, 0x180000, 0) + mapping(0x190000, 0x200000, 8),
                     full.split('VmFlags')[0], full + 'malformed\n'):
            with self.subTest(maps=maps), self.assertRaises(ValueError):
                hr.measure(log, maps, 1048576)
