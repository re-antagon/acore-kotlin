package org.antagon.acore.feature.godmenu

import com.github.retrooper.packetevents.PacketEvents
import com.github.retrooper.packetevents.protocol.component.ComponentTypes
import com.github.retrooper.packetevents.protocol.component.builtin.item.ItemLore
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSetSlot
import io.github.retrooper.packetevents.util.SpigotConversionUtil
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.format.TextDecoration
import org.antagon.acore.Acore
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack

// Keep all optional API references out of the inventory and title classes.
internal object PacketEventsPreview {
    fun send(player: Player, window: Int, state: Int, slot: Int, stack: ItemStack, offer: Offer) {
        val api = PacketEvents.getAPI() ?: return
        if (!api.isInitialized || api.isTerminated) return
        val messages = Acore.instance.localizationManager
        val line = if (!offer.known) messages.getComponent("god-menu-unknown", player)
            else messages.getComponent("god-menu-price", player, mapOf(
                "total" to offer.total.signed(), "price" to offer.price.display()))
        val lore = line.color(NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false)
        val packetItem = SpigotConversionUtil.fromBukkitItemStack(stack)
        packetItem.setComponent(ComponentTypes.LORE, ItemLore(listOf(lore)))
        packetItem.unsetComponent(ComponentTypes.TOOLTIP_DISPLAY)
        api.playerManager.sendPacket(player, WrapperPlayServerSetSlot(window, state, slot, packetItem))
    }
}
