"""P0 content, registration and implementation checks. Python 3.10+, standard library only."""
from __future__ import annotations

import argparse
import collections
import hashlib
import io
import json
import re
import subprocess
import sys
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
PIN = '236946ffc4daf53efbd027d62dd80304469366e3'
FIXTURE = Path(__file__).with_name('contracts.json')
REPORT = ROOT / 'build/p0'
RES = 'src/main/resources/'
JAVA = 'src/main/java/org/mylove/tprt/'
GENERATED = 'src/generated/resources/'
CONFIG = ('gradle.properties', 'gradle/wrapper/gradle-wrapper.properties', 'settings.gradle', 'build.gradle')
LANG = 'assets/tprt/lang/'
MODIFIERS = 'data/tprt/tinkering/modifiers/'
REG = re.compile(r'\b(\w*MODIFIERS)\.register\(\s*"([^"]+)"\s*,\s*([\w.]+)::new\s*\)')
OTHER = re.compile(r'\b(\w+)\.(register\w*)\(\s*"([^"]+)"')
COMMENTS = re.compile(r'"(?:\\.|[^"\\])*"|\'(?:\\.|[^\'\\])*\'|//[^\n]*|/\*.*?\*/', re.S)
TOKEN = re.compile(r'"(?:\\.|[^"\\])*"|\'(?:\\.|[^\'\\])*\'|\w+|[^\s]')
GATES = {'MODIFIERS': 'core', 'Cataclysm_MODIFIERS': 'cataclysm', 'Iss_MODIFIERS': 'irons_spellbooks',
         'Iceandfire_MODIFIERS': 'iceandfire', 'Id_MODIFIERS': 'immortalers_delight',
         'CT_MODIFIERS': 'cloudertinker', 'Goety_MODIFIERS': 'goety', 'CREATE_MODIFIERS': 'create'}


def decode(data):
    return data.decode('utf-8-sig').replace('\r\n', '\n')


def no_duplicates(pairs):
    result = {}
    for key, val in pairs:
        if key in result:
            raise ValueError(f'duplicate JSON key: {key}')
        result[key] = val
    return result


def parse(raw):
    return json.loads(decode(raw), object_pairs_hook=no_duplicates)


def dump(data, pretty=False):
    return json.dumps(data, sort_keys=True, ensure_ascii=False, indent=2 if pretty else None,
                      allow_nan=False, separators=None if pretty else (',', ':'))


def digest(raw):
    return hashlib.sha256(raw).hexdigest()


def resource_bytes(path, data):
    if path.endswith(('.json', '.mcmeta')):
        try:
            return dump(parse(data)).encode()
        except ValueError as exc:
            raise ValueError(f'{path}: {exc}') from exc
    if path.endswith(('.toml', '.obj', '.mtl', '.txt')):
        return decode(data).encode()
    return data


def tracked():
    # Only used to reconstruct the original reference or display field-level differences.
    archive = subprocess.check_output(['git', 'archive', '--format=zip', PIN, '--', 'src/main',
                                       'native', *CONFIG], cwd=ROOT, stderr=subprocess.PIPE)
    with zipfile.ZipFile(io.BytesIO(archive)) as z:
        return {k: z.read(k) for k in z.namelist() if not k.endswith('/')}


def working():
    files = {}
    for name in ('src/main', GENERATED, 'native/tprt_pool', 'native/prebuilt', *CONFIG):
        base = ROOT / name
        for path in (base.rglob('*') if base.is_dir() else [base]):
            if not path.is_file():
                continue
            key = path.relative_to(ROOT).as_posix()
            if not key.startswith('native/tprt_pool/target/'):
                files[key] = path.read_bytes()
    return files


