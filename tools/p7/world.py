"""P7 packaged Forge measurements. Alternate the host and compare queries on the same server thread."""
import argparse
from collections import defaultdict
import hashlib
import json
import os
from pathlib import Path
from statistics import median
import subprocess
import sys
import zipfile

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'tools/p5'))
from compare import check_jar
from paired import add_pairs, summarize_pairs
from scene import read as read_standalone
sys.path.insert(0, str(ROOT / 'tools/p6'))
import verify

STAGE = ROOT / 'build/p7'
SIZES = (12, 32, 64, 128, 256, 512)


def digest(data):
    return hashlib.sha256(data).hexdigest()


def inputs(jars):
    with zipfile.ZipFile(jars[0]) as a, zipfile.ZipFile(jars[1]) as b:
        caller = 'org/mylove/tprt/compat/Cataclysm/Modifiers/Soul_puncture.class'
        if a.read(caller) != b.read(caller):
            raise ValueError('Paired world queries require identical callers')
        paths = [k for k in a.namelist() if k.startswith('natives/') and not k.endswith('/')]
        if len(paths) != 1:
            raise ValueError('This benchmark expects one local x86-64 native library')
        path = paths[0]
        libs = [digest(jar.read(path)) for jar in (a, b)]
    if len(set(libs)) != 2:
        raise ValueError('Two different native libraries required')
    files = [ROOT / 'tools/p7/world.gradle', Path(__file__)]
    for folder in ('scene', 'scene-pair'):
        files.extend(sorted((ROOT / 'tools/p5' / folder).rglob('*.java')))
    suite = digest(verify.suite_hash().encode() + b''.join(f.read_bytes() for f in files))
    return dict(jars=[check_jar(p) for p in jars], path=path, libraries=libs, suite=suite)


def run(folder, jars, host, spec, offline):
    folder.mkdir(exist_ok=True, parents=True)
    passed = folder / 'run.json'
    passed.unlink(missing_ok=True)
    command = [ROOT / ('gradlew.bat' if os.name == 'nt' else 'gradlew'), '--console=plain',
               '-I', 'tools/p5/packed.gradle', '-I', 'tools/p7/world.gradle',
               f'-Pp5Jar={jars[host].resolve()}', f'-Pp5Other={jars[1-host].resolve()}',
               f'-Pp7Work={folder.resolve()}', '-Pp7Candidate=' + str(bool(host)).lower(),
               '-Pp7Library=' + spec['path'], '-Pp7HostHash=' + spec['libraries'][host],
               '-Pp7PeerHash=' + spec['libraries'][1-host], 'p0Diagnostics']
    if offline:
        command.append('--offline')
    log = folder / 'gradle.log'
    print('Profiling', folder.name, flush=True)
    with log.open('wb') as stream:
        result = subprocess.run(command, cwd=ROOT, stdout=stream, stderr=subprocess.STDOUT)
    text = log.read_text('utf8', errors='replace')
    if (result.returncode or 'BUILD SUCCESSFUL' not in text or 'failed!' in text
            or 'P5 release input' not in text or 'All 81 required tests passed' not in text
            or "Initialized backend 'rust-jni'" not in text or inputs(jars) != spec):
        raise ValueError(f'Failed or incomplete measurement: {log}')
    data = json.loads((folder / 'pools.json').read_bytes())
    data['sha256'] = spec['jars'][host]
    (folder / 'pools.json').write_text(json.dumps(data), encoding='utf8')
    passed.write_text(json.dumps(dict(spec, host=host), indent=2) + '\n', encoding='utf8')


def read_pairs(folder, name, host, winners, samples):
    data = json.loads((folder / (name + '.json')).read_bytes())
    if data['candidate'] != bool(host) or data['warmup'] != 64:
        raise ValueError(f'Wrong role or warmup in {folder}')
    if name == 'moving':
        actual = data['winners']
        if len(actual) != 16 * len(SIZES) or any(not (1 <= v <= SIZES[i // 16]) for i, v in enumerate(actual)):
            raise ValueError(f'Invalid target in {folder}')
        if winners and actual != winners:
            raise ValueError(f'Different moving targets in {folder}')
        winners[:] = actual
    groups = defaultdict(dict)
    for size, row, calls, a, b in data['samples']:
        key = f'{name}/{size}'
        if size not in SIZES or calls != 32768 // size or row in groups[key] or min(a, b) <= 0:
            raise ValueError(f'Bad sample in {folder}')
        groups[key][row] = a / calls, b / calls
    if len(groups) != len(SIZES) or any(set(v) != set(range(121)) for v in groups.values()):
        raise ValueError(f'Missing samples in {folder}')
    add_pairs(samples, groups)


def report(args):
    jars = (args.old, args.new)
    spec = inputs(jars)
    winners, trials = [], []
    samples = defaultdict(list)
    for i in range(args.pairs):
        trial = {}
        for host in (i % 2, 1 - i % 2):
            folder = args.work / ('%02d-%s' % (i + 1, 'candidate' if host else 'reference'))
            receipt = folder / 'run.json'
            expected = dict(spec, host=host)
            if args.run and not (args.resume and receipt.is_file() and json.loads(receipt.read_bytes()) == expected):
                run(folder, jars, host, spec, args.offline)
            if json.loads(receipt.read_bytes()) != expected:
                raise ValueError(f'Mismatched JAR or benchmark code in {folder}')
            for name in ('front', 'moving'):
                read_pairs(folder, name, host, winners, samples)
            trial[host] = read_standalone(folder / 'pools.json', bool(host), spec['jars'][host])
        trials.append(trial)
    pools = {}
    for key in sorted(trials[0][0]):
        p, q = [[median(t[h][key][j] for t in trials) for j in range(3)] for h in (0, 1)]
        pools[key] = dict(reference=p, candidate=q, fasterRuns=sum(t[1][key][0] < t[0][key][0] for t in trials),
                          changePct=[round(100 * (b / a - 1), 2) for a, b in zip(p[:2], q[:2])])
    return dict(**spec, jvms=2 * args.pairs, unit='ns/call', positions=16,
                movingWinners=winners, paired=dict(warmup=64, rounds=121, columns=['p50', 'p95'],
                results=summarize_pairs(samples)), independent=dict(warmup=48, rounds=81,
                columns=['p50', 'p95', 'Java bytes per call'], results=pools, drainEventsPerSize=132096))


if __name__ == '__main__':
    cli = argparse.ArgumentParser(description=__doc__)
    cli.add_argument('--old', type=Path, default=STAGE / 'base/p6.jar')
    cli.add_argument('--new', type=Path, default=STAGE / 'release/tprt-1.0.4.6.jar')
    cli.add_argument('--work', type=Path, default=STAGE / 'world')
    cli.add_argument('--pairs', type=int, default=4)
    cli.add_argument('--offline', action='store_true')
    cli.add_argument('--run', action='store_true')
    cli.add_argument('--resume', action='store_true')
    args = cli.parse_args()
    if args.pairs < 1:
        cli.error('Expected at least one pair of JVMs')
    result = report(args)
    (args.work / 'summary.json').write_text(json.dumps(result, indent=2) + '\n', encoding='utf8')
    for name, row in result['paired']['results'].items():
        print(name, row['pairedChangePct'], row['fasterPairs'])
    for name, row in result['independent']['results'].items():
        print('standalone', name, row['changePct'], row['fasterRuns'])
