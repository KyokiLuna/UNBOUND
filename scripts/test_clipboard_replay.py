"""Check receipts independently of starting the private X server."""
import unittest

from clipboard.rendered import valid_result


class ClipboardReplayTest(unittest.TestCase):
    receipt = ('PASS F3+C, F3+I block, F3+I server entity, Shift+F3+I local entity, '
               'inspector cancellation, axis, XYZ, confirmed travel, server and HUD, '
               '70162 characters copied back, X replacement preserved 70088-character Z, '
               'restart F3+C 70164 characters, stale confirmation refused, fresh paste verified')
    boot = 'Starting integrated minecraft server version 1.20.1\nUnboundReview joined the game\n'
    saved = 'Stopping server\nThreadedAnvilChunkStorage: All dimensions are saved\n'

    def console(self, receipt):
        return self.boot + self.saved + self.boot + '[Render thread/INFO] UNBOUND_CLIPBOARD ' + receipt + '\n' + self.saved

    def test_requires_both_entity_sources_and_matching_console(self):
        log = self.console(self.receipt)
        self.assertTrue(valid_result(self.receipt + '\n', log))
        for missing in ('F3+I server entity, ', 'Shift+F3+I local entity, ', 'F3+I block, '):
            self.assertFalse(valid_result(self.receipt.replace(missing, ''), log.replace(missing, '')))
        self.assertFalse(valid_result(self.receipt, log.replace('70162', '70200')))
        self.assertFalse(valid_result(self.receipt, log + 'UNBOUND_CLIPBOARD FAIL step=23'))
        self.assertFalse(valid_result(self.receipt, log + 'java.lang.OutOfMemoryError'))

    def test_requires_a_real_shutdown_rejoin_and_new_confirmation(self):
        log = self.console(self.receipt)
        for missing in (self.boot, self.saved, 'UnboundReview joined the game\n'):
            self.assertFalse(valid_result(self.receipt, log.replace(missing, '', 1)))
        self.assertFalse(valid_result(self.receipt, log.replace(self.saved + self.boot, self.boot + self.saved)))
        self.assertFalse(valid_result(self.receipt, log.removesuffix(self.saved)))
        old = self.receipt.split(', restart')[0]
        self.assertFalse(valid_result(old, self.console(old)))

    def test_short_or_incomplete_long_paste_cannot_pass(self):
        for report in (self.receipt.replace('70162', '256'), self.receipt.replace('70088', '65536'),
                       self.receipt.replace('70164', '65536'), self.receipt.split('X replacement')[0]):
            self.assertFalse(valid_result(report, self.console(report)))
