package org.antagon.acore.feature.mobstorage

import org.bukkit.entity.LivingEntity
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.entity.EntityDeathEvent
import org.bukkit.event.entity.EntityRemoveEvent
import org.bukkit.event.inventory.InventoryClickEvent
import org.bukkit.event.inventory.InventoryCloseEvent
import org.bukkit.event.inventory.InventoryDragEvent
import org.bukkit.event.world.EntitiesUnloadEvent
import org.bukkit.event.player.PlayerQuitEvent

internal class MobStorageListener(private val service: MobStorageService) : Listener {
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun click(event: InventoryClickEvent) {
        val player = event.whoClicked as? Player ?: return
        if (!service.allowed(player, event.view.topInventory, event.rawSlot, event.action)) event.isCancelled = true
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun drag(event: InventoryDragEvent) {
        val player = event.whoClicked as? Player ?: return
        if (!service.allowDrag(player, event.view.topInventory, event.rawSlots)) event.isCancelled = true
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun close(event: InventoryCloseEvent) {
        service.leave(event.player as? Player ?: return, event.view.topInventory)
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun quit(event: PlayerQuitEvent) = service.quit(event.player)

    @EventHandler(priority = EventPriority.MONITOR)
    fun remove(event: EntityRemoveEvent) {
        val mob = event.entity as? LivingEntity ?: return
        if (mob !is Player) service.remove(mob)
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun unload(event: EntitiesUnloadEvent) {
        for (entity in event.entities) if (entity is LivingEntity && entity !is Player) service.remove(entity)
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun death(event: EntityDeathEvent) {
        val entity = event.entity
        if (entity is Player) service.leave(entity) else service.death(entity, event.drops)
    }
}
