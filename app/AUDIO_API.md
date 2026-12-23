# Audio API, steps 4–6

Current extension 0.7: embedded RU choices are `kseniya` (default), `eugene`,
`aidar`, `baya`, `xenia`, all from the same model modules. `VOICE language=ru`
also accepts `tts|<URI-encoded engine package>|<URI-encoded voice name>`;
`STATUS.voice.ru` returns that canonical key. Old embedded keys are unchanged.
SystemRussianVoices discovers installed ru/rus voices across TTS services,
excluding notInstalled; available network voices are listed with a network label.
SystemRussianSynthesizer binds the specified engine, selects the exact installed
voice, sets rate/pitch=1, writes a file through synthesizeToFile and awaits onDone.
Errors/timeouts/cancellation stop that generation; no speak or second player.
AudioSynthesizer.selectedIdentity() resolves engine/voice before cache lookup;
system RU identity is `android-ru:<package>:<voice>`. Both RU backends use the
same queue, positions, sleep clock and navigation/history semantics.
The legacy installer menu label is now «Скачать TTS голос»; its action is unchanged.
See [0.7 validation](../system_tts_validation.md). The following 0.6 extension is historical.

Current Russian voice extension (0.6): `VOICE` also accepts `language=ru`,
`name=kseniya|eugene` (null selects Kseniya). Missing saved preference defaults
to Kseniya. STATUS always reports the resolved `voice.ru`. The service invalidates
the generation and rebuilds from its own source cursor, preserving play intent,
sleep remainder and history, using the existing RussianEngine and model modules.
Kseniya's cache identity is unchanged; Eugene uses a separate identity prefix.
Selecting the same RU voice is a no-op; invalid names return ERROR_BAD_VALUE.
See [Russian voice validation](../russian_voices_validation.md).

`AudioSynthesizer.synthesize(SpeechFragment, File)` is a suspending, cancellable
operation. The caller supplies one already prepared RU or EN fragment, never a
book. It returns only after a short WAV is complete. `cancel()` invalidates the
engine generation; coroutine cancellation stops Android file synthesis. A native
Torch forward cannot be interrupted mid-operation: cancellation is checked
between mel/backbone/head and before committing/adding the result. Native model
destruction is serialized after forward on the synthesis worker.

`RussianSynthesizer`: embedded `:ru-runtime`, kseniya=2 or eugene=3, v5_6_ru, mono PCM16,
24 kHz. No dependency on an installed RuVoice APK. Three Lite modules in
`assets/ru56`, pack format 3, explicit runtime, sizes and SHA-256; no `.pte` or
ExecuTorch. The APK holds the single installed copy of the models. Runtime checks
pack ID, both speakers, symbols and each acoustic module's digest. No external pack
download/installer is required. Both speakers share the same loaded modules.

`EnglishSynthesizer`: Android `synthesizeToFile`, never `speak`. Selects an
installed English voice with no network requirement and no `notInstalled`
feature; checks other installed engines if the default engine lacks one. The
actual engine package and voice name are in the cache key. Missing data stops the
queue with a visible installation action; no RU substitution or network voice.
The Google TTS installer (or system TTS settings fallback) may require the user to choose English and download
it. Close/reopen a paragraph to retry after installation.

`:library` alone expands the user dictionary and Latin letter names and chooses
languages. RU receives only RU fragments: upstream replacement dictionaries,
Latin conversion, spelling, abbreviation expansion and SSML are disabled. The
model-specific number preparation, stress/yo and tokenization run once. EN gets
the library's prepared text directly. TextPreparation version 2 records the
user-corrected dictionary. Library storage schema remains 1.

`PlaybackService` owns ExoPlayer and MediaSession. A controller of this app's UID
can send custom command `org.fb2player.OPEN` with `book` (content ID), `offset`
(source UTF-16), and `force` (explicit transition/rebuild). Normal controller
play/pause/speed commands act on the same player used by the notification.
Opening a book prepares audio but never starts speaking automatically. Same-book
attachment does not restart an active service. Error command
`org.fb2player.ERROR` includes `message` and an `english` installation hint.

