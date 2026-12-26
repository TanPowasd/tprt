"""Stage an optional integration profile from local mod directories, without modifying them."""
from pathlib import Path
import argparse
import hashlib
import json
import shutil
import sys

from contracts import ROOT, REPORT


def sha(path):
    h = hashlib.sha256()
    with path.open('rb') as fp:
        for block in iter(lambda: fp.read(1024 * 1024), b''):
            h.update(block)
    return h.hexdigest()


def main():
    cli = argparse.ArgumentParser(description=__doc__)
    cli.add_argument('directories', nargs='*', type=Path, help='Directories containing the optional mods')
    args = cli.parse_args()
    vendor = REPORT / 'vendor'
    vendor.mkdir(parents=True, exist_ok=True)
    jars = [f for folder in [ROOT / 'libs', vendor, *args.directories] for f in folder.glob('*.jar')]
    required = json.loads(Path(__file__).with_name('extended.json').read_bytes())
    missing = []
    for name, spec in required.items():
        expected = spec['sha256']
        out = vendor / f'p0-{name}-{expected[:12]}.jar'
        if out.exists():
            if sha(out) != expected:
                raise ValueError(f'Unexpected contents in {out}')
            continue
        candidates = [p for p in jars if p.name == spec['file'] or p.name.endswith(spec['file'].split('] ')[-1])]
        match = next((p for p in candidates if sha(p) == expected), None)
        if match is None:
            missing.append(spec['file'])
        else:
            shutil.copyfile(match, out)
    if missing:
        print('Missing exact local artifacts:\n' + '\n'.join(missing), file=sys.stderr)
        return 1
    print(f'{len(required)} integration JARs verified under build/p0/vendor')
    return 0


if __name__ == '__main__':
    sys.exit(main())
