---
layout: default
title: Визуализация CoreProtect
nav_order: 28
---

# Визуализация CoreProtect

Для `visualize.enabled` нужны CoreProtect и PacketEvents. Выполните команду в игре, чтобы увидеть блоки, сломанные за последний час в радиусе десяти блоков. Визуализация исчезнет через 30 секунд.

```text
/ac visualize action:-block time:1h radius:10 duration:30s
```

Для досрочной очистки выполните `/ac visualize clear`. Визуализация не откатывает изменения мира.

- `action:` задаёт действие. Доступны `-block`, `+block`, `block`, `click`, `container`, `kill` и `item`.
- `user:Alex` ограничивает выборку игроком. Фильтры `include:` и `exclude:` отбирают материалы.
- `time:` задаёт глубину поиска, `duration:` — длительность показа. Указывайте единицы `s`, `m`, `h` или `d`.

Начните с небольшого радиуса. В стандартном `visualize` значение `default-radius: 0` означает глобальный поиск. Лимит `max-blocks-limit` равен 500. За подписи отвечает `show-holograms`, за цвета действий — `colors`.
