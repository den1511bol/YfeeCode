# Шрифты, картинки и звук в нативном pygame

Разработчик: @yfeeeee · ветка `feat/pygame-media` · основа: [RESEARCH.md](RESEARCH.md), [PROTOTYPE.md](PROTOTYPE.md).

## Что собирается
`tools/pygame/build_native.sh` после SDL2 собирает три библиотеки из официальных tarball-ов libsdl-org (Android arm64, API 26, NDK r27c,
страницы 16 КБ, `c++_static`) в тот же prefix, что и SDL2 (`build/pygame-native/sdl-prefix`):

| Библиотека | Версия | SHA256 tarball | Настройки |
|---|---|---|---|
| SDL2_ttf | 2.24.0 | `0b2bf1e7b6568adbdbc9bb924643f79d9dedafe061fa1ed687d1d9ac4e453bfd` | встроенный FreeType (статически внутри .so), HarfBuzz выключен |
| SDL2_image | 2.8.12 | `393f5efb50536ec13ca4f4affb69cc9966d3c3f969e6c5e701faddf9f9785381` | бэкенд stb: PNG, JPG, BMP, GIF (+LBM, PCX, PNM, QOI, SVG, TGA, XCF, XPM, XV); без libpng/libjpeg/tiff/webp/avif/jxl |
| SDL2_mixer | 2.8.2 | `938dff531d00ace2296557a6599abe6f34599e2f34f0a4a08a397e2ccac8b8f7` | WAV, OGG (stb_vorbis), MP3 (minimp3), FLAC (dr_flac); без MIDI, MOD, opus, wavpack, GME, внешних плееров |

Версии те же, что у готовых библиотек в `meson.build` pygame-ce 2.5.8 (ttf 2.24.0, mixer 2.8.2, image 2.8.12). Скрипт проверяет SHA256 и
`readelf`: SONAME, выравнивание LOAD 0x4000 и что зависимости только `libSDL2.so` и системные (`libc`, `libm`, `libdl`, `liblog`, `libandroid`).
`.so` кладутся в `pygame/src/main/jniLibs/arm64-v8a` рядом с `libSDL2.so`; `PygameActivity.getLibraries()` грузит их по порядку
`SDL2, SDL2_ttf, SDL2_image, SDL2_mixer, yfeepg`. В колесо pygame они НЕ попадают (repair выключен), в APK ровно одна `libSDL2.so`.

## Колесо pygame-ce
Опции: `-Dfont=enabled -Dimage=enabled -Dmixer=enabled -Dfreetype=disabled -Dmidi=disabled -Dstripped=true`. `patch_pygame_meson.py`
для включённых модулей ничего не меняет: meson ищет `SDL2_ttf/SDL2_image/SDL2_mixer` через `cc.find_library` в `YFEE_SDL_PREFIX/lib`
(заголовки в `include/SDL2`). Проверено локально поддельным cross-файлом (`system = 'android'`, хостовые библиотеки): собираются модули
`font`, `imageext`, `mixer`, `mixer_music` (плюс `_sdl2.mixer`, `_sdl2.audio`), `_freetype` и `pypm` (midi) не собираются.
`pygame/freesansbold.ttf` ставится `src_py/meson.build` и при `stripped=true`. CI проверяет модули, `NEEDED` (`libSDL2_ttf.so`, `libSDL2_image.so`, `libSDL2_mixer.so`) и наличие шрифта в колесе и в пакетах Chaquopy внутри APK.

## Русский текст
Шрифт по умолчанию `pygame.font.Font(None, size)` — это `freesansbold.ttf` (GNU FreeFont) из колеса pygame-ce; в нём есть кириллица
(проверено: все буквы А-Я, а-я, Ё, ё рисуются настоящими глифами), поэтому отдельный шрифт в assets не добавлялся. `pygame.font.Font(путь, size)`
работает с любым `.ttf`; демо 04 показывает и шрифт из колеса по пути, и системный шрифт Android (`/system/fonts/Roboto-Regular.ttf`), если он есть.

## Чего нет
`pygame.freetype`, `pygame.midi` и numpy: поэтому нет `pygame.sndarray` и `surfarray`. Звук из байтов: `wave` + `pygame.mixer.Sound(file=BytesIO(...))`
(`pgkit.tone_sound`). Без звукового устройства `mixer.init()` может бросить исключение: демо ловят его (`pgkit.audio_ok()`).

## Лицензии
SDL2, SDL2_ttf, SDL2_image, SDL2_mixer: zlib. Внутри: FreeType (FreeType License / GPLv2, выбрана FTL; нужна строка
«Portions of this software are copyright The FreeType Project»), stb_image и stb_vorbis (public domain / MIT), miniz (MIT), minimp3 (CC0),
dr_flac (public domain / MIT-0). `freesansbold.ttf`: GNU FreeFont, GPLv3 с исключением для встраивания шрифтов в документы; файл не меняется,
поставляется в колесе pygame-ce (LGPL 2.1), как и в любой установке pygame. `media/gem.png` нарисован кодом (`tools/pygame/make_media.py`), свободный.

## Размер APK (оценка, без сборки)
Stripped arm64: libSDL2_ttf ~0.6-0.8 МБ (FreeType внутри), libSDL2_image ~0.4-0.6 МБ, libSDL2_mixer ~0.4-0.6 МБ; модули pygame `font`, `imageext`, `mixer`,
`mixer_music`, `_sdl2.mixer` ~0.2 МБ; `freesansbold.ttf` 98 КБ. Итого около +1.7-2.3 МБ до сжатия, около +0.9-1.2 МБ в APK. Точные цифры покажет
первая сборка CI (шаг «Build SDL2 (+ttf, image, mixer) and libyfeepg» печатает `ls -l` jniLibs).

## Локальная проверка
`pip install pygame-ce==2.5.8 && python3 tools/pygame/local_check.py` (`SDL_VIDEODRIVER` и `SDL_AUDIODRIVER` ставятся `dummy`). Демо 04-06 печатают маркеры
`[text] ok`, `[image] ok`, `[sound] ok`; каждое демо гоняется ещё раз с `PG_NO_MEDIA=1`. Сборка meson: `--sdl-prefix PREFIX` (prefix с хостовыми SDL2 и тремя
библиотеками, нужны `meson`, `ninja`, `gcc`, `cython` в PATH).
