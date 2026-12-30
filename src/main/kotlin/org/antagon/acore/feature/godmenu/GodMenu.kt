package org.antagon.acore.feature.godmenu

import io.papermc.paper.datacomponent.DataComponentTypes
import io.papermc.paper.datacomponent.item.TooltipDisplay
import net.kyori.adventure.key.Key
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.Component.text
import net.kyori.adventure.text.format.NamedTextColor.*
import net.kyori.adventure.text.format.TextDecoration
import net.kyori.adventure.text.minimessage.MiniMessage
import org.antagon.acore.Acore
import org.antagon.acore.util.ConfigItem
import org.antagon.acore.util.DependencyHandler
import org.antagon.acore.util.preventSlotMerging
import org.bukkit.Bukkit
import org.bukkit.NamespacedKey
import org.bukkit.entity.Player
import org.bukkit.inventory.InventoryHolder
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.ItemType
import org.bukkit.persistence.PersistentDataType.*

internal fun balanceKey(god: String) = NamespacedKey(Acore.instance, "reputation_$god")
internal fun Player.balance(god: String) = persistentDataContainer.run {
    val key = balanceKey(god)
    if (has(key, STRING)) get(key, STRING)!!.toBigDecimal()
    else getOrDefault(key, LONG, 0L).toBigDecimal()
}

internal class GodMenu(
    val player: Player, val god: String, private val catalog: Catalog,
    private val art: Component?, private val layout: MenuLayout, live: Boolean
) : InventoryHolder {
    private val messages = Acore.instance.localizationManager
    private val grid = AltarGrid.slots
    val buttons = layout.buttons
    private val discoveries = NamespacedKey(Acore.instance, "discoveries_$god")
    private val known = player.persistentDataContainer.get(discoveries, LIST.strings()).orEmpty().toMutableSet()
    private val dynamic = live && art != null
    private val chest = Bukkit.createInventory(this, 45, title("0"))
    private val contents = AltarGrid<ItemStack>(chest::getItem, ItemStack::clone, chest::clear)
    val available get() = contents.available
    override fun getInventory() = chest
    var pending = false
    private var lastLabel = "0"

    init {
        val invisible = Key.key("god_altars:confirm")
        val filler = ConfigItem.create(layout.filler) ?: ItemType.PAPER.createItemStack().apply {
            setData(DataComponentTypes.ITEM_MODEL, invisible)
            Acore.instance.logger.warning("Unknown altar filler '${layout.filler}', using invisible paper")
        }
        filler.preventSlotMerging()
        filler.setData(DataComponentTypes.TOOLTIP_DISPLAY, TooltipDisplay.tooltipDisplay().hideTooltip(true))
        val button = ItemType.LIME_DYE.createItemStack()
        button.preventSlotMerging()
        val icon = runCatching { layout.glyph("LMB") }.getOrNull() ?: messages.getComponent("god-menu-lmb", player)
        button.setData(DataComponentTypes.ITEM_NAME, text().color(WHITE)
            .decoration(TextDecoration.ITALIC, false).append(icon.color(WHITE)).append(Component.space()).append(messages.getComponent("god-menu-offer", player)).build())
        if (art != null) button.setData(DataComponentTypes.ITEM_MODEL, invisible)
        for (slot in 0 until chest.size) {
            if (slot !in grid) chest.setItem(slot, if (slot in buttons) button else filler)
        }
    }

    private fun title(label: String): Component {
        val glyph = art ?: return text(god)
        if (!dynamic) return glyph
        return glyph.withTotal(label, layout.center, layout.end)
    }

    private fun offer(stack: ItemStack): Offer {
        val id = catalog.identify(stack)
        return Offer(id, stack.amount, catalog.price(god, id), id in known)
    }

    private fun offers() = grid.mapNotNull { slot ->
        val stack = chest.getItem(slot)?.takeUnless { it.isEmpty } ?: return@mapNotNull null
        slot to offer(stack)
    }

    fun render(screen: ScreenRefresh) {
        val items = offers()
        if (!available || player.openInventory.topInventory.getHolder(false) !== this) return
        if (dynamic) {
            val label = Quote(items.map { it.second }).label
            if (label != lastLabel) {
                screen.update(player, title(label))
                lastLabel = label
            }
        }
        if (items.isEmpty() || !DependencyHandler.isPluginEnabled("packetevents")) return
        val (window, state) = screen.window(player)
        for ((slot, offer) in items) {
            val stack = chest.getItem(slot) ?: continue
            PacketEventsPreview.send(player, window, state, slot, stack, offer)
        }
    }

    fun returnItems(death: Boolean = false) {
        val remaining = contents.close()
        if (remaining.isEmpty()) return
        val overflow = if (death || player.isDead) remaining else player.inventory.addItem(*remaining.toTypedArray()).values
        for (stack in overflow) player.world.dropItem(player.location, stack).owner = player.uniqueId
    }

    private data class Payment(val quote: Quote, val balance: java.math.BigDecimal, val learned: List<Offer>)

    fun confirm() = contents.consume({ stacks ->
        val items = stacks.map(::offer)
        val quote = Quote(items)
        if (!player.isOnline || player.isDead || player.openInventory.topInventory.getHolder(false) !== this) null
        else Payment(quote, player.balance(god) + quote.reward, items.filterNot { it.known }.distinctBy { it.id })
    }) { (quote, balance, learned) ->
        player.persistentDataContainer.set(balanceKey(god), STRING, balance.display())
        if (learned.isNotEmpty()) {
            known.addAll(learned.map { it.id })
            player.persistentDataContainer.set(discoveries, LIST.strings(), known.toList())
        }
        messages.send(player, "god-menu-reward", mapOf(
            "god" to god, "reward" to quote.reward.signed(), "balance" to balance.display()))
        for (item in learned) {
            messages.send(player, "god-menu-learned", mapOf(
                "item" to MiniMessage.miniMessage().escapeTags(item.id), "price" to item.price.signed()))
        }
    }
}
