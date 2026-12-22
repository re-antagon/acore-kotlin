---
layout: default
title: Начало работы
nav_order: 1
---

# Начало работы

acore добавляет на сервер Antagon:Reborn игровые механики и инструменты модерации. Здесь описана версия `1.8.0` из ветки `master` для Paper API `26.3`.

[Выбрать модуль]({{ site.baseurl }}{% link modules/index.md %}){: .btn .btn-primary }
[Команды и права]({{ site.baseurl }}{% link commands.md %}){: .btn }

## Первый запуск

1. Остановите сервер. Поместите JAR плагина в `plugins/` вместе с зависимостями нужных модулей.
2. Запустите сервер. В `plugins/acore/` появятся `config.yml`, папка `language/` и база SQLite `data.db`.
3. Проверьте разделы, включённые по умолчанию. В частности, [комиссия]({{ site.baseurl }}{% link modules/economy.md %}) перехватывает команды переводов, а [Session Cache]({{ site.baseurl }}{% link modules/admin.md %}#session-cache) меняет выдачу предметов в творческом режиме.
4. После правок выполните `/acore reload`. В журнале найдите название модуля и `feature enabled`. При установке или удалении зависимостей перезапустите сервер.

## Как изменить настройку

В [стандартном config.yml](https://github.com/re-antagon/acore-kotlin/blob/master/src/main/resources/config.yml) найдите нужный раздел. Например, чтобы отключить урон от вагонеток, измените `enabled` внутри `minecartDamage`, сохранив остальные поля. Скорость регулируется отдельно через `minecartSpeed`.

Имена ключей чувствительны к регистру. В примерах ниже точка обозначает вложенность. Параметр `language` выбирает язык сообщений, в комплекте есть `ru-RU` и `en-US`.

Для полей предметов используйте `minecraft:book` для обычной книги, `mythic:menu_book` для предмета MythicMobs или `nexo:empty_item` для предмета Nexo. Пользовательский ID должен существовать у соответствующего плагина.
