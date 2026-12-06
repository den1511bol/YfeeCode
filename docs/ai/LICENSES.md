# Лицензии ИИ-помощника (YfeeCode, разработчик: @yfeeeee)

## Qwen2.5-Coder
- Модели Qwen2.5-Coder 0.5B, 1.5B, 7B и 14B Instruct (GGUF, Q4_K_M, один файл), авторы: Qwen Team, Alibaba Cloud.
- Лицензия: Apache License 2.0 (https://www.apache.org/licenses/LICENSE-2.0).
- Репозиторий: https://github.com/QwenLM/Qwen2.5-Coder
- Страницы моделей: https://huggingface.co/Qwen/Qwen2.5-Coder-0.5B-Instruct-GGUF, https://huggingface.co/Qwen/Qwen2.5-Coder-1.5B-Instruct-GGUF, https://huggingface.co/Qwen/Qwen2.5-Coder-7B-Instruct-GGUF и https://huggingface.co/Qwen/Qwen2.5-Coder-14B-Instruct-GGUF

## Qwen2.5-Coder-3B: НЕ используется
- Лицензия Qwen2.5-Coder-3B (и Qwen2.5-3B): Qwen Research License (`license: other`, `qwen-research` на Hugging Face), использование только в исследовательских, некоммерческих целях. Для приложения, которое могут распространять и использовать свободно, это не подходит, поэтому модель в каталог не включена.
- Замена на ступени «3B»: Qwen3-4B-Instruct-2507, лицензия Apache-2.0 (https://huggingface.co/Qwen/Qwen3-4B-Instruct-2507), файл Q4_K_M из квантизации unsloth (https://huggingface.co/unsloth/Qwen3-4B-Instruct-2507-GGUF, карточка: apache-2.0), 2 497 281 120 байт, SHA-256 3605803b982cb64aead44f6c1b2ae36e3acdb41d8e46c8a94c6533bc4c67e597. Ограничение: у модели нет FIM-обучения, автодополнение кода по курсору для неё отключено в приложении.
- Если приложение остаётся некоммерческим, Qwen2.5-Coder-3B можно добавить в каталог (с FIM), заменив запись `qwen3-4b-2507` в `ModelCatalog.kt`.
- Файлы модели не входят в APK: приложение скачивает их с Hugging Face по запросу пользователя.

## llama.cpp
- Библиотека вывода, авторы: ggml authors / Georgi Gerganov и участники.
- Лицензия: MIT (https://github.com/ggml-org/llama.cpp/blob/master/LICENSE).
- Репозиторий: https://github.com/ggml-org/llama.cpp
- Исходники не хранятся в репозитории YfeeCode: сборка клонирует закреплённый коммит из `app/src/main/cpp/LLAMA_COMMIT`. В APK входят скомпилированные библиотеки (libllama, libggml*).

Текст лицензий приведён по ссылкам выше. Содержимое лицензий Apache-2.0 и MIT сохраняется для скомпилированных и скачиваемых компонентов.
