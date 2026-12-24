---
layout: default
title: Зелье тумана
nav_order: 22
---

# Зелье тумана

`fogPotion` выводит имена игроков из истории взаимодействий с блоками за последние 24 часа в радиусе эффекта. Раздел отсутствует в стандартном файле, но обработчик включён по умолчанию. Чтобы отключить его, добавьте этот фрагмент на верхнем уровне `config.yml` и смените `enabled` на `false`.

```yaml
fogPotion:
  enabled: true
  custom-model-data: 1001
  radius: 10
  display-duration: 10
  cooldown: 30
```

Источник данных — [история блоков]({{ site.baseurl }}{% link modules/block-tracker.md %}). Перезарядка учитывает и последний бросок [индикатора]({{ site.baseurl }}{% link modules/indicators.md %}).
