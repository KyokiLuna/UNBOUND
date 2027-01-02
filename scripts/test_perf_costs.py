"""Diagnostic accounting on the same ordinal and coordinate in each JVM."""
import unittest

import perf_costs


def row(index):
    def side(ms):
        return dict(ns=ms * 1_000_000, resources=dict(cpu_ns=ms * 2_000_000,
                                                      rss_bytes=ms * 1024**2, io_bytes=1024**2))

    u = side(100 if index < 10 else 20)
    u.update(private_noise_chunk_calls={'1,2': 2 if index < 10 else 1},
             public_noise_chunk_calls={'1,3': 1})
    return dict(index=index, unbound=u, vanilla=side(30 if index < 10 else 5))


class CostReportTest(unittest.TestCase):
    def test_same_request_baseline_and_weighted_tail(self):
        total, common, heavy = perf_costs.summarize([row(i) for i in range(200)])
        self.assertEqual(total['p95_ms'], 20)
        self.assertEqual(total['rss_p95_mib'], 20)
        self.assertEqual(total['io_mib'], 200)
        self.assertEqual(common['slowest_5pct_count'], 0)
        self.assertEqual(heavy['slowest_5pct_count'], 10)
        self.assertEqual(heavy['private_calls'], 2)
        self.assertEqual(heavy['public_calls'], 1)
        self.assertEqual(heavy['excess_ms'], 700)
        self.assertEqual(common['excess_ms'], 2850)
        self.assertEqual(total['excess_cpu_s'], 7.1)
        self.assertEqual(total['excess_ms'], heavy['excess_ms'] + common['excess_ms'])

    def test_solo_does_not_invent_baseline(self):
        rows = [row(i) for i in range(200)]
        for r in rows:
            del r['vanilla']
        total, *_ = perf_costs.summarize(rows)
        self.assertIsNone(total['excess_ms'])
        self.assertIsNone(total['excess_cpu_s'])

    def test_faster_request_without_private_work_counts_in_total(self):
        rows = [row(i) for i in range(200)]
        rows[0]['unbound']['private_noise_chunk_calls'] = {}
        rows[0]['vanilla']['ns'] = 200_000_000
        total, empty, *_ = perf_costs.summarize(rows)
        self.assertEqual(empty['private_calls'], 0)
        self.assertEqual(empty['excess_ms'], -100)
        self.assertEqual(total['excess_ms'], 3380)

    def test_partial_mixed_or_duplicate_leaves_no_report(self):
        rows = [row(i) for i in range(200)]
        with self.assertRaises(ValueError):
            perf_costs.summarize(rows[:-1])
        with self.assertRaises(ValueError):
            perf_costs.summarize(rows[:-1] + [row(0)])
        del rows[-1]['vanilla']
        with self.assertRaises(ValueError):
            perf_costs.summarize(rows)

    def test_runs_use_original_order_and_strict_gap_before_rounding(self):
        rows = [row(i) for i in range(200)]
        # Exactly at the limit between two bursts. Split the second
        # burst across two work categories without breaking the total.
        rows[3]['unbound']['ns'] = 90_000_000
        rows[4]['unbound']['ns'] = 90_000_001
        rows[6]['unbound']['private_noise_chunk_calls'] = {'1,2': 1}
        total, common, heavy = perf_costs.summarize(rows)
        self.assertEqual(total['above_gap_count'], 9)
        self.assertEqual(total['longest_above_gap_run'], 6)
        self.assertEqual(common['longest_above_gap_run'], 1)
        self.assertEqual(heavy['longest_above_gap_run'], 3)
        self.assertEqual(heavy['above_gap_count'], 8)
        # Compare the two p95s, even when the slowest requests differ.
        self.assertEqual(total['p95_margin_ms'], 45)
        self.assertEqual(heavy['p95_margin_ms'], -10)

    def test_zero_overruns_and_solo_are_distinct(self):
        rows = [row(i) for i in range(200)]
        for r in rows:
            r['vanilla']['ns'] = 40_000_000
        total, *_ = perf_costs.summarize(rows)
        self.assertEqual(total['above_gap_count'], 0)
        self.assertEqual(total['longest_above_gap_run'], 0)
        for r in rows:
            del r['vanilla']
        solo, *_ = perf_costs.summarize(rows)
        for key in ('above_gap_count', 'longest_above_gap_run', 'p95_margin_ms'):
            self.assertIsNone(solo[key])

    def test_resource_room_includes_the_strict_rss_byte(self):
        pairs = [row(i) for i in range(200)]
        for pair in pairs:
            pair['vanilla']['resources'] = pair['unbound']['resources'].copy()
        # Equal bytes fail for RSS only. Use the separate p95s, never a
        # percentile of pairwise differences or a sum of group percentiles.
        pairs[0]['vanilla']['resources']['rss_bytes'] -= 1
        pairs[10]['vanilla']['resources']['cpu_ns'] += 7
        pairs[11]['vanilla']['resources']['io_bytes'] -= 3
        total, common, heavy = perf_costs.summarize(pairs)
        self.assertEqual(total['median_margin_ms'], 45)
        self.assertEqual(total['mean_margin_ms'], 42.25)
        self.assertEqual(total['cpu_margin_ns'], 7)
        self.assertEqual(total['io_margin_bytes'], -3)
        self.assertEqual(heavy['io_margin_bytes'], 0)
        self.assertEqual(heavy['cpu_margin_ns'], 0)
        self.assertEqual(total['rss_p95_margin_bytes'], -1)
        self.assertEqual(common['rss_p95_margin_bytes'], -1)
        for pair in pairs[10:]:
            pair['vanilla']['resources']['rss_bytes'] += 1
        total, common, heavy = perf_costs.summarize(pairs)
        self.assertEqual(total['rss_p95_margin_bytes'], 0)
        self.assertEqual(common['rss_p95_margin_bytes'], 0)
        self.assertEqual(heavy['rss_p95_margin_bytes'], -1)
        pairs[0]['unbound']['resources']['rss_bytes'] += 1
        total, common, heavy = perf_costs.summarize(pairs)
        self.assertEqual(total['rss_p95_margin_bytes'], 0)
        self.assertEqual(heavy['rss_p95_margin_bytes'], -2)
        for pair in pairs:
            del pair['vanilla']
        for group in perf_costs.summarize(pairs):
            for key in ('median_margin_ms', 'mean_margin_ms', 'cpu_margin_ns',
                        'io_margin_bytes', 'rss_p95_margin_bytes'):
                self.assertIsNone(group[key])

    def test_missing_or_invalid_counter_is_not_resource_headroom(self):
        for side in ('vanilla', 'unbound'):
            for key, bad in [('rss_bytes', 0), ('cpu_ns', False), ('io_bytes', -1), ('rss_bytes', 1.0)]:
                pairs = [row(i) for i in range(200)]
                pairs[139][side]['resources'][key] = bad
                with self.assertRaisesRegex(ValueError, side):
                    perf_costs.summarize(pairs)
            pairs = [row(i) for i in range(200)]
            del pairs[190][side]['resources']['io_bytes']
            with self.assertRaisesRegex(ValueError, side):
                perf_costs.summarize(pairs)
