---
layout: default
title: Урон вагонеток
nav_order: 10
---

# Урон вагонеток

`minecartDamage` проверяет живую цель перед вагонеткой и исключает её пассажиров. При скорости от `speed-threshold` (0,4) урон равен `damage-amount × скорость / 0,2`. При скорости 0,4 и базовом значении 1 это 2 единицы урона до защиты цели.

Список `minecartDamage.minecart-types` по умолчанию содержит только `MINECART`. [Скорость вагонеток]({{ site.baseurl }}{% link modules/minecart-speed.md %}) регулируется отдельно.
