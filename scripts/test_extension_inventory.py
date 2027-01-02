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

    def test_vanilla_slots_detect_missing_duplicate_swapped_and_reseeded_assignments(self):
        biome = 'minecraft:warped_forest'
        reference = extension_inventory.vanilla_slots([biome])
        self.assertEqual('minecraft:twisting_vines', reference[biome, 9, 6][0])
        nodes, slots, recipes = [], [], {}
        for (_, step, ordinal), (key, configured, implementation, modifiers) in sorted(reference.items()):
            nodes.append(dict(key=key, configured=configured, implementation=implementation,
                              modifiers=modifiers, children=[]))
            recipe = recipes.setdefault((step, key), len(recipes))
            slots.append(dict(biome=0, step=step, index=ordinal, node=len(nodes)-1,
                              recipe=recipe, reason=None, seedKey=key))
        report = dict(dimension='test:forest', biomes=[biome], nodes=nodes, assignments=slots)
        verify = extension_inventory.verify_vanilla_slots
        self.assertEqual([], verify(report, [biome]))
        with self.assertRaisesRegex(ValueError, 'biomes'):
            verify(report, ['minecraft:crimson_forest'])
        with self.assertRaisesRegex(ValueError, 'missing slot'):
            verify(dict(report, assignments=slots[:-1]), [biome])
        with self.assertRaisesRegex(ValueError, 'duplicate slot'):
            verify(dict(report, assignments=slots + slots[:1]), [biome])
        for change in (dict(node=1, seedKey=nodes[1]['key']), dict(seedKey='mod:wrong'),
                       dict(step=300), dict(recipe=None, reason='unsupported', seedKey=None)):
            changed = [dict(slots[0], **change), *slots[1:]]
            with self.assertRaises(ValueError):
                verify(dict(report, assignments=changed), [biome])
        for change in (dict(configured='mod:other'), dict(implementation='mod:other'), dict(modifiers=['mod:unexpected'])):
            with self.assertRaises(ValueError):
                verify(dict(report, nodes=[dict(nodes[0], **change), *nodes[1:]]), [biome])

    def test_reference_distinguishes_three_biome_control_from_five_biome_plan(self):
        keys = extension_inventory.NETHER_BIOMES
        self.assertEqual(91, len(extension_inventory.vanilla_slots(keys)))
        self.assertEqual(53, len(extension_inventory.vanilla_slots(
            ['minecraft:nether_wastes', 'minecraft:crimson_forest', 'minecraft:soul_sand_valley'])))
        with self.assertRaisesRegex(ValueError, 'unknown biome'):
            extension_inventory.vanilla_slots(['mod:other'])

    def test_translated_pair_requires_complete_equal_plans(self):
        import copy
        keys = list(extension_inventory.NETHER_BIOMES)
        reference = extension_inventory.vanilla_slots(keys)
        nodes, slots, ids = [], [], {}
        for (biome, step, ordinal), (name, configured, implementation, modifiers) in sorted(reference.items()):
            if name not in ids:
                ids[name] = len(nodes)
                nodes.append(dict(key=name, configured=configured, implementation=implementation,
                                  modifiers=modifiers, children=[]))
            slots.append(dict(biome=keys.index(biome), step=step, index=ordinal, node=ids[name],
                              recipe=ids[name], reason=None, seedKey=name))
        slots.sort(key=lambda s: (s['biome'], s['step'], s['index']))
        order = extension_inventory.vanilla_order(keys)
        for slot in slots:
            slot['recipe'] = order[slot['biome'], slot['step'], slot['index']]
        pair = [copy.deepcopy(dict(dimension=name, biomes=keys, nodes=nodes, assignments=slots))
                for name in extension_inventory.NETHER_PAIR]
        verify = extension_inventory.verify_nether_pair
        verify(pair)
        with self.assertRaisesRegex(ValueError, 'dimensions'):
            verify(pair[:1])
        with self.assertRaisesRegex(ValueError, 'dimensions'):
            verify(pair[:1] * 2)
        for slot in pair[1]['assignments']:
            if slot['recipe'] in (0, 1):
                slot['recipe'] = 1 - slot['recipe']
        with self.assertRaisesRegex(ValueError, 'disagree'):
            verify(pair)
        pair[0]['assignments'] = copy.deepcopy(pair[1]['assignments'])
        with self.assertRaisesRegex(ValueError, 'recipe order'):
            verify(pair)

    def test_registered_patch_requires_order_ownership_bands_and_a_shared_edge(self):
        placements = '[ExtensionPlacement[step=6, key=Optional[unbound_test:extension_test_ore], biomeFilter=true], ' \
                     'ExtensionPlacement[step=6, key=Optional[unbound_test:extension_test_patch], biomeFilter=true]]'
        prefix = ['123', 'I unbound:testpatcha unbound_test:cavern ' + placements,
                  'I unbound:testpatchb unbound_test:cavern ' + placements,
                  'I unbound:testpatchcontrol unbound_test:excluded []',
                  'I unbound_test:valley/deep unbound_test:cavern ' + placements]
        positions = ['P 15 -320 4', 'O 0 128 1', 'P 16 -320 4']
        verify = extension_inventory.verify_patch
        verify(prefix + positions)
        for index, bad in [(0, '0'), (3, prefix[1]), (5, 'P 14 -320 4'), (6, 'O 0 64 0'),
                           (6, 'O -1 128 1'), (6, 'O 0 128 16'), (7, 'P 16 -320 5')]:
            rows = prefix + positions
            rows[index] = bad
            with self.assertRaises(ValueError):
                verify(rows)
        for changed in (positions[::-1], positions[::2], positions + positions[-1:], []):
            with self.assertRaises(ValueError):
                verify(prefix + changed)

    def test_three_biome_board_retains_the_recorded_native_recipe_order(self):
        # Independent 1.20.1 GameTest capture, not the alphabetical placement ledger.
        expected = """basalt_pillar spring_open patch_fire patch_soul_fire glowstone_extra glowstone
                      patch_crimson_roots brown_mushroom_nether red_mushroom_nether ore_magma
                      spring_closed ore_soul_sand ore_gravel_nether ore_blackstone ore_gold_nether
                      ore_quartz_nether ore_ancient_debris_large ore_debris_small spring_lava
                      brown_mushroom_normal red_mushroom_normal weeping_vines crimson_fungi
                      crimson_forest_vegetation""".split()
        biomes = extension_inventory.BOARD
        slots = extension_inventory.vanilla_slots(biomes)
        order = extension_inventory.vanilla_order(biomes)
        self.assertEqual(53, len(order))
        self.assertEqual(set(range(24)), set(order.values()))
        for (biome, step, ordinal), recipe in order.items():
            self.assertEqual('minecraft:' + expected[recipe], slots[biomes[biome], step, ordinal][0])
