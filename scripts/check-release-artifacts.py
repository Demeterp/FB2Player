"""Check release payloads (signatures/zipalign are verified by build-release.ps1)."""
import hashlib
import json
import re
import struct
import zipfile
from pathlib import Path

root = Path(__file__).resolve().parents[1]
version = re.search(r'versionName\s*=\s*"([^"]+)"', (root / 'app/build.gradle.kts').read_text(encoding='utf-8')).group(1)
out = root / "artifacts/release" / version
names = [f"FB2Player-{version}-release-universal.apk", f"FB2Player-{version}-release-arm64.apk"]
payloads = []
result = []
for name in names:
    path = out / name
    with zipfile.ZipFile(path) as apk:
        assert apk.testzip() is None, name
        entries = set(apk.namelist())
        abis = {n.split('/')[1] for n in entries if n.startswith('lib/') and n.endswith('.so')}
        assert abis == ({"arm64-v8a"} if "arm64.apk" in name else {"arm64-v8a", "x86_64"}), abis
        assert not any(n.endswith('.pte') for n in entries)
        pack = json.loads(apk.read('assets/ru56/pack.json'))
        assert pack['speakers'] == {'aidar': 0, 'baya': 1, 'kseniya': 2, 'eugene': 3, 'xenia': 4}
        for module, expected in pack['modules'].items():
            data = apk.read('assets/ru56/' + module)
            assert len(data) == expected['bytes']
            assert hashlib.sha256(data).hexdigest() == expected['sha256']
        # AGP zipflinger stores UTF-8 bytes without always setting ZIP flag bit 11 (0x800).
        entry_by_utf8 = {
            (i.filename if (i.flag_bits & 0x800) else i.filename.encode('cp437').decode('utf-8')): i.filename
            for i in apk.infolist()
        }
        assets = root / 'ru-runtime/src/main/assets'
        for source in assets.rglob('*'):
            if source.is_file():
                rel = 'assets/' + source.relative_to(assets).as_posix()
                assert apk.read(entry_by_utf8[rel]) == source.read_bytes(), source
        # Compare actual unsigned payload, excluding only APK signature metadata.
        payloads.append({n: hashlib.sha256(apk.read(n)).hexdigest() for n in entries
                         if not n.startswith('META-INF/') and not n.endswith('/')})
        elf = {}
        for n in sorted(entries):
            if n.startswith('lib/') and n.endswith('.so'):
                data = apk.read(n)
                assert data[:6] == b'\x7fELF\x02\x01', n  # ELF64 little endian
                phoff = struct.unpack_from('<Q', data, 32)[0]
                phsize, phnum = struct.unpack_from('<HH', data, 54)
                aligns = [struct.unpack_from('<Q', data, phoff + i * phsize + 48)[0]
                          for i in range(phnum)
                          if struct.unpack_from('<I', data, phoff + i * phsize)[0] == 1]
                elf[n] = min(aligns)
        result.append({'file': name, 'bytes': path.stat().st_size,
                       'sha256': hashlib.sha256(path.read_bytes()).hexdigest(),
                       'abis': sorted(abis), 'min_elf_load_alignment': elf})
assert {k: v for k, v in payloads[0].items() if not k.startswith('lib/x86_64/')} == payloads[1], 'ARM64 payload differs beyond ABI filtering'
output = {'payload_checks': 'PASS', 'artifacts': result}
(out / 'payload-verification.json').write_text(json.dumps(output, indent=2) + '\n', encoding='utf-8')
print(json.dumps(output, indent=2))
