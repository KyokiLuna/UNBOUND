"""Check receipts independently of starting the private X server."""
import unittest

from clipboard.rendered import valid_result


class ClipboardReplayTest(unittest.TestCase):
    receipt = ('PASS F3+C, F3+I block, F3+I server entity, Shift+F3+I local entity, '
               'inspector cancellation, axis, XYZ, confirmed travel, server and HUD, '
               '70162 characters copied back, X replacement preserved 70088-character Z, '
               'restart F3+C 70164 characters, stale confirmation refused, fresh paste verified, '
               'two corrections verified, delayed START, credit and decode rejected, End restart F3+C 70162 characters, Overworld return verified')
    boot = 'Starting integrated minecraft server version 1.20.1\nUnboundReview joined the game\n'
    saved = 'Stopping server\nThreadedAnvilChunkStorage: All dimensions are saved\n'

    inspections = tuple(f'UNBOUND_CLIPBOARD retired inspection {case}\n'
                        for case in ('reply', 'write', 'miss', 'removed', 'reused-id', 'block', 'block-entity'))
    corrections = ('UNBOUND_CLIPBOARD same-pose correction 1 acknowledged\n'
                   'UNBOUND_CLIPBOARD same-pose correction 2 acknowledged\n')
    delays = tuple(f'UNBOUND_CLIPBOARD delayed {stage} rejected on new view\n'
                   for stage in ('START', 'CREDIT', 'DECODE'))
    end = 'UNBOUND_CLIPBOARD exact End paste verified\n'
    reopened = 'UNBOUND_CLIPBOARD exact End restart verified\n'
    returned = 'UNBOUND_CLIPBOARD Overworld return verified\n'

    def console(self, receipt):
        return (self.boot + ''.join(self.inspections) + self.saved + self.boot + self.corrections + ''.join(self.delays) + self.end + self.saved
                + self.boot + self.reopened + self.returned + '[Render thread/INFO] UNBOUND_CLIPBOARD '
                + receipt + '\n' + self.saved)

    def test_server_fields_are_bound_once_after_the_return(self):
        token = 'b' * 64
        marker = f'UNBOUND_CLIPBOARD server selections 52 fields 208 run {token}\n'
        normal = self.console(self.receipt)
        log = normal.replace(self.returned, self.returned + marker)
        self.assertTrue(valid_result(self.receipt, log, token))
        self.assertFalse(valid_result(self.receipt, log))
        for bad in (normal, marker + normal, log + marker, log.replace(token, 'a' * 64),
                    log.replace('208 run', '207 run'), log + marker.replace(token, 'c' * 64)):
            self.assertFalse(valid_result(self.receipt, bad, token))

    def test_requires_actual_inspection_races_before_first_shutdown(self):
        log = self.console(self.receipt)
        self.assertTrue(valid_result(self.receipt, log))
        for marker in self.inspections:
            self.assertFalse(valid_result(self.receipt, log.replace(marker, '')))
            self.assertFalse(valid_result(self.receipt, log.replace(marker, marker * 2)))
            self.assertFalse(valid_result(self.receipt, log.replace(marker, '').replace(self.end, marker + self.end)))
        reversed_order = log.replace(''.join(self.inspections), ''.join(reversed(self.inspections)))
        self.assertFalse(valid_result(self.receipt, reversed_order))

    def test_requires_repeated_corrections_and_cross_dimension_reopen(self):
        original = self.console(self.receipt)
        for missing in (*self.corrections.splitlines(True), self.end, self.reopened, self.returned):
            self.assertFalse(valid_result(self.receipt, original.replace(missing, '')))
        reordered = original.replace(self.end + self.saved + self.boot, self.saved + self.boot + self.end)
        self.assertFalse(valid_result(self.receipt, reordered))
        self.assertFalse(valid_result(self.receipt, original.replace(self.returned, self.returned * 2)))
        old = self.receipt.split(', two corrections')[0]
        old_log = self.boot + self.saved + self.boot + 'UNBOUND_CLIPBOARD ' + old + '\n' + self.saved
        self.assertFalse(valid_result(old, old_log))

    def test_all_delayed_messages_must_be_retired_before_retry(self):
        log = self.console(self.receipt)
        for marker in self.delays:
            self.assertFalse(valid_result(self.receipt, log.replace(marker, '')))
            self.assertFalse(valid_result(self.receipt, log.replace(marker, marker * 2)))
            self.assertFalse(valid_result(self.receipt, log.replace(marker, '').replace(self.end, self.end + marker)))
        old = self.receipt.replace('delayed START, credit and decode rejected, ', '')
        self.assertFalse(valid_result(old, self.console(old).replace(''.join(self.delays), '')))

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
                       self.receipt.replace('70164', '65536'), self.receipt.replace('End restart F3+C 70162', 'End restart F3+C 65536'),
                       self.receipt.split('X replacement')[0]):
            self.assertFalse(valid_result(report, self.console(report)))


