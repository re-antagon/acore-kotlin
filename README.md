<p align="left">
    <a href="https://www.gnu.org/licenses/gpl-3.0" alt=GPLv3>
        <img src="https://img.shields.io/badge/License-GPLv3-blue.svg?style=flat-square" /></a>
    <a href="https://github.com/re-antagon/acore-kotlin/pulse" alt="Activity">
        <img alt="GitHub commit activity" src="https://img.shields.io/github/commit-activity/m/re-antagon/acore-kotlin?style=flat-square">
    <a href="https://discord.antagon.su">
        <img src="https://img.shields.io/discord/1285588070497910896?style=flat-square&logo=discord&logoColor=white"
            alt="Chat on Discord"></a>
</p>

## About project
acore is a core plugin for minecraft server Antagon:Reborn.

## Vanish
`/vanish` toggles your visibility with `acore.vanish`. To toggle another online
player by exact name, use `/vanish <player>` with `acore.vanish` and
`acore.vanish.others`. Both permissions default to operators.

Hidden players disappear from other players' view and tab lists. Mobs lose
their target, projectiles pass through, and dropped items stay on the ground.
Vanish survives `/acore reload` and ends on disconnect or server shutdown.

## Building
To build this plugin download source code with some IDE (we use IntelliJ IDEA) and build using default Gradle package
If you build plugin you can drop it in your server "plugins" folder 

## License
Copyright (C) 2024 by Antagon

This program is free software: you can redistribute it and/or modify
it under the terms of the GNU General Public License as published by
the Free Software Foundation, either version 3 of the License, or
(at your option) any later version.

This program is distributed in the hope that it will be useful,
but WITHOUT ANY WARRANTY; without even the implied warranty of
MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
GNU General Public License for more details.

You should have received a copy of the GNU General Public License
along with this program.  If not, see <http://www.gnu.org/licenses/>.
