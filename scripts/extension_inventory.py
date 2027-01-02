#!/usr/bin/env python3
"""Render placement selection only. Exit 2 when any direct assignment lacks a recipe."""
import argparse
import json
from pathlib import Path


def index(value, size, label):
    if type(value) is not int or not 0 <= value < size:
        raise ValueError(f"invalid {label} index {value!r}")
    return value


NETHER_BIOMES = ('minecraft:nether_wastes', 'minecraft:soul_sand_valley', 'minecraft:crimson_forest',
                 'minecraft:warped_forest', 'minecraft:basalt_deltas')
NETHER_PAIR = ('unbound:testverticalnethera', 'unbound:testverticalnetherb')
NETHER_FILE = 'nether-extension-inventory.json'


def vanilla_rows():
    reference = Path(__file__).resolve().parents[1] / 'src/test/resources/golden/vanilla-features-1.20.1.tsv'
    with reference.open(encoding='utf-8') as source:
        next(source)
        for row in source:
            yield row.rstrip('\n').split('\t')


def vanilla_slots(biomes):
    """Invert the independently checked 1.20.1 registration ledger for vanilla-only fixtures."""
    wanted = set(biomes)
    slots = {}
    for placed, configured, implementation, modifiers, incoming, _ in vanilla_rows():
        if incoming == '-':
            continue
        for edge in incoming.split(','):
            key, position = edge.rsplit('@', 1)
            if key not in wanted:
                continue
            step, ordinal = map(int, position.split('.'))
            where = key, step, ordinal
            if where in slots:
                raise ValueError(f'duplicate vanilla reference slot {where}')
            slots[where] = placed, configured, implementation, [] if modifiers == '-' else modifiers.split(',')
    unknown = wanted - {key for key, _, _ in slots}
    if unknown:
        raise ValueError(f'unknown biome or no vanilla placements: {sorted(unknown)}')
    return slots


def verify_vanilla_slots(report, biomes, *, require_complete=True):
    """Compare raw positions, including rejected slots. Never infer completeness from the count."""
    if list(biomes) != report['biomes'] or len(set(biomes)) != len(biomes):
        raise ValueError(f"unexpected fixture biomes in {report['dimension']}")
    remaining = vanilla_slots(biomes)
    seen, rejected, plans, bindings = set(), [], {}, {}
    nodes = report['nodes']
    for slot in report['assignments']:
        biome = biomes[index(slot['biome'], len(biomes), 'biome')]
        step, ordinal = slot['step'], slot['index']
        if type(step) is not int or type(ordinal) is not int:
            raise ValueError('non-integer vanilla slot')
        where = biome, step, ordinal
        if where in seen:
            raise ValueError(f'duplicate slot {where}')
        seen.add(where)
        node = nodes[index(slot['node'], len(nodes), 'node')]
        actual = node['key'], node['configured'], node['implementation'], node['modifiers']
        if remaining.pop(where, None) != actual:
            raise ValueError(f'wrong vanilla placement or modifier chain at {where}: {actual}')
        recipe, seed, reason = slot['recipe'], slot['seedKey'], slot['reason']
        if recipe is None:
            if seed is not None or not isinstance(reason, str) or not reason.strip():
                raise ValueError(f'invalid rejection at {where}')
            rejected.append((where, node['key'], reason))
            continue
        if type(recipe) is not int or recipe < 0 or seed != node['key'] or reason is not None:
            raise ValueError(f'invalid recipe or seed at {where}')
        placement = step, seed
        if plans.setdefault(recipe, placement) != placement or bindings.setdefault(placement, recipe) != recipe:
            raise ValueError(f'inconsistent vanilla recipe identity at {where}')
    if remaining:
        raise ValueError(f'missing slot {next(iter(remaining))}')
    if rejected and require_complete:
        raise ValueError(f'{len(rejected)} unselected assignments, first {rejected[0]}')
    if set(plans) != set(range(len(plans))):
        raise ValueError('missing recipe index')
    return rejected


