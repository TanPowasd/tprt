"""Compile a disposable driver with the original C file, including its private scalar kernels."""
import argparse
import math
import os
import subprocess
import sys
from pathlib import Path

from contracts import parse
from interop import CASES, NATIVE, OUT, SPEC

KERNEL = {'cone_filter': 'cone_filter_indices', 'cone_best_prioritized': 'cone_best_prioritized',
          'aim_cone_best': 'aim_cone_best', 'batch_softcap_scale': 'batch_softcap_scale'}


def literal(value):
    if type(value) not in (float, int) or not math.isfinite(value):
        raise ValueError(f'Expected a finite input, got {value!r}')
    return str(value)


def array(name, ctype, values):
    return f'const {ctype} {name}[] = ' + '{' + ','.join(map(literal, values)) + '};'


def case_lines(case, index):
    kernel = KERNEL[case['op']]
    expected = case.get('nativeExpected', case['expected'])
    numeric = 'values' in case
    n = len(case['values'] if numeric else case['points'])
    if not n:
        raise ValueError('Empty batch semantics are tested at the JVM boundary')
    yield '{'
    args = [str(n)]
    if numeric:
        yield array('values', 'float', case['values'])
        args.append('values')
    else:
        for col, values in enumerate(zip(*case['points'], strict=True)):
            yield array(f'p{col}', 'double', values)
            args.append(f'p{col}')
    args.extend(map(literal, case['args']))
    if isinstance(expected, list):
        kind = 'float' if numeric else 'int32_t'
        yield f'{kind} output[{n+2}];'
        yield array('expected', kind, expected + [-777] * (n-len(expected)) + [-777])
        args.append('output+1')
    for symbol in (kernel + '_scalar', 'tprt_c_' + kernel):
        call = f'{symbol}({", ".join(args)})'
        if isinstance(expected, list):
            yield f'for (int i=0; i<{n+2}; ++i) output[i]=-777;'
            if numeric:
                yield call + ';'
            else:
                yield f'CHECK({call} == {len(expected)}, {index}, "{symbol} count");'
            yield f'CHECK(output[0] == -777, {index}, "{symbol} prefix");'
            yield f'for (int i=0; i<{n+1}; ++i) CHECK(output[i+1] == expected[i], {index}, "{symbol} output");'
        else:
            yield f'CHECK({call} == {literal(expected)}, {index}, "{symbol} winner");'
    yield '}'


def run(jdk):
    spec = parse(SPEC.read_bytes())
    cases = parse((CASES / 'operators-v1.json').read_bytes())
    if {row['op'] for row in cases} != KERNEL.keys():
        raise ValueError('Missing operators in shared cases')
    lines = ['#include <stdio.h>', '#include <stdint.h>', '#include <jni.h>']
    # Compile both sides of the C ABI, independently of the source-level checks.
    for name, row in spec['c'].items():
        args = ', '.join(row['params']) or 'void'
        lines.append(f"{row['return']} {name}({args});")
    lines += ['#include "tprt_ops.c"',
              '#include "priority_vectors.c"',
              '#include "tracking_bound_vectors.c"',
              '_Static_assert(sizeof(jint)==4 && sizeof(jlong)==8 && sizeof(jboolean)==1, "JNI integers");',
              '_Static_assert(sizeof(float)==4 && sizeof(double)==8 && sizeof(int32_t)==4, "ops widths");',
              '#define CHECK(ok, id, what) do { if (!(ok)) { fprintf(stderr, "case %d: %s (line %d)\\n", id, what, __LINE__); return 1; } } while(0)',
              'int main(void) {', 'if (priority_vectors() || tracking_bound_vectors()) return 1;']
    for idx, case in enumerate(cases, 1):
        lines.extend(case_lines(case, idx))
    lines += ['printf("P0 C scalar + dispatch: %d cases; flags=%d\\n", '
              + str(len(cases)) + ', tprt_c_ops_capability_flags());', 'return 0;', '}']
    OUT.mkdir(parents=True, exist_ok=True)
    driver = OUT / 'vectors.c'
    driver.write_text('\n'.join(lines) + '\n', encoding='utf-8')
    executable = OUT / ('vectors.exe' if os.name == 'nt' else 'vectors')
    compiler = os.environ.get('CC') or ('gcc' if os.name == 'nt' else 'cc')
    platform = {'win32': 'win32', 'darwin': 'darwin', 'linux': 'linux'}[sys.platform]
    subprocess.run([compiler, '-std=c11', '-O3', '-I', NATIVE / 'csrc', '-I', Path(__file__).parent, '-I', jdk / 'include',
                    '-I', jdk / 'include' / platform, driver, '-lm', '-o', executable], check=True)
    subprocess.run([executable], check=True)


if __name__ == '__main__':
    cli = argparse.ArgumentParser(description=__doc__)
    cli.add_argument('--jdk', type=Path, default=os.environ.get('JAVA_HOME'))
    run(cli.parse_args().jdk)
