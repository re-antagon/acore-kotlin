package org.antagon.acore.feature.duel

import net.kyori.adventure.key.Key
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor.*
import net.kyori.adventure.text.format.TextDecoration
import org.antagon.acore.feature.godmenu.ScreenRefresh
import com.nexomc.nexo.glyphs.Shift
import org.antagon.acore.util.ConfigItem
import org.bukkit.Bukkit
import org.bukkit.Material
import org.bukkit.Material.*
import org.bukkit.entity.Player
import org.bukkit.inventory.Inventory
import org.bukkit.inventory.InventoryHolder
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.meta.SkullMeta

internal class DuelMenu(val challenger: Player, val host: Player, private val screen: ScreenRefresh?,
                        glyph: ((String) -> Component?)?, val kits: List<Kit>, val arenas: List<Arena>) : InventoryHolder {
    val players = listOf(challenger, host)
    val ready = mutableSetOf<Player>()
    var stake = 0
    var kit = Kit.OWN
    var selected: Arena? = null
    val arena get() = selected?.id
    var gods = true
    var build = false
    var occupied = false
        private set
    val expires = System.currentTimeMillis() + 120_000
    // Start at x=8. Background advances 177 px, columns advance 21 px each.
    // The font offsets place the three layers at x=0, 6 and 150.
    private val background = glyph?.invoke("duel_menu")
    private val waiting = glyph?.invoke("duel_waiting")
    private val confirmed = glyph?.invoke("duel_ready")
    private val textured = screen != null && background != null && waiting != null && confirmed != null

    private fun title(): Component {
        if (!textured) return Component.text("Дуэль • Настройка")
        fun column(p: Player) = requireNotNull(if (p in ready) confirmed else waiting)
        fun shift(px: Int) = Component.text(Shift.of(px)).font(Key.key("nexo:shift"))
        return Component.text().color(WHITE)
            .append(shift(-8)).append(requireNotNull(background))
            .append(shift(-171)).append(column(challenger))
            .append(shift(123)).append(column(host)).build()
    }

    private var displayed = title()
    private val grid = Bukkit.createInventory(this, 54, displayed)
    override fun getInventory() = grid

    fun render(limit: Int, economy: Boolean, blocker: Boolean, taken: Boolean) {
        occupied = taken
        fun icon(slot: Int, template: ItemStack, title: String, vararg lines: String) {
            val item = template.clone()
            item.editMeta { meta ->
                meta.displayName(Component.text(title, GOLD).decoration(TextDecoration.ITALIC, false))
                meta.lore(lines.map { Component.text(it, GRAY).decoration(TextDecoration.ITALIC, false) })
                if (meta is SkullMeta && (slot == 0 || slot == 8)) meta.owningPlayer = players[slot / 8]
            }
            grid.setItem(slot, item)
        }
        fun button(slot: Int, type: Material, title: String, vararg lines: String) {
            val id = when (slot) {
                49 -> "duel_info"
                47, 51 -> if (type == LIME_DYE) "duel_yes" else "duel_no"
                else -> null
            }
            val item = if (textured && id != null) ConfigItem.create("nexo:$id") else null
            icon(slot, item ?: ItemStack(type), title, *lines)
        }
        players.forEachIndexed { i, player ->
            val slot = i * 8
            button(slot, PLAYER_HEAD, player.name, if (i == 0) "Бросает вызов" else "Настраивает правила")
            val armor = if (kit == Kit.OWN) player.inventory.armorContents else kit.armorItems()
            for (row in 0..3) {
                val index = (row + 1) * 9 + slot
                val piece = armor[3 - row]
                grid.setItem(index, piece?.clone())
            }
            val ok = player in ready
            button(47 + i * 4, if (ok) LIME_DYE else GRAY_DYE,
                player.name + if (ok) " • готов" else " • не готов",
                if (taken) "Идёт битва на арене" else "Нажмите свою галочку, чтобы изменить готовность",
                "Изменение правил сбрасывает согласие обоих",
                "После двух согласий начнётся бой.")
        }
        button(20, GOLD_NUGGET, if (stake == 0) "Без ставки" else "$stake антакоинов с каждого",
            if (economy) "Предел: $limit • Банк: ${2L * stake}" else "Валюта недоступна",
            "ЛКМ +1 • ПКМ −1 • Shift ×100", "Q — максимум • Ctrl+Q — сброс", "Правила выбирает ${host.name}")
        button(21, if (gods) TOTEM_OF_UNDYING else ECHO_SHARD, "Боги: " + if (gods) "разрешены" else "отключены",
            if (blocker) "ЛКМ — переключить" else "Блокиратор недоступен", "Для отключения нужен свободный радиус 40 м")
        button(22, if (build) BRICKS else BEDROCK, "Строить и ломать: " + if (build) "можно" else "нельзя",
            "ЛКМ — переключить", "После боя блоки восстановятся без дропа.",
            if (kit == Kit.OWN) "Поставленные личные блоки расходуются." else if (kit.building.isEmpty()) "Без дополнительных предметов." else "При включении выдаются дополнительные предметы.")
        icon(23, kit.icon, "Снаряжение: ${kit.label}",
            kit.description, "ЛКМ / ПКМ — листать комплекты и своё", "Выданные вещи исчезнут после боя")
        icon(24, selected?.icon ?: ItemStack(COMPASS), selected?.label ?: "Барьер на месте",
            if (taken) "Идёт битва на арене" else if (arena == null) "На месте встаньте рядом перед стартом" else "Арена свободна • границы WorldGuard",
            "ЛКМ / ПКМ — выбрать арену")
        button(49, PAPER, "Правила • настраивает ${host.name}", "Ставка: $stake • Банк: ${2L * stake}",
            "Боги: ${if (gods) "да" else "нет"} • Снаряжение: ${kit.label}", selected?.label ?: "Барьер на месте",
            "Строить и ломать: ${if (build) "да" else "нет"}",
            "Поражение или выход — потеря ВСЕХ", "личных вещей даже в выданном комплекте!",
            "Победитель получает вещи и банк.", "Закройте меню для отмены.")
        val next = title()
        if (screen != null && next != displayed) {
            for (viewer in players) {
                if (viewer.openInventory.topInventory.getHolder(false) === this) screen.update(viewer, next)
            }
            displayed = next
        }
    }
}