def vanilla_order(biomes):
    """Independent PlacedFeatureIndexer order for the distinct keyed vanilla fixtures only."""
    reference = vanilla_slots(biomes)
    first, successors, positions = {}, {}, {}
    for b, biome in enumerate(biomes):
        previous = None
        for (owner, step, ordinal), (key, *_) in sorted(reference.items()):
            if owner != biome:
                continue
            vertex = step, first.setdefault(key, len(first))
            positions[b, step, ordinal] = vertex
            successors.setdefault(vertex, set())
            if previous is not None:
                successors[previous].add(vertex)
            previous = vertex

    # Vanilla orders both roots and successors by step, then first encounter.
    visited, active, reverse = set(), set(), []

    def visit(vertex):
        if vertex in active:
            raise ValueError('cyclic vanilla placement order')
        if vertex in visited:
            return
        active.add(vertex)
        for child in sorted(successors[vertex]):
            visit(child)
        active.remove(vertex)
        visited.add(vertex)
        reverse.append(vertex)

    for vertex in sorted(successors):
        visit(vertex)
    order = sorted(reversed(reverse), key=lambda v: v[0])
    ranks = {vertex: rank for rank, vertex in enumerate(order)}
    return {slot: ranks[vertex] for slot, vertex in positions.items()}


def verify_order(report):
    order = vanilla_order(report['biomes'])
    actual = [((s['biome'], s['step'], s['index']), s['recipe']) for s in report['assignments']]
    if actual != list(order.items()):
        raise ValueError(f"unexpected slot or recipe order in {report['dimension']}")


def verify_nether_pair(reports):
    if [r['dimension'] for r in reports] != list(NETHER_PAIR):
        raise ValueError('missing or unexpected translated Nether dimensions')
    for report in reports:
        verify_vanilla_slots(report, NETHER_BIOMES)
        if len(report['assignments']) != 91:
            raise ValueError('expected 91 Nether assignments')
    for key in ('nodes', 'assignments'):
        if reports[0][key] != reports[1][key]:
            raise ValueError(f'translated Nether {key} disagree')
    verify_order(reports[0])


def walk(nodes, roots):
    """Iterative traversal keeps shared inline entries and checks even unattached graphs."""
    seen, active = set(), {}
    for start in roots:
        stack = [(start, False)]
        while stack:
            node, exiting = stack.pop()
            if exiting:
                del active[node]
                seen.add(node)
            elif node in active:
                path = list(active)[active[node]:] + [node]
                raise ValueError("dependency cycle " + " → ".join(nodes[i]['key'] or f"#{i}" for i in path))
            elif node not in seen:
                active[node] = len(active)
                stack.append((node, True))
                for edge in reversed(nodes[node]['children']):
                    stack.append((index(edge['node'], len(nodes), 'node'), False))
    return seen


CAVERN = 'unbound_test:cavern'
BOARD = ('minecraft:nether_wastes', 'minecraft:crimson_forest', 'minecraft:soul_sand_valley')
FIXTURES = (
    ('unbound:testpatcha', (CAVERN,)),
    ('unbound:testpatchb', (CAVERN,)),
    ('unbound:testpatchcontrol', ('unbound_test:excluded',)),
    ('unbound_test:valley/deep', (CAVERN,)),
    ('unbound_test:valley/embers', ('unbound_test:embers',)),
    ('unbound_test:valley/board', BOARD),
)
CAVERN_KEYS = ('unbound_test:extension_test_ore', 'unbound_test:extension_test_patch')
DATA = Path(__file__).resolve().parents[1] / 'src/gametest/resources/data/unbound_test/worldgen'


def verify_patch(rows):
    """Check the two FULL chunks in the exact local order of the Java inspection."""
    plan = '[' + ', '.join(f'ExtensionPlacement[step=6, key=Optional[{key}], biomeFilter=true]'
                          for key in CAVERN_KEYS) + ']'
    headers = [f"I {name} {biome} {plan if biome == CAVERN else '[]'}" for name, (biome,) in FIXTURES[:4]]
    if not rows or not rows[0].isascii() or not rows[0].isdigit() or int(rows[0]) <= 0 or rows[1:5] != headers:
        raise ValueError('missing patch writer or incorrect bound plans')
    previous, west, crossed, ore = None, set(), False, False
    for row in rows[5:]:
        kind, sx, sy, sz = row.split(' ')
        x, y, z = int(sx), int(sy), int(sz)
        current = x // 16, y, z, x
        if (not 0 <= x < 32 or not 0 <= z < 16 or y % 384 != {'P': 64, 'O': 128}.get(kind)
                or previous is not None and current <= previous):
            raise ValueError(f'wrong patch position or order at {row}')
        previous = current
        if kind == 'O':
            ore = True
        elif x == 15:
            west.add((y, z))
        elif x == 16 and (y, z) in west:
            crossed = True
    if not ore or not crossed:
        raise ValueError('missing ore or continuous cross-edge patch')


