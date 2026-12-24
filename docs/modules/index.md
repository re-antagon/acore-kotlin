---
layout: default
title: Модули
nav_exclude: true
search_exclude: true
---

# Модули

{% assign modules = site.pages | where_exp: "item", "item.dir == '/modules/'" | sort: "nav_order" %}
{% for item in modules %}{% if item.nav_order %}- [{{ item.title }}]({{ item.url | relative_url }})
{% endif %}{% endfor %}
