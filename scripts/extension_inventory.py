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


def vanilla_slots(biomes):
    """Invert the independently checked 1.20.1 registration ledger for vanilla-only fixtures."""
    reference = Path(__file__).resolve().parents[1] / 'src/test/resources/golden/vanilla-features-1.20.1.tsv'
    wanted = set(biomes)
    slots = {}
    with reference.open(encoding='utf-8') as source:
        next(source)
        for row in source:
            placed, configured, implementation, modifiers, incoming, _ = row.rstrip('\n').split('\t')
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
