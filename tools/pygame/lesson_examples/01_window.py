# YfeeCode, урок 1 — developer: @yfeeeee
import pygame

pygame.init()
screen = pygame.display.set_mode((480, 800))
clock = pygame.time.Clock()
running = True
while running:
    for event in pygame.event.get():
        if event.type == pygame.QUIT:
            running = False
    screen.fill((20, 24, 40))
    pygame.display.flip()
    clock.tick(60)
pygame.quit()
