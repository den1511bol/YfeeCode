# YfeeCode, урок 3 — developer: @yfeeeee
import pygame

pygame.init()
screen = pygame.display.set_mode((480, 800))
clock = pygame.time.Clock()
x = 0.0
speed = 200
running = True
while running:
    dt = clock.tick(60) / 1000
    for event in pygame.event.get():
        if event.type == pygame.QUIT:
            running = False
    x += speed * dt
    if x > 480:
        x = 0
    screen.fill((20, 24, 40))
    pygame.draw.circle(screen, (255, 200, 60), (int(x), 400), 30)
    pygame.display.flip()
pygame.quit()
