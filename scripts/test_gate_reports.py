#!/usr/bin/env python3
"""Focused regression tests for GameTest evidence; no Minecraft process is launched."""
import contextlib
import gzip
import io
import json
import os
from pathlib import Path
import shlex
import tempfile
import unittest
import zipfile
from unittest.mock import call, patch

import checks
import coordinate_receipts
import gate
import gen_perf
import memory_reserve
import reopen_nonzero
import run_d35
import run_gametest


def xml(*names):
    return '<testsuite>' + ''.join(f'<testcase name="fixture.{n}"/>' for n in names) + '</testsuite>'


class GateReportTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.root = Path(self.tmp.name)
        self.reports = self.root / 'invocation' / 'reports'
        self.reports.mkdir(parents=True)
        shared = self.root / 'build' / 'gametest'
        shared.mkdir(parents=True)
        (shared / 'junit.xml').write_text(xml('filteredNoOp'))

    def check(self, names, **environment):
        with patch.object(checks, 'ROOT', str(self.root)), patch.dict(os.environ, environment, clear=True):
            with contextlib.redirect_stdout(io.StringIO()):
                return checks.gametest_passed(names)

    def test_registered_patch_xml_alone_is_insufficient(self):
        name = 'genRegisteredExtensionPatchFull'
        for filename in ('GAMETEST_JUNIT_WRITE.xml', 'GAMETEST_JUNIT.xml'):
            (self.reports / filename).write_text(xml(name))
        self.assertEqual(checks.FAIL, self.check([name], UNBOUND_GAMETEST_REPORTS=str(self.reports)))

    def test_registered_patch_two_lifetimes(self):
        import extension_replay as replay
        runtime = self.root / 'runtime'
        runtime.mkdir()
        world = runtime / 'world'
        name = replay.METHOD
        for mode in ('complete', 'stale', 'missing', 'mutated', 'both', 'only_write', 'only_verify', 'duplicate'):
            with self.subTest(mode=mode):
                reports = self.root / mode
                archive = reports / replay.ARCHIVE
                if mode == 'stale':
                    archive.mkdir(parents=True)
                def launch(phase, only):
                    world.mkdir(exist_ok=True)
                    names = [name, name] if mode == 'duplicate' else [name]
                    if mode.startswith('only_') and mode != 'only_' + phase:
                        names = ['other']
                    (runtime / 'junit.xml').write_text(xml(*names))
                    if phase == 'write':
                        for item in replay.FILES:
                            if mode != 'missing' or item != 'extension-fire.txt':
                                (world / item).write_text(item)
                    elif mode in ('mutated', 'both'):
                        (world / 'extension-fire.txt').write_text('changed')
                        if mode == 'both':
                            (archive / 'extension-fire.txt').write_text('changed')
                    return 0, set()
                env = {'UNBOUND_GAMETEST_REPORTS': str(reports)}
                with patch.object(run_gametest, 'RUN', str(runtime)), patch.dict(os.environ, env, clear=True), \
                        patch.object(run_gametest, 'gradle', side_effect=launch) as gradle, \
                        patch.object(replay, 'validate') as validate, contextlib.redirect_stdout(io.StringIO()):
                    self.assertEqual(0 if mode == 'complete' else 1, run_gametest.main([]))
                    if mode == 'stale':
                        gradle.assert_not_called()
                    if mode != 'complete':
                        self.assertFalse((archive / 'verified.json').exists())
                        continue
                    self.assertEqual(12, len(replay.FILES))
                    self.assertEqual(checks.PASS, self.check([name], **env))
                    self.assertTrue(validate.called)
                    for path in [reports / 'GAMETEST_JUNIT_WRITE.xml', reports / 'GAMETEST_JUNIT.xml',
                                 *(archive / item for item in replay.FILES)]:
                        original = path.read_bytes()
                        path.write_bytes(original + b' ')
                        self.assertEqual(checks.FAIL, self.check([name], **env))
                        path.write_bytes(original)
                    (archive / 'verified.json').unlink()
                    self.assertEqual(checks.FAIL, self.check([name], **env))

    def test_portal_gate_requires_both_decimal_directions(self):
        command = next(cmd for cid, _, cmd in gate.gate_defs.PHASES[5] if cid == 'P5.4')
        self.assertIn('&& python3 scripts/checks.py junit-methods dev.kyoki.unbound.spatial.PortalScalingTest'
                      ' orderedNetherDivisionSharesEndpointsAndMatchesIndependentLongDivision'
                      ' orderedOverworldProductReusesDigitBoundariesAndPreservesBothSigns', command)
        self.assertIn('&& python3 scripts/checks.py junit-methods dev.kyoki.unbound.spatial.ExactDecimalTest'
                      ' orderedDivisionPreservesCanonicalBytesAcrossGapsAndStableRemainders'
                      ' reverseProductsMatchSignedBytesAcrossCarryAndBorrowGaps', command)

    def test_portal_gate_requires_compact_grid_consumers(self):
        command = next(cmd for cid, _, cmd in gate.gate_defs.PHASES[5] if cid == 'P5.4')
        self.assertIn('&& python3 scripts/checks.py junit-methods dev.kyoki.unbound.spatial.DecimalPowerTest'
                      ' binaryGridStepsMatchExpandedFloorsAndCanonicalTerms'
                      ' compactSectorEighthsStayWithinAllocationBudget', command)
        self.assertIn(' sparseEighthsCrossTheCompactSectorFoldWithExactOwners'
                      ' localRemaindersEnterTheFractionScanWithoutWholeDivision',
                      command.split('spatial.PortalScalingTest ', 1)[1].split(' &&')[0])

    def test_portal_gate_requires_native_preload(self):
        command = next(cmd for cid, _, cmd in gate.gate_defs.PHASES[5] if cid == 'P5.4')
        self.assertIn('portalSearchPreload', command.split('gametest-passed ')[1].split())

    def test_checker_reads_only_explicit_archive_after_shared_report_changes(self):
        (self.reports / 'verify.xml').write_text(xml('actuallyRan'))
        self.assertEqual(0, self.check(['actuallyRan'], UNBOUND_GAMETEST_REPORTS=str(self.reports)))
        self.assertEqual(3, self.check(['filteredNoOp'], UNBOUND_GAMETEST_REPORTS=str(self.reports)))

    def test_low_memory_gameplay_isolated_with_same_world_and_filtered_reports(self):
        import sys
        gradle = self.root / 'gradlew'
        gradle.write_text("""#!/usr/bin/env python3
from pathlib import Path
import sys, json
props = dict(a[2:].split('=',1) for a in sys.argv if a.startswith('-P'))
runtime = Path(props['unboundPerfRunDir']).resolve()
runtime.mkdir(exist_ok=True)
Path(props['unboundPerfLaunchFile']).write_text(json.dumps(dict(
    format=1,main_class='net.fabricmc.devlaunchinjector.Main',working_dir=str(runtime),
    jvm_args=['-Xmx3g'],classpath=[],executable='java',args=[])))
""")
        gradle.chmod(0o700)
        def launch(path):
            plan = gen_perf.freeze_java_launch(path)
            self.assertIn('-Xmx3g', plan['command'])
            self.assertIn('-XX:+UseG1GC', plan['command'])
            runtime = Path(plan['working_dir'])
            self.assertEqual(self.reports.with_name('reports-launch') / 'runtime', runtime)
            phase = 'verify' if (runtime / 'written').exists() else 'write'
            plan['command'] = [sys.executable, '-c',
                f"from pathlib import Path; Path('written').touch(); print('UNBOUND_GAME_TEST_SKIPPED:filteredNoOp'); "
                f"Path('junit.xml').write_text({xml(phase, 'filteredNoOp')!r})", '-Xmx3g']
            return plan
        # This fixture exports the ordinary 3 GiB plan, even in a compact GameTest shell.
        with patch.object(run_gametest, 'ROOT', str(self.root)), patch.dict(os.environ, {
                'UNBOUND_GAMETEST_REPORTS':str(self.reports), 'UNBOUND_PARITY_LOW_MEMORY':'1'}, clear=True), \
                patch.object(run_gametest, 'freeze_java_launch', side_effect=launch), \
                patch.object(run_gametest, 'require_memory_reserve') as reserve, contextlib.redirect_stdout(io.StringIO()):
            self.assertEqual(0, run_gametest.main(['--only', 'write,verify']))
            self.assertTrue(reserve.called)
        for suffix, phase in [('_WRITE', 'write'), ('', 'verify')]:
            report = (self.reports / f'GAMETEST_JUNIT{suffix}.xml').read_text()
            self.assertIn(f'fixture.{phase}', report)
            self.assertNotIn('filteredNoOp', report)
        self.assertEqual(3, self.check(['filteredNoOp'], UNBOUND_GAMETEST_REPORTS=str(self.reports)))

    def test_standalone_rejects_worker_oom_after_passing_xml_and_zero_exit(self):
        import sys
        runtime = self.reports.with_name('reports-launch') / 'runtime'
        plan = dict(working_dir=str(runtime), command=[sys.executable, '-c',
            f"from pathlib import Path; Path('junit.xml').write_text({xml('actuallyRan')!r}); "
            "print('UNBOUND_GAME_TEST_SKIPPED:filteredNoOp'); print('All required tests passed'); "
            "print('java.lang.OutOfMemoryError: Java heap space')", '-Xmx3g'])
        with patch.dict(os.environ, {'UNBOUND_PARITY_LOW_MEMORY':'1',
                                     'UNBOUND_GAMETEST_REPORTS':str(self.reports)}, clear=True), \
                patch.object(run_gametest, 'ROOT', str(self.root)), \
                patch.object(run_gametest, 'freeze_java_launch', return_value=plan), \
                patch.object(run_gametest, 'require_memory_reserve'), \
                patch.object(run_gametest.subprocess, 'run') as export, contextlib.redirect_stdout(io.StringIO()):
            export.return_value.returncode = 0
            self.assertEqual(1, run_gametest.main(['--only', 'actuallyRan']))
            self.assertEqual(1, export.call_count)
        self.assertIn('java.lang.OutOfMemoryError', (runtime.parent / 'write-console.log').read_text())
        self.assertFalse((runtime.parent / 'verify-console.log').exists())

    def test_gradle_rejects_worker_failures_while_retaining_filter_evidence(self):
        gradle = self.root / 'gradlew'
        for failure in ('Caused by: java.lang.OutOfMemoryError: Java heap space',
                        'Caught exception in thread Thread[IO-Worker-9,5,main]',
                        'Exception in thread "Worker-Main-4" java.lang.IllegalStateException'):
            gradle.write_text(f"#!/bin/sh\necho '{failure}' >&2\n"
                              "echo UNBOUND_GAME_TEST_SKIPPED:filteredNoOp\necho 'BUILD SUCCESSFUL'\n")
            gradle.chmod(0o700)
            with self.subTest(failure=failure), patch.object(run_gametest, 'ROOT', str(self.root)), \
                    patch.dict(os.environ, {}, clear=True), contextlib.redirect_stdout(io.StringIO()):
                self.assertEqual((1, {'filteredNoOp'}), run_gametest.gradle('single', 'actuallyRan'))

    def test_low_memory_gameplay_fails_closed_on_export_or_reserve_failure(self):
        with patch.object(run_gametest, 'ROOT', str(self.root)), patch.dict(os.environ, {'UNBOUND_PARITY_LOW_MEMORY':'1'}), \
                patch.object(run_gametest.subprocess, 'run') as export, \
                patch.object(run_gametest, 'require_memory_reserve') as reserve, \
                patch.object(run_gametest.subprocess, 'Popen') as start, contextlib.redirect_stdout(io.StringIO()):
            export.return_value.returncode = 2
            for name in ('export', 'reserve'):
                runtime = self.reports / name
                if name == 'reserve':
                    reserve.side_effect = RuntimeError('reserve')
                status, _ = run_gametest.gradle('single', 'example', runtime=runtime, report=runtime/'out.xml')
                self.assertNotEqual(0, status)
            self.assertTrue(reserve.called)
            start.assert_not_called()

    def test_compact_gameplay_heap_is_opt_in_and_recorded_separately(self):
        command = ['java', '-Xmx3g', '-Dfabric-api.gametest', '-Dunbound.test.phase=verify',
                   '-Dunbound.test.only=A,B', '-Dfabric-api.gametest.report-file=out.xml', 'Main']
        def compact(args):
            return run_gametest.gameplay_command(args, phase='verify', only='A,B', report=Path('out.xml'))
        with patch.dict(os.environ, {}, clear=True):
            self.assertEqual(command, compact(command))
            os.environ['UNBOUND_COMPACT_GAMETEST'] = '1'
            with self.assertRaises(ValueError):
                compact(command)
            os.environ['UNBOUND_PARITY_LOW_MEMORY'] = '1'
            result = compact(command)
            self.assertEqual(['java', '-Xmx1920m', *command[2:]], result)
            self.assertEqual('-Xmx3g', command[1])
            for invalid in [command + ['-Xmx5g'], ['java', 'Main'], ['java', '-Xmx3g', 'Main'],
                            command[:2] + command[3:], command[:3] + command[4:],
                            command[:4] + command[5:], command[:5] + command[6:]]:
                with self.assertRaises(ValueError):
                    compact(invalid)
            for heap in ('0', '384', '1024', '1536m', '2048'):
                os.environ['UNBOUND_GAMETEST_HEAP_MIB'] = heap
                with self.assertRaises(ValueError):
                    compact(command)

    def test_smaller_actual_game_heap_keeps_the_nonheap_allowance(self):
        for heap in (512, 640, 768, 896, 1280, 1536):
            with self.subTest(heap=heap):
                self.check_compact_launch('example', 'verify', heap=heap)

    def test_bounded_native_profile_requires_real_limits_and_isolated_512_heap(self):
        self.check_compact_launch('example', 'verify', heap=512, bounded=True)
        self.check_compact_launch('example', 'write', heap=640, bounded=True, valid=False)
        for option in ('-XX:MaxDirectMemorySize=512m', '-XX:MaxMetaspaceSize=1g',
                       '-XX:ReservedCodeCacheSize=256m', '-Dunbound.perf.side=vanilla'):
            self.check_compact_launch('example', 'verify', [option], heap=512, bounded=True, valid=False)
        with patch.dict(os.environ, {'UNBOUND_GAMETEST_NATIVE_LIMITS':'1'}, clear=True):
            with self.assertRaises(ValueError):
                run_gametest.gameplay_heap_mib()

    def test_larger_isolated_replay_requires_matching_heap_and_native_caps(self):
        for phase in ('write', 'verify'):
            self.check_compact_launch('logicalSignedBoundaryTravel', phase, heap=896, bounded=896)
        for heap in (512, 640, 768, 1280):
            self.check_compact_launch('example', 'write', heap=heap, bounded=896, valid=False)
        self.check_compact_launch('example', 'write', heap=896, bounded=True, valid=False)
        for option in ('-XX:MaxDirectMemorySize=256m', '-XX:MaxMetaspaceSize=384m',
                       '-XX:ReservedCodeCacheSize=128m', '-Dunbound.perf.side=vanilla'):
            self.check_compact_launch('example', 'verify', [option], heap=896, bounded=896, valid=False)

    def test_tight_native_pools_require_an_isolated_768_heap(self):
        for phase in ('write', 'verify'):
            self.check_compact_launch('logicalSignedBoundaryTravel', phase, heap=768, bounded=768)
        for heap in (512, 640, 896, 1280):
            self.check_compact_launch('example', 'write', heap=heap, bounded=768, valid=False)
        for option in ('-XX:MaxDirectMemorySize=128m', '-XX:MaxMetaspaceSize=256m',
                       '-XX:ReservedCodeCacheSize=96m', '-Dunbound.perf.side=vanilla'):
            self.check_compact_launch('example', 'verify', [option], heap=768, bounded=768, valid=False)

    def test_tight_512_pools_are_explicit_and_only_for_isolated_gameplay(self):
        for phase in ('write', 'verify'):
            self.check_compact_launch('logicalSignedBoundaryTravel', phase, heap=512, bounded='512-tight')
        for heap in (640, 768, 896, 1280, 1536, 1920):
            self.check_compact_launch('example', 'write', heap=heap, bounded='512-tight', valid=False)
        for option in ('-XX:MaxDirectMemorySize=64m', '-XX:MaxMetaspaceSize=192m',
                       '-XX:ReservedCodeCacheSize=96m', '-Dunbound.perf.side=vanilla'):
            self.check_compact_launch('example', 'verify', [option], heap=512, bounded='512-tight', valid=False)

    def test_reduced_metadata_pool_for_full_travel_replay(self):
        for phase in ('write', 'verify'):
            self.check_compact_launch('logicalSignedBoundaryTravel', phase, heap=896, bounded='896-tight')
        self.check_compact_launch('example', 'write', heap=768, bounded='896-tight', valid=False)
        for option in ('-XX:MaxDirectMemorySize=128m', '-XX:MaxMetaspaceSize=192m',
                       '-XX:ReservedCodeCacheSize=96m', '-Dunbound.perf.side=vanilla'):
            self.check_compact_launch('example', 'verify', [option], heap=896, bounded='896-tight', valid=False)

    def test_compact_d35_preserves_each_lifetime_selector_and_admission(self):
        launches = []
        for name, phases in run_d35.CASES.items():
            for phase in phases:
                with self.subTest(name=name, phase=phase):
                    self.check_compact_launch(name, phase)
                    launches.append((name, phase))
        self.assertEqual(9, len(launches))

    def check_compact_launch(self, name, phase, extra=(), valid=True, heap=640, bounded=False):
        directory = Path(tempfile.mkdtemp(dir=self.root))
        runtime = directory / 'runtime'
        report = directory / f'{phase}-raw.xml'
        cmd = ['java', '-Xmx3g', '-Dfabric-api.gametest', f'-Dunbound.test.phase={phase}',
               f'-Dunbound.test.only={name}', f'-Dfabric-api.gametest.report-file={report}', *extra, 'Main']
        with patch.dict(os.environ, {'UNBOUND_COMPACT_GAMETEST':'1', 'UNBOUND_PARITY_LOW_MEMORY':'1',
                'UNBOUND_GAMETEST_HEAP_MIB':str(heap), 'UNBOUND_GAMETEST_NATIVE_LIMITS':str(int(bounded) if isinstance(bounded, bool) else bounded)}, clear=True), \
                patch.object(run_gametest, 'freeze_java_launch', return_value={
                    'working_dir':str(runtime), 'command':cmd, 'exporter_pid':43}), \
                patch.object(run_gametest, 'wait_exporter') as wait, \
                patch.object(run_gametest, 'require_memory_reserve') as reserve, \
                patch.object(run_gametest.subprocess, 'run') as export, \
                patch.object(run_gametest.subprocess, 'Popen') as start, \
                patch.object(run_gametest, 'ROOT', str(self.root)), contextlib.redirect_stdout(io.StringIO()):
            export.return_value.returncode = 0
            start.return_value.poll.return_value = start.return_value.returncode = 0
            status, _ = run_gametest.gradle(phase, name, runtime=runtime, report=report)
            if not valid:
                self.assertNotEqual(0, status)
                start.assert_not_called()
                self.assertFalse((directory / f'{phase}-gameplay-command.json').exists())
                return
            self.assertEqual(0, status)
            wait.assert_called_once_with(43)
            budget = heap + {False: 1280, True: 1024, 896: 1024, 768: 864,
                             '896-tight': 800, '512-tight': 768}[bounded]
            self.assertEqual([call(budget), call(budget)], reserve.call_args_list)
            self.assertEqual('-Xmx3g', cmd[1])
            limits = ['-XX:MaxDirectMemorySize=128m', '-XX:MaxMetaspaceSize=256m',
                      '-XX:ReservedCodeCacheSize=96m'] if bounded else []
            if bounded == 768:
                limits = ['-XX:MaxDirectMemorySize=64m', '-XX:MaxMetaspaceSize=192m',
                          '-XX:ReservedCodeCacheSize=64m']
            if bounded == '896-tight':
                limits = ['-XX:MaxDirectMemorySize=64m', '-XX:MaxMetaspaceSize=128m',
                          '-XX:ReservedCodeCacheSize=64m']
            if bounded == '512-tight':
                limits = ['-XX:MaxDirectMemorySize=32m', '-XX:MaxMetaspaceSize=128m',
                          '-XX:ReservedCodeCacheSize=64m']
            expected = ['java', *limits, f'-Xmx{heap}m', *cmd[2:]]
            self.assertEqual(expected, start.call_args.args[0])
            self.assertEqual(expected, json.loads((directory / f'{phase}-gameplay-command.json').read_text()))

    def test_compact_launch_rejects_conflicting_exports_and_benchmarks(self):
        for arg in ('-Dunbound.test.phase=write', '-Dunbound.test.only=other',
                    '-Dfabric-api.gametest.report-file=other', '-Dunbound.perf.side=vanilla',
                    '-Dunbound.perf.nativeControl=true'):
            with self.subTest(arg=arg):
                self.check_compact_launch('logicalPortalWalkingAtGoogolplex', 'verify', [arg], valid=False)
        for name in ('', 'first,second'):
            self.check_compact_launch(name, 'single', valid=False)

    def test_direct_d35_cannot_fall_back_to_an_unbudgeted_gradle_launch(self):
        for isolated in (False, True):
            with self.subTest(isolated=isolated), patch.dict(os.environ, {
                    'UNBOUND_COMPACT_GAMETEST':'1', 'UNBOUND_GAMETEST_HEAP_MIB':'640',
                    'UNBOUND_PARITY_LOW_MEMORY':str(int(isolated))}, clear=True), \
                    patch.object(run_gametest, 'ROOT', str(self.root)), \
                    patch.object(run_gametest, 'require_memory_reserve', side_effect=RuntimeError('reserve')) as reserve, \
                    patch.object(run_gametest.subprocess, 'run') as export, \
                    patch.object(run_gametest.subprocess, 'Popen') as start, contextlib.redirect_stdout(io.StringIO()):
                status, _ = run_gametest.gradle('single', 'logicalPortalWalkingAtSignedDistances',
                    runtime=self.reports / 'runtime', report=self.reports / 'single.xml')
                self.assertNotEqual(0, status)
                if isolated:
                    reserve.assert_called_once_with(640 + 1280)
                export.assert_not_called()
                start.assert_not_called()

    def test_d35_stops_remaining_cases_after_memory_abort(self):
        for budget, expected in (('512', 1792), ('640', 1920), (None, 4352)):
            env = {'UNBOUND_PARITY_LOW_MEMORY':'1'}
            if budget:
                env.update(UNBOUND_COMPACT_GAMETEST='1', UNBOUND_GAMETEST_HEAP_MIB=budget)
            with self.subTest(heap=budget), patch.dict(os.environ, env, clear=True), \
                    patch.object(run_d35, 'ROOT', str(self.root)), patch.object(run_gametest, 'ROOT', str(self.root)), \
                    patch.object(run_gametest, 'require_memory_reserve',
                                 side_effect=memory_reserve.ReserveError('reserve')) as reserve, \
                    patch.object(run_gametest.subprocess, 'run') as export, contextlib.redirect_stdout(io.StringIO()):
                self.assertEqual(125, run_d35.main())
                reserve.assert_called_once_with(expected)
                export.assert_not_called()

    def test_compact_gameplay_waits_for_the_exporter_before_admission(self):
        import subprocess
        import sys
        with subprocess.Popen([sys.executable, '-c', 'import time;time.sleep(.15)']) as child:
            run_gametest.wait_exporter(child.pid)
            self.assertEqual(child.poll(), 0)
        run_gametest.wait_exporter(child.pid)
        with self.assertRaises(ValueError):
            run_gametest.wait_exporter(None)

    def test_standalone_memory_abort_reaps_the_game_and_rejects_its_report(self):
        runtime = self.reports / 'runtime'
        plan = {'command': ['java', '-Xmx3g'], 'working_dir': str(runtime)}
        with patch.object(run_gametest, 'ROOT', str(self.root)), patch.dict(os.environ, {'UNBOUND_PARITY_LOW_MEMORY':'1'}, clear=True), \
                patch.object(run_gametest.subprocess, 'run') as export, \
                patch.object(run_gametest, 'freeze_java_launch', return_value=plan), \
                patch.object(run_gametest, 'require_memory_reserve', side_effect=[None, None, RuntimeError('reserve')]), \
                patch.object(run_gametest.subprocess, 'Popen') as start, contextlib.redirect_stdout(io.StringIO()):
            export.return_value.returncode = 0
            start.return_value.poll.return_value = None
            status, _ = run_gametest.gradle('single', 'example', runtime=runtime, report=runtime/'out.xml')
            self.assertNotEqual(0, status)
            start.return_value.terminate.assert_called_once()
            start.return_value.wait.assert_called_once()

    def test_checker_rejects_implicit_shared_report(self):
        self.assertEqual(1, self.check(['filteredNoOp']))

    def test_failed_invocation_cannot_reuse_a_passing_archive(self):
        (self.reports / 'verify.xml').write_text(xml('actuallyRan'))
        self.assertEqual(1, self.check(['actuallyRan'], UNBOUND_GAMETEST_REPORTS=str(self.reports),
                                      UNBOUND_GAMETEST_RUN_STATUS='FAIL'))

    def test_archiving_removes_filtered_no_op_completions(self):
        source = self.root / 'junit.xml'
        destination = self.reports / 'verify.xml'
        source.write_text(xml('actuallyRan', 'filteredNoOp'))
        self.assertTrue(run_gametest.archive_report(source, destination, {'filteredNoOp'}))
        contents = destination.read_text()
        self.assertIn('actuallyRan', contents)
        self.assertNotIn('filteredNoOp', contents)

    def test_archiving_rejects_empty_or_malformed_reports(self):
        source = self.root / 'junit.xml'
        destination = self.reports / 'verify.xml'
        for contents in ('<bad', xml('filteredNoOp')):
            source.write_text(contents)
            with contextlib.redirect_stdout(io.StringIO()):
                self.assertFalse(run_gametest.archive_report(source, destination, {'filteredNoOp'}))
            self.assertFalse(destination.exists())

    def test_missing_second_lifetime_report_cannot_reuse_first_lifetime_xml(self):
        run = self.root / 'build' / 'gametest'

        def fake_gradle(phase, only):
            if phase == 'write':
                (run / 'junit.xml').write_text(xml('actuallyRan'))
            return 0, set()

        with patch.object(run_gametest, 'RUN', str(run)), patch.object(run_gametest, 'gradle', side_effect=fake_gradle):
            with patch.dict(os.environ, {'UNBOUND_GAMETEST_REPORTS': str(self.reports)}, clear=True):
                with contextlib.redirect_stdout(io.StringIO()):
                    self.assertEqual(1, run_gametest.main(['--only', 'actuallyRan']))
        self.assertTrue((self.reports / 'GAMETEST_JUNIT_WRITE.xml').exists())
        self.assertFalse((self.reports / 'GAMETEST_JUNIT.xml').exists())

    def test_world_removal_failure_prevents_both_server_lifetimes(self):
        run = self.root / 'build' / 'gametest'
        world = run / 'world'
        world.mkdir()
        (world / 'old-chunk').write_text('previous generation evidence')
        for failure in (PermissionError('world removal denied'), None):
            with self.subTest(failure=failure), patch.object(run_gametest, 'RUN', str(run)):
                with patch.dict(os.environ, {'UNBOUND_GAMETEST_REPORTS': str(self.reports)}, clear=True):
                    with patch.object(run_gametest.shutil, 'rmtree', side_effect=failure), patch.object(run_gametest, 'gradle', return_value=(0, set())) as launch:
                        with contextlib.redirect_stdout(io.StringIO()):
                            self.assertEqual(1, run_gametest.main(['--only', 'actuallyRan']))
                        launch.assert_not_called()
                self.assertEqual('previous generation evidence', (world / 'old-chunk').read_text())

    def test_reopen_driver_cannot_reuse_the_write_report_for_verify(self):
        run = self.root / 'build' / 'gametest'

        def fake_gradle(phase):
            if phase == 'write':
                (run / 'junit.xml').write_text(xml('reopenNonzero'))
            return 0

        with patch.object(reopen_nonzero, 'RUN', str(run)), patch.object(reopen_nonzero, 'gradle', side_effect=fake_gradle):
            with contextlib.redirect_stdout(io.StringIO()):
                self.assertEqual(1, reopen_nonzero.main())

    def test_only_selects_named_methods_for_the_prerequisite(self):
        calls = []

        def fake_run(cid, cmd, logdir, env=None):
            calls.append((cid, cmd, dict(env or {})))
            return gate.PASS, None

        chosen = [('P3.2', 'round trip', 'python3 scripts/checks.py gametest-passed rebaseRoundTripChecksum')]
        with patch.object(gate, 'run_check', side_effect=fake_run), contextlib.redirect_stdout(io.StringIO()):
            gate.evaluate(chosen, str(self.root / 'logs'), extra_pre=True)
        self.assertIn('--only rebaseRoundTripChecksum', calls[0][1])
        self.assertTrue(calls[1][2].get('UNBOUND_GAMETEST_REPORTS'))
        self.assertEqual('PASS', calls[1][2].get('UNBOUND_GAMETEST_RUN_STATUS'))

    def test_count_only_check_uses_boot_smoke_instead_of_full_suite(self):
        calls = []

        def fake_run(cid, cmd, logdir, env=None):
            calls.append(cmd)
            return gate.PASS, None

        chosen = [('P0.3', 'boot', 'python3 scripts/checks.py gametest-count --min 1')]
        with patch.object(gate, 'run_check', side_effect=fake_run), contextlib.redirect_stdout(io.StringIO()):
            gate.evaluate(chosen, str(self.root / 'logs'), extra_pre=True)
        self.assertIn('--only serverBootsAndRunsTests', calls[0])

    def test_archiving_requires_each_restart_case_in_each_lifetime(self):
        source = self.root / 'junit.xml'
        source.write_text(xml('serverBootsAndRunsTests', 'logicalCompactCoordinateFull'))
        for skipped, expected in [({'logicalCompactCoordinateFull'}, False), (set(), True)]:
            with contextlib.redirect_stdout(io.StringIO()):
                self.assertEqual(expected, run_gametest.archive_report(
                    source, self.reports / 'verify.xml', skipped, required=['logicalCompactCoordinateFull']))

    def test_signed_boundary_walk_needs_both_lifetimes(self):
        self.check_dimension_lifetimes(self.root / 'build' / 'gametest', 'logicalSignedBoundaryTravel')

    def signed_writer(self, runtime):
        crossing = runtime / 'world/dimensions/unbound_test/crossing'
        crossing.mkdir(parents=True)
        for index in range(8):
            rows = [f'Crossing{index}']
            for i, (key, priority) in enumerate(zip(
                    (-4091, -274877906938, 274877902855, 8, -4087, -274877906934, 274877902859, 12),
                    ['NORMAL'] * 4 + ['EXTREMELY_LOW', 'HIGH', 'EXTREMELY_HIGH', 'LOW'])):
                rows.append(f'{key} {10000000 + index} {priority} {index * 12 + i}')
            (crossing / f'Crossing{index}.ticks').write_text('\n'.join(rows) + '\n')
        for name, payload in coordinate_receipts.expected_signed().items():
            (crossing / name).write_bytes(payload)
        return crossing

    def signed_reader(self, runtime):
        path = runtime / 'world/dimensions/unbound_test/crossing'
        for index in range(8):
            (path / f'Crossing{index}.reopened-ticks').write_bytes((path / f'Crossing{index}.ticks').read_bytes())

    def test_unfiltered_signed_capture_requires_both_servers(self):
        name = coordinate_receipts.SIGNED
        for mode in ('both', 'write', 'verify', 'duplicate'):
            with self.subTest(mode=mode):
                runtime = self.root / f'runtime-{mode}'
                runtime.mkdir()
                reports = self.root / f'reports-{mode}'
                def launch(phase, only):
                    self.assertIsNone(only)
                    executed = mode in ('both', 'duplicate', phase)
                    cases = [name] * (2 if mode == 'duplicate' else 1) if executed else []
                    (runtime / 'junit.xml').write_text(xml('other', *cases))
                    if phase == 'write' and executed:
                        self.signed_writer(runtime)
                    if phase == 'verify' and mode in ('both', 'duplicate'):
                        self.signed_reader(runtime)
                    return 0, set()
                with patch.object(run_gametest, 'RUN', str(runtime)), patch.object(run_gametest, 'gradle', side_effect=launch), \
                        patch.dict(os.environ, {'UNBOUND_GAMETEST_REPORTS': str(reports)}, clear=True), \
                        contextlib.redirect_stdout(io.StringIO()):
                    self.assertEqual(0 if mode == 'both' else 1, run_gametest.main([]))
                    if mode == 'both':
                        self.assertEqual(checks.PASS, checks.gametest_passed([name]))

    def test_signed_tick_records_reject_missing_stale_and_mutated_queues(self):
        runtime = self.root / 'tick-fixture'
        runtime.mkdir()
        method = 'logicalSignedBoundaryTravel'
        def launch(phase, only):
            (runtime / 'junit.xml').write_text(xml(method))
            if phase == 'write':
                self.signed_writer(runtime)
            else:
                self.signed_reader(runtime)
            return 0, set()

        with patch.object(run_gametest, 'RUN', str(runtime)), patch.object(run_gametest, 'gradle', side_effect=launch), \
                patch.dict(os.environ, {'UNBOUND_GAMETEST_REPORTS': str(self.reports)}, clear=True), \
                contextlib.redirect_stdout(io.StringIO()):
            self.assertEqual(0, run_gametest.main(['--only', method]))
            self.assertEqual(checks.PASS, checks.gametest_passed([method]))
            writer = self.reports / 'Crossing0.ticks'
            reader = self.reports / 'Crossing0.reopened-ticks'
            self.assertTrue(writer.is_file() and reader.is_file())
            text = writer.read_text()
            reader.unlink()
            self.assertEqual(checks.FAIL, checks.gametest_passed([method]))
            reader.write_text(text.replace('10000000', '10000001'))
            self.assertEqual(checks.FAIL, checks.gametest_passed([method]))
            for bad in (text.replace('EXTREMELY_LOW', 'NORMAL'), text.replace('HIGH 5', 'HIGH 4'),
                        text.replace('10000000', '10000001', 1), text.replace('-4091', '8'),
                        text.replace('Crossing0', 'Crossing1'), text.split('-4087')[0]):
                writer.write_text(bad)
                reader.write_text(bad)
                self.assertEqual(checks.FAIL, checks.gametest_passed([method]))

    def test_signed_writer_copies_are_frozen_before_the_reader(self):
        runtime = self.root / 'build/gametest'
        method = 'logicalSignedBoundaryTravel'
        def launch(phase, only):
            (runtime / 'junit.xml').write_text(xml(method))
            if phase == 'write':
                self.signed_writer(runtime)
            else:
                self.assertTrue((self.reports / 'Crossing7.nether').is_file())
                self.signed_reader(runtime)
            return 0, set()

        with patch.object(run_gametest, 'RUN', str(runtime)), patch.object(run_gametest, 'gradle', side_effect=launch), \
                patch.dict(os.environ, {'UNBOUND_GAMETEST_REPORTS': str(self.reports)}, clear=True), \
                contextlib.redirect_stdout(io.StringIO()):
            self.assertEqual(0, run_gametest.main(['--only', method]))
            self.assertEqual(checks.PASS, checks.gametest_passed([method]))
            target = self.reports / 'Crossing7.nether'
            text = target.read_text()
            for bad in [text[:-1], text.replace('unbound:the_nether', 'unbound_test:crossing'),
                        text.replace(text.splitlines()[2], '"81"'), (self.reports / 'Crossing6.nether').read_text()]:
                target.write_text(bad)
                self.assertEqual(checks.FAIL, checks.gametest_passed([method]))
            target.unlink()
            self.assertEqual(checks.FAIL, checks.gametest_passed([method]))
            target.write_text(text)
            (self.reports / 'GAMETEST_JUNIT_WRITE.xml').unlink()
            self.assertEqual(checks.FAIL, checks.gametest_passed([method]))

    def test_signed_receipt_missing_or_replaced_by_reader_fails(self):
        method = 'logicalSignedBoundaryTravel'
        for defect in ('missing', 'replaced', 'stale', 'early-ticks', 'changed-ticks'):
            runtime = self.root / defect
            runtime.mkdir()
            reports = self.reports / defect
            reports.mkdir()
            if defect == 'stale':
                (reports / 'Crossing3.coordinates').write_text('previous run')
            def launch(phase, only):
                (runtime / 'junit.xml').write_text(xml(method))
                if phase == 'write':
                    path = self.signed_writer(runtime)
                    if defect == 'missing':
                        (path / 'Crossing0.nether').unlink()
                    if defect == 'early-ticks':
                        self.signed_reader(runtime)
                elif defect == 'changed-ticks':
                    path = runtime / 'world/dimensions/unbound_test/crossing/Crossing0.ticks'
                    path.write_text(path.read_text().replace('10000000', '10000001'))
                    self.signed_reader(runtime)
                elif defect != 'early-ticks':
                    self.signed_reader(runtime)
                    path = runtime / 'world/dimensions/unbound_test/crossing/Crossing0.coordinates'
                    path.write_text(path.read_text().replace('.25"', '.75"'))
                return 0, set()

            with self.subTest(defect=defect), patch.object(run_gametest, 'RUN', str(runtime)), \
                    patch.object(run_gametest, 'gradle', side_effect=launch), \
                    patch.dict(os.environ, {'UNBOUND_GAMETEST_REPORTS': str(reports)}, clear=True), \
                    contextlib.redirect_stdout(io.StringIO()):
                self.assertEqual(1, run_gametest.main(['--only', method]))

    def test_automatic_dimensions_require_both_actual_server_lifetimes(self):
        run = self.root / 'build' / 'gametest'
        for name in ('logicalAutomaticNoiseFull', 'logicalAutomaticParentFull', 'logicalAutomaticShortFull', 'logicalCheckerboardFull', 'logicalTaggedCheckerboardFull', 'logicalAutomaticFlatFull'):
            self.check_dimension_lifetimes(run, name)

    def check_dimension_lifetimes(self, run, name):
        for missing in ('write', 'verify', None):
            def launch(phase, only):
                self.assertEqual(only, name)
                (run / 'junit.xml').write_text(xml('serverBootsAndRunsTests', name))
                if phase == 'write' and name == 'logicalSignedBoundaryTravel':
                    self.signed_writer(run)
                if phase == 'verify' and name == 'logicalSignedBoundaryTravel':
                    self.signed_reader(run)
                return 0, {name} if missing == phase else set()

            reports = self.reports / name / str(missing)
            with self.subTest(name=name, missing=missing), patch.object(run_gametest, 'RUN', str(run)), \
                    patch.object(run_gametest, 'gradle', side_effect=launch), \
                    patch.dict(os.environ, {'UNBOUND_GAMETEST_REPORTS': str(reports)}, clear=True), \
                    contextlib.redirect_stdout(io.StringIO()):
                self.assertEqual(0 if missing is None else 1, run_gametest.main(['--only', name]))

    def test_phase5_catchup_requires_pending_generation_controls(self):
        command = next(cmd for cid, _, cmd in gate.gate_defs.PHASES[5] if cid == 'P5.7')
        for method in ('genPendingNeighborTicksRetainDelay', 'genSavedPendingPostProcessing',
                       'catchUpAfterReload', 'pendingPistonEventFollowsLogicalWindow'):
            self.assertIn(method, command.split())

    def test_phase5_recovery_requires_frame_and_dimension_ownership(self):
        command = next(cmd for cid, _, cmd in gate.gate_defs.PHASES[5] if cid == 'P5.1')
        for suite in ('ExactIntegerTest', 'DyadicReferenceTest', 'GridResidueTest', 'RegionColdStoreTest', 'CompactConversionTest', 'StrongholdRingTest', 'GenerationFrameProjectionTest', 'GameplayPositionTest', 'CanonicalTickMetadataTest', 'CatchUpTimingTest', 'CanonicalPageSimulationTest', 'OldFrameWritesTest', 'ParkedEntityTrackingTest', 'FrameOwnershipTest', 'FramePersistenceTest', 'DimensionRoutingTest', 'DensityOwnershipTest', 'NestedDimensionTest', 'StorageReopenTest', 'AutomaticDimensionTest', 'RuntimeWindowTest', 'CheckerboardGenerationTest', 'SingleBiomeEditorTest', 'SuperflatPresetTest', 'AutomaticFlatTest'):
            self.assertIn(suite, command.split())
        self.assertIn('logicalTravelRecoveryAtomic', command.split())
        self.assertIn('logicalSignedBoundaryTravel', command.split())
        self.assertIn('coordinatePasteTravel', command.split())
        self.assertIn('coordinatePasteIsolation', command.split())
        self.assertIn('logicalAutomaticNoiseFull', command.split())
        self.assertIn('logicalAutomaticParentFull', command.split())
        self.assertIn('logicalAutomaticShortFull', command.split())
        self.assertIn('logicalCheckerboardFull', command.split())
        self.assertIn('logicalTaggedCheckerboardFull', command.split())
        self.assertIn('logicalAutomaticFlatFull', command.split())

    def test_display_suite_cannot_substitute_for_coordinate_parser(self):
        reports = self.root / 'build' / 'test-results' / 'test'
        reports.mkdir(parents=True)
        display = 'dev.kyoki.unbound.client.DebugCoordinateTextTest'
        parser = 'dev.kyoki.unbound.spatial.CoordinateTextTest'
        def write(name, status=''):
            (reports / f'TEST-{name}.xml').write_text(
                f'<testsuite><testcase classname="{name}" name="copy">{status}</testcase></testsuite>')
        with patch.object(checks, 'ROOT', str(self.root)), contextlib.redirect_stdout(io.StringIO()):
            write(display)
            self.assertEqual(checks.TODO, checks.junit_passed(['CoordinateTextTest']))
            write(parser)
            self.assertEqual(checks.PASS, checks.junit_passed(['CoordinateTextTest', 'DebugCoordinateTextTest']))
            self.assertEqual(checks.PASS, checks.junit_passed([parser]))
            write(display, '<failure/>')
            self.assertEqual(checks.PASS, checks.junit_passed(['CoordinateTextTest']))
            self.assertEqual(checks.FAIL, checks.junit_passed(['CoordinateTextTest', 'DebugCoordinateTextTest']))
            write(parser, '<skipped/>')
            self.assertEqual(checks.FAIL, checks.junit_passed(['CoordinateTextTest']))

    def test_phase5_hud_gate_requires_connected_stream_and_clipboard_consumers(self):
        command = next(cmd for cid, _, cmd in gate.gate_defs.PHASES[5] if cid == 'P5.2')
        for suite in ('LogicalHudPacketTest', 'PagedValueStoreTest', 'HudPageTransportTest', 'HudPageReceiverWorkerTest',
                      'HudStreamsTest', 'ClientHudTest', 'DimensionModeTest', 'CoordinateClipboardTest', 'ClipboardLifetimeTest',
                      'InspectionClipboardTest', 'InspectionArgumentTest', 'InspectionCoordinateTest', 'PasteSessionTest',
                      'CoordinateUploadTest', 'CoordinateTextTest', 'CoordinatePasteTest', 'ExactDecimalTest', 'DebugCoordinateTextTest'):
            self.assertIn(suite, command.split())

    def test_phase5_hud_requires_all_large_coordinate_writers(self):
        command = next(cmd for cid, _, cmd in gate.gate_defs.PHASES[5] if cid == 'P5.2')
        self.assertIn('&& python3 scripts/checks.py junit-methods dev.kyoki.unbound.spatial.CoordinatePasteTest'
                      ' megabyteClipboardRoundTripUsesBoundedVerificationScratch'
                      ' largeSelectionsMatchIndependentBytesWithoutIntermediateCommandCopies'
                      ' literalCopyMatchesSignedDecimalAtBothFormattingLimits'
                      ' signedCompactCommandsMatchIndependentEnvelopesAtBufferEdges', command)

    def test_phase5_hud_requires_retired_copy_and_thread_ownership_checks(self):
        command = next(cmd for cid, _, cmd in gate.gate_defs.PHASES[5] if cid == 'P5.2')
        self.assertIn('&& python3 scripts/checks.py junit-methods dev.kyoki.unbound.client.ClipboardLifetimeTest'
                      ' cancelledAndSupersededCopiesSkipQueuedFormatting'
                      ' queuedWorkerDoesNotReadClientStateAndRechecksAfterFormatting', command)

    def test_phase5_paged_reader_requires_both_retry_methods_in_one_complete_report(self):
        suite = 'dev.kyoki.unbound.gameplay.PagedValueStoreTest'
        methods = ['valueBeyondOldOneMiBFieldLimitStreamsAcrossDurableReopen',
                   'changedOrTruncatedContinuationFailsInsteadOfReturningAnotherValue',
                   'referenceIsNotPublishedWhenWriterFails',
                   'cycleDetectionStopsAtTheSamePageAndCannotBeBypassedByRetrying',
                   'failedLookaheadNeverReleasesTheUncheckedPageToABulkReader']
        command = next(cmd for cid, _, cmd in gate.gate_defs.PHASES[5] if cid == 'P5.2')
        self.assertIn('&& python3 scripts/checks.py junit-methods ' + suite + ' ' + ' '.join(methods), command)
        reports = self.root / 'build' / 'test-results' / 'test'
        reports.mkdir(parents=True)
        path = reports / f'TEST-{suite}.xml'

        def report(names, owner=suite, status=''):
            cases = ''.join(f'<testcase classname="{owner}" name="{name}()">{status}</testcase>' for name in names)
            return (f'<testsuite name="{suite}" tests="{len(names)}" failures="0" errors="0" skipped="0">'
                    f'{cases}</testsuite>')

        def check():
            return checks.junit_methods([suite, *methods])

        with patch.object(checks, 'ROOT', str(self.root)), contextlib.redirect_stdout(io.StringIO()):
            self.assertEqual(checks.TODO, check())
            path.write_text(report(methods[:3]))
            (reports / 'other.xml').write_text(report(methods[3:]))
            self.assertEqual(checks.TODO, check())
            for invalid in (report(methods)[:-1], report(methods, owner='other.PagedValueStoreTest'),
                            report(methods + methods[-1:]), report(methods, status='<skipped/>'),
                            report(methods, status='<failure/>'), report(methods, status='<error/>'),
                            report(methods).replace('tests="5"', 'tests="6"'),
                            report(methods).replace('errors="0"', 'errors="1"')):
                path.write_text(invalid)
                self.assertEqual(checks.FAIL, check(), invalid)
            path.write_text(report(list(reversed(methods))))
            self.assertEqual(checks.PASS, check())

    def test_phase5_requires_lighting_ore_geometry_and_mixed_seam_methods(self):
        command = next(cmd for cid, _, cmd in gate.gate_defs.PHASES[5] if cid == 'P5.6')
        required = {
            'worldgen.FeatureContributionTest': [
                'freezingDiverseWriteBatchesAllocatesLessThanTheOldPositionArraysAlone',
                'largeSingleChunkIntentSharesItsOwnerAndExactStatesAcrossTheWholePhysicalHeight',
                'lateOwnerOrStateChangesCannotAliasEarlierEntries',
                'diverseOwnersKeepExactStateObjectsAndHostRulesOnBothSidesOfOverflow',
                'packedWritesOwnPhysicalCoordinatesAndPreserveFinalNativeOrderWithinTheSameBudget',
                'rejectedHostCannotOverwriteExistingMetadataOrScheduleItsOwnUpdates'],
            'worldgen.FeatureRecipeCacheTest': [
                'parallelOwnerRecipesRetainOrderedNativeChangesWithinTheSameByteBudget',
                'byteBudgetEvictsLeastRecentlyUsedRecipesBeforeTheUnchangedCountLimit',
                'rebuildingAnEvictedRecipePreservesNativeChangesQueuesAndExplicitRestoration'],
            'worldgen.GenerationLightColumnsTest': [
                'parkedLightSectionsDoNotAllocateEntriesOnEverySweep',
                'pendingLightKeepsReplacementsCancellationsAndRetainedSections',
                'pendingCursorMatchesNativeTraversalAndFallbacks'],
            'worldgen.OreBandGeometryTest': [
                'skyHostChecksAvoidUnusedDensityRows',
                'firstSkyBlockAfterHostAndBiomeQueriesMatchesOverlappingMixedWindow',
                'clippedSkyHostSearchMatchesIndependentColumnExtents',
                'overlappingPrivateOwnersReuseTheSameCorners',
                'privateColumnsMatchAcrossSignedSeamsHalosAndDistantBiomeReads'],
            'worldgen.GenerationWritesNativeFeatureTest': [
                'nativePrivateVeinsMatchPublicTargetsOnNestedFailureAndRetry',
                'privateVeinsKeepCustomIteratorCallbacks',
                'resetAfterEarlyHitAndIndependentNestedIteration',
                'privateOreShortcutsRequireKnownHooksOnTheLoadedFeature'],
            'pager.mc.IslandLightGridTest': [
                'sealedAndDaylitGroupsSkipScratchButKeepTheLastOpening',
                'signedRowsMissingNeighborsAndReusedMasksMatchIndependentGrid'],
            'worldgen.GenerationLightQueueTest': [
                'drainDoesNotCopyShrinkingLightQueues',
                'expansionChargesTheNewWorkOnlyAndReleasesItOnClear',
                'advancingWaveReusesConsumedPages',
                'bothEndsTrimAndSerializationPreservePendingWork',
                'leaveExistingOrThirdPartyQueuesIntact',
                'wrappingInterleavedPropagationMatchesNativeOrder'],
            'worldgen.GenerationLightSerializationTest': [
                'savingInitializedDarkSectionsDoesNotExpandTheLiveRows',
                'initializedSkySavesOwnTheirBytesAcrossLiveAndQueuedChanges',
                'queuedDarkSkySurvivesAPagerReopenBesideEditedLight(Path)'],
            'worldgen.CanonicalLightingTest': [
                'uniformSnapshotsProjectIndependentInitializedLight',
                'deepExtensionQueuesIndependentCompactInitializedSkyIncludingBothHalos',
                'configuredDeepSkyStaysCompactThroughCanonicalSave'],
            'worldgen.CanonicalWindowLightingTest': [
                'mixedSealedAndOpenGroupsStayIndependentWhenAnOpeningMoves',
                'fullHeightIslandFloorsKeepSignedTopsAndClippedEditsAcrossRefresh',
                'emptyIslandSkyGroupsReadEachSectionOnceAndKeepExcludedRoofs',
                'logicalIslandGroupsHaveDaylightAndRespectNativeRoofEdits',
                'aRoofBeyondTheWindowShadesItsOwnLogicalGroup',
                'islandSourceRimMatchesNativeSkyAcrossUnevenNeighborRoofs',
                'blockedSweepLeavesIndirectSkyAloneAndKeepsTheLastDirectCell'],
            'spatial.VerticalTerrainTest': [
                'mixedSeamsAllocateOnlyReturnedSamplesAfterSeedWarmup',
                'signedSeamsMatchAnIndependentTwoTileBlendAtEveryBlock'],
        }
        reports = self.root / 'build/test-results/test'
        reports.mkdir(parents=True)
        parts = [shlex.split(part) for part in command.split(' && ')]
        for suffix, methods in required.items():
            suite = 'dev.kyoki.unbound.' + suffix
            args = [suite, *methods]
            self.assertIn(['python3', 'scripts/checks.py', 'junit-methods', *args], parts)
            path = reports / f'TEST-{suite}.xml'
            cases = ''.join(f'<testcase classname="{suite}" name="{m if m.endswith("(Path)") else m + "()"}"/>'
                            for m in methods)
            report = (f'<testsuite name="{suite}" tests="{len(methods)}" failures="0" errors="0" skipped="0">'
                      f'{cases}</testsuite>')
            with patch.object(checks, 'ROOT', str(self.root)), contextlib.redirect_stdout(io.StringIO()):
                for method in methods:
                    path.write_text(report.replace(method, 'earlierMethod'))
                    self.assertEqual(checks.TODO, checks.junit_methods(args))
                if '(Path)' in report:
                    path.write_text(report.replace('(Path)', '()'))
                    self.assertEqual(checks.TODO, checks.junit_methods(args))
                path.write_text(report)
                self.assertEqual(checks.PASS, checks.junit_methods(args))

    def test_native_ring_demand_is_required_for_phase_five(self):
        command = next(cmd for cid, _, cmd in gate.gate_defs.PHASES[5] if cid == "P5.6")
        for name in ("NativeRingSearchTest", "genNativeRingDemand"):
            self.assertIn(name, command.split())

    def test_ore_band_geometry_is_required_for_phase_five(self):
        command = next(cmd for cid, _, cmd in gate.gate_defs.PHASES[5] if cid == 'P5.6')
        self.assertIn('OreBandGeometryTest', command.split())

    def test_checkerboard_requires_a_current_reader_capture_for_each_fixture(self):
        import checkerboard_replay
        runtime = self.root / 'runtime'
        runtime.mkdir()
        cases = ('logicalCheckerboardFull', 'logicalTaggedCheckerboardFull')

        def launch(phase, only):
            (runtime / 'junit.xml').write_text(xml(*cases))
            for dimension in ('board', 'tagged_board'):
                path = runtime / 'world/dimensions/unbound_test/valley' / dimension
                path.mkdir(parents=True, exist_ok=True)
                if phase == 'write':
                    (path / 'checkerboard-saved.gz').write_bytes(gzip.compress(dimension.encode()))
                else:
                    # A verifier must not supply or overwrite the archived writer.
                    (path / 'checkerboard-saved.gz').write_bytes(b'overwritten')
                    (path / 'checkerboard-reopened.gz').write_bytes(gzip.compress(dimension.encode()))
                for step in ([0] if phase == 'write' else range(1, 9)):
                    for suffix in ('coordinates', 'nether'):
                        (path / f'{dimension}-{step}.{suffix}').write_bytes(
                            checkerboard_replay.expected_selection(dimension, step, suffix))
            return 0, set()

        with patch.object(run_gametest, 'RUN', str(runtime)), patch.object(run_gametest, 'gradle', side_effect=launch), \
                patch.dict(os.environ, {'UNBOUND_GAMETEST_REPORTS': str(self.reports)}, clear=True), \
                contextlib.redirect_stdout(io.StringIO()):
            self.assertEqual(0, run_gametest.main(['--only', ','.join(cases)]))
            self.assertEqual(checks.FAIL, checks.gametest_passed(cases))
            with patch.object(checkerboard_replay, 'check') as audit:
                self.assertEqual(checks.PASS, checks.gametest_passed(cases))
                files = [Path(args[0]) for args, _ in audit.call_args_list]
                self.assertEqual([b'board', b'tagged_board'], [gzip.decompress(p.read_bytes()) for p in files])
                self.assertTrue(all(p.parent == self.reports for p in files))
                saved = self.reports / 'board-saved.gz'
                self.assertTrue(saved.is_file())
                original = saved.read_bytes()
                saved.write_bytes(gzip.compress(b'different'))
                self.assertEqual(checks.FAIL, checks.gametest_passed(cases))
                saved.unlink()
                self.assertEqual(checks.FAIL, checks.gametest_passed(cases))
                saved.write_bytes(original)
                start = self.reports / 'board-0.coordinates'
                original = start.read_bytes()
                start.write_bytes((self.reports / 'board-1.coordinates').read_bytes())
                self.assertEqual(checks.FAIL, checks.gametest_passed(cases))
                start.write_bytes(original)
                receipt = self.reports / 'tagged_board-3.nether'
                self.assertTrue(receipt.exists())
                original = receipt.read_text()
                for invalid in [original[:-1], original.replace('the_nether', 'overworld'),
                                (self.reports / 'tagged_board-1.nether').read_text(), original + '\n"9"']:
                    receipt.write_text(invalid)
                    self.assertEqual(checks.FAIL, checks.gametest_passed(cases))
                receipt.unlink()
                self.assertEqual(checks.FAIL, checks.gametest_passed(cases))
                self.assertEqual(checks.PASS, checks.gametest_passed(cases[:1]))
                receipt.write_text(original)
                writer = self.reports / 'GAMETEST_JUNIT_WRITE.xml'
                writer.write_text(xml(cases[0]))
                self.assertEqual(checks.FAIL, checks.gametest_passed(cases))
                writer.write_text(xml(*cases))
            files[1].unlink()
            self.assertEqual(checks.FAIL, checks.gametest_passed([cases[1]]))

    def test_checkerboard_writer_cannot_supply_reader_evidence(self):
        runtime = self.root / 'runtime'
        runtime.mkdir()
        def launch(phase, only):
            (runtime / 'junit.xml').write_text(xml(only))
            if phase == 'write':
                path = runtime / 'world/dimensions/unbound_test/valley/board'
                path.mkdir(parents=True)
                (path / 'checkerboard-reopened.gz').write_bytes(b'stale')
            return 0, set()
        with patch.object(run_gametest, 'RUN', str(runtime)), patch.object(run_gametest, 'gradle', side_effect=launch), \
                patch.dict(os.environ, {'UNBOUND_GAMETEST_REPORTS': str(self.reports)}, clear=True), \
                contextlib.redirect_stdout(io.StringIO()):
            self.assertEqual(1, run_gametest.main(['--only', 'logicalCheckerboardFull']))

    def test_checkerboard_rejects_preexisting_reader_selection(self):
        runtime = self.root / 'runtime'
        runtime.mkdir()
        with patch.object(run_gametest, 'RUN', str(runtime)), patch.object(run_gametest, 'gradle') as launch, \
                patch.dict(os.environ, {'UNBOUND_GAMETEST_REPORTS': str(self.reports)}, clear=True), \
                contextlib.redirect_stdout(io.StringIO()):
            stale = self.reports / 'board-1.coordinates'
            stale.write_bytes(b'stale')
            self.assertEqual(1, run_gametest.main(['--only', 'logicalCheckerboardFull']))
            launch.assert_not_called()
            stale.unlink()

            def writer(phase, only):
                (runtime / 'junit.xml').write_text(xml(only))
                path = runtime / 'world/dimensions/unbound_test/valley/board'
                path.mkdir(parents=True, exist_ok=True)
                (path / stale.name).write_bytes(b'stale')
                return 0, set()
            launch.side_effect = writer
            self.assertEqual(1, run_gametest.main(['--only', 'logicalCheckerboardFull']))
            launch.assert_called_once()

    def test_nether_plan_is_required_from_the_current_verify_world(self):
        import extension_inventory
        command = next(cmd for cid, _, cmd in gate.gate_defs.PHASES[5] if cid == 'P5.6')
        self.assertIn('nether-inventory', command.split())
        runtime = self.root / 'runtime'
        runtime.mkdir()
        evidence = self.reports / extension_inventory.NETHER_FILE
        def launch(phase, only):
            world = runtime / 'world'
            world.mkdir(exist_ok=True)
            (runtime / 'junit.xml').write_text(xml('other' if phase == 'write' else 'genUpperNetherFull'))
            if phase == 'verify':
                (world / extension_inventory.NETHER_FILE).write_text('[]')
            return 0, set()
        with patch.object(run_gametest, 'RUN', str(runtime)), patch.object(run_gametest, 'gradle', side_effect=launch), \
                patch.dict(os.environ, {'UNBOUND_GAMETEST_REPORTS': str(self.reports)}, clear=True), \
                contextlib.redirect_stdout(io.StringIO()):
            self.assertEqual(0, run_gametest.main(['--only', 'genUpperNetherFull']))
            self.assertEqual('[]', evidence.read_text())
            with patch.object(extension_inventory, 'verify_nether_pair') as verify:
                self.assertEqual(checks.PASS, checks.nether_inventory([]))
                verify.assert_called_once_with([])
                report = self.reports / 'GAMETEST_JUNIT.xml'
                before = report.read_bytes()
                report.write_text(xml('other'))
                self.assertEqual(checks.FAIL, checks.nether_inventory([]))
                report.write_bytes(before)
            self.assertEqual(checks.FAIL, checks.nether_inventory([]))
            evidence.unlink()
            self.assertEqual(checks.FAIL, checks.nether_inventory([]))

    def test_production_density_guard_requires_remapped_classes_and_access(self):
        command = next(cmd for cid, _, cmd in gate.gate_defs.PHASES[5] if cid == 'P5.6')
        for name in ('density-remap', 'NativeChartSamplingTest', 'GenerationSeedPolicyTest', 'GenerationStructureGridTest', 'GenerationHaloTest', 'GenerationAtlasTest', 'PositionSeedKernelTest', 'BiomeJitterSeedsTest', 'PackagedDensityTest', 'GenerationQuartCacheTest', 'RawOffsetSamplesTest', 'FountainSearchTest', 'DimensionGenerationProfileTest', 'VanillaFeatureInventoryTest', 'BoundedPatchTest',
                     'PrivatePatchTest', 'HugeFungusTest', 'GenerationWritesNativeFeatureTest', 'OreWritesTest', 'OreBandWorkTest', 'OreContributionTest', 'NetherDeltasTest', 'TwistingVinesTest', 'VerticalTerrainTest', 'VerticalTerrainInterpolationTest', 'VerticalTerrainGenerationTest', 'SkyIslandsTest', 'LogicalBiomeQueriesTest',
                     'CanonicalWindowStorageTest', 'GenerationLightSerializationTest',
                     'CanonicalLightingTest', 'CanonicalWindowLightingTest', 'CanonicalSavedLightTest'):
            self.assertIn(name, command.split())
        jar = self.root / 'release.jar'
        classes = {f'net/minecraft/class_6916$class_{i}' for i in set().union(*checks.DENSITY_TYPES.values())}
        def write(allowed):
            with zipfile.ZipFile(jar, 'w') as archive:
                archive.writestr('fabric.mod.json', json.dumps({'accessWidener': 'nodes.aw'}))
                archive.writestr('nodes.aw', 'accessWidener v2 intermediary\n' +
                                 ''.join('accessible class ' + name + '\n' for name in sorted(allowed)))
        code = '\n'.join('  11: ldc_w #4  // class ' + name for name in classes | {'net/minecraft/class_5822'})
        with patch.object(checks.subprocess, 'run') as javap, contextlib.redirect_stdout(io.StringIO()):
            write(classes)
            javap.return_value.stdout = code
            self.assertEqual(checks.PASS, checks.density_remap([jar]))
            for broken in (code.replace('ldc_w', 'nop'), code.replace('class_6945', 'YClampedGradient'),
                           code + '  java/lang/Class.getSimpleName:()Ljava/lang/String;'):
                javap.return_value.stdout = broken
                self.assertEqual(checks.FAIL, checks.density_remap([jar]))
            javap.return_value.stdout = code
            write(classes - {'net/minecraft/class_6916$class_6923'})
            self.assertEqual(checks.FAIL, checks.density_remap([jar]))

    def test_phase5_keeps_extension_and_mineshaft_controls(self):
        command = next(cmd for cid, _, cmd in gate.gate_defs.PHASES[5] if cid == 'P5.6')
        for method in ('genRegisteredExtensionOreFull', 'genRegisteredExtensionPatchFull', 'genMineshaftLootContinuity',
                       'pristineTerrainRegeneratesBesideEdits', 'pristineVoidElisionKeepsEdits',
                       'PaletteGuardTest', 'GenerationPaletteCopyTest', 'SectionPaletteNbtTest',
                       'DryTerrainRegenerationTest', 'PristineTerrainChunkTest'):
            self.assertIn(method, command.split())

    def test_phase5_includes_d35_before_the_matrix(self):
        checks = [cmd for _, _, cmd in gate.gate_defs.PHASES[5]]
        self.assertLess(checks.index('python3 scripts/run_d35.py'),
                        checks.index('python3 scripts/gen_perf.py --vanilla-parity --release-target'))

    def test_phase5_requires_full_release_target(self):
        commands = [cmd for cid, _, cmd in gate.gate_defs.PHASES[5] if cid == 'P5.8']
        self.assertEqual(['python3 scripts/gen_perf.py --vanilla-parity --release-target'], commands)

    def test_phase5_continuity_enrollment_and_copy_are_mandatory(self):
        ids = [cid for cid, _, _ in gate.gate_defs.PHASES[5]]
        for cid in ('P5.10', 'P5.11', 'P5.12', 'P5.13'):
            self.assertEqual(1, ids.count(cid))
            self.assertLess(ids.index('P5.8'), ids.index(cid))
            self.assertLess(ids.index(cid), ids.index('P5.H'))
            for state in (gate.FAIL, gate.TODO):
                report = [{'id': c, 'status': state if c == cid else gate.PASS} for c in ids]
                self.assertFalse(gate.verdict(report)[0])

    def test_phase5_prerelease_approval_cannot_unlock_phase6(self):
        records = self.root / 'acceptance'
        records.mkdir()
        (records / 'phase5.md').write_text('STATUS: ACCEPTED\n')
        result = self.root / 'gates/results/phase5.json'
        result.parent.mkdir(parents=True)
        result.write_text(json.dumps({'machine_complete': True}))
        with patch.object(checks, 'ROOT', str(self.root)), patch.object(gate, 'ROOT', str(self.root)), \
                contextlib.redirect_stdout(io.StringIO()):
            self.assertEqual('PENDING', gate.human_status(5))
            self.assertEqual(checks.FAIL, checks.prior_gates(['6']))
            (records / 'phase5-d34.md').write_text('STATUS: ACCEPTED\n')
            self.assertEqual('ACCEPTED', gate.human_status(5))
            self.assertEqual(checks.FAIL, checks.prior_gates(['6']), "a stale summary is insufficient")
            required = gate.gate_defs.meta_for(5) + gate.gate_defs.PHASES[5]
            rows = [{'id': cid, 'status': gate.PASS} for cid, _, _ in required]
            for missing in ('P5.8', 'P5.10', 'P5.11', 'P5.12', 'P5.13'):
                incomplete = [r for r in rows if r['id'] != missing]
                result.write_text(json.dumps({'machine_complete': True, 'checks': incomplete}))
                self.assertEqual(checks.FAIL, checks.prior_gates(['6']))
                incomplete.append({'id': missing, 'status': gate.TODO})
                result.write_text(json.dumps({'machine_complete': True, 'checks': incomplete}))
                self.assertEqual(checks.FAIL, checks.prior_gates(['6']))
                duplicate = rows + [{'id': missing, 'status': gate.PASS}]
                result.write_text(json.dumps({'machine_complete': True, 'checks': duplicate}))
                self.assertEqual(checks.FAIL, checks.prior_gates(['6']))
            result.write_text(json.dumps({'machine_complete': True, 'checks': rows}))
            self.assertEqual(checks.PASS, checks.prior_gates(['6']))
            (records / 'phase5.md').unlink()
            self.assertEqual(checks.FAIL, checks.prior_gates(['6']))

    def test_phase5_prerelease_defers_only_the_matrix_and_preserves_the_full_gate(self):
        full_gate = self.root / 'gates' / 'results' / 'phase5.json'
        full_gate.parent.mkdir(parents=True)
        full_gate.write_text('full gate evidence')
        all_checks = gate.gate_defs.meta_for(5) + gate.gate_defs.PHASES[5]

        def pass_checks(checks, logdir, **options):
            return [dict(id=cid, status=gate.PASS) for cid, _, _ in checks]

        terminal = io.StringIO()
        with patch.object(gate, 'ROOT', str(self.root)), patch.object(gate, 'evaluate', side_effect=pass_checks) as run, \
                patch.object(gate, 'git_state', return_value=('fixture-sha', False)), \
                patch.object(gate, 'human_status', return_value='ACCEPTED'), contextlib.redirect_stdout(terminal):
            self.assertEqual(2, gate.main(['6', '--prerelease']))
            self.assertEqual(2, gate.main(['5', '--prerelease', '--skip-build']))
            self.assertEqual(0, gate.main(['5', '--prerelease']))
        self.assertEqual([c for c in all_checks if c[0] != 'P5.8'], run.call_args.args[0])
        self.assertTrue(run.call_args.kwargs['stop_on_failure'])
        self.assertEqual(1, run.call_count)
        self.assertIn('GATE 5 PRERELEASE: PASS', terminal.getvalue())
        self.assertEqual('full gate evidence', full_gate.read_text())
        logdir = Path(run.call_args.args[1])
        report = json.loads((logdir / 'prerelease.json').read_text())
        self.assertTrue(report['prerelease_complete'])
        self.assertEqual(['P5.8'], report['deferred'])
        self.assertEqual('fixture-sha', report['git_sha'])

    def test_prerelease_stops_before_native_run_on_build_failure(self):
        chosen = [('M1', 'build', 'false'),
                  ('P5.1', 'portal fixture', 'python3 scripts/checks.py gametest-passed actualPortal')]
        with patch.object(gate, 'run_check', return_value=(gate.FAIL, None)) as run, contextlib.redirect_stdout(io.StringIO()):
            results = gate.evaluate(chosen, str(self.root / 'logs'), extra_pre=True, stop_on_failure=True)
        self.assertEqual(['M1'], [result['id'] for result in results])
        self.assertEqual('M1', run.call_args.args[0])
        self.assertEqual(1, run.call_count)


if __name__ == '__main__':
    unittest.main()
