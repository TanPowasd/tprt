"""Compare two packaged mod builds in four unmodified Forge profiles plus one isolated tag control."""
from __future__ import annotations

import argparse
import collections
import hashlib
import json
from pathlib import Path
import re
import shutil
import sys

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'tools/p5'))
import verify_release as packed
import contracts as c

STAGE = ROOT / 'build/p689'
INDEX = ROOT / 'src/p0GameTest/resources/p6/scenarios.json'
LABELS = ('p5', 'candidate')
PROFILES = (*packed.PROFILES, 'tagged')


def read(path):
    return c.parse(path.read_bytes())


def suite_hash():
    paths = [ROOT / p for p in ('tools/p5/packed.gradle', 'tools/p5/world.gradle', 'tools/p6/charm.gradle',
                                'tools/p5/verify_release.py', 'tools/p1/review.gradle', 'build.gradle')]
    for folder in ('src/p0GameTest', 'tools/p1/java', 'tools/p5/java', 'tools/p5/packed', 'tools/p6/charm'):
        paths += [p for p in (ROOT / folder).rglob('*') if p.is_file()]
    content = hashlib.sha256()
    for path in sorted(paths):
        content.update(path.relative_to(ROOT).as_posix().encode() + b'\0')
        content.update(hashlib.sha256(path.read_bytes()).digest())
    return content.hexdigest()


def save_hash(root):
    """Identify the exact input clone for --resume, never record its local path or player names."""
    digest = hashlib.sha256()
    if not (root / 'level.dat').is_file():
        raise ValueError('Missing level.dat in the supplied world copy')
    for path in sorted(root.rglob('*')):
        if path.is_file() and path.name != 'session.lock':
            digest.update(path.relative_to(root).as_posix().encode() + b'\0')
            with path.open('rb') as source:
                child = hashlib.sha256()
                for block in iter(lambda: source.read(1024 * 1024), b''):
                    child.update(block)
                digest.update(child.digest())
    return digest.hexdigest()


def launch(args, name, arm, jar, digest, suite, *, reference_arm=LABELS[0]):
    profile = 'extended' if name == 'tagged' else name
    run = argparse.Namespace(**vars(args))
    run.work = args.work / 'controls' if name == 'tagged' else args.work
    target = run.work / profile / arm
    receipt = target / 'tests.json'
    replay = args.save is not None and profile == 'default'
    info = dict(sha256=digest, tests=suite, replay=replay, copy=bool(replay and args.open_copy))
    if replay:
        info['inputSave'] = save_hash(args.save)
    if args.resume and receipt.is_file() and read(receipt) == info:
        return
    receipt.unlink(missing_ok=True)
    actions = ROOT / f'build/p0/{profile}-actions.json'
    actions.unlink(missing_ok=True)
    other = ['-I', 'tools/p6/charm.gradle'] if name == 'tagged' else []
    packed.execute(run, profile, arm, jar, digest, reference_arm=reference_arm, extra_args=other)
    if replay and info['inputSave'] != save_hash(args.save):
        raise ValueError('The input save changed during the replay')
    if suite != suite_hash():
        raise ValueError('The test sources changed during the run')
    marker = read(target / 'passed.json')
    required = 79 + int(replay) + (4 if profile == 'extended' else 0)
    if marker['passed'] < required or '[P6 scenarios]' not in (target / 'gradle.log').read_text('utf8', errors='replace'):
        raise ValueError(f'Missing required tests in {target}')
    shutil.copyfile(actions, target / 'actions.json')
    receipt.write_text(json.dumps(info, indent=2) + '\n', encoding='utf8')


