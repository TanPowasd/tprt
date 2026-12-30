"""P6 action index and P8/P9 scope checks. No network or world needed."""
from collections import Counter
from copy import deepcopy
from functools import cache
import re
import unittest

import contracts as c

ROOT = c.ROOT / 'src/p0GameTest'
SCENARIOS = ROOT / 'resources/p6/scenarios.json'
GAME = ROOT / 'java/org/mylove/tprt/p0'
TITLES = {'dawn', 'enchantment', 'phantom_hurl'}
ISOLATED = {'aqua_attr', 'soul_convergence'}
EXCLUSIONS = TITLES | ISOLATED
SPECIAL = {**dict.fromkeys(TITLES, '保留名称'), **dict.fromkeys(ISOLATED, '独立模块'),
           'overlimit': '隔离标签', 'furnace_core': '隔离标签',
           'precision_stab': '需外部武器', 'millennium': '规则'}


@cache
def java_source(file):
    return c.COMMENTS.sub(lambda m: ' ' if m[0].startswith('/') else m[0], c.decode(file.read_bytes()))


def methods():
    functions = set()
    for file in GAME.glob('*.java'):
        code = java_source(file)
        for args, name in re.findall(r'@GameTest\(([^)]*)\)\s+public static void (\w+)\s*\(GameTestHelper ', code):
            if not re.search(r'required\s*=\s*false', args):
                functions.add(file.stem + '.' + name)
    return functions


@cache
def scenario_source(symbol):
    """Inspect the marked method and its fixture calls, ignoring comments and braces inside strings."""
    cls, name = symbol.split('.')
    code = java_source(GAME / (cls + '.java'))
    found = re.search(r'\b(?:void|Arrow)\s+' + re.escape(name) + r'\s*\(GameTestHelper [^)]*\)[^{]*\{', code)
    if not found:
        raise ValueError('missing scenario helper ' + symbol)
    depth = 1
    for token in c.TOKEN.finditer(code, found.end()):
        depth += (token[0] == '{') - (token[0] == '}')
        if not depth:
            block = code[found.end():token.start()]
            break
    else:
        raise ValueError('unterminated method ' + symbol)
    if cls == 'ArrowChainTests':
        if 'launch(h,' in block:
            block += scenario_source('ArrowChainTests.launch')
        for key, value in re.findall(r'\b([A-Z_]+)\s*=\s*"([\w_]+)"', code):
            if re.search(r'\b' + key + r'\b', block):
                block += ' "' + value + '"'
    for helper in re.findall(r'\b((?:SpellScenarios|MechanicsTests|TargetingTests)\.\w+)\(h(?:elper)?[,)]', block):
        block += scenario_source(helper)
    return block


def java_mentions(name, info, routes):
    tokens = {name, '"' + name + '"', '"tprt:' + name + '"'}
    if 'source' in info:
        tokens.add(info['java'].split('.')[-1].lower())
        qualified = 'org.mylove.tprt.' + info['source'][:-5].replace('/', '.')
        tokens.add('"' + qualified.lower() + '"')
    return any(token[0].lower() in tokens for route in routes for token in c.TOKEN.finditer(scenario_source(route)))


def route_errors(cases, reference, available):
    expected = set(reference['modifiers'])
    if expected != set(cases):
        yield 'wrong IDs: ' + str(sorted(expected ^ set(cases)))
    for name, row in cases.items():
        if not row['check'].strip() or (not row['tests']) != (name in TITLES):
            yield 'empty coverage: ' + name
        allowed = {SPECIAL[name]} if name in SPECIAL else {'场景', '属性', '构建'}
        if row['kind'] not in allowed:
            yield 'wrong scope: ' + name
        if len(set(row['tests'])) != len(row['tests']):
            yield 'duplicate test: ' + name
        for test in row['tests']:
            if test not in available:
                yield 'unknown required test: ' + test


