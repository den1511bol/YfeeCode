# YfeeCode pygame — developer: @yfeeeee
"""Demo 6: sound. A 'piano' of 7 keys: every tap plays a beep. The tones are made in memory (sine WAV bytes, no numpy) and played with
pygame.mixer.Sound. If the phone has no audio output the demo still runs and says so on the screen."""
import pygame

import pgkit

pygame.init()
screen = pgkit.open_screen()
W, H = screen.get_size()
clock = pygame.time.Clock()

NOTES = [("До", 261.63), ("Ре", 293.66), ("Ми", 329.63), ("Фа", 349.23), ("Соль", 392.00), ("Ля", 440.00), ("Си", 493.88)]
COLORS = [(230, 90, 90), (235, 150, 80), (235, 210, 90), (110, 210, 120), (80, 190, 220), (110, 130, 235), (180, 110, 230)]
audio = pgkit.audio_ok()
sounds = [pgkit.tone_sound(f, 300) for _, f in NOTES] if audio else []
audio = audio and all(s is not None for s in sounds)
if audio:
    print("[sound] ok mixer %s, %d tones" % (pygame.mixer.get_init(), len(sounds)))
else:
    print("[sound] audio is not available: silent keys")

frames, n, running = pgkit.max_frames(), 0, True
glow = [0.0] * len(NOTES)
unit = max(14, W // 28)
top = unit * 6
kw = W // len(NOTES)


def press(i):
    glow[i] = 1.0
    if audio:
        try:
            sounds[i].play()
        except Exception as e:
            print("[sound] play failed: %s" % (e,))


while running:
    W, H = screen.get_size()  # the window can change size (PiP, split screen)
    dt = clock.tick(60) / 1000.0
    events = pygame.event.get()
    for e in events:
        if pgkit.wants_quit(e):
            running = False
    for kind, px, py in pgkit.pointer_events(events, W, H):
        if kind == "down" and py >= top:
            press(min(len(NOTES) - 1, px // kw))
    n += 1
    if frames and n >= frames:
        running = False
    screen.fill((20, 22, 36))
    pgkit.draw_text(screen, "Sound / Звук", (12, 10), (255, 220, 120), max(2, W // 120))
    msg = "mixer: %s Hz, %s bit, %s ch" % (pygame.mixer.get_init()[0], abs(pygame.mixer.get_init()[1]), pygame.mixer.get_init()[2]) if audio else "no audio device: keys are silent"
    pgkit.draw_text(screen, msg, (12, unit * 3), (160, 255, 190) if audio else (255, 140, 140), max(2, W // 200))
    for i, (name, freq) in enumerate(NOTES):
        glow[i] = max(0.0, glow[i] - dt * 3)
        c = tuple(int(v + (255 - v) * glow[i] * 0.6) for v in COLORS[i])
        r = pygame.Rect(i * kw + 3, top, kw - 6, H - top - unit * 3)
        pygame.draw.rect(screen, c, r, border_radius=10)
        pgkit.draw_text(screen, name, (r.x + 4, r.bottom - unit * 2), (20, 20, 30), max(2, W // 200))
        pgkit.draw_text(screen, "%d" % freq, (r.x + 4, r.y + 6), (20, 20, 30), max(2, W // 260))
    pgkit.draw_text(screen, "Tap a key", (12, H - unit * 2), (160, 160, 160), max(2, W // 200))
    pygame.display.flip()

pygame.quit()
