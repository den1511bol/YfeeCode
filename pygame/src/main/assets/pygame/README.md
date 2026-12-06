<!-- YfeeCode pygame prototype — developer: @yfeeeee -->
Python-часть прототипа pygame (копируется в `files/pygame` при открытии «Pygame (эксп.)»):

- `pg_runner.py` — запуск скрипта в процессе `:pygame`: лог в файл, ошибка на экран.
- `pgkit.py` — помощники: окно, касания, текст (`pygame.font`, а без него битмап-шрифт), `font_ok`/`get_font`, `image_ok`, `audio_ok`/`tone_sound` (звук без numpy).
- `pgame.py` — мини-движок для игр: масштаб экрана, сцены, касания и джойстик, спрайты, тайлы и физика, камера, частицы, UI, звук, сохранения. Справочник: `docs/pygame/GAMEDEV.md`.
- `games/` — шаблоны игр на pgame: snake, flappy, platformer, shooter, breakout.
- `demos/` — демо: квадрат, частицы, игра с кругами, текст (04), картинки (05), звук (06).
- `media/` — файлы для демо (`gem.png`, делается `tools/pygame/make_media.py`).
- Нет `pygame.freetype`, `pygame.midi` и numpy.