def inventory(files):
    resources, inputs, code, mods = {}, {}, {}, collections.defaultdict(dict)
    reg, hooks, events, network, mixins = {}, {}, {}, {}, {}
    types = collections.defaultdict(list)
    for path, raw in sorted(files.items()):
        if path.startswith((RES, GENERATED)):
            k = path.split('/resources/', 1)[1]
            if k in resources:
                raise ValueError('duplicate generated resource: ' + k)
            resources[k] = digest(resource_bytes(k, raw))
            if k.startswith(MODIFIERS) and k.endswith('.json'):
                mods[k[len(MODIFIERS):-5]]['json'] = k
            if k in (LANG + 'zh_cn.json', LANG + 'en_us.json'):
                for name in parse(raw):
                    match = re.fullmatch(r'modifier\.tprt\.([^.]+)', name)
                    if match:
                        mods[match[1]].setdefault('languages', []).append(Path(k).stem)
            if k == 'tprt.mixins.json':
                mixins = parse(raw)
        elif path.startswith(JAVA) and path.endswith('.java'):
            local = path[len(JAVA):]
            text = COMMENTS.sub(lambda m: ' ' if m[0].startswith('/') else m[0], decode(raw))
            code[local] = digest('\0'.join(TOKEN.findall(text)).encode())
            types[Path(local).stem].append(local)
            for gate, key, impl in REG.findall(text):
                if 'java' in mods[key]:
                    raise ValueError('duplicate Java registration: ' + key)
                mods[key].update(java=impl, gate=GATES[gate])
            for group, method, name in OTHER.findall(text):
                if not group.endswith('MODIFIERS'):
                    reg.setdefault(group + '.' + method, []).append(name)
            for group, name in re.findall(r'\bregisterHotFluid\(\s*(\w+)\s*,\s*"(.+?)"', text):
                reg.setdefault(group + '.fluid', []).append(name)
            for key, api in re.findall(r'(?:ModifierHooks\.)?register\(\s*(?:ResourceLocation\.fromNamespaceAndPath\(Tprt\.MODID,\s*)?"([\w/]+)"\s*\)?\s*,\s*([\w.]+)\.class', text):
                hooks[key] = api
            event_lines = re.findall(r'@SubscribeEvent(?:\([^)]*\))?\s+(?:public\s+)?(?:static\s+)?void\s+\w+\s*\([^)]*\)|(?:MinecraftForge\.)?EVENT_BUS\.(?:addListener|register)\([^;]+;', text)
            if event_lines:
                events[local] = [' '.join(l.split()) for l in event_lines]
            if local == 'network/PacketHandler.java':
                network['packets'] = [list(x) for x in re.findall(r'messageBuilder\((\w+)\.class,\s*id\+\+,\s*NetworkDirection\.(\w+)\)', text)]
                network['channel'] = ' '.join(re.search(r'NetworkRegistry\.ChannelBuilder.*?;', text, re.S)[0].split())
        elif path.startswith('src/main/') and not path.startswith('src/main/java/'):
            # Historical notes and translation references are outside the shipped source sets.
            continue
        elif path == 'build.gradle':
            # Do not freeze test tasks. Keep versions, dependency declarations and mappings.
            inputs[path] = [line.strip() for line in decode(raw).splitlines()
                            if re.match(r'^\s*(?:id |classpath |minecraft |mappings |implementation|runtimeOnly|compileOnly|annotationProcessor|java\.toolchain)', line)]
        elif path.startswith('native/') and path.endswith(('.rs', '.c')):
            code[path] = digest(decode(raw).encode())
        else:
            inputs[path] = digest(decode(raw).encode() if path.endswith(('.properties', '.toml', '.lock', '.gradle')) else raw)
    for mid, record in mods.items():
        if 'java' in record and not record['java'].startswith('slimeknights.'):
            found = types[record['java'].split('.')[-1]]
            if len(found) != 1:
                raise ValueError(f'{mid} implementation candidates: {found}')
            record['source'] = found[0]
    return dict(commit=PIN, resources=resources, inputs=inputs, modifiers=dict(mods), registries=reg,
                events=events, hooks=hooks, network=network, mixins=mixins, implementation=code)


