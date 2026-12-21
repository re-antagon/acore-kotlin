package org.antagon.acore.feature.vanish

import com.destroystokyo.paper.event.player.PlayerPostRespawnEvent
import org.antagon.acore.Acore
import org.antagon.acore.core.AcoreModule
import org.bukkit.entity.Entity
import org.bukkit.entity.Mob
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.entity.EntityDamageByEntityEvent
import org.bukkit.event.entity.EntityPickupItemEvent
import org.bukkit.event.entity.EntityTargetEvent
import org.bukkit.event.entity.PlayerDeathEvent
import org.bukkit.event.entity.ProjectileHitEvent
import org.bukkit.event.player.PlayerJoinEvent
import org.bukkit.event.player.PlayerQuitEvent
import org.bukkit.plugin.Plugin
import java.util.UUID

class VanishModule : AcoreModule {
    companion object {
        // Acore recreates modules on reload. Keep active sessions until disconnect or shutdown.
        val vanish by lazy { Vanish(Acore.instance) }
    }

    override val name = "Vanish"
    override fun shouldEnable() = true
    override fun enable() = registerEvents(Acore.instance, vanish)

    override fun disable() {
        if (!Acore.instance.isEnabled) vanish.shutdown()
    }
}

class Vanish(private val plugin: Plugin) : Listener {
    private data class PreviousState(val collidable: Boolean, val affectsSpawning: Boolean) {
        fun restore(player: Player) {
            player.isCollidable = collidable
            player.affectsSpawning = affectsSpawning
        }
    }

    private val hidden = mutableMapOf<UUID, PreviousState>()

    private fun isHidden(entity: Entity?) = entity is Player && entity.uniqueId in hidden

    fun toggle(player: Player): Boolean {
        val previous = hidden.remove(player.uniqueId)
        if (previous != null) {
            previous.restore(player)
            for (viewer in plugin.server.onlinePlayers) {
                if (viewer != player) viewer.showPlayer(plugin, player)
            }
            return false
        }

        hidden[player.uniqueId] = PreviousState(player.isCollidable, player.affectsSpawning)
        hide(player)
        return true
    }

    private fun hide(player: Player) {
        player.isCollidable = false
        player.affectsSpawning = false
        for (viewer in plugin.server.onlinePlayers) {
            if (viewer != player) viewer.hidePlayer(plugin, player)
        }
        // Target events only cover new targets. Drop existing aggro once per toggle.
        for (mob in player.world.getEntitiesByClass(Mob::class.java)) {
            if (mob.target == player) mob.target = null
        }
    }

    fun shutdown() {
        for (player in plugin.server.onlinePlayers) {
            hidden.remove(player.uniqueId)?.restore(player)
        }
        // Paper releases this plugin's hidePlayer calls when it is disabled.
        hidden.clear()
    }

    @EventHandler(priority = EventPriority.LOWEST)
    fun onJoin(event: PlayerJoinEvent) {
        for (id in hidden.keys) {
            plugin.server.getPlayer(id)?.let { event.player.hidePlayer(plugin, it) }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    fun onDeath(event: PlayerDeathEvent) {
        if (isHidden(event.entity)) event.deathMessage(null)
    }

    @EventHandler
    fun onRespawn(event: PlayerPostRespawnEvent) {
        if (isHidden(event.player)) hide(event.player)
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    fun onQuit(event: PlayerQuitEvent) {
        val previous = hidden.remove(event.player.uniqueId) ?: return
        event.quitMessage(null)
        previous.restore(event.player)
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onTarget(event: EntityTargetEvent) {
        if (isHidden(event.target)) event.isCancelled = true
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onHit(event: ProjectileHitEvent) {
        if (isHidden(event.hitEntity)) event.isCancelled = true
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onDamage(event: EntityDamageByEntityEvent) {
        if (isHidden(event.entity)) event.isCancelled = true
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onPickup(event: EntityPickupItemEvent) {
        if (isHidden(event.entity)) event.isCancelled = true
    }
}
