"""Check the pinned v1 declarations before executing any native tests (JDK 17)."""
from __future__ import annotations

import argparse
import ctypes
import os
import re
import subprocess
from pathlib import Path

from contracts import ROOT, REPORT, PIN, changes, parse, COMMENTS, dump

SPEC = ROOT / 'contracts/native/v1.json'
CASES = ROOT / 'contracts/cases'
NATIVE = ROOT / 'native/tprt_pool'
MAIN = ROOT / 'src/main/java'
OUT = REPORT / 'interop'
JVM = {'int': 'I', 'long': 'J', 'double': 'D', 'float': 'F', 'void': 'V', 'boolean': 'Z',
       'String': 'Ljava/lang/String;', 'ByteBuffer': 'Ljava/nio/ByteBuffer;'}
RUST = {'I': 'jint', 'J': 'jlong', 'D': 'jdouble', 'F': 'jfloat', 'Z': 'jboolean',
        JVM['String']: 'jstring', JVM['ByteBuffer']: 'jobject', 'V': '()'}
C_TYPES = {'int32_t': 'i32', 'float': 'f32', 'double': 'f64', 'void': '()'}


def source(path):
    return COMMENTS.sub(lambda m: ' ' if m[0].startswith('/') else m[0], path.read_text(encoding='utf-8-sig'))


def sources():
    native = {name: source(NATIVE / 'src' / name) for name in ('lib.rs','ops.rs','rules.rs','ledger.rs','jni_sys.rs')}
    native['tprt_ops.c'] = source(NATIVE / 'csrc/tprt_ops.c')
    for name in ('pool/PoolBackend', 'pool/PoolPolicy', 'pool/NativePoolBridge', 'pool/NativeLibraryLoader',
                 'perf/ops/NativeOpsBridge', 'perf/ops/TprtNativeOps'):
        native[name.split('/')[-1]] = source(MAIN / 'org/mylove/tprt' / (name + '.java'))
    return native


def parts(params):
    return [v.strip() for v in params.split(',') if v.strip() and v.strip() != 'void']


def distinct(pairs):
    out = {}
    for key, value in pairs:
        if key in out:
            raise ValueError('duplicate or overloaded v1 symbol: ' + key)
        out[key] = value
    return out


def descriptor(t):
    return '[' + descriptor(t[:-2]) if t.endswith('[]') else JVM[t]


def java_methods(text):
    def method(result, args):
        pairs = [arg.split() for arg in parts(args)]
        return {'descriptor': '(' + ''.join(descriptor(t) for t, _ in pairs) + ')' + descriptor(result),
                'params': [name for _, name in pairs]}
    found = re.findall(r'\bstatic\s+native\s+([\w\[\]]+)\s+(\w+)\s*\(([^)]*)\)\s*;', text)
    return distinct((name, method(ret, args)) for ret, name, args in found)


def compiled_methods(jdk, classes, owner):
    exe = jdk / 'bin' / ('javap.exe' if os.name == 'nt' else 'javap')
    output = subprocess.check_output([exe, '-p', '-s', '-classpath', classes, owner]).decode(errors='replace')
    return distinct(re.findall(r'\bstatic\s+native\s+\S+\s+(\w+)\([^)]*\);\s+descriptor:\s*(\S+)', output))


def rust_signature(args, result):
    params = []
    for part in parts(args):
        name, ty = part.split(':', 1)
        params.append(' '.join(ty.split()) + ' ' + name.strip())
    return {'return': result or '()', 'params': params}


def rust_exports(text):
    pattern = (r'#\[no_mangle\]\s*pub\s+(?:unsafe\s+)?extern\s+"system"\s+fn\s+'
               r'(Java_\w+)\s*\(([^)]*)\)\s*(?:->\s*(\w+))?\s*\{')
    return distinct((sym, rust_signature(args, ret)) for sym, args, ret in re.findall(pattern, text))


def expected_export(method, aliases):
    desc, result = method['descriptor'][1:].split(')')
    types = re.findall(r'\[?(?:L[^;]+;|[IFJDZ])', desc)
    if ''.join(types) != desc or len(types) != len(method['params']):
        raise ValueError(f'Invalid v1 descriptor {desc}')
    params = ['*mut JNIEnv env', 'jclass cls']
    for field, t in zip(method['params'], types):
        name = aliases.get(field, re.sub('([A-Z])', r'_\1', field).lower())
        ty = RUST[t[1:]] + 'Array' if t.startswith('[') else RUST[t]
        params.append(ty + ' ' + name)
    return {'return': RUST[result], 'params': params}