def check_execution(path, profile, marker, actions):
    log = (path / 'gradle.log').read_text('utf8', errors='replace')
    passed = re.findall(r'All (\d+) required tests passed', log)
    required = 79 + int(marker['saveReplay']) + (4 if profile == 'extended' else 0)
    backend = 'java-fallback' if profile == 'forced' else 'rust-jni'
    if (passed != [str(marker['passed'])] or marker['passed'] < required or 'BUILD SUCCESSFUL' not in log
            or 'failed!' in log or marker['backend'] != backend or f"Initialized backend '{backend}'" not in log):
        raise ValueError(f'Incomplete or inconsistent test log in {path}')
    evidence = actions['evidence']
    methods = {test for tests in evidence.values() for test in tests}
    actual = re.findall(r'\[P6 scenarios\] active=(\d+) methods=(\d+)', log)
    if actual != [(str(len(actions['active'])), str(len(methods)))]:
        raise ValueError(f'Unexpected scenario counts in {path}')
    # Cross-check the actual per-ID loops independently of the scenario index.
    flight = 'soul_puncture' in actions['active']
    if log.count('[P8 flight] transfer=99 turns=100 stops=101 remembers=600 expires=601') != int(flight):
        raise ValueError(f'Unexpected flight deadline coverage in {path}')
    observers = re.findall(r'\[P6 observer\] ticking=true offset=(\d+)', log)
    if len(observers) != (3 if flight else 1):
        raise ValueError(f'Observer checks missing from {path}')
    counts = dict(methods=len(methods), flightDeadlines=flight)
    for key, method in [('slots', 'sixEquipmentSlotsAndRemoval'), ('builds', 'statAndSlotEffects')]:
        ids = sorted(k for k, tests in evidence.items() if 'DataGameplayTests.' + method in tests)
        seen = re.findall(r'\[P6 ' + key + r'\] \[([^\]]*)\]', log)
        if seen != [', '.join(ids)]:
            raise ValueError(f'Missing or extra {key} IDs in {path}')
        counts[key] = len(ids)
    return counts


def contents(work, name, arm, digest, suite, cases):
    tagged = name == 'tagged'
    profile = 'extended' if tagged else name
    path = (work / 'controls' if tagged else work) / profile / arm
    marker = read(path / 'passed.json')
    info = read(path / 'tests.json')
    if info['replay'] != marker['saveReplay'] or info['copy'] != marker.get('worldReplay', False):
        raise ValueError(f'Inconsistent replay receipt in {path}')
    if marker.pop('sha256') != digest or info['sha256'] != digest or info['tests'] != suite:
        raise ValueError(f'Mismatched JAR or test suite in {path}')
    snapshot = read(path / f'{profile}.json')
    if snapshot != read(path / f'{profile}-reloaded.json'):
        raise ValueError(f'Reload changed the result in {path}')
    if read(path / f'{profile}-diagnostics.json') != read(ROOT / 'tools/p0/diagnostics.json')[profile]:
        raise ValueError(f'Loading diagnostics changed in {path}')
    actions = read(path / 'actions.json')
    ids = set(snapshot['modifiers'])
    isolated = {'aqua_attr', 'soul_convergence'}
    wanted = {k: cases[k]['tests'] for k in ids | isolated}
    if (set(actions['active']) != ids or actions['tagged'] != tagged or set(actions['isolated']) != isolated
            or actions['evidence'] != wanted or any(not tests for tests in wanted.values())):
        raise ValueError(f'Incomplete or inconsistent scenario evidence in {path}')
    extra = {k: read(path / f'{k}.json') for k in ('charge', 'furnace', 'lightning', 'tags')} if profile == 'extended' else {}
    execution = check_execution(path, profile, marker, actions)
    return dict(snapshot=snapshot, marker=marker, actions=actions, extra=extra, execution=execution)


def link_at(label, path, symbol=None):
    source = ROOT / path
    if not source.is_file():
        raise ValueError(f'Missing source for {label}: {path}')
    target = '../' + path
    if symbol is not None:
        hits = [i for i, line in enumerate(source.read_text('utf8').splitlines(), 1) if symbol in line]
        if len(hits) != 1:
            raise ValueError(f'Missing or ambiguous {symbol} in {path}')
        target += '#L' + str(hits[0])
    return f'[{label}]({target})'


def definition(key, label, entry):
    links = []
    if 'source' in entry:
        links.append(link_at(label, c.JAVA + entry['source']))
    elif key == 'breaking_through':
        # Registered as a plain TConstruct modifier. The lance reads its level at the point of use.
        links.append(link_at(label, c.JAVA + 'common/modifier/LanceChargeModifier.java',
                             'ModifierRegistry.BREAKING_THROUGH.getId()'))
    if 'json' in entry:
        links.append(link_at('JSON' if links else label, c.RES + entry['json']))
    if not links:
        links.append(link_at(label, c.RES + c.LANG + 'zh_cn.json', f'"modifier.tprt.{key}"'))
    return ' · '.join(links)