Only the current and two next clips are synthesized, in source order. The queue
also retains the recent audio needed for about 5 seconds of rewind (at most 16
previous clips). Completed clips are pruned. A generation change cancels pending
work, clears the playlist and rejects late results. Preparation is lazy by
paragraph. File LRU is bounded to **300,000,000 bytes**; active queue files are
pinned. Temporary files are cleaned on cancellation and cold startup.

Speed **0.5–2.0 in 0.1 steps** is applied only by ExoPlayer. Both synthesis paths
use rate 1 and pitch 1; playback preserves pitch through Media3's audio processor.
Speed is intentionally absent from the WAV cache key because cached PCM is
always 1×. Keys include book, source range, preparation version, actual engine /
voice, and prepared text. Changing speed neither regenerates WAVs nor rewrites
the source coordinate system.

A pause uses monotonic elapsed realtime: <=30,000 ms resumes the exact player
position; >30,000 ms seeks approximately 5 seconds of audio back, crossing
retained clip boundaries. At the book start it clamps to zero. If unusually many
tiny clips exceed the retention cap it clamps to the oldest retained clip.
ReadingPosition is an approximate proportional time→prepared-text→TextMapping
projection; token replacements map to the original token and surrogate pairs
are protected. It is not word-accurate forced alignment. The separate persisted
audio cursor includes fragment key/start and audio milliseconds; it is reused
only for the same content/preparation/voice key. Explicit transitions discard it.
Positions save on pause, transitions and every two seconds; force-stop may lose
the last two seconds. Last selected book is durable and opens after relaunch;
existing pre-step-4 installations fall back to the most recently opened entry.

Service holds audio focus for speech: LOSS and LOSS_TRANSIENT pause;
LOSS_TRANSIENT_CAN_DUCK keeps playback running with a factor of 0.5. GAIN removes
the factor without calling play. setWillPauseWhenDucked(true) requests delivery
of duck callbacks for speech, where this service applies its own gain.
Manual/noisy/focus pauses abandon focus and clear ducking; a late GAIN never
resumes playback. Sleep volume is multiplied by the duck factor on every tick. Android audio-becoming-noisy pauses on unplugging
headphones. A foreground media notification, player wake mode and a bounded
synthesis wake lock support screen-off playback. Real call/Bluetooth route
behavior still needs M52 checking.

Step 5 adds a mandatory sleep timer driven by the same monotonic wall-time deltas
as `soundingTimeMs`, updated on `isPlaying` edges and every 250 ms. Pauses and
buffering are excluded; media timeline and playback speed do not determine the
countdown. Default 15 minutes; choices 5/10/15/20/30/90, with no Off option. Expiry
pauses the common player and saves source/audio positions. Explicit Resume after
expiry rearms a full interval and retains the existing short/long pause rules.
Per user clarification, changing books or restarting the service/process starts
a full selected interval. Only the selected minutes persist. Same-book navigation
and ordinary pauses retain the remaining time; selecting minutes resets it.
Expiry delivery uses the main looper (nominal polling precision 250 ms, subject
to Android scheduling).

Additional same-UID custom commands:

- `org.fb2player.TIMER`: `minutes` must be one of SleepTimer.choices; reset interval.
- `org.fb2player.STATUS`: returns `book`, `offset`, `prepared`, `timerMinutes`,
  `remainingMs`, `expired`, `gain` (effective player-local sleep fade × notification duck, 0..1), `voice.ru` (`kseniya|eugene`), `voice.en`, `voice.de` (saved Google voice names, nullable). `prepared` means an initial clip has been queued.
