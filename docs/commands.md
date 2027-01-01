---
layout: default
title: Команды и права
nav_order: 2
---

# Команды и права

У `/acore` есть сокращение `/ac`. Вместо `<игрок>` укажите имя игрока в сети. В таблице приведены права из [paper-plugin.yml](https://github.com/re-antagon/acore-kotlin/blob/master/src/main/resources/paper-plugin.yml).

| Команда | Действие | Право |
|:--|:--|:--|
| `/duel <игрок>` | [Вызвать игрока на дуэль](modules/duels.md) | Игроки вне ваниша |
| `/link <игрок>` | Отправить приглашение | `acore.link` |
| `/showinfo` | Переключить `bossbar.show` в LuckPerms | `acore.showinfo` |
| `/acore reload` | Перечитать настройки и языковые файлы, перезапустить модули | `acore.admin` |
| `/acore streak get <игрок>` | Посмотреть серию | `acore.admin` |
| `/acore streak set <игрок> <число>` | Задать серию от нуля | `acore.admin` |
| `/acore streak addfreeze <игрок> <число>` | Изменить запас заморозок | `acore.admin` |
| `/acore streak reset <игрок>` | Сбросить серию | `acore.admin` |
| `/acore pgun give <игрок>` | Выдать Physics Gun | `acore.admin` |
| `/acore visualize <фильтры>` | Показать историю CoreProtect | `acore.visualize` |
| `/acore visualize clear` | Убрать визуализацию | `acore.visualize` |
| `/vanish` | Переключить свою видимость | `acore.vanish` |
| `/vanish <игрок>` | Переключить видимость цели | `acore.vanish` и `acore.vanish.others` |

## Права без команды

| Право | Что разрешает |
|:--|:--|
| `acore.storage.use` | Открывать хранилища MythicMobs |
| `acore.physicsgun.use` | Пользоваться пушкой |
| `acore.physicsgun.immune` | Защищает от захвата пушкой |
| `acore.fairplay.bypass` | Пропускать ограничения Xaero |
| `acore.leash.use` | Привязывать игроков при `leashPlayers.leash.require-permission: true` |

По умолчанию всем доступны `acore.link`, `acore.showinfo` и `acore.storage.use`. Остальные перечисленные права по умолчанию есть у операторов, кроме `acore.leash.use`, которое проверяется в коде и отдельно не объявлено в манифесте.

## Боссбар

С LuckPerms команда `/showinfo` меняет значение права `bossbar.show` у игрока. Отображение панели нужно настроить в плагине, который проверяет это право.
