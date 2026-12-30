"""Diagnostic invariants and deliberate regressions. All mutations are in memory."""
import unittest
from collections import Counter

import contracts as c
import matrix as m


class Baseline(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.ref = c.parse(c.FIXTURE.read_bytes())
        cls.files = c.working()
        cls.got = c.inventory(cls.files)
        cls.mods = cls.got['modifiers']
        cls.masks = m.evaluate(cls.files, cls.got)
        cls.live = c.parse((c.ROOT / 'src/p0GameTest/resources/p0/forge.json').read_bytes())

    def test_registration_sources(self):
        java = {k for k, v in self.mods.items() if 'java' in v}
        data = {k for k, v in self.mods.items() if 'json' in v}
        titles = {k for k, v in self.mods.items() if v.get('languages') == ['en_us', 'zh_cn']}
        self.assertEqual((116, 97, 213, 214), (len(java), len(data), len(titles), len(self.mods)))
        self.assertEqual({'enchanting', 'tears_of_the_pearl_of_the_sea'}, java & data)
        self.assertEqual({'dawn', 'enchantment', 'phantom_hurl'}, titles - (java | data))
        self.assertEqual({'source_alloy_spell_cloth'}, (java | data) - titles)
        self.assertEqual(java, set(c.parse((c.FIXTURE.parent / 'hooks.json').read_bytes())))
        self.assertEqual(self.ref['modifiers'], self.mods)

    def test_languages_and_book(self):
        zh, en = [c.parse(self.files[c.RES + c.LANG + code + '.json']) for code in ('zh_cn', 'en_us')]
        self.assertEqual(set(zh), set(en))
        self.assertEqual(1017, len(zh))
        for lang in zh, en:
            self.assertEqual(707, sum(key.startswith('modifier.tprt.') for key in lang))
            for suffix in ('description', 'flavor'):
                self.assertEqual('', lang['modifier.tprt.millennium.' + suffix])
        prefix = c.RES + 'assets/tconstruct/book/encyclopedia/zh_cn/'
        pages = [k for k in self.files if k.startswith(prefix)]
        self.assertEqual(110, len(pages))
        for k in pages:
            self.assertEqual(c.parse(self.files[k]).get('modifier_id'),
                             c.parse(self.files[k.replace('/zh_cn/', '/en_us/')]).get('modifier_id'), k)

    def test_material_traits_and_hidden_items(self):
        prefix = c.RES + 'data/tprt/tinkering/materials/'
        def material_ids(folder):
            sub = prefix + folder + '/'
            return {k[len(sub):-5] for k in self.files if k.startswith(sub) and k.endswith('.json')}
        self.assertEqual(37, len(material_ids('definition')))
        self.assertEqual(material_ids('definition'), material_ids('stats'))
        self.assertEqual(material_ids('definition') | {'lriron'}, material_ids('traits'))
        data = c.parse(self.files[prefix + 'definition/chtholly.json'])
        self.assertTrue(data['hidden'])
        self.assertFalse(data['craftable'])
        files = [k for k in self.files if k.startswith(c.RES+'data/') and '/tinkering/materials/traits/' in k]
        self.assertEqual(56, len(files))
        for k in files:
            row = c.parse(self.files[k])
            for group in [row.get('default', []), *row.get('perStat', {}).values()]:
                for value in group:
                    if value['name'].startswith('tprt:'):
                        self.assertIn(value['name'][5:], self.mods, k)

    def test_modifier_recipes(self):
        root = c.RES + 'data/tprt/recipes/tools/modifiers/'
        recipes = [c.parse(v) for k, v in self.files.items() if k.startswith(root)]
        self.assertEqual(Counter({'tconstruct:modifier': 102, 'tconstruct:modifier_salvage': 67,
                                  'tconstruct:swappable_modifier': 10, 'tconstruct:incremental_modifier': 2}),
                         Counter(row['type'] for row in recipes))
        swaps = [row['result'] for row in recipes if row['type'] == 'tconstruct:swappable_modifier']
        self.assertEqual({'tprt:enchanting'}, {row['name'] for row in swaps})
        self.assertEqual({'fire', 'ice', 'aqua', 'ender', 'lightning', 'holy', 'eldritch', 'evocation', 'blood', 'nature'},
                         {row['value'] for row in swaps})
        self.assertIn('tprt:enchantment', [row.get('modifier') for row in recipes])

    def test_all_condition_combinations(self):
        self.assertEqual(8192, m.COUNT)
        self.assertEqual({
            'modifiers': '0d3d2ca01b6b34ca7fb0508b94c71af6b7e04ff0dd7ee62c177a16e0317a3f52',
            'materials': '950d8382c7bbfc90f4187e019da32cfb1ab79ce11bea69ff51248e2bc27baafc',
            'recipes': 'b1f85d9dd4999519d6bd9d46c4ea76d47aaf792e651d474d06485deed47eee42'
        }, m.fingerprints(self.masks))
        for group, (base, full) in {'modifiers': (81,211), 'materials': (5,37), 'recipes': (121,420)}.items():
            self.assertEqual(base, len(m.ids(self.masks[group])))
            self.assertEqual(full, len(m.ids(self.masks[group], *m.FLAGS)))
            self.assertEqual(set(self.live[group]), m.ids(self.masks[group], 'cataclysm', 'forge:storage_blocks/knightmetal'))
        m.coverage(self.masks, self.got, self.live)

    def test_forced_materials_profile(self):
        delta = c.parse((c.ROOT / 'src/p0GameTest/resources/p0/forced-additions.json').read_bytes())
        logs = c.parse((c.FIXTURE.parent / 'diagnostics.json').read_bytes())['forced']
        failed = {s.removeprefix('recipe tprt:') for s in logs if s.startswith('recipe tprt:')}
        self.assertEqual(46, len(failed))
        for group in self.masks:
            active = set(self.live[group]) | set(delta.get(group, {}))
            declared = m.ids(self.masks[group], 'cataclysm', 'forge:storage_blocks/knightmetal', 'force_integration_materials')
            self.assertEqual(set(), active - declared)
            self.assertEqual(failed if group == 'recipes' else set(), declared - active)

    def test_extended_profile(self):
        extended = c.parse((c.ROOT / 'src/p0GameTest/resources/p0/extended.json').read_bytes())
        flags = set(m.FLAGS) - {'force_integration_materials', 'sakuratinker', 'traveloptics'}
        for group in self.masks:
            active = set(extended[group])
            declared = m.ids(self.masks[group], *flags)
            self.assertEqual(set(), active - declared)
            missing = {'materials/immortalers_delight/sniffer_fur/material_block'} if group == 'recipes' else set()
            self.assertEqual(missing, declared - active)
        self.assertEqual({'aqua_attr', 'soul_convergence'},
                         m.ids(self.masks['modifiers'], *m.FLAGS) - set(extended['modifiers']))
        self.assertTrue(all(k in extended['modifiers'] for k, v in self.mods.items() if 'java' in v))

    def test_minimal_profile(self):
        minimal = c.parse((c.ROOT / 'src/p0GameTest/resources/p0/minimal.json').read_bytes())
        logs = c.parse((c.FIXTURE.parent / 'diagnostics.json').read_bytes())['minimal']
        failed = {k.removeprefix('recipe tprt:') for k in logs if k.startswith('recipe tprt:')}
        self.assertEqual(3, len(failed))
        for group, mask in self.masks.items():
            expected = m.ids(mask, 'forge:storage_blocks/knightmetal')
            self.assertEqual(expected - (failed if group == 'recipes' else set()), set(minimal[group]))
        self.assertEqual(81, len(minimal['modifiers']))
        self.assertNotIn('cursed_spirit_arrow', minimal['modifiers'])
        self.assertIn('tears_of_the_pearl_of_the_sea', minimal['modifiers'])

    def test_missing_registration_even_with_equal_count(self):
        key = c.JAVA + 'registries/ModifierRegistry.java'
        mutated = self.files[key].replace(b'register("lance_charge"', b'register("another_id"')
        # Keep all implementation classes available for resolution.
        altered = c.inventory({**self.files, key: mutated})
        self.assertEqual(116, sum('java' in r for r in altered['modifiers'].values()))
        self.assertNotIn('java', altered['modifiers']['lance_charge'])
        self.assertIn('another_id', altered['modifiers'])

    def test_changed_hook_priority_and_luck_boundary(self):
        for name, old, new in [('Modifiers/re/even_as_the_sun_sets.java', b'EventPriority.HIGHEST', b'EventPriority.LOWEST'),
                               ('Modifiers/special/lucky_strike.java', b'random > x', b'random >= x')]:
            key = c.JAVA + name
            mutated = c.inventory({key: self.files[key].replace(old, new, 1)})
            self.assertNotEqual(self.ref['implementation'][name], mutated['implementation'][name])
            if b'Priority' in old:
                self.assertNotEqual(self.ref['events'][name], mutated['events'][name])

    def test_targeting_review_is_exact_and_preserves_p0(self):
        expected = c.reviewed_reference(self.ref, ('p2-targeting.json',))
        current = c.reviewed_reference(self.ref)
        reviewed = {'Modifiers/re/' + name + '.java'
                    for name in ('before_i_vanish', 'even_as_the_sun_sets', 'TargetSelection')}
        self.assertEqual(reviewed, {k for k, v in expected['implementation'].items()
                                    if self.ref['implementation'].get(k) != v})
        for path in reviewed:
            self.assertEqual(current['implementation'][path], self.got['implementation'][path])
        for filename, old, new in [('TargetSelection', b'bestDistance) < 0', b'bestDistance) <= 0'),
                                   ('before_i_vanish', b'0.65f', b'0.66f'),
                                   ('even_as_the_sun_sets', b'GUARD_INTERVAL_TICKS = 10', b'GUARD_INTERVAL_TICKS = 11')]:
            path = 'Modifiers/re/' + filename + '.java'
            src = self.files[c.JAVA + path]
            self.assertIn(old, src)
            candidate = c.inventory({c.JAVA + path: src.replace(old, new, 1)})
            self.assertNotEqual(current['implementation'][path], candidate['implementation'][path])

    def test_p3_trait_contracts_and_registration_move(self):
        review = c.parse((c.ROOT / 'contracts/reviews/p3-traits.json').read_bytes())
        declarations = review['traitDeclarations']
        self.assertEqual(7, len(declarations))
        self.assertEqual(181, sum(v['fields'] for v in declarations.values()))
        for local, expected in declarations.items():
            actual = c.trait_declarations(self.files[c.JAVA + local])
            self.assertEqual(expected['digest'], c.digest(c.dump(actual).encode()), local)
        # Follow the one moved listener through the import change. No new/dropped subscription.
        def listeners(data):
            return Counter(line.replace('org.mylove.tprt.compat.IronsSpellBooks.hooks.TprtIssEvents.class',
                                        'TprtIssEvents.class') for group in data['events'].values() for line in group)
        self.assertEqual(listeners(self.ref), listeners(self.got))
        self.assertEqual(1, listeners(self.got)['MinecraftForge.EVENT_BUS.register(TprtIssEvents.class);'])
        self.assertEqual(self.ref['registries'], self.got['registries'])
        self.assertEqual(self.ref['hooks'], self.got['hooks'])
        self.assertEqual(self.ref['network'], self.got['network'])
        self.assertEqual(self.ref['mixins'], self.got['mixins'])

    def test_p4_only_changes_three_presence_queries_and_their_helper(self):
        stages = ('p2-targeting.json', 'p3-registration.json', 'p3-traits.json')
        prior = c.reviewed_reference(self.ref, stages)
        current = c.reviewed_reference(self.ref, (*stages, 'p4-carriers.json'))
        paths = {'Modifiers/re/' + name + '.java' for name in
                 ('ChthollyCarrier', 'elegy_of_world_end', 'even_as_the_sun_sets', 'happiest_girl_in_the_world')}
        self.assertEqual(paths, {k for k, v in current['implementation'].items()
                                 if prior['implementation'].get(k) != v})
        for key in current.keys() - {'implementation'}:
            self.assertEqual(prior[key], current[key], key)
        for path, old, new in [
            ('Modifiers/re/ChthollyCarrier.java', b'getLevel() > 0', b'getLevel() >= 0'),
            ('Modifiers/re/ChthollyCarrier.java', b'ToolStack.from(stack).isBroken()', b'false'),
            ('Modifiers/re/elegy_of_world_end.java', b'ChthollyCarrier.ELEGY', b'ChthollyCarrier.CHARM'),
            ('common/chtholly/ChthollyHudSyncManager.java', b'SYNC_INTERVAL_TICKS = 4', b'SYNC_INTERVAL_TICKS = 5'),
        ]:
            src = self.files[c.JAVA + path]
            self.assertIn(old, src)
            altered = c.inventory({c.JAVA + path: src.replace(old, new, 1)})
            self.assertNotEqual(current['implementation'][path], altered['implementation'][path])

    def test_p5_jar_includes_internal_classes_once_and_excludes_test_code(self):
        paths = {'pool/PoolTickBatch.class', 'common/modifier/HookApiIndex$InterfaceBytecodeMeta.class'}
        names = Counter(paths)
        self.assertEqual([], list(c.class_errors(names, paths)))
        names['pool/PoolTickBatch.class'] += 1
        names['common/modifier/HookApiIndex$InterfaceBytecodeMeta.class'] -= 1
        names['p0/SceneProfile.class'] += 1
        delta = list(c.class_errors(names, paths))
        self.assertEqual(3, len(delta))
        for text in ('packaged 0 times', 'packaged 2 times', 'unexpected class: p0/SceneProfile.class'):
            self.assertTrue(any(text in line for line in delta))
        self.assertTrue(list(c.class_errors(Counter(), set())))

    def test_p5_keeps_all_traits_and_limits_each_internal_change(self):
        phases = {
            'p5-hooks.json': {'common/modifier/' + s + '.java' for s in
                              ('TprtAllInOneModifier', 'HookApiIndex', 'HookBridgeCompiler')},
            'p5-pool.json': {'pool/' + s + '.java' for s in
                             ('EntityPoolManager', 'PoolTickBatch', 'PoolPolicyCollector')},
            'p5-rust.json': {'native/tprt_pool/src/' + s + '.rs' for s in ('lib', 'jni_sys', 'tick_buffers')},
            'p5-priority.json': {'native/tprt_pool/csrc/tprt_ops.c'},
            'p5-homing.json': {'native/tprt_pool/csrc/tprt_ops.c', 'native/tprt_pool/src/ops.rs'},
        }
        stages = ['p2-targeting.json', 'p3-registration.json', 'p3-traits.json', 'p4-carriers.json']
        previous = c.reviewed_reference(self.ref, stages)
        for phase, allowed in phases.items():
            stages.append(phase)
            current = c.reviewed_reference(self.ref, stages)
            self.assertEqual(allowed, {k for k, v in current['implementation'].items()
                                       if v != previous['implementation'].get(k)}, phase)
            for key in current.keys() - {'implementation'}:
                self.assertEqual(previous[key], current[key], key)
            previous = current
        edited = set.union(*phases.values())
        for row in self.mods.values():
            if 'source' in row:
                self.assertNotIn(row['source'], edited)
        # The P5 ownership check stops at its own review. Mutations, however, must
        # diverge from today's approved source even when a later phase edits that file.
        approved = c.reviewed_reference(self.ref)['implementation']
        for path, old, new in [
            ('pool/PoolPolicyCollector.java', b'HEAD, EquipmentSlot.CHEST', b'CHEST, EquipmentSlot.HEAD'),
            ('pool/PoolTickBatch.java', b'batchHealApply[index]', b'batchDmgApply[index]'),
            ('common/modifier/HookBridgeCompiler.java', b'INVOKEINTERFACE', b'INVOKEVIRTUAL'),
            ('native/tprt_pool/src/ops.rs', b'best_score * 4.0', b'best_score * 3.9'),
            ('native/tprt_pool/csrc/tprt_ops.c', b'lanes[bit] < best_score', b'lanes[bit] <= best_score'),
        ]:
            file = path if path.startswith('native/') else c.JAVA + path
            self.assertIn(old, self.files[file])
            self.assertEqual(approved[path], self.got['implementation'][path])
            modified = c.inventory({file: self.files[file].replace(old, new, 1)})
            self.assertNotEqual(approved[path], modified['implementation'][path])

    def test_resource_mutations(self):
        for k, old, new in [
            (c.LANG + 'zh_cn.json', b'"modifier.tprt.millennium.flavor": ""', b'"other": ""'),
            ('data/tprt/tinkering/materials/traits/chtholly.json', b'"level": 1', b'"level": 2'),
            ('data/tprt/tinkering/modifiers/abyss_call.json', b'forge:or', b'forge:and'),
            ('tprt.mixins.json', b'LivingEntityPoolMixin', b'ChangedMixin')]:
            before = self.files[c.RES + k]
            after = before.replace(old, new, 1)
            self.assertNotEqual(self.ref['resources'][k], c.digest(c.resource_bytes(k, after)), k)
            self.assertTrue(list(c.changes(c.parse(before), c.parse(after))), k)
        with self.assertRaisesRegex(ValueError, 'duplicate'):
            c.resource_bytes('bad.json', b'{"a":{"effect":1,"effect":2}}')
        self.assertEqual(c.resource_bytes('x.json', b'{"a":1, "b":2}'), c.resource_bytes('x.json', b'{"b":2,"a":1}'))
        self.assertNotEqual(c.resource_bytes('x.json', b'[1,2]'), c.resource_bytes('x.json', b'[2,1]'))


if __name__ == '__main__':
    unittest.main()
