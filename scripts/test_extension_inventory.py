import unittest

import extension_inventory


def fixture():
    def node(name, children):
        return dict(key=name, configured=None, implementation='mod:custom', modifiers=['mod:one', 'mod:one'],
                    children=[dict(branch='default', node=i) for i in children])
    return [dict(dimension='mod:nested/valley', biomes=['mod:forest'],
                 nodes=[node('mod:root', [1]), node(None, [2]), node('mod:leaf', []), node('mod:unused', [])],
                 assignments=[dict(biome=0, step=3, index=0, node=0, recipe=0, seedKey='mod:root', reason=None)])]


class ExtensionInventoryTest(unittest.TestCase):
    def test_inline_descendants_are_not_unassigned_or_counted_as_recipes(self):
        text, unsupported = extension_inventory.render(fixture())
        self.assertEqual(unsupported, 0)
        self.assertIn('mod:root', text)
        self.assertIn('mod:one → mod:one', text)
        self.assertIn('mod:unused', text)
        self.assertIn('1 unreachable', text)
        self.assertIn('2 nested', text)

    def test_reason_never_counts_as_a_selected_recipe(self):
        data = fixture()
        data[0]['assignments'][0].update(recipe=None, seedKey=None, reason='unverified implementation')
        text, unsupported = extension_inventory.render(data)
        self.assertEqual(unsupported, 1)
        self.assertIn('unverified implementation', text)

    def test_reject_bad_edges_cycles_and_ambiguous_decisions(self):
        for index, reason in [(-1, 'node'), (4, 'node'), (0, 'cycle')]:
            data = fixture()
            data[0]['nodes'][2]['children'] = [dict(branch='return', node=index)]
            with self.assertRaisesRegex(ValueError, reason):
                extension_inventory.render(data)
        for change in [dict(recipe=None), dict(index=3), dict(reason='also rejected'), dict(biome=-1)]:
            data = fixture()
            data[0]['assignments'][0].update(change)
            with self.assertRaises(ValueError):
                extension_inventory.render(data)
