"""Replay desktop HUD commands against the fixed P5 source, outside the mod JAR."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
from statistics import median
import subprocess

ROOT = Path(__file__).resolve().parents[2]
JAVA = 'src/main/java/org/mylove/tprt/'
P5 = '86f9cc03afe59dd172c0f6df23003c3870599a50'
BASE = ROOT / 'build/p689/hud'


def source(name, old):
    path = JAVA + name + '.java'
    if old:
        return subprocess.check_output(['git', 'show', P5 + ':' + path], cwd=ROOT).decode('utf8')
    return (ROOT / path).read_text(encoding='utf8')


def section(s, start, end):
    first = s.index(start)
    return s[first:s.index(end, first)]


def renderer(old):
    hud = source('client/TprtDestinyHud', old)
    entries = section(hud, '    public enum Category', '    @FunctionalInterface').replace('@Nullable ', '')
    constants = '\n'.join(re.findall(r'(?:private )?static final int COLOR_\w+ = [^;]+;', hud))
    if old:
        methods = section(hud, '    private static void renderTopDestinyBar', '    //  C.')
        methods += hud[hud.index('    private static String formatTime'):hud.rindex('}')]
        body = """private static final Map<String, Long> ACTIVE_SINCE = new HashMap<>();
            void clear() { ACTIVE_SINCE.clear(); }
""" + methods
    else:
        impl = source('client/DestinyHudRenderer', False)
        body = impl[impl.index('final class DestinyHudRenderer {') + len('final class DestinyHudRenderer {'):impl.rindex('}')]
    return entries + constants + '\nstatic final class Drawing {\n' + body + '\n}\n'


def queue_body(old):
    original = source('client/SoulArrowVisualClient', old)
    body = original[original.index('public final class SoulArrowVisualClient'):]
    body = body.replace('org.mylove.tprt.utils.ModListUtil.CALoaded', 'true')
    if not old:
        impl = source('client/PendingArrowVisuals', False)
        body += '\nstatic ' + impl[impl.index('final class PendingArrowVisuals'):]
    return 'static ' + body


def compile_driver(jdk, stage, old, queue):
    stage.mkdir(exist_ok=True, parents=True)
    name = 'QueueReplay' if queue else 'HudReplay'
    driver = (ROOT / 'tools/p9' / (name + '.java')).read_text(encoding='utf8')
    if queue:
        code = driver.replace('// @queue', queue_body(old))
    else:
        code = driver.replace('// @renderer', renderer(old))
        for snapshot in ('common/chtholly/ChthollySyncData', 'pool/PoolSyncData'):
            raw = source(snapshot, old)
            code += '\n' + raw[raw.index('public record '):].replace('public record ', 'record ').replace('@NotNull', '')
    src = stage / (name + '.java')
    src.write_text(code, encoding='utf8')
    subprocess.run([jdk / 'javac', '-encoding', 'UTF-8', '-proc:none', '-d', stage, src], check=True)
    return [jdk / 'java', '-Xms256m', '-Xmx256m', '-cp', stage, name]


def bench(commands, count, *, queue=False):
    directory = BASE / 'queue' if queue else BASE
    sizes, samples, calls = ((16, 128, 4096), 31, 101) if queue else ((1, 8), 41, 480)
    # Keep each build in its own JVM. Reverse launch order for every other pair.
    runs = {key: [] for key in commands}
    expected = None
    for trial in range(count):
        for key in (list(commands) if trial % 2 == 0 else list(reversed(commands))):
            raw = subprocess.check_output([*commands[key], 'bench'])
            (directory / key / f'{trial}.csv').write_bytes(raw)
            rows = {}
            for line in raw.decode('ascii').splitlines():
                n, r, ns, allocated, check = map(int, line.split(','))
                if (n, r) in rows or ns <= 0 or allocated < 0:
                    raise ValueError(line)
                rows[n, r] = ns / calls, allocated / calls, check
            if set(rows) != {(n, i) for n in sizes for i in range(samples)}:
                raise ValueError('incomplete HUD samples')
            values = {k: v[2] for k, v in rows.items()}
            if expected is not None and values != expected:
                raise ValueError('drawing diverged during measurement')
            expected = values
            runs[key].append({str(n): [round(median(rows[n, i][j] for i in range(samples)), 2)
                                       for j in range(2)] for n in sizes})
    return {key: {n: [round(median(r[n][j] for r in series), 2) for j in range(2)]
                  for n in map(str, sizes)} for key, series in runs.items()}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument('--baseline', action='store_true')
    mode.add_argument('--check', action='store_true', help='Check the current renderer against the committed P5 traces')
    parser.add_argument('--bench', action='store_true')
    args = parser.parse_args()
    if args.bench and (args.check or args.baseline):
        parser.error('--bench requires both implementations')
    jdk = Path(os.environ['JAVA_HOME']) / 'bin'
    commands, queue = {}, {}
    builds = ('p5',) if args.baseline else ('p9',) if args.check else ('p5', 'p9')
    for key in builds:
        stage = BASE / key
        commands[key] = compile_driver(jdk, stage, key == 'p5', False)
        queue[key] = compile_driver(jdk, BASE / 'queue' / key, key == 'p5', True)
        with (BASE / 'queue' / key / 'trace.txt').open('wb') as output:
            subprocess.run([*queue[key], 'trace'], stdout=output, check=True)
        subprocess.run([*commands[key], stage / 'commands.txt'], check=True)
    expected = json.loads(Path(__file__).with_name('p5.json').read_bytes())
    for key in builds:
        data = (BASE / key / 'commands.txt').read_bytes().replace(b'\r\n', b'\n')
        trace = (BASE / 'queue' / key / 'trace.txt').read_bytes().replace(b'\r\n', b'\n')
        if not data or not trace:
            raise ValueError(f'Empty trace for {key}')
        info = dict(reference=P5, frames=data.count(b'frame '), trace=hashlib.sha256(data).hexdigest(),
                    queueTrace=hashlib.sha256(trace).hexdigest(), queueCounts=trace.splitlines()[-1].decode())
        if info != expected:
            raise ValueError(f'{key} changed the P5 trace. Compare build/p689/hud/{key} and queue/{key}: {info}')
    if args.check or args.baseline:
        print(f"P9 trace matched: {info['frames']} frames, {info['queueCounts']}")
        return
    if args.bench:
        info.update(pairs=5, warmup=20, samples=41, framesPerSample=480, columns=['ns/frame', 'bytes/frame'],
                    median=bench(commands, 5))
        info['queue'] = dict(pairs=5, warmup=15, samples=31, ticksPerSample=101,
                             columns=['ns/tick', 'bytes/tick'], median=bench(queue, 5, queue=True))
    result = json.dumps(info, indent=2)
    (BASE / ('summary.json' if args.bench else 'trace.json')).write_text(result + '\n', encoding='utf8')
    print(result)


if __name__ == '__main__':
    main()
