"""P1: compare pinned Git objects, and optionally stage isolated method probes under build/."""
from __future__ import annotations

import argparse
import json
import re
import subprocess
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
OUT = ROOT / 'build/p1'
BASE = '6a87594f3fd40d05d7b7a48f3167a4144a235688'
EXPERIMENT = '236946ffc4daf53efbd027d62dd80304469366e3'
MAIN = '0c99155f675fd8b9f7be75b7ccf3027cd99575c6'
PREFIX = 'src/main/java/org/mylove/tprt/'
PACKAGE = 'org.mylove.tprt.p1'
FILES = [
    'Modifiers/curio/FurnaceCoreModifier.java',
    'common/modifier/modifierModule/CuriosModifier.java',
    'compat/IronsSpellBooks/Modifiers/Curios/Lightning_upgrade.java',
    'compat/IronsSpellBooks/Modifiers/Source_charge.java',
    'compat/IronsSpellBooks/SpellUpgradeTagGuard.java',
]


def git(*args):
    return subprocess.check_output(['git', *args], cwd=ROOT).decode('utf-8').replace('\r\n', '\n')


def preview(path):
    """Use only temporary copies, with git merge-file writing its result to stdout."""
    if path == FILES[-1]:
        if (ROOT / PREFIX / path).exists():
            raise ValueError('Unexpected working-tree guard: ' + path)
        return {'status': 'added-on-master'}
    with tempfile.TemporaryDirectory(dir=OUT) as folder:
        copies = []
        for revision in (EXPERIMENT, BASE, MAIN):
            f = Path(folder) / revision
            f.write_text(git('show', revision + ':' + PREFIX + path), encoding='utf-8', newline='\n')
            copies.append(f)
        result = subprocess.run(['git', 'merge-file', '--stdout', '--diff3', *copies],
                                capture_output=True, cwd=ROOT)
        hunks = result.stdout.count(b'<<<<<<< ')
        if result.returncode != hunks:
            raise RuntimeError(result.stderr.decode(errors='replace'))
        return {'status': 'conflict' if hunks else 'clean-text', 'conflictHunks': hunks}


def make_probes(source):
    """Extract only the pinned methods. No registration, class replacement or production edits."""
    dest = OUT / 'reference' / PACKAGE.replace('.', '/')
    dest.mkdir(parents=True, exist_ok=True)

    def between(text, start, end):
        i = text.index(start)
        return text[i:text.index(end, i)]

    def emit(name, text, body):
        imports = '\n'.join(i for i in text.splitlines() if i.startswith('import ')
                            and not i.startswith('import com.ssakura49.'))
        body = body.replace('@Override', '').replace(
            'org.mylove.tprt.compat.IronsSpellBooks.SpellUpgradeTagGuard.', 'SpellUpgradeTagGuard.')
        if 'MinecraftForge.EVENT_BUS' in body or 'registerHooks(' in body:
            raise ValueError('Reference probes must not attach listeners or register hooks.')
        content = f'package {PACKAGE};\n{imports}\nfinal class {name} {{\n{body}\n}}\n'
        (dest / (name + '.java')).write_text(content, encoding='utf-8', newline='\n')

    furnace, curio, lightning, charge, guard = (source[k] for k in FILES)
    emit('ReferenceFurnace', furnace,
         between(furnace, 'public static final ModifierId ID', 'private final Map') +
         between(furnace, 'private static boolean validInSlot', 'private static void updateAttribute'))
    # Test the actual guard called by the two base callbacks. The external library's
    # super methods are not in scope and are never installed on this Forge event bus.
    for callback in ('onCurioEquip', 'onCurioTick'):
        if 'SpellUpgradeTagGuard.stripEmptyUpgradeData(stack)' not in between(
                curio, 'public void ' + callback + '(', '\n    }'):
            raise ValueError('Pinned callback does not match review: ' + callback)
    emit('SpellUpgradeTagGuard', guard, guard.split('public final class SpellUpgradeTagGuard {', 1)[1].rsplit('}', 1)[0])
    emit('ReferenceLightning', lightning, lightning[lightning.index('public void onCurioTick('):].rsplit('}', 1)[0])
    # Invoke the two event handlers directly to avoid double-registering them.
    actions = charge[charge.index('public float getMeleeDamage('):].rsplit('}', 1)[0]
    for name in ('onLivingDamage', 'onModifySpellLevel'):
        actions = actions.replace('private static void ' + name, 'static void ' + name)
    emit('ReferenceCharge', charge, between(charge, 'public static final ModifierId ID', '\n    static {') + actions)


def main():
    cli = argparse.ArgumentParser(description=__doc__)
    cli.add_argument('--stage', action='store_true', help='also stage test-only Java probes')
    args = cli.parse_args()
    OUT.mkdir(parents=True, exist_ok=True)
    if git('merge-base', EXPERIMENT, MAIN).strip() != BASE:
        raise ValueError('Unexpected merge base')
    if set(git('diff', '--name-only', BASE, MAIN).splitlines()) != {PREFIX + k for k in FILES}:
        raise ValueError('Unexpected master delta')
    sources = {k: git('show', MAIN + ':' + PREFIX + k) for k in FILES}
    stats = {}
    for row in git('diff', '--numstat', BASE, MAIN).splitlines():
        added, removed, path = row.split('\t')
        rel = path.removeprefix(PREFIX)
        stats[rel] = dict(added=int(added), removed=int(removed), **preview(rel))
    children = {}
    for path in (ROOT / PREFIX).rglob('*.java'):
        text = path.read_text(encoding='utf-8-sig')
        text = re.sub(r'/\*.*?\*/|//[^\n]*', '', text, flags=re.S)
        if re.search(r'\bextends\s+CuriosModifier\b', text):
            children[path.relative_to(ROOT / PREFIX).as_posix()] = {
                name: ('delegates' if re.search(r'\bsuper\.' + name + r'\s*\(', text)
                       else 'overrides' if re.search(r'\bvoid\s+' + name + r'\s*\(', text) else 'inherits')
                for name in ('onCurioEquip', 'onCurioTick')}
    report = dict(base=BASE, experimental=EXPERIMENT, master=MAIN, masterDelta=stats,
                  workingHead=git('rev-parse', 'HEAD').strip(), curioCallbacks=children,
                  workingChanges=git('diff', '--name-only', EXPERIMENT, '--', 'src/main').splitlines())
    (OUT / 'review.json').write_text(json.dumps(report, indent=2, ensure_ascii=False) + '\n', encoding='utf-8')
    if args.stage:
        make_probes(sources)
    print(f'P1 {BASE[:7]}..{MAIN[:7]} vs {EXPERIMENT[:7]}: {len(stats)} files, {len(children)} CuriosModifier subclasses')
    for path, row in stats.items():
        print(f"  {path}: +{row['added']} -{row['removed']} {row['status']} {row.get('conflictHunks', '')}")


if __name__ == '__main__':
    main()
