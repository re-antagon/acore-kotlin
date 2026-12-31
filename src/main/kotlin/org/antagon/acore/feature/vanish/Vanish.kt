package org.antagon.acore.feature.vanish

import com.destroystokyo.paper.event.player.PlayerPostRespawnEvent
import io.lumine.mythic.bukkit.BukkitAdapter
import io.lumine.mythic.bukkit.MythicBukkit
import io.lumine.mythic.bukkit.events.MythicTargetEvent
import io.lumine.mythic.core.mobs.ActiveMob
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
import java.util.concurrent.ConcurrentHashMap

class VanishModule : AcoreModule {
    override val name = "Vanish"
    override fun shouldEnable() = true
    override fun enable() {
        val plugin = Acore.instance
        registerEvents(plugin, plugin.vanish)
        if (plugin.server.pluginManager.isPluginEnabled("MythicMobs")) {
            registerEvents(plugin, MythicVanishListener(plugin.vanish))
        }
    }

    override fun disable() {
        if (!Acore.instance.isEnabled) Acore.instance.vanish.shutdown()
    }
}

class Vanish(private val plugin: Plugin) : Listener {
    private data class PreviousState(val collidable: Boolean, val affectsSpawning: Boolean) {
        fun restore(player: Player) {
            if (!player.isCollidable) player.isCollidable = collidable
            if (!player.affectsSpawning) player.affectsSpawning = affectsSpawning
        }
    }

    private val hidden = ConcurrentHashMap<UUID, PreviousState>()

    internal fun isHidden(id: UUID) = hidden.containsKey(id)

    private fun isHidden(entity: Entity?) = entity is Player && isHidden(entity.uniqueId)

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
        if (plugin.server.pluginManager.isPluginEnabled("MythicMobs")) {
            MythicVanishListener.forget(player)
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

    // MythicMobs reads the target at LOW, even for cancelled events.
    @EventHandler(priority = EventPriority.LOWEST)
    fun onTarget(event: EntityTargetEvent) {
        if (isHidden(event.target)) {
            event.target = null
            event.isCancelled = true
        }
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

private class MythicVanishListener(private val vanish: Vanish) : Listener {
    @EventHandler(priority = EventPriority.HIGHEST)
    fun onTarget(event: MythicTargetEvent) {
        val skill = event.skillMetadata
        if (skill.caster !is ActiveMob) return
        val targets = skill.entityTargets ?: return
        if (targets.any { vanish.isHidden(it.uniqueId) }) {
            skill.setEntityTargets(targets.filterNot { vanish.isHidden(it.uniqueId) })
        }
    }

    companion object {
        fun forget(player: Player) {
            val entity = BukkitAdapter.adapt(player)
            for (mob in MythicBukkit.inst().mobManager.activeMobs) {
                if (mob.hasThreatTable()) mob.threatTable.observeChangeWorld(entity)
            }
        }
    }
}