def verify_registry(nodes):
    """Cross-check the fixed GameTest pack against the vanilla ledger and its own datapack."""
    metadata, selectors, types = {}, {}, {}
    for placed, configured, impl, modifiers, _, branches in vanilla_rows():
        metadata[placed] = configured, impl, [] if modifiers == '-' else modifiers.split(',')
        types[configured] = impl
        if branches != '-':
            for path in branches.split(','):
                parent, branch = path.rsplit('@', 1)
                label = 'choice/' + branch if branch.isdigit() else branch
                selectors.setdefault(parent, {})[label] = placed
    for path in (DATA / 'placed_feature').glob('*.json'):
        placed = json.loads(path.read_text(encoding='utf-8'))
        feature = placed['feature']
        if isinstance(feature, dict):
            configured, impl = None, feature['type']
        else:
            configured = feature
            if feature.startswith('unbound_test:'):
                source = DATA / 'configured_feature' / (feature.split(':')[1] + '.json')
                impl = json.loads(source.read_text(encoding='utf-8'))['type']
            else:
                impl = types[feature]
        metadata['unbound_test:' + path.stem] = configured, impl, [m['type'] for m in placed['placement']]

    if [n['key'] for n in nodes] != sorted(metadata) + [None] * (len(nodes) - len(metadata)):
        raise ValueError('unexpected registered or missing placement')
    if len(walk(nodes, range(len(metadata)))) != len(nodes):
        raise ValueError('orphaned inline placement')
    patches = {}
    for node in nodes[:len(metadata)]:
        key, configured = node['key'], node['configured']
        if metadata[key] != (configured, node['implementation'], node['modifiers']):
            raise ValueError(f'wrong placement metadata for {key}')
        children = node['children']
        if configured in selectors:
            named = [(edge['branch'], nodes[edge['node']]['key']) for edge in children if nodes[edge['node']]['key']]
            if sorted(named) != sorted(selectors[configured].items()):
                raise ValueError(f'wrong selector paths for {key}')
        if node['implementation'] == 'minecraft:random_patch' and configured:
            if patches.setdefault(configured, children) != children:
                raise ValueError(f'different children for shared patch {configured}')
        if key.startswith('unbound_test:'):
            if node['implementation'] != 'minecraft:random_patch':
                if children:
                    raise ValueError(f'unexpected children for {key}')
                continue
            if len(children) != 1 or children[0]['branch'] != 'patch':
                raise ValueError(f'missing patch dependency for {key}')
            replacement = key == CAVERN_KEYS[1]
            impl = 'minecraft:replace_single_block' if replacement else 'minecraft:simple_block'
            modifiers = [] if replacement else ['minecraft:block_predicate_filter']
            if nodes[children[0]['node']] != dict(key=None, configured=None, implementation=impl,
                                                   modifiers=modifiers, children=[]):
                raise ValueError(f'wrong inline patch for {key}')