def report(work, hashes, suite, *, labels=LABELS):
    cases = read(INDEX)
    inventory = read(c.FIXTURE)['modifiers']
    if set(cases) != set(inventory):
        raise ValueError('P6 ID list diverges from P0')
    results = {}
    observations = {}
    for name in PROFILES:
        a, b = (contents(work, name, arm, hashes[arm], suite, cases) for arm in labels)
        if name == 'default' and a['marker']['saveReplay']:
            inputs = {read(work / name / arm / 'tests.json').get('inputSave') for arm in labels}
            if len(inputs) != 1 or None in inputs:
                raise ValueError('Replay inputs differ or lack a source checksum. Rerun with --run --resume.')
        if a != b:
            raise ValueError(f'{name}: {next(c.changes(a, b))}')
        results[name] = {**b['marker'], **b['execution'],
                         **{k: len(b['snapshot'][k]) for k in ('modifiers', 'materials', 'recipes')}}
        if name != 'tagged':
            observations[name] = set(b['snapshot']['modifiers'])
    union = set.union(*observations.values())
    excluded = {'aqua_attr', 'soul_convergence', 'dawn', 'enchantment', 'phantom_hurl'}
    if union != cases.keys() - excluded:
        raise ValueError('Unexplained missing or extra IDs')
    names = read(ROOT / c.RES / (c.LANG + 'zh_cn.json'))
    md = ['# P6 逐词条场景索引', '', f'同一列内的 {labels[0].upper()} 与候选包通过相同的必测套件。✓ 表示该环境加载了此 ID，横线表示未加载。最后一列列出实际检查的范围。每行至少覆盖列出的分支，不能推断所有搭配都已穷举。', '',
          '点击名称查看实现或数据。双重定义附有 JSON 链接，只保留名称的条目指向语言键。名称列的横线表示原本没有基础名称键。点击方法名查看测试断言。', '',
          '独立模块使用原公式和测试替身。隔离标签的正例只在额外测试服生效。精准刺击在 Forge 中检查伤害记录与未触发路径，'
          '另用[独立武器替身](../tools/p6/PrecisionProbe.java)验证保底比例和时间边界。参见[实施与验证报告](tprt-p6-p8-p9.md)。', '',
          '| ID | 名称 | 最小 | 默认 | 强制材料 | 扩展 | 类型 | 测试入口 | 核对内容 |',
          '| --- | --- | --- | --- | --- | --- | --- | --- | --- |']
    for key, row in sorted(cases.items()):
        label = names.get('modifier.tprt.' + key, '—').replace('|', '\\|')
        label = definition(key, label, inventory[key])
        seen = ['✓' if key in observations[k] else '—' for k in ('minimal', 'default', 'forced', 'extended')]
        tests = []
        for test in row['tests']:
            cls, method = test.split('.')
            source = f'src/p0GameTest/java/org/mylove/tprt/p0/{cls}.java'
            tests.append(link_at(method, source, f'public static void {method}('))
        md.append('| ' + ' | '.join([key, label, *seen, row['kind'], '、'.join(tests) or 'P0', row['check']]) + ' |')
    (work / 'coverage.md').write_text('\n'.join(md) + '\n', encoding='utf8', newline='\n')
    summary = dict(sha256=hashes, suite=suite, profiles=results, active=len(union), tracked=len(cases),
                   scopes=collections.Counter(c['kind'] for c in cases.values()))
    (work / 'summary.json').write_text(json.dumps(summary, ensure_ascii=False, indent=2) + '\n', encoding='utf8')
    return summary


if __name__ == '__main__':
    cli = argparse.ArgumentParser(description=__doc__)
    cli.add_argument('--reference', choices=('p5', 'p6'), default='p5', help='Label of the earlier build')
    cli.add_argument('--old', type=Path, default=STAGE / 'base/p5.jar')
    cli.add_argument('--new', type=Path, default=STAGE / 'release/tprt-1.0.4.6.jar')
    cli.add_argument('--work', type=Path, default=STAGE / 'verified')
    cli.add_argument('--save', type=Path)
    cli.add_argument('--open-copy', action='store_true')
    cli.add_argument('--offline', action='store_true')
    cli.add_argument('--run', action='store_true')
    cli.add_argument('--resume', action='store_true')
    args = cli.parse_args()
    if args.open_copy and not args.save:
        cli.error('--open-copy needs --save')
    labels = (args.reference, 'candidate')
    jars = dict(zip(labels, (args.old, args.new)))
    digests = {key: packed.check_artifact(jar) for key, jar in jars.items()}
    if len(set(digests.values())) != 2:
        cli.error('Select two distinct JARs')
    suite = suite_hash()
    if args.run:
        for name in PROFILES:
            for arm in labels:
                launch(args, name, arm, jars[arm], digests[arm], suite, reference_arm=args.reference)
    print(json.dumps(report(args.work, digests, suite, labels=labels), indent=2, ensure_ascii=False))
