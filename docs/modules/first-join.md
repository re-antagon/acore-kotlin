---
layout: default
title: Предмет при первом входе
nav_order: 4
---

# Предмет при первом входе

`firstJoinItem` проверяет `hasPlayedBefore()`. По умолчанию новичок получает `mythic:menu_book` с `customModelData: 1039`. Если MythicMobs не нашёл предмет, в журнале появится `Cannot resolve firstJoinItem.item`. Повторный вход выдачу не повторит. При полном инвентаре предмет упадёт рядом.

Для обычной книги без переопределения модели замените раздел целиком.

```yaml
firstJoinItem:
  enabled: true
  item: "minecraft:book"
  customModelData: 0
```