def c_to_rust(declaration):
    args = []
    for field in declaration['params']:
        ty, name = field.rsplit(' ', 1)
        ptr = ''
        if ty.endswith('*'):
            ptr = '*const ' if ty.startswith('const ') else '*mut '
            ty = ty.removeprefix('const ').removesuffix('*').strip()
        args.append(ptr + C_TYPES[ty] + ' ' + name)
    return {'params': args, 'return': C_TYPES[declaration['return']]}


def c_exports(text):
    symbols = re.findall(r'^\s*(int32_t|void)\s+(tprt_c_\w+)\s*\(([^)]*)\)\s*\{', text, re.M)
    return distinct((name, {'params': [re.sub(r'\s*\*\s*', '* ', ' '.join(p.split())) for p in parts(args)],
                            'return': ret}) for ret, name, args in symbols)


def ffi(text):
    block = re.search(r'extern\s+"C"\s*\{([^{}]*)\}', text)
    if not block:
        return {}
    fns = re.findall(r'pub\s+fn\s+(tprt_c_\w+)\s*\(([^)]*)\)\s*(?:->\s*(\w+))?\s*;', block[1])
    return distinct((name, rust_signature(args, ret)) for name, args, ret in fns)


def constants(text):
    pattern = r'\b((?:FULL_HP|FLAG|KIND|TIER|GUARD)_\w+)(?:\s*:\s*i32)?\s*=\s*(\d+)(?:\s*<<\s*(\d+))?\s*;'
    return distinct((n, int(a) << int(b or 0)) for n, a, b in re.findall(pattern, text))


def jdk_type(decl):
    """Translate the scalar and pointer types used by the 14 JNI callbacks in v1."""
    decl = decl.strip()
    pointer = ''
    if decl.endswith('*'):
        pointer = '*const ' if decl.startswith('const ') else '*mut '
        decl = decl.removeprefix('const ').removesuffix('*').strip()
    return pointer + {'void': 'c_void' if pointer else '()', 'char': 'c_char'}.get(decl, decl)


def check_callback_types(rust, header):
    callbacks = re.findall(r'pub (\w+):\s*unsafe extern "system" fn\(([^)]*)\)\s*(?:->\s*([^,]+))?,', rust)
    jdk = {key.lower(): (ret, params) for ret, key, params in
           re.findall(r'([\w\s*]+?)\s*\(JNICALL\s*\*\s*(\w+)\s*\)\s*\(([^)]*)\)\s*;', header)}
    if len(callbacks) != rust.count('unsafe extern "system" fn'):
        raise ValueError('JNI function pointer declaration not recognized')
    for name, args, result in callbacks:
        ret, params = jdk[name.replace('_', '').lower()]
        expected = [jdk_type(ret)] + [jdk_type(re.sub(r'\w+$', '', p)) for p in parts(params)]
        actual = [result.strip() or '()'] + [p.split(':', 1)[1].strip() for p in parts(args)]
        if expected != actual:
            raise ValueError(f'{name}: jni.h {expected}, Rust {actual}')


def jni_table(sys, jdk=None):
    # Rust declares a prefix of the JDK table. New JDKs may append more slots.
    body = re.search(r'#\[repr\(C\)\]\s*pub struct JNINativeInterface\s*\{([^}]*)\}', sys)
    if not body or not re.search(r'#\[repr\(C\)\]\s*pub struct JNIEnv\s*\{\s*pub functions:\s*\*const JNINativeInterface,\s*\}', sys):
        raise ValueError('jni_sys.rs: missing C layout on JNIEnv or JNINativeInterface')
    fields = re.findall(r'\bpub (\w+):\s*(\*const c_void|unsafe extern "system" fn)', body[1])
    if len(fields) != len(re.findall(r'\bpub \w+:', body[1])):
        raise ValueError('jni_sys.rs: unknown field layout or calling convention')
    if jdk:
        header = source(jdk / 'include/jni.h')
        table = re.search(r'struct JNINativeInterface_\s*\{(.*?)\};', header, re.S)[1]
        slots = [a or b for a, b in re.findall(r'\*(reserved\d+)\s*;|JNICALL\s*\*\s*(\w+)\)', table)]
        for i, (key, _) in enumerate(fields):
            if i >= len(slots) or key.replace('_','').lower() != slots[i].lower():
                raise ValueError(f'jni.h slot {i}: expected {slots[i:i+1]}, Rust declared {key}')
        check_callback_types(body[1], table)
    return {name: i for i, (name, ty) in enumerate(fields) if ty.startswith('unsafe')}


