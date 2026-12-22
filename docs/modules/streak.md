---
layout: default
title: Ежедневная серия
nav_order: 5
---

# Ежедневная серия

`streak` засчитывает один вход за игровой день. Границу дня задают `timezone: Europe/Moscow` и `reset-hour: 0` (от 0 до 23). При пропуске одного дня расходуется одна заморозка, если она есть. При более длинном перерыве серия начинается заново.

Выдайте защиту командой `/ac streak addfreeze Alex 1` и проверьте результат через `/ac streak get Alex`. Данные хранятся в SQLite. При наличии PlaceholderAPI доступны следующие значения.

| Плейсхолдер | Значение |
|:--|:--|
| `%acore_streak%` | Текущая серия |
| `%acore_streak_max%` | Рекорд |
| `%acore_streak_color%` | Цвет серии в формате MiniMessage |
| `%acore_streak_total%` | Счётчик входов |
| `%acore_streak_protection%` | Остаток заморозок |
| `%acore_streak_last_login%` | Дата последнего входа |
| `%acore_streak_time_until_reset%` | Время до границы дня |
| `%acore_streak_is_active_today%` | Засчитан ли сегодняшний вход |
