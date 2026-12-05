# Локальный тест нативного ядра ИИ (автор: @yfeeeee)

Собирает `app/src/main/cpp` на хосте (x86_64) и гоняет `test_main.cpp` с настоящей моделью.

```
# llama.cpp: коммит из app/src/main/cpp/LLAMA_COMMIT; путь через LLAMA_CPP_DIR (по умолчанию app/src/main/cpp/llama.cpp)
LLAMA_CPP_DIR=/path/to/llama.cpp tools/ai/native_test/build_and_test.sh dl /path/model.gguf [suite ...]
```
Режимы: `dl` (CPU-варианты libggml-cpu-*.so выбираются в рантайме, как в APK) и `static`. JNI-проверка: `jvm/JniTest.java`.

## Риски (нужна проверка на телефоне)
- Режим `dl` делает dlopen **всех** libggml-cpu-*.so и вызывает их score(); конструкторы вариантов armv9.2/SME теоретически
  могут дать SIGILL на старых ядрах. Проверить на телефоне с armv8.0 (Cortex-A53/A55). При падении собирать
  с `-PyfeeLlamaStaticArm=true` (один безопасный armv8-a бэкенд, медленнее). Исходники ggml не правим.
- Каталог CPU-вариантов берётся через dladdr (папка libyfeellm.so) и зависит от `jniLibs.useLegacyPackaging = true`;
  надёжнее передать `applicationInfo.nativeLibraryDir` через `LlamaBridge.setBackendDir(...)`.
