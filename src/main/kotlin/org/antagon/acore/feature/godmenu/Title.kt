package org.antagon.acore.feature.godmenu

import net.kyori.adventure.key.Key
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import org.bukkit.Bukkit
import org.bukkit.configuration.ConfigurationSection
import org.bukkit.entity.Player
import kotlin.math.abs

internal class MenuLayout(config: ConfigurationSection, god: String) {
    private val title = requireNotNull(config.getString("$god-title")) { "Missing $god-title" }
    private val tokens = Regex("<(shift|glyph):([^<>]+)>").findAll(title).toList()
    val live = config.getBoolean("live-title", true)
    val filler = config.getString("filler", "nexo:empty_item")!!
    val center = config.getInt("total-x", 80).coerceIn(-1024, 1024)
    val end: Int
    val buttons = (38..42).toList()

    init {
        require(tokens.size in 1..32 && tokens.joinToString("") { it.value } == title &&
            tokens.any { it.groupValues[1] == "glyph" }) { "Invalid $god-title. Use <shift:N> and <glyph:id>" }
        end = tokens.sumOf { token ->
            val (_, type, value) = token.groupValues
            if (type == "shift") value.toInt().also { require(it in -1024..1024) }
            else config.getInt("glyph-widths.$value", when (value) {
                "mater_menu" -> 210
                "mater_menu_crown" -> 184
                else -> 177
            }).also { require(it in 1..1024) }
        }
    }

    fun glyph(id: String): Component? {
        val plugin = Bukkit.getPluginManager().getPlugin("Nexo")?.takeIf { it.isEnabled } ?: return null
        val fonts = plugin.javaClass.getMethod("fontManager").invoke(plugin)
        val lookup = fonts.javaClass.getMethod("glyphFromID", String::class.java)
        val glyph = lookup.invoke(fonts, id) ?: return null
        return glyph.javaClass.getMethod("glyphComponent").invoke(glyph) as Component
    }

    fun background(): Component? {
        val result = Component.text()
        for (token in tokens) {
            val (_, type, value) = token.groupValues
            if (type == "shift") result.append(shift(value.toInt()))
            else {
                val glyph = glyph(value) ?: return null
                result.append(glyph)
            }
        }
        return result.build()
    }
}

internal fun shift(pixels: Int): Component {
    val space = if (pixels < 0) "\uE001" else "\uE002"
    return Component.text(space.repeat(abs(pixels))).font(Key.key("god_altars:god_total"))
}

internal fun Component.withTotal(label: String, center: Int, advance: Int): Component {
    val width = label.length * 6 - label.count { it == ' ' } * 3 - label.count { it == '.' } * 3
    return append(shift(center - width / 2 - advance))
        .append(Component.text(label, NamedTextColor.WHITE).font(Key.key("god_altars:god_total")))
}

// Paper 26.3 exposes Component titles only when opening. Refresh the same container ID
// without closing the server inventory or triggering another pair of inventory events.
internal class ScreenRefresh {
    private val player = Class.forName("net.minecraft.server.level.ServerPlayer")
    private val handle = Class.forName("org.bukkit.craftbukkit.entity.CraftPlayer").getMethod("getHandle")
    private val menu = player.getField("containerMenu")
    private val connection = player.getField("connection")
    private val id = menu.type.getField("containerId")
    private val type = menu.type.getMethod("getType")
    private val sync = menu.type.getMethod("sendAllDataToRemote")
    private val vanilla = Class.forName("io.papermc.paper.adventure.PaperAdventure")
        .getMethod("asVanilla", Component::class.java)
    private val packet = Class.forName("net.minecraft.network.protocol.game.ClientboundOpenScreenPacket")
        .getConstructor(Int::class.javaPrimitiveType, type.returnType, vanilla.returnType)
    private val send = connection.type.getMethod("send", Class.forName("net.minecraft.network.protocol.Packet"))

    private val state = menu.type.getMethod("getStateId")
    fun window(viewer: Player): Pair<Int, Int> {
        val current = menu.get(handle.invoke(viewer))
        return id.getInt(current) to (state.invoke(current) as Int)
    }

    fun update(viewer: Player, title: Component) {
        val user = handle.invoke(viewer)
        val current = menu.get(user)
        send.invoke(connection.get(user), packet.newInstance(id.getInt(current), type.invoke(current), vanilla.invoke(null, title)))
        sync.invoke(current)
    }
}
