# YfeeCode — правила репозитория (разработчик: @yfeeeee)

Android-мини-IDE (Kotlin + Jetpack Compose, пакет `dev.yfeeeee.yfeecode`): редактор, своя клавиатура, терминал, Linux (proot), запуск Python-ботов Telegram, уроки и практики. Модули Heroku/Hikka лежат в `hikka_modules/` (`HelpRich.py`, `RichKit.py`).

## Карта файлов
- Код: `app/src/main/java/dev/yfeeeee/yfeecode/*.kt`. Уроки: `Learn<Курс>.kt` (`LearnPython`, `LearnJs`, `LearnHtml`, `LearnCss`, `LearnCpp`, `LearnCs`, `LearnBots1..9`), движок `LearnModel.kt`, UI `LearnUi.kt`; практики: `Practices.kt`, `BotsPractices.kt`.
- Редактор и терминал: `CodeEditor.kt`, `Keyboard.kt`, `AutoSpace.kt`, `AutoFix.kt`, `TermHints.kt`, `TerminalState.kt`, `Linux*.kt`, `BotService.kt`, `Updater.kt`.
- Заметки: `README.md` (счётчики уроков и практик), `CHANGELOG.md`, `OVERNIGHT.md` (очередь пунктов), `IDEAS.md`, `HANDOFF.md` (готовый промпт для нового чата с очередью — он уже есть, не заменяй его шаблоном).
- Сборка: `.github/workflows/build.yml` (push в `main` собирает APK и публикует релиз `latest`, приложение само обновляется у пользователей).

## Работа и сборка
- Рабочая ветка `dev` (CI её не собирает), в `main` — только `git merge --ff-only dev`. Каждый push в `main` = новая сборка и релиз: не пушь в `main` ради одних заметок.
- Локального компилятора Kotlin нет: правки маленькие и консервативные, скобки считай, в Kotlin-строках `$` пиши как `\$`, кавычки экранируй. Если доступен kotlin-lsp, смотри его диагностику.
- Красная сборка: `gh run view <id> --log-failed | grep " e: "`, починить, повторить.
- Не ломать: `Updater.kt`, `app/yfeecode.jks`, `applicationId`, строку `Commit: <sha>` в `build.yml`, `versionCode` из `GITHUB_RUN_NUMBER`, `AutoSpace.kt`, `TermHints.kt`, WakeLock, шаг «Fetch proot».
- После каждой практики: счётчик в `README.md` (правильная форма «практик/практика/практики»), строка в `CHANGELOG.md`, отметка в `OVERNIGHT.md`; перед добавлением темы проверь `grep`, что её ещё нет.

## Правила
- Во всём созданном разработчик **@yfeeeee**. Отвечай по-русски, коротко, сначала ответ. Вопросы задавай формой с вариантами ответов.
- По умолчанию работай сам (Sonnet 5.5). Opus только в крайних случаях: ошибка идёт за ошибкой и причину не найти, или реально сложная задача. Запускай субагентом `model: "opus"` с короткой самодостаточной постановкой, результат проверяй сам. Для рутины Opus не нужен.

## Протокол задач (один чат = одна задача)
1. Старт: прочитай `HANDOFF.md` и `OVERNIGHT.md` (очередь и состояние), дальше иди по карте файлов выше.
2. По ходу: новые находки и решения, которые не видны из кода, дописывай в `OVERNIGHT.md`.
3. Финиш: обнови `CHANGELOG.md` и очередь в `OVERNIGHT.md`; в `HANDOFF.md` обнови только блок «ГОТОВО К ЭТОМУ МОМЕНТУ» и очередь.
4. Задача закрыта или чат раздулся — не сжимай чат: обнови файлы и предложи новый чат со словами «Продолжи по HANDOFF.md».
