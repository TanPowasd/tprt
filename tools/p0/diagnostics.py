"""Expose existing loader diagnostics separately from successful test results."""
from collections import Counter
from pathlib import Path
import re
import sys

import contracts as c

REFERENCE = Path(__file__).with_name('diagnostics.json')


def extract(data):
    # Forge log headers can have a localized date. Only match the payload.
    results = Counter()
    for line in data.splitlines():
        if '/ERROR]' not in line and '/FATAL]' not in line:
            continue
        message = line.partition(']: ')[2]
        if message == 'Failed to load properties from file: server.properties':
            continue  # A disposable GameTest instance creates this file on first launch.
        if message.startswith("Couldn't load tag "):
            key = 'tag ' + message.split()[3]
        elif message.startswith('Dynamic modifier '):
            key = 'modifier ' + message.split()[2]
        elif message.startswith('Parsing error loading recipe '):
            key = 'recipe ' + message.split()[-1]
        elif message.startswith('Invalid path in pack: '):
            key = 'invalid resource path ' + message.split(': ', 1)[1].rsplit('/', 1)[0]
        elif message.startswith(("Couldn't parse data file ", "Couldn't parse element ")):
            key = message
        elif match := re.search(r"The material stat of type '([^']+)' has not been registered", message):
            key = 'material stat ' + match[1]
        else:
            key = 'unexpected ' + (message or line)
        results[key] += 1
    return dict(sorted(results.items()))


def main():
    variant = next((name for name in ('minimal', 'extended', 'forced') if '--' + name in sys.argv), 'default')
    world = c.REPORT / ('world' if variant == 'default' else 'world-' + variant)
    raw = (world / 'logs/latest.log').read_text(encoding='utf-8', errors='replace')
    if not re.search(r'All [1-9][0-9]* required tests passed', raw):
        raise RuntimeError('Missing successful Forge GameTest summary')
    actual = extract(raw)
    (c.REPORT / (variant + '-diagnostics.json')).write_text(c.dump(actual, True) + '\n', encoding='utf-8')
    expected = c.parse(REFERENCE.read_bytes())[variant]
    differences = list(c.changes(expected, actual))
    print(f'P0 {variant}: {len(actual)} known or new loader diagnostics (distinct IDs). See build/p0/{variant}-diagnostics.json')
    if differences:
        print('\n'.join(differences[:20]), file=sys.stderr)
        return 1
    return 0


if __name__ == '__main__':
    sys.exit(main())