- `org.fb2player.NAVIGATE`: `kind=chapter|minute`, `direction=-1|1`, or
  `kind=offset`, `offset` in source UTF-16. Saves the origin durably in per-book
  history before saving/preparing the target. Invalidates the old generation
  immediately. Step 6 user clarification: preserves `playWhenReady` through
  preparation, so playing navigation continues and paused navigation stays silent.
  Focus loss, explicit Pause and timer expiry cancel continued playback even
  while the new generation is preparing. OPEN/book changes remain silent.
- `org.fb2player.BOOKMARK`: `label`; captures the current source position and
  writes it on the storage worker. Completion of a custom command acknowledges
  acceptance; preparation/storage may finish later. Storage errors are visible.

Minute navigation estimates 900 source UTF-16 units at 1x, multiplied by current
playback speed, clamped to book bounds and Unicode boundaries. This is a rough
text heuristic, not duration alignment. Chapters are ordered by source start;
empty sections and duplicate starts are skipped for previous/next navigation.
Previous from inside a chapter returns to its start; at its start it selects the
preceding chapter. At either bound no transition/history entry is created.
Step 6 replaces the inspection Activity with Compose. The UI polls STATUS while
visible, renders the service source offset, and never saves its own stale source
position. It shares the Application BookLibrary and the same MediaController.
Source highlighting is approximate, following the proportional source projection.

The December 22 compact UI keeps the text window stationary while the highlight
moves. At its bottom line it drops the consumed source prefix and fills from the
following paragraphs, including virtual newlines in the original UTF-16 system.
Preview extraction is bounded to 8192 UTF-16 units and uses binary paragraph lookup;
no additional speech fragments, audio index, persistence or player are created.
Compose measures the available text viewport and rechecks max scroll after layout.
Metadata can scroll above it. The controls remain in a separate bottom area (with
a bounded scrolling fallback on short screens). Home in the menu acts like the
former library arrow; it does not pause background playback.

Sleep gain is `clamp(remainingMs / 10000, 0, 1)`, applied to ExoPlayer volume on
250 ms ticks and playback edges. It follows sounding wall-time, holds during
pause/buffering, reaches zero at expiry, and returns to one on a full interval
(selection, book change, service restart or Resume after expiry). System media
volume is never changed. Navigation within a book retains both countdown and gain.

December 22 requirements 3?6: `org.fb2player.VOICE` takes `language=en|de` and
`name` (installed Google voice name; null restores automatic EN selection).
Selections are in playback preferences, independent of library data. EN selection
invalidates the existing generation and rebuilds the same queue from the service
cursor, preserving playback intent, remaining sleep time and history. The caller
does not supply a text position. Per direct user clarification, this task adds EN/DE voice settings only; German
recognition is not added. The saved DE voice does not change historical EN routing.
GoogleVoices enumerates installed offline voices only; it never speaks.
Explicit voice selection uses com.google.android.tts; cache keys retain its
package and actual voice name. Missing selected data produces a visible error.

The reader's fontOffset preference affects source text only (21 + offset sp,
12..40 sp, with Android font scale); layout is remeasured without audio commands
or position writes. UI timer options come directly from SleepTimer.choices.

December 22 screenshot fix: a normalized RU sequence containing only SOS/EOS
returns 120 ms of zero PCM at 24 kHz before acoustic forward. The mel model
accesses duration[-3] and cannot handle length 2. This retains the fragment in
the shared queue and its source mapping; letters/numbers use normal synthesis.
RU identity is now `kseniya-v5_6_ru-24000-prep2-empty1`, invalidating derived WAV
and exact audio cursors without deleting caches or changing source positions.
Library preparation version/storage schemas remain unchanged.

Single Russian letters update: `RussianEngine` enables RuVoice's `class_letter`
rule and runs `SingleRussianLetters.expand(text)` before `Layers.RU.prepare`,
mapping standalone Russian consonants to Silero-tuned letter names (`Abbrev.cyrLetterNames`)
without rewriting ordinary prepositions (`в`, `к`, `с`) in prose.
`RussianSynthesizer.identity` is now `${voice.key}-v5_6_ru-24000-prep2-empty1-letters1`.
