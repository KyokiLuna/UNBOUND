from copy import deepcopy
import unittest
from lighting.reload.verify import compare_row, require_counts


class ReloadSkyTest(unittest.TestCase):
    def sample(self):
        return dict(full=2,air=1,other=1,predicted=4094,observed=4094,outside=100,interior=2744,
                    completed=1,skyPlus_other=13000,skyPlus_target=100,skyMinus_other=11,
                    skyMinus_target=0,eligible=2744,handled=0)

    def test_reject_missing_work(self):
        good = self.sample()
        require_counts(good)
        for key in ('observed', 'completed', 'predicted', 'full', 'air', 'other'):
            with self.assertRaises(ValueError):
                require_counts(dict(good, **{key: good[key]+1}))
        for key, value in [('predicted',4096),('observed',4096),('interior',2745),('outside',-1),
                           ('skyPlus_other',123),('air',True)]:
            with self.assertRaises(ValueError):
                require_counts(dict(good, **{key:value}))

    def test_compare_stream_and_dispatch(self):
        control = dict(light_diag=self.sample(), sky_sha256='a'*64, sky_operations='c'*64, sky_window='d'*64, sky_event_1=13100, sky_event_2=11,
                       sky_event_3=11000, sky_event_4=1, sky_event_5=3)
        active = deepcopy(control)
        active['light_diag']['handled'] = 2744
        compare_row(control, active)
        for key, value in [('sky_event_1',13099), ('sky_event_2',10), ('sky_event_3',10999),
                           ('sky_event_4',0), ('sky_event_5',2), ('sky_window','a'*64), ('sky_operations','d'*64), ('sky_sha256','b'*64)]:
            with self.assertRaises(ValueError):
                compare_row(control, dict(active, **{key:value}))
        for key, value in [('eligible',2743),('handled',0),('outside',101)]:
            invalid = deepcopy(active)
            invalid['light_diag'][key] = value
            with self.assertRaises(ValueError):
                compare_row(control, invalid)
        with self.assertRaises(ValueError):
            compare_row(active, control)
        with self.assertRaises(ValueError):
            compare_row(dict(control, sky_sha256=''), dict(active, sky_sha256=''))

    def test_requires_actual_private_launch(self):
        from pathlib import Path
        import tempfile
        from lighting.reload.verify import require_launch
        with tempfile.TemporaryDirectory() as d:
            root = Path(d)
            folder = root/'launch-inputs'
            folder.mkdir()
            args, cfg = folder/'jvm.args', folder/'launch.cfg'
            cp = ':'.join(str(root/'private'/s) for s in ('gametest', 'main'))
            args.write_text('-classpath\n'+cp+'\n')
            cfg.write_text('fabric.classPathGroups='+cp.replace(':','::')+'\n')
            command = ['java', '-Dfabric.dli.config='+str(cfg), '@'+str(args), '-Xmx896m']
            files = {str(args), str(cfg)}
            require_launch(root, command, files)
            for altered in [command[:-1], command+['-cp','other'], command+['@another']]:
                with self.assertRaises(ValueError):
                    require_launch(root, altered, files)
            with self.assertRaises(ValueError):
                require_launch(root, command, {str(cfg)})
            args.write_text('-classpath\nother:'+cp+'\n')
            with self.assertRaises(ValueError):
                require_launch(root, command, files)
