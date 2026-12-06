# pygame-ce в YfeeCode: техническое исследование

Разработчик: @yfeeeee · дата: 2026-12-05 · статус: только исследование, кода в приложении нет.

**Коротко:** запустить в YfeeCode настоящий pygame-ce с графикой и касаниями можно. Готового колеса под Android нет нигде, его придётся собирать в CI. Рекомендуемый путь: SDL2 2.32.10 собрать NDK, pygame-ce 2.5.8 собрать cibuildwheel (meson + патч), подключить колесо через Chaquopy, а SDLActivity запускать в отдельном процессе `:pygame`. Всё это вынести в отдельный модуль Gradle, который по умолчанию выключен.

Пометки в тексте: **[проверено]** — проверено мной (скачал, собрал или запустил). **[источник]** — прочитано в исходниках или документации, ссылка дана. **[не проверено]** — вывод или предположение, его нужно подтвердить в CI или на устройстве.

---

## 1. Готовые колёса, pygame-ce на PyPI, система сборки, Android

**Готовых колёс для Android нет.**
- PyPI, `pygame-ce` 2.5.8 (последняя версия, `requires_python >=3.10`). Есть колёса cp313 для `manylinux*` (x86_64/aarch64/i686), win и mac. С тегами `android_*`/`ios_*` файлов нет. **[проверено]** через `https://pypi.org/pypi/pygame-ce/json`.
- Репозиторий пакетов Chaquopy: рецептов `server/pypi/packages/{pygame,pygame-ce,pygame_ce}/meta.yaml` нет (404 на raw.githubusercontent.com). **[проверено]** Сам chaquo.com из песочницы недоступен, поэтому индекс `pypi-13.1` я не смотрел. Для Python 3.13+ Chaquopy больше не собирает чужие пакеты сам и отправляет авторов к cibuildwheel ([README](https://raw.githubusercontent.com/chaquo/chaquopy/master/server/pypi/README.md)). **[источник]**
- python-for-android: в `develop` есть только рецепт старого `pygame` 2.1.0 (setup.py + `buildconfig/Setup.Android.SDL2.in`, переменные `PYGAME_ANDROID=TRUE`, `PYGAME_CROSS_COMPILE=TRUE`; зависит от sdl2, sdl2_image/mixer/ttf, jpeg, png) ([recipe](https://github.com/kivy/python-for-android/blob/master/pythonforandroid/recipes/pygame/__init__.py)). **[проверено]** Рецепта `pygame_ce` в develop нет (404). PR с рецептом pygame-ce [#2838](https://github.com/kivy/python-for-android/pull/2838) и [#2971](https://github.com/kivy/python-for-android/pull/2971) не влиты. **[источник]** В p4a окно открывает его собственная бутстрап-SDLActivity: схема та же, что предлагается ниже.

**pygame-ce: исходники и сборка** **[проверено]**, sdist `pygame_ce-2.5.8.tar.gz` весит 5.3 МБ.
- Сборка идёт через **meson-python** (`build-backend = 'mesonpy'`; meson ≤1.11.2, meson-python ≤0.20.0, cython ≤3.2.9). `setup.py` остался как старый путь, через него собирает p4a.
- Опции `meson_options.txt` (фичи): `image`, `mixer`, `font` (SDL_ttf), `freetype`, `midi`. Есть также `stripped` (без docs/tests), `sdl_api` = 2|3 (по умолчанию SDL2; SDL3 экспериментальный) и `emscripten_type`.
- **Баг 2.5.8:** с `-Dmixer=disabled` (и с остальными отключёнными фичами) сборка всё равно падает: `fatal error: SDL_mixer.h`. Причина: запасной вариант `declare_dependency(...)` всегда считается found, поэтому `_sdl2/mixer` компилируется. **[проверено]** Нужен патч (ниже).
- **Android в meson явно запрещён:** `meson.build:30-35` вызывает `error('The meson buildconfig of pygame-ce does not support android for now.')`. Ветка для не-Windows подмешивает `/usr/include` и `/usr/lib` *хоста сборки*. Для кросс-сборки это вредно. **[проверено]**
- В C-коде поддержка Android уже есть: `display.c`/`window.c` содержат `SDL_VIDEO_DRIVER_ANDROID`, `SDL_SYSWM_ANDROID`. **[проверено]**
- Колёса pygame-ce 2.5.8 с PyPI собраны с **SDL 2.32.10** (`pygame.get_sdl_version()`). Под эту версию и стоит собирать SDL. **[проверено]**

Патч meson.build (проверен на сборке под Linux x86_64 с минимальным набором фич, результат ниже):

```python
# tools/patch_pygame_meson.py <meson.build>  — Developer: @yfeeeee
import sys
p = sys.argv[1]; s = open(p, encoding="utf-8").read()
s = s.replace("""    error(
        'The meson buildconfig of pygame-ce does not support android for now.',
        'However it may be added in the future',
    )""", "    # android: patched by YfeeCode (@yfeeeee)")
old = "    bases = ['/usr/local', '/usr', homebrew_prefix, '/opt/local']"
assert old in s   # на android не брать /usr хоста сборки
s = s.replace(old, "    bases = plat == 'android' ? [] : ['/usr/local', '/usr', homebrew_prefix, '/opt/local']", 1)
fix = "\n# YfeeCode patch: disabled features must be not-found\n"
for var, opt in [("sdl_image_dep","image"),("sdl_mixer_dep","mixer"),("sdl_ttf_dep","font"),
                 ("freetype_dep","freetype"),("portmidi_dep","midi")]:
    fix += f"if get_option('{opt}').disabled()\n    {var} = dependency('', required: false)\nendif\n"
anchor = "portmidi_deps = [portmidi_dep]"; assert anchor in s
s = s.replace(anchor, fix + anchor, 1); open(p, "w", encoding="utf-8").write(s)
```

Результат минимальной сборки (`-Dimage=disabled -Dmixer=disabled -Dfont=disabled -Dfreetype=disabled -Dmidi=disabled -Dstripped=true`) с SDL2 2.32.10, собранным из исходников: колесо **1.19 МБ**, 35 модулей `.so`, сборка заняла 21 с. `draw`, `display`, `event`, `transform`, `_sdl2.touch` и `gfxdraw` на месте. `pygame.font` и `pygame.mixer` превращаются в `MissingModule`. Прототип с квадратом отработал 60 кадров на `SDL_VIDEODRIVER=dummy`. Единственная зависимость `base.so` в NEEDED — `libSDL2-2.0.so.0`. **[проверено]**

## 2. Как Chaquopy подключает колесо и находит .so

- **Локальное колесо.** Строка `install("<путь>.whl")` попадает в `chaquopy.pip_install --req SPEC_OR_WHEEL`. Путь считается относительно каталога модуля (`app/`): см. `addReqInput(..., project.projectDir)` в [PythonTasks.kt](https://raw.githubusercontent.com/chaquo/chaquopy/master/product/gradle-plugin/src/main/kotlin/PythonTasks.kt). Можно и иначе: `options("--find-links", "<dir>")` плюс `install("pygame-ce")` ([README](https://raw.githubusercontent.com/chaquo/chaquopy/master/server/pypi/README.md)). У нас уже стоит `--no-deps`, это не мешает. **[источник]**
- **Тег.** Chaquopy вызывает pip с `--platform android_{minSdk}_{abi}`, у нас это **`android_26_arm64_v8a`** ([pip_install.py](https://raw.githubusercontent.com/chaquo/chaquopy/master/product/gradle-plugin/src/main/python/chaquopy/pip_install.py) `platform_tag`; `--min-api-level variant.minSdkVersion`). **[источник]** Формат `android_21_…` из постановки — старый, он для Python ≤3.12. Надёжнее всего собрать колесо с `ANDROID_API_LEVEL=26`: тег совпадёт точно. Принимает ли pip колёса с меньшим API (cibuildwheel по умолчанию собирает с 24), я не проверял. **[не проверено]**
- **Заголовки и libpython.** Артефакт Maven `com.chaquo.python:target:3.13.16-0`, файл `target-3.13.16-0-arm64-v8a.zip` (7.3 МБ), содержит `include/python3.13/` (Python.h, pyconfig.h: `ANDROID_API_LEVEL 21`, без free-threading) и `jniLibs/arm64-v8a/libpython3.13.so`. **[проверено]** Есть также версии `3.13.0-0/-1`, `3.13.9-0`. Какую версию target берёт плагин 17.0.0, неизвестно: внутри одной минорной версии ABI совместим. При сборке через cibuildwheel заголовки берутся из `com.chaquo.python:python:3.13.15` (`python-3.13.15-aarch64-linux-android.tar.gz`, см. `build-platforms.toml` cibuildwheel 4.3.5). Это та же сборка CPython для Android. **[проверено]** URL в cibuildwheel.
- **Зависимые .so.** Импортёр Chaquopy перед загрузкой `.so` читает ELF `DT_NEEDED` и вызывает `ctypes.CDLL(soname)`. Сначала он ищет библиотеку в `chaquopy/lib/` внутри колёс, затем через обычный загрузчик (`load_needed`/`find_lib` в [importer.py](https://raw.githubusercontent.com/chaquo/chaquopy/master/product/runtime/src/main/python/java/android/importer.py)). **[источник]** Родная схема Chaquopy устроена так же: `lib-dynload/_hashlib…so` указывает в NEEDED на `libcrypto_python.so` и `libpython3.13.so`, а оба лежат в `jniLibs`. **[проверено]** через readelf. Значит, у модулей pygame в NEEDED будет `libSDL2.so`, а сама библиотека будет лежать в jniLibs приложения.
- **Важно:** в процессе должна быть **одна** копия libSDL2.so: та, которую загрузила SDLActivity (`System.loadLibrary("SDL2")`, там регистрируются JNI-методы и окно Android). dlopen по тому же soname в том же пространстве имён вернёт уже загруженную библиотеку. Поэтому libSDL2.so **нельзя класть в колесо**. `auditwheel repair` в cibuildwheel по умолчанию вкладывает зависимости внутрь колеса, так что repair нужно отключить или передать `--exclude libSDL2.so`. **[источник]** `defaults.toml` cibuildwheel. Что две копии SDL ломают окно, я не проверял, это вывод из устройства SDL. **[не проверено]**
- **`useLegacyPackaging=true`.** Совместимо. Флаг действует только на jniLibs (libSDL2.so, libyfeepg.so распаковываются в `nativeLibraryDir`), а `.so` из колёс Chaquopy сам распаковывает из своих assets. Для SDL флаг даже полезен: `getMainSharedObject()` строит полный путь `nativeLibraryDir/libX.so`, хотя для AAB есть запасной dlopen по имени. **[источник]** SDL2 2.32.10 `SDLActivity.java` и `SDL_android.c`.
- **Суффикс модулей.** cibuildwheel подделывает sysconfig, и модули получают `.cpython-313-aarch64-linux-android.so`. При ручной сборке meson взял бы суффикс хоста (`x86_64-linux-gnu`), пришлось бы переименовывать или подсовывать sysconfig. Это ещё одна причина собирать через cibuildwheel. **[источник]**

## 3. Архитектура встраивания SDL2

**Компоненты:**
1. Java `org.libsdl.app.*` из `SDL2-2.32.10/android-project/app/src/main/java`: 9 файлов, около 5.7 тыс. строк, лицензия zlib. Имя пакета менять нельзя: в `libSDL2.so` зашиты имена JNI `Java_org_libsdl_app_*`. Наш класс: `dev.yfeeeee.yfeecode.pygame.PygameActivity extends SDLActivity`. **[проверено]** по исходникам.
2. `libSDL2.so`: CMake + NDK r27c, `ANDROID_PLATFORM=26`, `ANDROID_STL=c++_static`. HIDAPI написан на C++, а со static STL не будет конфликта с `libc++_shared.so` от llama. Нужен `-Wl,-z,max-page-size=16384`. GLES2 оставить включённым: у Android-драйвера SDL нет прямого framebuffer, поверхность окна эмулируется через рендерер GLES2. **[источник]** SDL CMake. На Android CMake не версионирует soname, файл будет `libSDL2.so`. **[не проверено]**, проверить `llvm-readelf -d` в CI, как уже сделано для llama.
3. `libyfeepg.so` (около 30 строк C): `int SDL_main(int argc, char** argv)` берёт `JNIEnv` через `SDL_AndroidGetJNIEnv()` и вызывает статический `PygameActivity.runPython(String script)`. Python в эту библиотеку **не встраивается**: используется интерпретатор Chaquopy, который `PyApplication` уже поднял в процессе.
4. `PygameActivity`: `getLibraries() = ["SDL2", "yfeepg"]`, `getArguments() = [путь к скрипту]`, `runPython` → `Python.getInstance().getModule("pg_runner").callAttr("run", script, log)`. `pg_runner.py` устроен по образцу `runner.py`: лог в файл, подсказки об ошибках, `os.chdir` в папку проекта.

**Поток выполнения.** `SDLActivity.onCreate` → `loadLibraries` → поверхность готова → поток `SDLThread` → `nativeRunMain(lib, "SDL_main", args)`. Внутри: `dlopen(libyfeepg.so, RTLD_GLOBAL)` → `SDL_main` → JNI → Chaquopy → `runpy` пользовательского скрипта. Скрипт делает `import pygame` → `.so` модулей → `libSDL2.so`, уже загруженная. Все вызовы SDL (`set_mode`, `event.get`, `flip`) идут в SDLThread, как SDL и требует. Когда `SDL_main` возвращает управление, SDLMain вызывает `finish()`. **[источник]** `SDLActivity.java:1871-1897`, `SDL_android.c:737-830`.

**GIL и потоки.** SDLThread — Java-поток, Chaquopy сам берёт GIL при `callAttr`. `pygame.event.get()` вызывает `SDL_PumpEvents` **с удержанием GIL** (`event.c` `_pg_event_pump`). GIL отпускают только `event.wait`, `time.wait/tick`, части `display`. **[проверено]** по исходникам. Касания приходят из UI-потока Java через JNI в потокобезопасную очередь SDL, Python для этого не нужен. При паузе с `SDL_ANDROID_BLOCK_ON_PAUSE=1` (по умолчанию) `PumpEvents` блокирует SDLThread вместе с GIL, остальные Python-потоки процесса тоже встанут. В отдельном процессе это не страшно.

**SDL_VIDEODRIVER.** На устройстве не задавать: по умолчанию используется `android`. `dummy` годится только для тестов на Linux. В шаблоне скрипта рекомендовать `pygame.display.set_mode((0, 0), pygame.FULLSCREEN)` или `pygame.SCALED` с логическим разрешением: окно на Android всегда полноэкранное.

**Касания.** SDL2 генерирует `FINGERDOWN/FINGERMOTION/FINGERUP` (`x`, `y` нормированы 0..1). По умолчанию (`SDL_TOUCH_MOUSE_EVENTS=1`) он также синтезирует `MOUSEBUTTONDOWN/UP/MOTION`, у этих событий в pygame-ce есть атрибут `touch=True`. Обычный «мышиный» код игр работает без изменений. Мультитач читается через `FINGER*`/`pygame._sdl2.touch`. Кнопка «Назад» приходит как `KEYDOWN K_AC_BACK` при включённом `SDL_ANDROID_TRAP_BACK_BUTTON`, иначе вызывает `onBackPressed` → выход. **[источник]**, `SDL_hints.h`, `event.c`. Синтетический `FINGERDOWN` через `event.post` проверен на Linux. **[проверено]**

**Жизненный цикл.** `onPause/onResume` превращаются в `APP_WILLENTERBACKGROUND/DIDENTERBACKGROUND/...` и блокировку цикла. Контекст GLES SDL пересоздаёт сам. Остановка: `onDestroy` → `nativeQuit` + `join` SDLThread. Если Python-цикл не отреагирует на `QUIT`, `join` повиснет. Поэтому как в `BotService` (`Process.killProcess(Process.myPid())`): в `onDestroy` даём таймаут 1–2 с, потом убиваем процесс. Повторный запуск = новый процесс = чистые SDL и Python, утечек нет. Кнопка «Стоп» в редакторе: broadcast/`ActivityManager` → процесс `:pygame` завершается сам.

**Вариант A против B:**

| | A: SDLActivity в основном процессе | B: отдельный процесс `:pygame` (**рекомендую**) |
|---|---|---|
| Интерпретатор | общий с редактором (REPL, syntax_check); глобальное состояние скрипта остаётся | свой, `PyApplication` поднимает его сам, как для `:bot` |
| Перезапуск | статика SDL (`mSingleton`, `mSDLThread`, состояние libSDL2) и `sys.modules` переживают перезапуск, нужен ручной сброс, известны сбои | `killProcess` → всё с нуля |
| Падение в native (segfault) | падает редактор вместе с несохранённым текстом | падает только игра |
| GIL | игра держит GIL в `event.get`, подсказки и REPL редактора тормозят | изоляция |
| Память / старт | меньше памяти, старт быстрее на 0.3–1 с | +40–80 МБ RAM, Chaquopy в новом процессе стартует 0.5–1.5 с **[не проверено]** |
| Связь с редактором | прямые вызовы | Intent с путём + файл лога (как у `:bot`) |

Манифест для B: `<activity android:name=".pygame.PygameActivity" android:process=":pygame" android:exported="false" android:configChanges="layoutDirection|locale|orientation|uiMode|screenLayout|screenSize|smallestScreenSize|keyboard|keyboardHidden|navigation" android:launchMode="singleTask" android:theme="@android:style/Theme.NoTitleBar.Fullscreen"/>` + `<uses-feature android:glEsVersion="0x00020000"/>`.

## 4. Шаги сборки в GitHub Actions

Сетевые ограничения песочницы на CI не действуют: GitHub-раннеры видят и dl.google.com, и chaquo.com.

1. **Кэш.** `actions/cache`, ключ = версия pygame-ce + версия SDL + хеш патча + версия NDK. При попадании в кэш шаги 2–4 пропускаются.
2. **SDL2 2.32.10.** `https://github.com/libsdl-org/SDL/releases/download/release-2.32.10/SDL2-2.32.10.tar.gz` (7.6 МБ, доступен) **[проверено]**:
   `cmake -G Ninja -DCMAKE_TOOLCHAIN_FILE=$NDK/build/cmake/android.toolchain.cmake -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=26 -DANDROID_STL=c++_static -DSDL_STATIC=OFF -DSDL_TEST=OFF -DCMAKE_BUILD_TYPE=Release -DCMAKE_SHARED_LINKER_FLAGS=-Wl,-z,max-page-size=16384 -DCMAKE_INSTALL_PREFIX=$SDL_PREFIX` → `ninja install`. Затем отдельно `libyfeepg.so` (clang из NDK, `-I$SDL_PREFIX/include/SDL2 -lSDL2 -llog`). Обе библиотеки копируются в `pygame/src/main/jniLibs/arm64-v8a/`, `llvm-readelf` проверяет SONAME/NEEDED и выравнивание LOAD 0x4000. Без HIDAPI собрать нельзя: Java `HIDDeviceManager` вызывает нативные методы из libSDL2.
3. **Колесо pygame-ce 2.5.8.** sdist с PyPI → `patch_pygame_meson.py` → `pip install cibuildwheel==4.3.5` и
   `CIBW_PLATFORM=android CIBW_BUILD=cp313-android_arm64_v8a ANDROID_API_LEVEL=26`,
   `CIBW_CONFIG_SETTINGS_ANDROID="setup-args=-Dimage=disabled setup-args=-Dmixer=disabled setup-args=-Dfont=disabled setup-args=-Dfreetype=disabled setup-args=-Dmidi=disabled setup-args=-Dstripped=true"`,
   `CIBW_ENVIRONMENT_ANDROID="CFLAGS=-I$SDL_PREFIX/include/SDL2 LDFLAGS='-L$SDL_PREFIX/lib -Wl,-z,max-page-size=16384'"`,
   `CIBW_REPAIR_WHEEL_COMMAND_ANDROID=""`, тестов нет (тест требует эмулятор).
   meson-python 0.20 при `CIBUILDWHEEL` и `sysconfig` = `android-*` сам создаёт cross-file `system='android'` **[проверено]** по исходникам mesonpy (поэтому и нужен патч `error()`). `ANDROID_HOME` на раннере ubuntu есть. Версия NDK задаётся `android-env.sh` из tarball CPython 3.13.15 и может отличаться от r27c: тогда перед сборкой поставить её `sdkmanager "ndk;<ver>"` **[не проверено]**: tarball не скачался, Maven ответил 429. Проверка: `unzip -l` колеса и `readelf -d` модуля, в NEEDED должны быть `libSDL2.so` и `libpython3.13.so`.
   Запасной путь без cibuildwheel: свой meson cross-file (clang из NDK) + `include/python3.13` и `libpython3.13.so` из `com.chaquo.python:target:3.13.16-0` **[проверено]**: там есть всё нужное. Но суффиксы модулей и тег колеса придётся править руками (`wheel tags --platform-tag android_26_arm64_v8a`).
4. **Колесо** положить в `pygame/wheels/` (или `app/wheels/`) как артефакт CI, в git не коммитить.
5. **Gradle.** Модуль `:pygame` (android library: Java SDL + `PygameActivity` + манифест + jniLibs) подключается только при `-PyfeePygame=true`. В `settings.gradle.kts`: `if (providers.gradleProperty("yfeePygame").orNull == "true") include(":pygame")`. В `app`: `implementation(project(":pygame"))`, а в блоке `chaquopy.pip`: `install("wheels/pygame_ce-2.5.8-cp313-cp313-android_26_arm64_v8a.whl")`. Флавор не нужен: имена задач (`assembleDebug`) не меняются, манифест модуля сольётся с основным сам.

**Размер APK [оценка]:** минимальная сборка: libSDL2.so arm64 около 1.8–2.5 МБ (без сжатия; на x86 у минимальной сборки 2.1 МБ) + pygame около 1.2–1.5 МБ + Java SDL около 0.1 МБ, итого **+2–3 МБ** к APK (jniLibs сжаты, потому что legacy packaging). Со шрифтами (SDL2_ttf + freetype + harfbuzz) ещё +2–3 МБ, с картинками (SDL2_image + png/jpeg) +0.7 МБ, со звуком (SDL2_mixer + ogg/mp3) +1–2 МБ. Полный набор около **+6–9 МБ**. Колесо с PyPI для сравнения весит 12 МБ (там много лишнего).

**Время CI [оценка]:** SDL2 около 2–3 мин, cibuildwheel (установка, загрузка CPython, сборка 117 целей) около 3–5 мин. Первая сборка **+5–8 мин**, с кэшем +≤0.5 мин. Сборка с ttf/image/mixer добавит ещё 3–5 мин без кэша.

## 5. Минимальный прототип

**Что собрать:** libSDL2.so + libyfeepg.so + минимальное колесо pygame (без font/mixer/image) + модуль `:pygame` с `PygameActivity` (процесс `:pygame`) + `pg_runner.py`. В редакторе пункт «Запустить как pygame» показывается только при `BuildConfig.PYGAME` (флаг), по умолчанию его нет. `BotService`, `runner.py` и llama не трогаются. Работа ведётся в ветке `feat/pygame-proto`.

Тестовый скрипт (локально прогнан на dummy, 30/60 кадров) **[проверено]**:

```python
# Прототип: движущийся квадрат + касания. Developer: @yfeeeee
import os, pygame
pygame.init()
screen = pygame.display.set_mode((480, 800))      # на устройстве: (0, 0), pygame.FULLSCREEN
W, H = screen.get_size(); clock = pygame.time.Clock()
x, vx, y, color = 0, 6, H // 2, (0, 200, 120)
frames = int(os.environ.get("PG_FRAMES", "0")); n = 0; running = True
while running:
    for e in pygame.event.get():
        if e.type == pygame.QUIT: running = False
        elif e.type == pygame.FINGERDOWN: y = int(e.y * H); color = (220, 60, 60)
        elif e.type == pygame.MOUSEBUTTONDOWN: y = e.pos[1]
    x += vx
    if x < 0 or x > W - 80: vx = -vx
    screen.fill((20, 20, 30)); pygame.draw.rect(screen, color, (x, y - 40, 80, 80))
    pygame.display.flip(); clock.tick(60); n += 1
    if frames and n >= frames: running = False
pygame.quit()
```

**Что проверить локально (x86 Linux, без Android):**
- `pip install pygame-ce==2.5.8` + `SDL_VIDEODRIVER=dummy`: логику скрипта, `pg_runner.py` (лог, ошибки, подсказки), инъекцию `FINGERDOWN`/`MOUSEBUTTONDOWN` через `pygame.event.post`. **[проверено]**
- Патч meson и минимальный набор фич: сборку под Linux с SDL2 из исходников. **[проверено]**
- `py_compile` для Python-части, `javac`/`kotlinc` для Java SDL. Сборку Gradle локально не проверить: dl.google.com и chaquo.com недоступны.

**Только в CI или на устройстве:** кросс-сборку SDL2 и pygame под arm64 (NDK локально нет), cibuildwheel android, установку колеса через Chaquopy, окно, GLES, касания, pause/resume, остановку процесса, 16 КБ-страницы и размер APK.

Как проверять на устройстве: собрать APK с `-PyfeePygame=true` → открыть скрипт → квадрат движется → тап переносит его по Y и делает красным → «Домой» и назад (поток продолжается) → «Стоп» или «Назад» (процесс `:pygame` исчезает) → повторный запуск 5 раз подряд без роста памяти.

---

## Таблица рисков

| # | Риск | Вероятность | Влияние | Что делать |
|---|---|---|---|---|
| 1 | В meson pygame-ce Android официально не поддержан, патч может не покрыть всё (`_camera`, SIMD aarch64, другие неучтённые места `plat=='android'`) | средняя | сборка падает | итерации в CI; запасной путь — setup.py + `Setup.Android.SDL2.in` (так делает p4a) |
| 2 | Вторая копия libSDL2 в процессе (auditwheel или `pygame_ce.libs`) | средняя, если забыть | чёрный экран или падение | repair отключён, `readelf`-проверка в CI: в колесе нет `libSDL2*` |
| 3 | Версия NDK в `android-env.sh` CPython ≠ r27c | средняя | +1 шаг CI, +1 ГБ на раннере | `sdkmanager` ставит нужную версию |
| 4 | Тег колеса или ABI не совпадёт с Chaquopy (3.13.15 против 3.13.16, API 26) | низкая | pip в Gradle не найдёт колесо | `ANDROID_API_LEVEL=26`, при ошибке переименовать тег |
| 5 | Нет `pygame.font` в минимальной сборке, а это почти каждая игра (счёт, текст) | высокая | пользователи упрутся в `MissingModule` | этап 3: SDL2_ttf + freetype (или только freetype → `ftfont`) |
| 6 | `join` SDLThread виснет, если скрипт не обрабатывает QUIT | высокая | ANR при выходе | таймаут + `killProcess` (уже так в BotService) |
| 7 | GIL удерживается в `event.get` во время паузы | низкая | замирают фоновые потоки скрипта | отдельный процесс, это допустимо |
| 8 | Отладка только через CI, логи на телефоне | высокая | медленные итерации | logcat в файл лога из `pg_runner`, CI-артефакт с колесом и `readelf` |
| 9 | Одновременная распаковка assets Chaquopy в `:bot` и `:pygame` после обновления | низкая | редкий сбой первого старта | повторный запуск; при необходимости прогревать в основном процессе |
| 10 | 16 КБ-страницы (Android 15+) | низкая | не грузится .so | `max-page-size=16384` везде + проверка в CI |

## Оценка сложности

| Этап | Содержание | Дни |
|---|---|---|
| 0 | CI-job: SDL2 + libyfeepg + колесо (артефакты, кэш, readelf-проверки) | 1–1.5 |
| 1 | Модуль `:pygame`, `PygameActivity`, `pg_runner.py`, флаг Gradle, запуск из редактора, прототип на устройстве | 1–1.5 |
| 2 | Жизненный цикл (стоп, назад, пауза), логи и ошибки в UI, ориентация, `SCALED` | 1 |
| 3 (опционально) | font (SDL2_ttf + freetype + harfbuzz), image (png/jpeg), mixer (ogg/mp3), гайд и шаблон игры | 2–3 |
| — | запас на отладку через CI | 1–2 |

Итого MVP (квадрат + касания + стоп): **около 3–5 дней**. С текстом, картинками и звуком: **около 6–9 дней**.

## Рекомендация

1. Делать **вариант B**: отдельный процесс `:pygame` + SDLActivity из SDL2 2.32.10 + интерпретатор Chaquopy, который уже стартует в процессе (`PyApplication`). Python не встраивать второй раз, мост SDL_main → Java → Chaquopy делать через JNI.
2. Колесо собирать через **cibuildwheel 4.3.5** (`cp313-android_arm64_v8a`, `ANDROID_API_LEVEL=26`) с патчем meson. auditwheel не использовать. libSDL2.so класть только в jniLibs.
3. Изолировать модулем Gradle `:pygame` под флагом `-PyfeePygame=true`, по умолчанию выключено. Начать с этапа 0 отдельным workflow, основную сборку не трогать.
4. Главные неопределённости, которые этап 0 закроет за 1–2 прогона CI: соберётся ли pygame-ce meson под Android только с этим патчем; версия NDK, которую требует CPython android-env; разрешит ли загрузчик Android `libSDL2.so` из jniLibs для `.so` Chaquopy (по аналогии с `libcrypto_python.so` — должен).

Источники: PyPI JSON `pygame-ce`; sdist pygame-ce 2.5.8 (`meson.build`, `meson_options.txt`, `src_c/*`, `buildconfig/Setup.Android.SDL2.in`); SDL2-2.32.10 tarball (`android-project/.../SDLActivity.java`, `src/core/android/SDL_android.c`, `include/SDL_hints.h`, `CMakeLists.txt`); Maven `com.chaquo.python:target:3.13.16-0`; chaquo/chaquopy master (`importer.py`, `pip_install.py`, `PythonTasks.kt`, `server/pypi/README.md`); cibuildwheel 4.3.5 (`platforms/android.py`, `resources/build-platforms.toml`, `defaults.toml`); meson-python 0.20.0 (`mesonpy/__init__.py`); p4a recipe pygame, PR #2838/#2971. Недоступны из песочницы: chaquo.com, cibuildwheel.pypa.io, api.github.com и github.com/pygame-community. Tarball CPython с Maven не скачался (ответ 429).
