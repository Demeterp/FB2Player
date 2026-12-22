# Embedded Russian runtime

Local integration of https://github.com/kost-t-human/ruvoice-tts (kost-t-human,
RuVoice 1.1.7 research snapshot in `prototypes/ruvoice-upstream`). Its code is
**CC BY-NC-SA 4.0**, not MIT. The original LICENSE and README are retained in
`licenses`. The copied `text`, `bin`, `SileroData`, and `Symbols` sources retain
their original packages and comments. `RussianEngine` is new integration code:
three TorchScript Lite modules, no ExecuTorch, no TTS service, no replacement
dictionary, no Latin rewriting, no tempo processing, no system stress overrides.
Adaptation date: 2026-12-21. Keep attribution and ShareAlike when distributing
adapted RuVoice material; this document does not grant commercial rights.

The acoustic modules are an export of the local **v5_6_ru** model from Silero Team
(https://models.silero.ai/models/tts/ru/v5_6_ru.pt), using the existing export56.py.
Kseniya is speaker 2. They are **not claimed MIT**. On 2026-12-21 upstream README
still labels the project CC BY-NC 4.0, while the linked LICENSE is CC BY-NC-SA 4.0.
Snapshots of both are retained. The generated pack's old license label alone is
not proof that this discrepancy is resolved for these weights. This is a local
debug integration; resolve the exact weight terms before public distribution.
Do not silently substitute the MIT license for the separate CIS base models.

Data and dependencies retain their own terms:

- Silero Stress, Silero Team: accentor, BERT homographs, source stress data, MIT;
  https://github.com/snakers4/silero-stress (license saved).
- AOT morphology / Zaliznyak: `morph.bin` and gram table in `stress.bin`, LGPL;
  https://github.com/sokirko74/morph_dict. Original source and LGPL version/notice
  for the binary data must be included in any distribution bundle. The upstream
  README with source provenance is saved; a missing upstream `/LICENSE` URL
  returned 404 during this check and is not represented as a successful audit.
- eyo, Denis Seleznev: safe yo dictionary embedded in `stress.bin`, MIT;
  https://github.com/e2yo/eyo-kernel (license saved).
- Unicode CLDR, Unicode Inc.: Russian emoji/symbol names, Unicode License v3;
  `assets/cldr.LICENSE.txt` retained. No BE/UK voice data is bundled.
- OpenCorpora: SoftSignGender data, CC BY-SA 4.0; http://opencorpora.org/.
- PyTorch Android Lite 2.1.0, PyTorch contributors: BSD-style license with third
  party notices, saved from the v2.1.0 source; fbjni and SoLoader retain their
  package licenses. Media3 is Apache-2.0; kotlinx.coroutines is Apache-2.0.

The separate upstream system replacement/stress dictionaries, test corpora,
Sonic, ExecuTorch, and the diagnostic `backbone.pte` are not bundled. The
upstream README describes additional sources for those artifacts; do not infer
that every source mentioned there is used in this application.

Licenses/attribution are also packaged in APK assets, readable from the check UI.
