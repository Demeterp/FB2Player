# Установка FB2Player 0.7

Локальная сборка шага 7, package `org.fb2player.check`, versionCode 5,
Android 11 и новее. Публикация не выполняется. Данные не очищать,
приложение не удалять ради смены подписи.

В 0.7: системное меню → «Русский голос» → встроенный Silero или установленный системный TTS.
Silero: Kseniya, Eugene, Aidar, Baya и Xenia встроены и работают офлайн. На прежней установке по умолчанию Kseniya;
выбор сохраняется, при смене голоса сервис удерживает место и остаток сна.

Системные русские TTS перечисляются по всем установленным движкам, выбор
сохраняет и движок, и имя. Для вариантов «нужен интернет» требуется сеть;
Silero и варианты «офлайн» работают локально. Пункт «Скачать TTS голос» открывает
прежний установщик данных Google TTS/системные настройки; после установки
заново открыть список русского голоса. Английский/немецкий выбор не менялся.

## Какой APK выбрать

Файлы находятся в `artifacts/release/0.7/` после запуска `scripts/build-release.ps1`.

| Файл | Подпись | Назначение |
| --- | --- | --- |
| `FB2Player-0.7-release-arm64.apk` | JKS, alias `fb2-play-alias` | Samsung M52/ARM64: новая установка или обновление с тем же release-сертификатом |
| `FB2Player-0.7-release-universal.apk` | тот же release JKS | ARM64 и x86_64; новая установка или обновление с тем же release-сертификатом |
| `FB2Player-0.7-release-debug-compatible.apk` | прежний debug-ключ | Обновление прежних проверочных APK поверх, с сохранением данных |

Все три APK собраны с `debuggable=false`, без R8/shrink. Совместимый APK —
release-вариант с прежней debug-подписью, а не новый debug-ключ.
Release-сертификат и debug-сертификат различаются. При одинаковом package Android
не разрешит заменить один другим (`INSTALL_FAILED_UPDATE_INCOMPATIBLE`).
Переименование APK или `adb install -r -d` этого не исправляет.

Если на телефоне уже есть прежний FB2Player с книгами, выбирать совместимый APK.
Установленный ранее APK с другим debug-ключом также нельзя обновить этим файлом:
сначала сравнить сертификаты. Не удалять старое приложение. Экспорт/импорт всей
библиотеки для перехода между подписями пока не реализован; повторный импорт FB2
сам по себе не переносит позиции, закладки и историю. Обычный Android backup не
является проверенным способом миграции: у приложения `allowBackup=false`.

## Проверка и установка через ПК

В PowerShell из `C:\Dev\FB2Player`:

```powershell
. .\scripts\android-env.ps1
adb devices -l
$serial = 'SERIAL_ТЕЛЕФОНА'
$signer = "$env:ANDROID_HOME\build-tools\36.0.0\apksigner.bat"
$apk = '.\artifacts\release\0.7\FB2Player-0.7-release-debug-compatible.apk'
& $signer verify --verbose --print-certs $apk
Get-FileHash -Algorithm SHA256 $apk
```

Сверить SHA-256 файла с `artifacts/release/0.7/SHA256SUMS.txt`.
Для обновления сначала проверить сертификат установленного приложения:

```powershell
New-Item -ItemType Directory -Force .setup | Out-Null
$installedPath = ((adb -s $serial shell pm path org.fb2player.check | Select-Object -First 1) -replace '^package:', '').Trim()
adb -s $serial pull $installedPath .setup\installed-base.apk
& $signer verify --print-certs .setup\installed-base.apk
```

Поле `Signer #1 certificate SHA-256 digest` должно совпасть с выбранным APK.
Если не совпадает — остановиться, данные не удалять. Для чистой установки,
когда `pm path` ничего не возвращает, проверка установленного сертификата
не требуется: использовать release ARM64 для M52.

До обновления поставить чтение на паузу и дождаться сохранения позиции.
Записать текущую книгу/место и число закладок/истории. Затем:

```powershell
adb -s $serial install -r $apk
```

После `Success` открыть FB2Player. Проверить книги, место, закладки/историю,
голос, размер текста и выбранный сон до перемотки. Автозвука нет; после
перезапуска выбранный таймер начинает полный интервал. Нажать Resume,
проверить русский/английский текст, паузу и фон.

Можно скопировать выбранный APK на телефон и открыть через системный установщик,
разрешив установку из этого источника. При конфликте подписи не удалять приложение.
`uninstall`, `pm clear`, очистка хранилища и создание нового ключа для обновления
здесь не используются.

## Повторная сборка

Указанный пользователем ключ: `C:\Dev\fb2-play-release-key.jks`,
alias `fb2-play-alias`. Скрипт не генерирует и не заменяет ключи.
Пароли передать через `FB2_RELEASE_STORE_PASSWORD` и
`FB2_RELEASE_KEY_PASSWORD` в окружении текущего процесса, без записи в исходники,
Gradle properties, команды в инструкции или журналы. Затем:

```powershell
.\scripts\build-release.ps1
```

Скрипт собирает universal/ARM64 offline, выполняет release JVM/lint,
подписывает через `apksigner`, проверяет подписи, payload и обычное ZIP-выравнивание,
создаёт SHA256SUMS. `-BuildOnly` готовит неподписанные APK в `.setup`,
`-SkipBuild` подписывает уже подготовленные. Для совместимого APK нужен
существующий `.setup/android-user/debug.keystore`; его заменять нельзя.
Хранить резервную копию release-ключа и паролей отдельно от проекта:
без прежнего ключа будущие обновления поверх невозможны.

Наличие подписи и обычного ZIP alignment не подтверждает поддержку 16 KB
страниц памяти у PyTorch. Полный список проверок и ограничений:
[system_tts_validation.md](system_tts_validation.md).

Сертификаты этой сборки, SHA-256:

- Release: `12d1b51443b3c937ff4edc78bb8d825290909165d9ec55960c57af267c1ac77d`.
- Совместимый с прежним debug: `cc7178fb0c51ebeeeaa14fb3f311cb97d074a6af2a7112360bfd956544b3615d`.