class ActionContracts(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.ref = c.parse(c.FIXTURE.read_bytes())
        cls.cases = c.parse(SCENARIOS.read_bytes())
        cls.available = methods()

    def test_each_id_has_a_real_test_or_a_documented_title(self):
        self.assertEqual([], list(route_errors(self.cases, self.ref, self.available)))
        expected = c.parse((ROOT / 'resources/p0/extended.json').read_bytes())
        self.assertEqual(set(self.cases) - EXCLUSIONS, set(expected['modifiers']))
        self.assertEqual({'overlimit', 'furnace_core'}, {k for k, r in self.cases.items() if r['kind'] == '隔离标签'})

    def test_removed_id_typo_empty_test_and_wrong_external_label_are_detected(self):
        cases = deepcopy(self.cases)
        del cases['soul_puncture']
        cases['automation']['tests'].clear()
        cases['soul_convergence']['kind'] = '场景'
        cases['elegy_of_world_end']['tests'] = ['CombatChainTests.noSuchTest']
        errors = list(route_errors(cases, self.ref, self.available))
        self.assertEqual(4, len(errors))
        for text in ('soul_puncture', 'automation', 'soul_convergence', 'noSuchTest'):
            self.assertTrue(any(text in message for message in errors))

    def test_external_and_partial_paths_remain_identifiable(self):
        cases = deepcopy(self.cases)
        cases['precision_stab']['kind'] = '场景'
        cases['blood_of_hydra']['kind'] = '保留名称'
        cases['furnace_core']['kind'] = '场景'
        cases['dark_condensation']['tests'] *= 2
        self.assertCountEqual(list(route_errors(cases, self.ref, self.available)), [
            'wrong scope: precision_stab', 'wrong scope: blood_of_hydra',
            'wrong scope: furnace_core', 'duplicate test: dark_condensation'])
        self.assertEqual({'MeleeGameplayTests.playerDamageAndSideEffects',
                          'WorldEndGameplayTests.oneHitFloorOnlyForMatchingAttacker'},
                         set(self.cases['precision_stab']['tests']))

    def test_java_routes_refer_to_the_modifier_under_test(self):
        # An existing method name alone is insufficient evidence for a Java registration.
        for name, info in self.ref['modifiers'].items():
            if 'java' in info:
                self.assertTrue(java_mentions(name, info, self.cases[name]['tests']), name)
        for name, unrelated in [('elegy_of_world_end', 'CombatChainTests.projectileThenAttackerThenDefender'),
                                ('overlimit', 'AccessoryGameplayTests.furnaceTemperatureAndStacking')]:
            self.assertIn(unrelated, self.available)
            self.assertFalse(java_mentions(name, self.ref['modifiers'][name], [unrelated]))

    def test_profiles_cover_the_active_data_modules(self):
        # Enforce the correspondence between a module type and the GameTest that exercises it.
        for name, info in self.ref['modifiers'].items():
            if 'json' not in info or 'java' in info or name in ISOLATED:
                continue
            data = c.parse((c.ROOT / c.RES / info['json']).read_bytes())
            types = {v['type'] for v in data.get('modules', [])}
            for group, test in [
                ({'tprt:multi_curio_attribute'}, 'DataEffectTests.activeCurioModifiers'),
                ({'tconstruct:modifier_slot', 'tconstruct:stat_boost'}, 'DataGameplayTests.statAndSlotEffects'),
                ({'tconstruct:attribute'}, 'DataGameplayTests.sixEquipmentSlotsAndRemoval')
            ]:
                if types & group:
                    self.assertIn(test, self.cases[name]['tests'], name)

    def test_p8_p9_keep_the_p5_registry_protocol_and_game_data(self):
        base = c.reviewed_reference(self.ref, c.REVIEWS[:c.REVIEWS.index('p8-projectiles.json')])
        now = c.reviewed_reference(self.ref, c.REVIEWS[:c.REVIEWS.index('p9-streams.json') + 1])
        for key in base.keys() - {'implementation'}:
            self.assertEqual(base[key], now[key], key)
        prior = base['implementation']
        changed = {key for key, value in now['implementation'].items() if prior.get(key) != value}
        self.assertLessEqual(prior.keys(), now['implementation'].keys())
        self.assertEqual(19, len(changed))
        self.assertEqual(Counter({'client': 4, 'Modifiers': 5, 'compat': 4, 'hooks': 3,
                                  'common': 1, 'network': 1, 'pool': 1}),
                         Counter(key.split('/')[0] for key in changed))
        self.assertEqual({'soul_puncture', 'cursed_spirit_arrow', 'elegy_of_world_end',
                          'what_do_you_do_at_the_end_of_the_world'},
                         {k for k, row in self.ref['modifiers'].items() if row.get('source') in changed})

    def test_mutations_in_new_implementation_do_not_match_the_review(self):
        current = c.reviewed_reference(self.ref)['implementation']
        for path, old, replacement in [
            ('compat/Cataclysm/Modifiers/SoulArrowTracking.java', 'now <= tracking.homingUntil', 'now < tracking.homingUntil'),
            ('compat/Cataclysm/Modifiers/ArrowReplacement.java', 'Pickup.DISALLOWED', 'Pickup.ALLOWED'),
            ('Modifiers/re/ElegyMarks.java', 'target.getHealth() <= mark.storedDamage()', 'target.getHealth() < mark.storedDamage()'),
            ('Modifiers/re/WorldEndAnchor.java', 'stack.getItem() != saved.item', 'false'),
            ('hooks/curio/CurioDispatch.java', 'tool.isBroken()', 'false'),
            ('client/PendingArrowVisuals.java', 'RETRIES = 100', 'RETRIES = 99'),
            ('client/DestinyHudRenderer.java', 'ageTicks < 8L', 'ageTicks < 4L'),
            ('network/HudSyncStream.java', 'tick % interval == 0', 'tick % interval == 1'),
            ('pool/PoolHudSyncManager.java', 'levels.damagePool() > 0.05f', 'levels.damagePool() >= 0.05f'),
        ]:
            filename = c.JAVA + path
            src = (c.ROOT / filename).read_bytes()
            self.assertIn(old.encode(), src)
            self.assertEqual(current[path], c.inventory({filename: src})['implementation'][path])
            bad = c.inventory({filename: src.replace(old.encode(), replacement.encode(), 1)})
            self.assertNotEqual(current[path], bad['implementation'][path])