def verify_registered(reports):
    if [(r['dimension'], tuple(r['biomes'])) for r in reports] != list(FIXTURES):
        raise ValueError('wrong registered dimensions or source biomes')
    nodes = reports[0]['nodes']
    verify_registry(nodes)
    embers = json.loads((DATA / 'biome/embers.json').read_text(encoding='utf-8'))['features']
    expected = {CAVERN: {6: CAVERN_KEYS}, 'unbound_test:excluded': {}, 'unbound_test:embers': dict(enumerate(embers))}
    for report in reports:
        if report['nodes'] != nodes:
            raise ValueError(f"inconsistent placement registry in {report['dimension']}")
        if report['biomes'] == list(BOARD):
            verify_vanilla_slots(report, BOARD)
            verify_order(report)
            continue
        assignments = expected[report['biomes'][0]]
        wanted = [(step, ordinal, key) for step, keys in assignments.items() for ordinal, key in enumerate(keys)]
        if len(report['assignments']) != len(wanted):
            raise ValueError(f"missing or extra assignment in {report['dimension']}")
        for recipe, (step, ordinal, key) in enumerate(wanted):
            slot = report['assignments'][recipe]
            node = nodes[index(slot['node'], len(nodes), 'node')]
            if (node['key'] != key or slot['seedKey'] != key or slot['reason'] is not None
                    or any(type(slot[k]) is not int or slot[k] != v for k, v in
                           [('biome', 0), ('step', step), ('index', ordinal), ('recipe', recipe)])):
                raise ValueError(f'wrong assignment for {key}')


def render(reports):
    if not reports:
        raise ValueError('missing inventory')
    lines = ['# Extension placement selection', '',
             'Counts reflect registered dependencies and placement decisions. Generation and gameplay require separate checks.']
    unsupported = 0
    dimensions = set()
    for report in reports:
        name = report['dimension']
        if name in dimensions:
            raise ValueError(f'duplicate dimension {name}')
        dimensions.add(name)
        nodes, biomes = report['nodes'], report['biomes']
        walk(nodes, range(len(nodes)))
        roots, positions, recipes, rows = set(), {}, {}, []
        for slot in report['assignments']:
            b = index(slot['biome'], len(biomes), 'biome')
            step, ordinal = slot['step'], slot['index']
            if type(step) is not int or step < 0 or type(ordinal) is not int or ordinal != positions.get((b, step), 0):
                raise ValueError(f'invalid slot {b}/{step}/{ordinal}')
            positions[b, step] = ordinal + 1
            n = index(slot['node'], len(nodes), 'node')
            roots.add(n)
            node = nodes[n]
            recipe, reason, seed = slot['recipe'], slot['reason'], slot['seedKey']
            if recipe is None:
                if not reason or seed is not None:
                    raise ValueError('missing rejection reason or unexpected seed')
                unsupported += 1
                decision = reason
            else:
                if type(recipe) is not int or recipe < 0 or reason is not None:
                    raise ValueError('ambiguous recipe decision')
                if recipes.setdefault(recipe, (step, seed)) != (step, seed):
                    raise ValueError('inconsistent recipe step or seed')
                decision = f"recipe {recipe} · {seed or 'ordinal seed'}"
            rows.append(' | '.join([biomes[b], f'{step}.{ordinal}', node['key'] or f'inline #{n}',
                                    node['implementation'], ' → '.join(node['modifiers']) or '—', decision]))
        if set(recipes) != set(range(len(recipes))):
            raise ValueError('missing recipe index')
        reached = walk(nodes, roots)
        unused = sorted(node['key'] for i, node in enumerate(nodes) if node['key'] and i not in reached)
        nested = len(reached - roots)
        lines.extend(['', f'## {name}', '',
                      f'{len(rows)} slots, {len(recipes)} recipes, {len(roots)} direct nodes, '
                      f'{nested} nested {"node" if nested == 1 else "nodes"}, '
                      f'{len(unused)} unreachable registrations.', ''])
        if rows:
            lines.extend(['Biome | Slot | Placement | Implementation | Modifiers | Decision',
                          '--- | --- | --- | --- | --- | ---', *rows, ''])
        lines.extend(['<details><summary>Outside the known extension dependency graph</summary>', '',
                      ', '.join(unused) or 'None', '', '</details>'])
    return '\n'.join(lines) + '\n', unsupported


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('inventory', type=Path)
    args = parser.parse_args()
    try:
        text, unsupported = render(json.loads(args.inventory.read_text(encoding='utf-8')))
    except (OSError, ValueError, TypeError, KeyError) as error:
        parser.exit(1, f'Invalid extension inventory: {error}\n')
    print(text)
    print(f'Assignments without a recipe — {unsupported}')
    return 2 if unsupported else 0


if __name__ == '__main__':
    raise SystemExit(main())
