"""Evaluate the declared loading rules. This is not a simulated Forge world."""
from __future__ import annotations

from functools import lru_cache
import json
from pathlib import Path

from contracts import REPORT, RES, ROOT, FIXTURE, dump, parse, digest

FLAGS = ('cataclysm', 'irons_spellbooks', 'iceandfire', 'create', 'immortalers_delight',
         'cloudertinker', 'goety', 'sakuratinker', 'traveloptics', 'farmersdelight', 'ae2',
         'force_integration_materials', 'forge:storage_blocks/knightmetal')
COUNT = 1 << len(FLAGS)
ALL = (1 << COUNT) - 1


@lru_cache(None)
def enabled(flag):
    index = FLAGS.index(flag)
    return sum(1 << n for n in range(COUNT) if n & (1 << index))


def mask(rule):
    if isinstance(rule, list):
        result = ALL
        for r in rule:
            result &= mask(r)
        return result
    kind = rule['type']
    if kind == 'forge:mod_loaded':
        return enabled(rule['modid'])
    if kind == 'tconstruct:config':
        return enabled(rule['prop'])
    if kind == 'mantle:tag_filled':
        return enabled(rule['tag'])
    if kind == 'forge:and':
        return mask(rule['values'])
    if kind == 'forge:or':
        result = 0
        for child in rule['values']:
            result |= mask(child)
        return result
    raise ValueError('Unhandled condition ' + kind)


def evaluate(files, catalog):
    groups = {'modifiers': {}, 'materials': {}, 'recipes': {}}
    for key, row in catalog['modifiers'].items():
        gate = row.get('gate')
        bits = 0 if not gate else ALL if gate == 'core' else enabled(gate)
        if 'json' in row:
            bits |= mask(parse(files[RES + row['json']]).get('condition', []))
        groups['modifiers'][key] = bits
    # Recipes use Forge's plural list, materials use the TConstruct singular field.
    # Both raw fields (including entries that have both) are separately locked.
    for group, directory, field in [('materials', 'tinkering/materials/definition', 'condition'),
                                    ('recipes', 'recipes', 'conditions')]:
        prefix = RES + 'data/tprt/' + directory + '/'
        for file, raw in files.items():
            if file.startswith(prefix) and file.endswith('.json'):
                groups[group][file[len(prefix):-5]] = mask(parse(raw).get(field, []))
    return groups


def fingerprints(groups):
    return {kind: digest(dump({k: hex(v) for k, v in masks.items()}).encode())
            for kind, masks in groups.items()}


def ids(masks, *flags):
    bit = 1 << sum(1 << FLAGS.index(flag) for flag in flags)
    return {k for k, bits in masks.items() if bits & bit}


def coverage(groups, catalog, live):
    """The table distinguishes offline, reference server and not-in-profile coverage."""
    names = parse((ROOT / RES / 'assets/tprt/lang/zh_cn.json').read_bytes())
    fixtures = ROOT / 'src/p0GameTest/resources/p0'
    minimal = parse((fixtures / 'minimal.json').read_bytes())['modifiers']
    extended = parse((fixtures / 'extended.json').read_bytes())['modifiers']
    forced = dict(live['modifiers'])
    forced.update(parse((fixtures / 'forced-additions.json').read_bytes())['modifiers'])
    lines = ['# P0 词条覆盖范围', '', '基准提交 ' + catalog['commit'][:7] + '。以下为参考环境的覆盖范围，当次执行结果见各测试报告。',
             '条件组合数按 13 个独立开关计算，仅描述声明。各服数字为已加载词条的 Hook 数，0 包括标记和事件型词条，横线表示未加载。',
             '已加载项都通过 API 做两级装卸、存读及重载检查。正常获取、全部特殊效果和客户端表现另行验收。',
             '', '| ID | 名称 | Java 入口 | 数据定义 | 声明组合数 | 最小依赖 | 默认服 | 强制材料 | 扩展服 | 备注 |',
             '| --- | --- | --- | --- | ---: | ---: | ---: | ---: | ---: | --- |']
    for key, row in sorted(catalog['modifiers'].items()):
        counts = [str(len(server[key]['hooks'])) if key in server else '—'
                  for server in (minimal, live['modifiers'], forced, extended)]
        status = {'aqua_attr': '独立模块测试，未加载 Traveloptics',
                  'soul_convergence': '独立模块测试，未加载 SakuraTinker',
                  'tears_of_the_pearl_of_the_sea': '最小服仅有 JSON，另测有无灾变时的盾挡事件',
                  'enchanting': '默认服仅有 JSON，扩展服有同名覆盖'}.get(key, '')
        if not groups['modifiers'][key]:
            status = '名称保留，未匹配到本地实现'
        java = row.get('gate', '—')
        if key == 'breaking_through':
            java = '骑枪标记'
        name = names.get('modifier.tprt.' + key, '—')
        lines.append('| ' + ' | '.join([key, name, java, '有' if 'json' in row else '—',
                     str(groups['modifiers'][key].bit_count()), *counts, status]) + ' |')
    REPORT.mkdir(parents=True, exist_ok=True)
    (REPORT / 'coverage.md').write_text('\n'.join(lines) + '\n', encoding='utf-8')


if __name__ == '__main__':
    from contracts import working
    catalog = parse(FIXTURE.read_bytes())
    result = evaluate(working(), catalog)
    live = parse((ROOT / 'src/p0GameTest/resources/p0/forge.json').read_bytes())
    coverage(result, catalog, live)
    print(json.dumps(fingerprints(result), indent=2))
