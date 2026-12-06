# Прототип pygame-ce в YfeeCode

Разработчик: @yfeeeee · ветка `feat/pygame-proto` · основа: [RESEARCH.md](RESEARCH.md) (вариант B: процесс `:pygame`).

> Статус: прототип проверен на телефоне и стал основной функцией (ветка `feat/pygame-main`): модуль входит в обычную сборку, запуск из
> редактора (▶ на файле с `import pygame`) и Live Preview описаны в README. Ниже сохранено описание прототипа; про флаги: по умолчанию
> `:pygame` включён, если есть колесо и нативные файлы (иначе пропускается с предупреждением), `-PyfeePygame=false` выключает,
> `-PyfeePygameProto=true` даёт пробный APK рядом с рабочим (applicationId `.pgproto`, название «YfeeCode pg»; только `pygame-proto.yml`).

## Как включить
1. CI: Actions → «Pygame prototype» → Run workflow, либо push в `feat/pygame-proto` с правками в `pygame/**`, `tools/pygame/**`,
   workflow, `app/build.gradle.kts` или `settings.gradle.kts` (релизы не трогает). Артефакт `YfeeCode-pygame-proto-apk`.
   Пробный APK имеет другой applicationId (`dev.yfeeeee.yfeecode.pgproto`) и название «YfeeCode pg», подпись ключом раннера:
   он ставится рядом с рабочим приложением и не заменяет его (данные и настройки у него свои).
2. Локально (нужен NDK r27c): `ANDROID_NDK_PINNED=<ndk> tools/pygame/build_native.sh`, положить колесо pygame-ce
   (`cp313-android_arm64_v8a`, тег `android_26_arm64_v8a`) в `app/wheels/`, затем `gradle assembleDebug -PyfeePygame=true`.
3. В приложении: Настройки → «Pygame (эксп.)» → выбрать демо. Назад или «Стоп» закрывает окно, процесс `:pygame` завершается.

## Что где
| Путь | Назначение |
|---|---|
| `settings.gradle.kts`, `app/build.gradle.kts` | флаг `yfeePygame`: `include(":pygame")`, колесо из `app/wheels`, `BuildConfig.PYGAME` |
| `pygame/` | модуль-библиотека: `PygameActivity` (SDLActivity, `:pygame`), `PygameMenuActivity`, манифест |
| `pygame/src/main/cpp/libyfeepg.c` | `SDL_main` -> JNI -> `PygameActivity.runPython` -> Chaquopy `pg_runner.run` |
| `pygame/src/main/assets/pygame/` | `pg_runner.py` (лог, ошибка на экран), `pgkit.py` (касания, текст, звук), `demos/`, `media/` |
| `pygame/sdl-java/`, `pygame/src/main/jniLibs/` | заполняет CI (`tools/pygame/build_native.sh`: SDL2, SDL2_ttf, SDL2_image, SDL2_mixer, libyfeepg), в git не хранятся |
| `tools/pygame/patch_pygame_meson.py` | патч `meson.build` pygame-ce 2.5.8 (Android, отключённые фичи) |
| `tools/pygame/local_check.py` | локальная проверка на x86 Linux без Android |
| `.github/workflows/pygame-proto.yml` | сборка SDL2, колеса, APK и проверка списка `.so` |

## Локальная проверка
`pip install pygame-ce==2.5.8 && python3 tools/pygame/local_check.py` (`SDL_VIDEODRIVER=dummy` ставится сам; `--sdist` и `--no-patch` для офлайна).
Шрифты, картинки и звук: см. [MEDIA.md](MEDIA.md). Демо 04-06 проверяются по маркерам в логе, и все демо ещё раз с `PG_NO_MEDIA=1` (font/image/mixer "отсутствуют").

## Жизненный цикл окна
- `PygameActivity` работает в процессе `:pygame`. Её `onDestroy` завершает процесс (`killProcess`), в том числе при смене конфигурации
  активности (поворот, плотность, шрифт): окно не пересоздаётся, а закрывается и игра останавливается. Чтобы это случалось реже, в
  `configChanges` добавлены `density|fontScale` (плюс ориентация, размер экрана, uiMode и др.). Экран зафиксирован в `portrait`.
- «Назад» обрабатывает `SDLActivity.onBackPressed`: учитывается подсказка `SDL_ANDROID_TRAP_BACK_BUTTON` (по умолчанию выключена, назад закрывает окно).
- Запуск демо из меню: сначала убивается старый `:pygame`, меню ждёт (до 3 с, шаг 100 мс), пока процесс исчезнет, и только потом вызывает
  `startActivity` (режим запуска `standard`, без `singleTask`, чтобы не было гонки со старым процессом).