class PrimaryReplayTest(unittest.TestCase):
    def test_primary_requires_two_enrollments_and_remote_edit_after_restart(self):
        from clipboard.rendered import valid_primary
        receipt = 'PASS primary spawn, remote edit, exact restart, Nether round trip, End fight, credits and return'
        start = 'Starting integrated minecraft server version 1.20.1\n'
        owner = 'UNBOUND enrolled minecraft:overworld with noise_v1 11 minecraft:overworld multi_overworld unbound:window_v1/minecraft/overworld\n'
        nether = "UNBOUND enrolled minecraft:the_nether with noise_v1 11 minecraft:nether multi_nether unbound:window_v1/minecraft/the_nether\n"
        end = 'UNBOUND enrolled minecraft:the_end with noise_v1 11 minecraft:end end unbound:window_v1/minecraft/the_end\n'
        away = 'UNBOUND_PRIMARY native End detached\n'
        reopened = 'UNBOUND_PRIMARY native End dormant restart verified\n'
        live = 'UNBOUND_PRIMARY dragon first id=5d289aeb-f018-44e6-9569-29143e329175 ticks=18 elapsed_us=5301922 max_gap_us=4581000\n'
        unloaded = 'UNBOUND_PRIMARY live dragon unloaded\n'
        again = live.replace('first', 'restored')
        revisit = 'UNBOUND_PRIMARY second End return verified\n'
        arena = 'UNBOUND_PRIMARY native End entry verified\n'
        credits = 'UNBOUND_PRIMARY native credits closed\n'
        returned = 'UNBOUND_PRIMARY native End return verified\n'
        enter = 'UNBOUND_PRIMARY native Nether entry verified\n'
        back = 'UNBOUND_PRIMARY native Nether return verified\n'
        join = 'UnboundReview joined the game\n'
        spawn = 'UNBOUND_PRIMARY spawn verified\n'
        edit = 'UNBOUND_PRIMARY remote edit rendered\n'
        restart = 'UNBOUND_PRIMARY remote restart verified\n'
        saved = ClipboardReplayTest.saved
        log = (start + owner + nether + end + join + spawn + away + edit + saved
               + start + owner + end + nether + join + restart + reopened + enter + back + live + arena + credits + returned
               + unloaded + again + revisit
               + 'UNBOUND_PRIMARY ' + receipt + '\n' + saved)
        self.assertTrue(valid_primary(receipt, log))
        self.assertFalse(valid_primary(receipt, log.replace(end, '', 1).replace(end, end + end)))
        self.assertFalse(valid_primary(receipt, log.replace(end, '', 1).replace(join, join + end, 1)))
        self.assertFalse(valid_primary(receipt, log.replace('minecraft:end end', 'minecraft:end wrong')))
        self.assertFalse(valid_primary(receipt, log + 'UNBOUND dimension minecraft:the_end remains bounded'))
        for marker in (owner, nether, end, start, join, spawn, away, edit, restart, reopened, enter, back,
                       live, arena, credits, returned, unloaded, again, revisit, saved):
            self.assertFalse(valid_primary(receipt, log.replace(marker, '', 1)))
        for bad in (again.replace('5d28', '6d28'), again.replace('ticks=18', 'ticks=0'),
                    again.replace('4581000', '6000000'), again + again):
            self.assertFalse(valid_primary(receipt, log.replace(again, bad)))
        self.assertFalse(valid_primary(receipt, log.replace(live, '').replace(credits, credits + live)))
        self.assertFalse(valid_primary(receipt, log.replace(edit, '').replace(restart, restart + edit)))
        self.assertFalse(valid_primary(receipt, log.replace('minecraft:overworld', 'unbound:overworld')))
        self.assertFalse(valid_primary(receipt, log + 'UNBOUND dimension minecraft:overworld remains bounded'))
        self.assertFalse(valid_primary(receipt, log + 'java.lang.OutOfMemoryError'))
