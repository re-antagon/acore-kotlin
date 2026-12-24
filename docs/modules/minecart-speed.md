---
layout: default
title: Скорость вагонеток
nav_order: 9
---

# Скорость вагонеток

`minecartSpeed` меняет предел скорости вагонетки, когда первый пассажир — игрок. Коэффициенты рельса (`rail-types`) и блока под ним (`block-types`) перемножаются. Для материала вне таблицы коэффициент равен 1.

| Рельс | Основание | Итоговый множитель |
|:--|:--|--:|
| `RAIL` | `COPPER_BLOCK` | 2,0 |
| `POWERED_RAIL` | `COPPER_BLOCK` | 2,4 |
| `RAIL` | `SOUL_SAND` | 0,2 |

`minecartSpeed.minecart-types` по умолчанию содержит только `MINECART`. [Урон при столкновении]({{ site.baseurl }}{% link modules/minecart-damage.md %}) настраивается отдельно.
