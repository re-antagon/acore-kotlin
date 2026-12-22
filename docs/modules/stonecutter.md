---
layout: default
title: Камнерез
nav_order: 14
---

# Камнерез

`stonecutterBlockProcessor` обрабатывает выброшенные на камнерез предметы. Бросьте два песчаника на блок. Со стандартным рецептом получится шесть единиц песка. В интерфейсе камнереза этот рецепт не появляется.

```yaml
stonecutterBlockProcessor:
  enabled: true
  crafts:
    SANDSTONE_TO_SAND:
      input: "minecraft:sandstone"
      inputAmount: 1
      output: "minecraft:sand"
      outputAmount: 3
```

В `crafts` каждому рецепту нужен отдельный ключ. Обе величины должны быть положительными целыми. Неполная порция остаётся на месте. Для группы материалов можно указать тег в кавычках, например `"#minecraft:logs"`. По тегу подходят только предметы без дополнительных метаданных.
