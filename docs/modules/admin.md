---
layout: default
title: Модерация
nav_order: 8
parent: Модули
---

# Модерация

## Vanish

`/vanish` скрывает вас от других игроков, повторная команда возвращает видимость. Для управления другим игроком используйте `/vanish Alex`. Права перечислены в [справочнике команд]({{ '/commands.html' | relative_url }}).

Скрытого игрока не выбирают целью мобы, он не подбирает предметы и не участвует в столкновениях. При выходе состояние сбрасывается. У модуля нет ключа `enabled`.

## CoreProtect

Для `visualize.enabled` нужны CoreProtect и PacketEvents. Выполните команду в игре, чтобы увидеть блоки, сломанные за последний час в радиусе десяти блоков. Визуализация исчезнет через 30 секунд.

```text
/ac visualize action:-block time:1h radius:10 duration:30s
```

Для досрочной очистки выполните `/ac visualize clear`. Визуализация не откатывает изменения мира.

- `action:` задаёт действие. Доступны `-block`, `+block`, `block`, `click`, `container`, `kill` и `item`.
- `user:Alex` ограничивает выборку игроком. Фильтры `include:` и `exclude:` отбирают материалы.
- `time:` задаёт глубину поиска, `duration:` — длительность показа. Указывайте единицы `s`, `m`, `h` или `d`.

Начните с небольшого радиуса. В стандартном `visualize` значение `default-radius: 0` означает глобальный поиск. Лимит `max-blocks-limit` равен 500. За подписи отвечает `show-holograms`, за цвета действий — `colors`.

## Xaero Fair Play

`xaeroFairPlay` отправляет режим клиенту при входе и смене мира. Допустимые значения `mode` — `FAIR-PLAY-NETHER` (по умолчанию), `FAIR-PLAY`, `FULL-DISABLE` и `NONE`. Последний отключает отправку режима. Право `acore.fairplay.bypass` освобождает игрока от проверки.

## Session Cache

Модуль пишет сведения о смене режимов Survival и Creative в `plugins/acore/session_cache`. Для игроков вне встроенного списка исключений он также перехватывает команды выдачи и операции с предметами в Creative. Вместо запрошенного предмета игрок может получить оформленную бумагу.

Если это произошло, проверьте [SessionDataListener](https://github.com/re-antagon/acore-kotlin/blob/master/src/main/kotlin/org/antagon/acore/feature/player/SessionDataListener.kt) и список `WHITELISTED_PLAYERS`. Отдельного переключателя в `config.yml` нет.
