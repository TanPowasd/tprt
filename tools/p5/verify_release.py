"""Replay two packaged artifacts under ForgeGradle and compare each P0 profile."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
import zipfile

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'tools/p0'))
import contracts as c

BASE = ROOT / 'build/p5'
PROFILES = {
    'default': ['p0Diagnostics'],
    'minimal': ['p0Diagnostics', '-Pp0Minimal=true'],
    'forced': ['p0Diagnostics', '-Pp0ForceMaterials=true', '-Pp0Java=true'],
    'extended': ['-I', 'tools/p1/review.gradle', 'p1Check', '-Pp0Extended=true', '-Pforge_version=47.4.0'],
}
ARMS = ('p4', 'p5')


def check_artifact(path):
    with zipfile.ZipFile(path) as jar:
        if jar.testzip() or any(s.startswith(('org/mylove/tprt/p0/', 'net/minecraftforge/', 'p0/'))
                               for s in jar.namelist()):
            raise ValueError(f'Invalid JAR or test classes present in {path}')
    return hashlib.sha256(path.read_bytes()).hexdigest()


def execute(args, profile, arm, jar, digest, *, reference_arm='p4', extra_args=()):
    compare_replay = arm != reference_arm
    target = args.work / profile / arm
    target.mkdir(parents=True, exist_ok=True)
    marker = target / 'passed.json'
    marker.unlink(missing_ok=True)
    cmd = [ROOT / ('gradlew.bat' if os.name == 'nt' else 'gradlew'), '--console=plain',
           '-I', 'tools/p5/packed.gradle', f'-Pp5Jar={jar.resolve()}', *PROFILES[profile], *extra_args]
    if args.offline:
        cmd.append('--offline')
    replay = profile == 'default' and args.save is not None
    if replay:
        cmd += ['-I', 'tools/p5/world.gradle', f'-Pp5Save={args.save.resolve()}']
        if args.open_copy:
            cmd.append('-Pp5LoadWorld=true')
        if compare_replay:
            cmd += [f'-Pp5Expected={(target.parent / reference_arm / "replay.nbt").resolve()}']
    log = target / 'gradle.log'
    print(f'Running {profile} / {arm} in {target}', flush=True)
    with log.open('wb') as output:
        proc = subprocess.run(cmd, cwd=ROOT, stdout=output, stderr=subprocess.STDOUT)
    lines = log.read_text(encoding='utf-8', errors='replace')
    passed = re.findall(r'All (\d+) required tests passed', lines)
    if (proc.returncode or 'BUILD SUCCESSFUL' not in lines or len(passed) != 1 or 'failed!' in lines
            or 'P5 release input' not in lines or check_artifact(jar) != digest):
        raise RuntimeError(f'Incomplete or failed packed run. See {log}')
    minimum = 38 + (4 if profile == 'extended' else 0) + int(replay)
    if int(passed[0]) < minimum or any(f"'{name}:1'" not in lines for name in ('p5-pool', 'p5-targets')):
        raise RuntimeError(f'Missing required P5 scenarios in {log}')
    expected_backend = 'java-fallback' if profile == 'forced' else 'rust-jni'
    if f"Initialized backend '{expected_backend}'" not in lines:
        raise RuntimeError(f'Wrong backend in {log}')
    if replay:
        if f'compared={str(compare_replay).lower()}' not in lines or '[P5 replay]' not in lines:
            raise RuntimeError(f'Save comparison missing in {log}')
        world = '[P5 world] directory, seed and time checked, players=2, reads=4, imported='
        if args.open_copy and (world + str(compare_replay).lower()) not in lines:
            raise RuntimeError(f'Disposable world comparison missing in {log}')
        shutil.copyfile(BASE / 'replay.nbt', target / 'replay.nbt')
    for suffix in ('', '-reloaded', '-diagnostics'):
        name = f'{profile}{suffix}.json'
        shutil.copyfile(ROOT / 'build/p0' / name, target / name)
    if profile == 'extended':
        for name in ('charge', 'lightning', 'furnace', 'tags'):
            shutil.copyfile(ROOT / f'build/p1/{name}.json', target / f'{name}.json')
    entry = dict(sha256=digest, passed=int(passed[0]), backend=expected_backend, saveReplay=replay)
    if replay and args.open_copy:
        entry['worldReplay'] = True
    marker.write_text(json.dumps(entry, indent=2) + '\n', encoding='utf-8')
    print(f'Passed {passed[0]} required tests with {expected_backend}', flush=True)


def reports(work, digests):
    read = lambda p: c.parse(p.read_bytes())
    diagnostics = read(ROOT / 'tools/p0/diagnostics.json')
    results = {}
    live = {}
    for profile in PROFILES:
        packaged = []
        for arm in ARMS:
            directory = work / profile / arm
            run = read(directory / 'passed.json')
            before = read(directory / (profile + '.json'))
            reloaded = read(directory / (profile + '-reloaded.json'))
            if (run['sha256'] != digests[arm] or before != reloaded or
                    read(directory / (profile + '-diagnostics.json')) != diagnostics[profile]):
                raise ValueError(f'Stale artifact, reload or diagnostics mismatch {directory}')
            packaged.append((before, {k: v for k, v in run.items() if k != 'sha256'}))
        if packaged[0] != packaged[1]:
            raise ValueError(f'P4/P5 mismatch in {profile} {next(c.changes(packaged[0][0], packaged[1][0]), "run metadata")}')
        if profile == 'extended':
            for case in ('charge', 'lightning', 'furnace', 'tags'):
                a, b = (read(work / profile / arm / (case + '.json')) for arm in ARMS)
                if a != b:
                    raise ValueError(f'P1 replay mismatch in {case}')
        snapshot, meta = packaged[0]
        results[profile] = {**meta, **{k: len(snapshot[k]) for k in ('modifiers', 'materials', 'recipes')}}
        live[profile] = snapshot['modifiers']
    inventory = read(c.FIXTURE)['modifiers']
    names = read(ROOT / c.RES / (c.LANG + 'zh_cn.json'))
    all_ids = set().union(*(data.keys() for data in live.values()))
    separate = {'aqua_attr', 'soul_convergence'}
    titles = {'dawn', 'enchantment', 'phantom_hurl'}
    if all_ids != inventory.keys() - separate - titles:
        raise ValueError('Unexpected ID coverage')
    table = ['# P5 发布包逐项对照', '',
             '每格记录同一环境下 P4、P5 一致的 Hook 数。0 表示已加载但没有直接绑定的 Hook，横线表示未加载。',
             '已加载项对照一级、二级、装卸、存读和数据包重载。不同环境各自比较，特殊效果与客户端范围见 [P5 报告](tprt-p5.md)。',
             '', '| ID | 名称 | 最小依赖 | 默认 | 强制材料 | 扩展 | 验证范围 |',
             '| --- | --- | ---: | ---: | ---: | ---: | --- |']
    for key in sorted(inventory):
        note = '模块单测，缺少外部注册' if key in separate else '名称保留' if key in titles else '快照一致'
        row = [key, names.get('modifier.tprt.' + key, '—').replace('|', '\\|')]
        for profile in ('minimal', 'default', 'forced', 'extended'):
            data = live[profile]
            row.append(str(len(data[key]['hooks'])) if key in data else '—')
        table.append('| ' + ' | '.join(row + [note]) + ' |')
    (work / 'coverage.md').write_text('\n'.join(table) + '\n', encoding='utf-8', newline='\n')
    summary = dict(sha256=digests, profiles=results, observed=len(all_ids), tracked=len(inventory))
    (work / 'summary.json').write_text(json.dumps(summary, indent=2) + '\n', encoding='utf-8')
    print(json.dumps(summary, indent=2))


if __name__ == '__main__':
    cli = argparse.ArgumentParser(description=__doc__)
    cli.add_argument('--run', action='store_true')
    cli.add_argument('--offline', action='store_true')
    cli.add_argument('--save', type=Path, help='Copy of a local world, used only in the default profile')
    cli.add_argument('--open-copy', action='store_true', help='Start Forge on disposable clones of --save')
    cli.add_argument('--old', type=Path, default=BASE / 'p4/tprt-p4.jar')
    cli.add_argument('--new', type=Path, default=BASE / 'tprt-p5.jar')
    cli.add_argument('--work', type=Path, default=BASE / 'matrix')
    cli.add_argument('--only', choices=PROFILES, help='Rerun a single profile before rebuilding the full report')
    args = cli.parse_args()
    if args.open_copy and args.save is None:
        cli.error('--open-copy requires --save')
    artifacts = dict(zip(ARMS, (args.old, args.new)))
    digests = {arm: check_artifact(path) for arm, path in artifacts.items()}
    if len(set(digests.values())) != len(artifacts):
        raise ValueError('Select two distinct artifacts')
    if args.run:
        for profile in ([args.only] if args.only else PROFILES):
            for arm in ARMS:
                execute(args, profile, arm, artifacts[arm], digests[arm])
    reports(args.work, digests)