def changes(before, after, path=''):
    """JSON objects are unordered, arrays (including hooks and traits) are ordered."""
    if type(before) is type(after) and before == after:
        return
    if isinstance(before, dict) and isinstance(after, dict):
        for k in sorted(before.keys() | after.keys()):
            child = f'{path}/{k}'
            if k not in before:
                yield f'+ {child} {str(after[k])[:150]}'
            elif k not in after:
                yield f'- {child} {str(before[k])[:150]}'
            else:
                yield from changes(before[k], after[k], child)
    elif isinstance(before, list) and isinstance(after, list):
        if len(before) != len(after):
            yield f'{path} length {len(before)} -> {len(after)}'
        for i, (a, b) in enumerate(zip(before, after)):
            yield from changes(a, b, f'{path}[{i}]')
    else:
        yield f'{path} {str(before)[:180]} -> {str(after)[:180]}'


REVIEWS = ('p2-targeting.json', 'p3-registration.json', 'p3-traits.json', 'p4-carriers.json',
           'p5-hooks.json', 'p5-pool.json', 'p5-rust.json', 'p5-priority.json', 'p5-homing.json',
           'p8-projectiles.json', 'p8-curios.json', 'p8-elegy.json', 'p8-anchor.json',
           'p9-hud.json', 'p9-queue.json', 'p9-streams.json',
           'p7-tracking.json', 'p7-ledger.json', 'p7-batch.json')


def trait_declarations(raw):
    """Pin constants, persistent keys, UUIDs and public signatures independently of method bodies."""
    text = COMMENTS.sub(lambda m: ' ' if m[0].startswith('/') else m[0], decode(raw))
    fields = re.findall(r'\b(?:public|private|protected) static final (?:long|float|int|double|String|boolean|ResourceLocation|UUID) \w+\s*=\s*[^;]+;', text)
    api = re.findall(r'^    public [^{};=]*?\([^{};]*?\)\s*(?=\{)', text, re.M)
    return {'fields': sorted(' '.join(TOKEN.findall(line)) for line in fields),
            'api': sorted(' '.join(TOKEN.findall(line)) for line in api)}


def reviewed_reference(ref, reviews=REVIEWS):
    """Apply exact, reviewed implementation transitions to a copy of the original P0 contract."""
    code = dict(ref['implementation'])
    events = {key: rows.copy() for key, rows in ref['events'].items()}
    for filename in reviews:
        review = parse((ROOT / 'contracts/reviews' / filename).read_bytes())
        if review['baseline'] != ref['commit']:
            raise ValueError(f'{filename} belongs to another P0 baseline')
        for path, step in review['implementation'].items():
            if code.get(path) != step['before'] or not re.fullmatch('[0-9a-f]{64}', step['after']):
                raise ValueError(f'{filename} implementation fingerprint mismatch: ' + path)
            code[path] = step['after']
        if move := review.get('eventMove'):
            events[move['from']].remove(move['previous'])
            events[move['to']].append(move['relocated'])
    return {**ref, 'implementation': code, 'events': events}


def class_errors(names, compiled):
    """Forge reobfuscates method and field names. The mod's class paths must survive packaging."""
    if not compiled:
        yield 'no compiled main classes to check'
    for path in sorted(compiled):
        if names[path] != 1:
            yield f'{path} expected once, packaged {names[path]} times'
    for path in sorted(names):
        if path.endswith('.class') and path not in compiled:
            yield 'unexpected class: ' + path


