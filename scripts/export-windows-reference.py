"""Read only two pure Windows modules; export the dictionary and deterministic test vectors."""
import ast
import base64
import hashlib
import importlib.util
import json
from pathlib import Path
import sys
import types

ROOT = Path(__file__).resolve().parents[1]
SOURCE = Path(sys.argv[1]) if len(sys.argv) > 1 else Path(r'C:\Dev\OnlyOfficeIntegration\src\office_voice')
tree = ast.parse((SOURCE / 'speech_abbreviations.py').read_text(encoding='utf-8'))
entries_text = next(ast.literal_eval(n.value) for n in tree.body if isinstance(n, ast.Assign)
                    and any(isinstance(t, ast.Name) and t.id == '_ENTRIES' for t in n.targets))
entries = dict(line.split(' ', 1) for line in entries_text.strip().splitlines())
# Read-only reference export must not overwrite the user-corrected Android dictionary
# or approved golden overrides (step 4).
(ROOT / 'library/src/test/resources/windows-original-dictionary.tsv').write_text(
    ''.join(key + '\t' + value + '\n' for key, value in entries.items()), encoding='utf-8')

# Avoid importing the application's package initializer or any speech/model runtime.
for name in ('src', 'src.office_voice'):
    module = types.ModuleType(name)
    module.__path__ = []
    sys.modules[name] = module
for name in ('speech_abbreviations', 'speech_languages'):
    spec = importlib.util.spec_from_file_location('src.office_voice.' + name, SOURCE / (name + '.py'))
    module = importlib.util.module_from_spec(spec)
    sys.modules[spec.name] = module
    spec.loader.exec_module(module)

cases = list(entries) + [
    'Русский текст: H V W Y и A1 word.', 'English H V W and unknown words.',
    'UI/UX MAC адрес FPS игра HTTPS HTTP', 'IT it Nato NATO _API API2 яAPI APIя',
    'Числа 123, 3.5; good morning! Далее русский.', '123!?', '', 'Wi Fi Wi-Fi Wi  Fi',
    'Русский текст: 𐐀API и API𐐀', 'Русский текст: é H 😀.',
]
encode = lambda value: base64.b64encode(value.encode('utf-8')).decode('ascii')
lines = []
for source in cases:
    chunks = [('ru' if voice == 'kseniya' else 'en', text) for voice, text in module.mixed_chunks(source)]
    lines.append('\t'.join([encode(source)] + [voice + ':' + encode(text) for voice, text in chunks]))
(ROOT / 'library/src/test/resources/windows-original-golden.tsv').write_text('\n'.join(lines) + '\n', encoding='utf-8')
manifest = {name: hashlib.sha256((SOURCE / name).read_bytes()).hexdigest()
            for name in ('speech_abbreviations.py', 'speech_languages.py')}
manifest.update(dictionary_entries=len(entries), golden_cases=len(cases),
                note='DE is routed to EN in the first Android version; numeric-only paragraphs retained by Android.')
(ROOT / 'library/src/test/resources/windows-original-reference.json').write_text(
    json.dumps(manifest, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')
print(f'Exported {len(entries)} entries and {len(cases)} cases; Windows sources unchanged.')
