# STATUS — Zircon (памятка для агентов и разработчиков)

Обновлено: 2026-12-30. Версия: `CONFIG.APP_VER: '1.12'` (Zircon.html:1286), `docs/version.json` → `1.12`, `apkCode 22`; AndroidManifest `versionCode=22`, `versionName=1.12`; Electron `package.json` 1.12.0. Последний коммит «Zircon 1.12» (2026-12-28). Релиз: тег `v1.0`, ассеты перезалиты 2026-12-28.
Проверено по коду; непроверенное помечено.

## Назначение
Зашифрованный редактор таблиц и расписаний для группы людей: данные — зашифрованный JSON в приватном GitHub-репозитории (или на Google Диске), 4 уровня доступа со своими паролями (1 — админ, 2 — редактор, 3–4 — просмотр), каждый уровень видит только своё. Вкладка «Файлы» (зашифрованные вложения), история версий с откатом, журнал входов, объявления, бэкап `.hvx` (формат Hypervault).

## Стек
- Чистый HTML/CSS/JS, `Zircon.html` ~580 КБ, 7376 строк; приложение — объект `app` с методами.
- Крипто: AES-256-GCM, ключи уровней защищены паролями через PBKDF2-SHA256; `.hvx` (HVX3) — стр. 1815.
- Синк: GitHub REST (`contents`, коммиты — история); файлы — в отдельной ветке **`zircon-files`** репозитория данных (стр. 1249, 2063, 3661). С 1.11 — Google Диск через воркер `zsync.finn013.workers.dev` + OAuth-клиент (`CONFIG.ZSYNC`, `CONFIG.GCLIENT`, стр. 1290–1291); строка `zg;хост;id;файл.json`.
- localStorage: `uhabr2_conn` (строка подключения, стр. 1915), `uhabr3_cache`, `uhabr_device`, `uhabr_theme_level` (префикс `uhabr` — старое внутреннее имя), `zircon_*` (тема, масштаб текста, idle, обновления, объявления, лог).
- **Android** (исходники в репо): `android/` — WebView грузит `file:///android_asset/index.html`, JS-мост `ZirconAndroid` (MainActivity.java:62): `versionCode`, `installUpdate(url)` (самообновление APK), `setSecure/isSecure` (запрет скриншотов), `shareBegin/shareChunk/shareSend`, `inboxTake` (открытие `.hvx`/«Поделиться» в Zircon), `saveFile`, `exitApp`. minSdk 24, target 34.
- **Windows/Linux** (исходники в репо): `wbuild/app` — Electron (`main.js`: portable-режим хранит данные в `ZirconData` рядом с exe, single-instance, внешние ссылки в браузер), NSIS-скрипты `setup.nsi` (в `%LOCALAPPDATA%\Programs\Zircon`) и `portable.nsi`.

## Карта файлов
| Путь | Что внутри |
|---|---|
| `Zircon.html` | Всё приложение (источник). |
| `src/src.html` | Побайтная копия `Zircon.html`. |
| `wbuild/app/index.html` | Побайтная копия `Zircon.html` для Electron. |
| `docs/index.html` | Копия для Pages (+ manifest, регистрация `sw.js`). Её же грузит Matrix. |
| `docs/version.json` | Канал автообновления: `version`, `apkCode`, ссылка на APK, `notes`. Читается приложением (стр. ~6754). |
| `docs/sw.js`, `manifest.webmanifest`, иконки | PWA. |
| `android/AndroidManifest.xml`, `android/res/…`, `android/src/com/finn013/zircon/{MainActivity,InstallReceiver,ShareProvider,UpdProvider}.java` | Android-обёртка. |
| `build-apk.sh` | Сборка APK (aapt2 → javac → d8 → zipalign → apksigner). |
| `wbuild/app/{main.js,package.json,icon.png}`, `wbuild/*.nsi` | Electron + установщики. |