def jar_errors(jar, expected, processed):
    with zipfile.ZipFile(jar) as z:
        names = collections.Counter(z.namelist())
        classes = ROOT / 'build/classes/java/main'
        yield from class_errors(names, {p.relative_to(classes).as_posix() for p in classes.rglob('*.class')})
        required = {'tprt.refmap.json', 'org/mylove/tprt/Tprt.class'}
        required.update('org/mylove/tprt/' + row['source'][:-5] + '.class'
                        for row in expected['modifiers'].values() if 'source' in row)
        required.update(p.relative_to(processed).as_posix() for p in (processed / 'natives').rglob('*') if p.is_file())
        for k in sorted(required):
            if names[k] != 1:
                yield f'{k} expected once, packaged {names[k]} times'
            elif k.startswith('natives/') and z.read(k) != (processed / k).read_bytes():
                yield 'packaged native library differs: ' + k
        for k, h in expected['resources'].items():
            if names[k] != 1:
                yield f'{k} expected once, packaged {names[k]} times'
            elif k in ('META-INF/mods.toml', 'pack.mcmeta'):
                if z.read(k) != (processed / k).read_bytes() or b'$' + b'{' in z.read(k):
                    yield 'unexpanded or wrong template ' + k
            elif digest(resource_bytes(k, z.read(k))) != h:
                yield 'packaged content changed: ' + k
        for k in names:
            if k.startswith(('org/mylove/tprt/p0/', 'p0/', 'p6/')) or k == 'data/tprt/structures/p0.nbt':
                yield 'test fixture leaked into JAR: ' + k
            if k.startswith(('assets/', 'data/')) and not k.endswith('/') and k not in expected['resources']:
                yield 'unexpected resource: ' + k


def main():
    cli = argparse.ArgumentParser(description=__doc__)
    cli.add_argument('--export-reference', action='store_true', help='reconstruct only from the pinned Git commit, under build/')
    cli.add_argument('--jar', type=Path, help='also verify the built mod JAR')
    args = cli.parse_args()
    REPORT.mkdir(parents=True, exist_ok=True)
    if args.export_reference:
        ref = inventory(tracked())
        (REPORT / 'contracts.from-git.json').write_text(dump(ref, True) + '\n', encoding='utf-8', newline='\n')
        return 0
    ref = parse(FIXTURE.read_bytes())
    files = working()
    got = inventory(files)
    implementation = list(changes(ref['implementation'], got['implementation'], 'implementation'))
    (REPORT / 'implementation-delta.txt').write_text('\n'.join(implementation), encoding='utf-8')
    expected = reviewed_reference(ref)
    differences = list(changes(expected, got))
    changed = [k for k, h in ref['resources'].items() if k.endswith('.json') and
               RES + k in files and h != got['resources'].get(k)]
    if changed:
        try:
            originals = tracked()
            for k in changed:
                if RES + k in originals:
                    differences.extend(changes(parse(originals[RES + k]), parse(files[RES + k]), k))
        except (OSError, subprocess.CalledProcessError):
            print('No Git reference for field-level detail. Resource mismatch still fails.', file=sys.stderr)
    if args.jar:
        differences.extend(jar_errors(args.jar, expected, ROOT / 'build/resources/main'))
        # Newly extracted helpers have no modifier IDs of their own, but must ship with the mod.
        with zipfile.ZipFile(args.jar) as jar:
            for path in sorted(expected['implementation'].keys() - ref['implementation'].keys()):
                if path.endswith('.java') and 'org/mylove/tprt/' + path[:-5] + '.class' not in jar.NameToInfo:
                    differences.append('missing extracted class: ' + path)
    (REPORT / 'changes.txt').write_text('\n'.join(differences), encoding='utf-8')
    print(f"P0 {PIN[:7]}: {len(got['modifiers'])} ID rows, {len(got['resources'])} resources, "
          f"{len(got['events'])} event files, {len(got['implementation'])} implementation fingerprints")
    if differences:
        print('\n'.join(differences[:30]), file=sys.stderr)
        print(f'{len(differences)} differences. Review build/p0/changes.txt. No reference was changed.', file=sys.stderr)
        return 1
    return 0


if __name__ == '__main__':
    sys.exit(main())