def compare(spec, files, jdk=None, classes=None):
    problems = []

    def check(name, ref, got):
        problems.extend(changes(ref, got, name))

    check('baseline', PIN, spec['baseline'])
    for owner, bridge in spec['jni'].items():
        cls = owner.rsplit('.', 1)[1]
        src = files[cls]
        names = bridge['methods']
        check('package/' + cls, owner, re.search(r'package\s+([\w.]+);', src)[1] + '.' + cls)
        check('java/' + cls, names, java_methods(src))
        if classes:
            check('bytecode/' + cls, {k: v['descriptor'] for k, v in names.items()},
                  compiled_methods(jdk, classes, owner))
        prefix = 'Java_' + owner.replace('.', '_') + '_'
        expected = {prefix + name: expected_export(row, spec['rustNames']) for name, row in names.items()}
        exports = rust_exports(files[bridge['rust']])
        for row in exports.values():
            row['params'][:2] = [v.replace(' _env', ' env').replace(' _cls', ' cls') for v in row['params'][:2]]
        check('rust/' + cls, expected, exports)

    sys = files['jni_sys.rs']
    check('jniTypes', spec['jniAliases'], dict(re.findall(r'pub type (\w+) = (.*?);', sys)))
    check('jniSlots', spec['jniSlots'], jni_table(sys, jdk))
    check('C', spec['c'], c_exports(files['tprt_ops.c']))
    check('rust/extern-C', {k:c_to_rust(v) for k, v in spec['c'].items()}, ffi(files['ops.rs']))
    check('rust/constants', spec['constants'], constants(files['ledger.rs'] + '\n' + files['rules.rs']))
    java_const = constants(files['PoolBackend'])
    for name, value in re.findall(r'\b([A-Z_]+)\((\d+)\)', files['PoolPolicy']):
        java_const['FULL_HP_' + name] = int(value)
    check('java/constants', spec['constants'], java_const)
    records = {name: [arg.split()[-1] for arg in parts(args)]
               for name, args in re.findall(r'record\s+(\w+)\s*\(([^)]*)\)', files['PoolBackend'])}
    check('poolOutputs', spec['poolOutputs'], records)
    for layer, file, pattern in [
        ('pool', 'lib.rs', r'const ABI_VERSION:\s*i32\s*=\s*(\d+)'),
        ('ops', 'ops.rs', r'const OPS_ABI_VERSION:\s*i32\s*=\s*(\d+)'),
        ('pool', 'NativeLibraryLoader', r'EXPECTED_ABI_VERSION\s*=\s*(\d+)'),
        ('ops', 'NativeOpsBridge', r'if\s*\(\s*abi\s*==\s*(\d+)')]:
        match = re.search(pattern, files[file])
        check('version/' + file, spec['versions'][layer], int(match[1]) if match else None)
    ids = re.findall(r'register\(\s*"tprt:(\w+)"\s*,\s*"[^"]*"\s*,\s*(\d+)\s*\)', files['TprtNativeOps'])
    check('thresholds', {k:v['threshold'] for k,v in spec['operators'].items()},
          distinct((k, int(v)) for k,v in ids))
    return problems


def exported_symbols(spec, library):
    # Resolve, but never invoke, the JNI exports outside the JVM.
    dll = ctypes.CDLL(str(library.resolve()))
    return ['missing export: ' + symbol for owner, bridge in spec['jni'].items()
            for method in bridge['methods']
            if not hasattr(dll, symbol := 'Java_' + owner.replace('.', '_') + '_' + method)]


def main():
    cli = argparse.ArgumentParser(description=__doc__)
    cli.add_argument('--jdk', type=Path, default=os.environ.get('JAVA_HOME'))
    cli.add_argument('--classes', type=Path, default=ROOT / 'build/classes/java/main')
    cli.add_argument('--library', type=Path, action='append', default=[])
    args = cli.parse_args()
    if not args.jdk:
        cli.error('Supply --jdk or JAVA_HOME')
    spec = parse(SPEC.read_bytes())
    OUT.mkdir(parents=True, exist_ok=True)
    problems = compare(spec, sources(), args.jdk, args.classes)
    if not problems:
        for path in args.library:
            problems.extend(f'{path.name}: {s}' for s in exported_symbols(spec, path))
    report = dict(jni=sum(len(b['methods']) for b in spec['jni'].values()), c=len(spec['c']),
                  jniSlots=len(spec['jniSlots']), libraries=[Path(os.path.relpath(p, ROOT)).as_posix()
                                                          for p in args.library], differences=problems)
    (OUT / 'abi.json').write_text(dump(report, True) + '\n', encoding='utf-8')
    if problems:
        raise SystemExit('\n'.join(problems))
    print('P0 ABI:', dump(report))


if __name__ == '__main__':
    main()
