# Лицензии ИИ-помощника (YfeeCode, разработчик: @yfeeeee)

## Qwen2.5-Coder
- Модели Qwen2.5-Coder 0.5B и 1.5B Instruct (GGUF, Q4_K_M), авторы: Qwen Team, Alibaba Cloud.
- Лицензия: Apache License 2.0 (https://www.apache.org/licenses/LICENSE-2.0).
- Репозиторий: https://github.com/QwenLM/Qwen2.5-Coder
- Страницы моделей: https://huggingface.co/Qwen/Qwen2.5-Coder-0.5B-Instruct-GGUF и https://huggingface.co/Qwen/Qwen2.5-Coder-1.5B-Instruct-GGUF
- Файлы модели не входят в APK: приложение скачивает их с Hugging Face по запросу пользователя.

## llama.cpp
- Библиотека вывода, авторы: ggml authors / Georgi Gerganov и участники.
- Лицензия: MIT (https://github.com/ggml-org/llama.cpp/blob/master/LICENSE).
- Репозиторий: https://github.com/ggml-org/llama.cpp
- Исходники не хранятся в репозитории YfeeCode: сборка клонирует закреплённый коммит из `app/src/main/cpp/LLAMA_COMMIT`. В APK входят скомпилированные библиотеки (libllama, libggml*).

Текст лицензий приведён по ссылкам выше. Содержимое лицензий Apache-2.0 и MIT сохраняется для скомпилированных и скачиваемых компонентов.
