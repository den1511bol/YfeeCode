# YfeeCode

Мобильная мини-IDE для Android (Kotlin): редактор, своя клавиатура, терминал, запуск Python-ботов Telegram и модулей Heroku/Hikka на телефоне. Разработчик: @yfeeeee.

- Сборка: `gradle assembleDebug --no-daemon` (Gradle 8.9, как в `.github/workflows/build.yml`) или GitHub Actions → Build APK.
- Тестов нет; проверка — сборка APK. Модули Hikka: `hikka_modules/`, проверка `python3 -m py_compile hikka_modules/*.py`.
- Правила конвейера смотри в глобальном CLAUDE.md (`~/.claude/CLAUDE.md`).