### Разделы `Zircon.html`
CSS-блоки с заголовками `/* ==== … ==== */` (стр. 9–895: вход, главный интерфейс, вкладки, таблица, контекстное меню, модалки, экстренный режим, адаптив, мобильная вёрстка 1.1.1, Zircon 1.6). Разметка: экран входа 946, приложение 957, модалка конфликта GitHub 1005 (варианты «ничего», «продолжить», «сохранить сейчас», таймер), экстренный режим 1036, контекстное меню 1057, настройки/инструкции ~1128–1270. Скрипт: `CONFIG` 1282; `.hvx` 1815; служебные таблицы уровня 4 (`sys:'cfg'`, `sys:'upd'` с `minVer` — принудительное «Обновите Zircon», стр. 4686–4707); экстренный режим (тройной клик) 6243; автообновление 6754; Android-интеграция ~7320–7341.

## Как собрать
- Веб: открыть `Zircon.html`. После правки **скопировать в `src/src.html`, `wbuild/app/index.html`, `docs/index.html`** (последний — с его head-тегами/SW), поднять `CACHE` в `docs/sw.js`, обновить `docs/version.json`, `APP_VER`, `versionCode/versionName` в манифесте, `wbuild/app/package.json`.
- APK: `build-apk.sh [html]`. **Скрипт привязан к чужому окружению**: жёсткий путь `/workspace/projects/7a91fa13-…/work` (toolchain, Corretto 17, build-tools через qemu-x86_64, android-34.jar), keystore `zircon-release.keystore` (в репо нет). Комментарий про выход `work/toolkeeper/builds` устарел — фактически `$Q/builds/Zircon.apk`.
- Windows: Electron-дистрибутив и сборка exe в репо не описаны (есть только `main.js` и `.nsi`) — **не проверено**.

## Что работает
4 уровня доступа и шифрование по уровням; вкладки, группы, мультивыделение, копирование/вставка, форматирование абзаца, цвета, ссылки, undo/redo, перетаскивание вкладок, тёмная тема; файлы по уровням (GitHub-ветка `zircon-files` или ссылки); синк GitHub/Google Диск с разрешением конфликтов, история правок и откат; объявления; журнал входов, автовыход по бездействию; бэкап и открытие `.hvx`, «Поделиться» на Android; запрет скриншотов; самообновление APK с процентами; принудительное обновление через `minVer`.

## Незавершённое / риски
1. **Секрет в репозитории**: `build-apk.sh` содержит пароль keystore открытым текстом (`--ks-pass pass:…`). Сам keystore не закоммичен, но пароль стоит сменить/вынести в переменную окружения.
2. Три побайтные копии HTML (`Zircon.html`, `src/src.html`, `wbuild/app/index.html`) + `docs/index.html` — легко рассинхронизировать; автоматизации копирования в репо нет.
3. Код воркера `zsync` (Google Диск) не в этом репо.
4. Старые версии данных остаются в истории GitHub и читаемы со старыми паролями (сказано в README).
5. TODO/FIXME в коде нет.

## Связанные репозитории
- **Matrix** — модуль `zircon`, грузится с `raw…/Zircon/main/docs/index.html`; Matrix пишет строку подключения в `uhabr2_conn`. Запасной каталог Matrix держит sha версии 1.7.2 (устарел). Контракт `mx-hello` Zircon не реализует. Matrix использует тот же воркер zsync и тот же Google OAuth-клиент.
- **Hypervault** (вне этого набора) — общий формат `.hvx`.
- **Geode** — тот же подход к шифрованию и строке `repo;file;token`.

## Соглашения
- UI на русском; коммиты «Zircon X.Y: что сделано». Номер версии меняется синхронно в 5 местах (см. «Как собрать»).
- Меньше номер уровня — больше прав. Служебные таблицы — уровень 4, `sys:'cfg'|'upd'`.
- Не менять ключи `uhabr*` и формат строки подключения — от них зависят Matrix и существующие пользователи.
