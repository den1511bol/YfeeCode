# YfeeCode, урок 2 — developer: @yfeeeee
import pygame

pygame.init()
screen = pygame.display.set_mode((480, 800))
clock = pygame.time.Clock()
font = pygame.font.Font(None, 48)
running = True
while running:
    for event in pygame.event.get():
        if event.type == pygame.QUIT:
            running = False
    screen.fill((20, 24, 40))
    pygame.draw.rect(screen, (90, 200, 120), (60, 100, 200, 120))
    pygame.draw.circle(screen, (255, 200, 60), (240, 400), 50)
    pygame.draw.line(screen, (255, 255, 255), (0, 600), (480, 700), 4)
    label = font.render("Score 10", True, (255, 255, 255))
    screen.blit(label, (20, 20))
    pygame.display.flip()
    clock.tick(60)
pygame.quit()
