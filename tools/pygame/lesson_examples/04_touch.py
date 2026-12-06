# YfeeCode, урок 4 — developer: @yfeeeee
import pygame

pygame.init()
screen = pygame.display.set_mode((480, 800))
clock = pygame.time.Clock()
px, py = 240, 400
running = True
while running:
    for event in pygame.event.get():
        if event.type == pygame.QUIT:
            running = False
        elif event.type == pygame.MOUSEBUTTONDOWN:
            px, py = event.pos
    if pygame.mouse.get_pressed()[0]:
        px, py = pygame.mouse.get_pos()
    screen.fill((20, 24, 40))
    pygame.draw.circle(screen, (255, 200, 60), (px, py), 30)
    pygame.display.flip()
    clock.tick(60)
pygame.quit()
