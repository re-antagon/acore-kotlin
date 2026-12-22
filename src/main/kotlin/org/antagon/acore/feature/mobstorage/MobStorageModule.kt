package org.antagon.acore.feature.mobstorage

import io.lumine.mythic.api.adapters.AbstractEntity
import io.lumine.mythic.api.config.MythicLineConfig
import io.lumine.mythic.api.skills.ITargetedEntitySkill
import io.lumine.mythic.api.skills.SkillMetadata
import io.lumine.mythic.api.skills.SkillResult
import io.lumine.mythic.api.skills.SkillTrigger
import io.lumine.mythic.api.skills.ThreadSafetyLevel
import io.lumine.mythic.api.skills.conditions.ISkillMetaComparisonCondition
import io.lumine.mythic.bukkit.BukkitAdapter
import io.lumine.mythic.bukkit.MythicBukkit
import io.lumine.mythic.core.skills.SkillString
import io.lumine.mythic.bukkit.events.MythicConditionLoadEvent
import io.lumine.mythic.bukkit.events.MythicMechanicLoadEvent
import org.antagon.acore.Acore
import org.bukkit.Bukkit
import org.bukkit.entity.LivingEntity
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.server.PluginDisableEvent
import java.util.logging.Level
import java.util.concurrent.TimeUnit

// Mythic keeps registered skill objects across /acore reload. Keep their owner alive too.
internal class MobStorageModule(private val plugin: Acore) : Listener {
    private var defaults: StorageSettings? = null
    private var service: MobStorageService? = null

    fun bind() {
        registerTriggers()
        plugin.server.pluginManager.registerEvents(this, plugin)
        defaults = StorageSettings.read(plugin.configManager.getSection("mobStorage"), defaults, plugin.logger)
        if (defaults?.enabled == true && service == null) service = MobStorageService(plugin, ::fire)
        val storage = service ?: return
        storage.accepting = defaults?.enabled == true && plugin.server.pluginManager.isPluginEnabled("MythicMobs")
        if (!storage.accepting) return
        plugin.server.pluginManager.registerEvents(MobStorageListener(storage), plugin)
        plugin.server.scheduler.runTaskTimer(plugin, Runnable { storage.tick() }, 1L, 1L)
    }

    fun beforeReload() = service?.pause() ?: Unit
    fun shutdown() {
        service?.pause()
        service = null
    }

    @EventHandler
    fun disabled(event: PluginDisableEvent) {
        if (event.plugin.name == "MythicMobs") beforeReload()
    }

    private fun fire(mob: LivingEntity, player: Player, suffix: String) {
        if (!plugin.server.pluginManager.isPluginEnabled("MythicMobs")) return
        try {
            val active = MythicBukkit.inst().mobManager.getActiveMob(mob.uniqueId).orElse(null) ?: return
            MythicBukkit.inst().skillManager.eventBus.processTrigger(
                SkillTrigger.get("ACORESTORAGE$suffix"), active, BukkitAdapter.adapt(player), true)
        } catch (e: Exception) {
            plugin.logger.log(Level.WARNING, "Failed to fire storage $suffix", e)
        }
    }

    private fun SkillMetadata.mob() = (caster?.entity?.bukkitEntity as? LivingEntity)?.takeUnless { it is Player }

    @EventHandler
    fun mechanic(event: MythicMechanicLoadEvent) {
        val name = event.mechanicName.lowercase()
        if (name != "acoreopenstorage" && name != "acoreclosestorage") return
        val config = event.config
        event.register(object : ITargetedEntitySkill {
            override fun getThreadSafetyLevel() = ThreadSafetyLevel.SYNC_ONLY

            override fun castAtEntity(data: SkillMetadata, target: AbstractEntity): SkillResult {
                val storage = service ?: return SkillResult.CONDITION_FAILED
                val mob = data.mob()
                val player = target.bukkitEntity as? Player ?: return SkillResult.INVALID_TARGET
                if (!storage.accepting) return SkillResult.INVALID_TARGET
                val ok = if (name == "acoreclosestorage") storage.close(mob, player)
                else storage.open(mob, player, settings(config) ?: return SkillResult.INVALID_CONFIG)
                return if (ok) SkillResult.SUCCESS else SkillResult.CONDITION_FAILED
            }
        })
    }

    @EventHandler
    fun condition(event: MythicConditionLoadEvent) {
        val name = event.conditionName.lowercase()
        if (name !in conditions) return
        val config = event.config
        event.register(ISkillMetaComparisonCondition { data, target ->
            val evaluate = evaluate@{
                val storage = service ?: return@evaluate false
                if (!storage.accepting) return@evaluate false
                val mob = data.mob()
                val options = settings(config) ?: return@evaluate false
                val player = target.bukkitEntity as? Player ?: data.trigger?.bukkitEntity as? Player
                val scope = config.getString("scope", "mob").lowercase()
                if (scope !in setOf("mob", "storage")) return@evaluate false
                when (name) {
                    "acorestorageopen" -> storage.viewers(mob, player, options, scope == "storage") > 0
                    "acorestorageviewers" -> storage.viewers(mob, player, options, scope == "storage") == config.getInteger("amount", 1)
                    "acorestorageready" -> player != null && storage.ready(mob, player, options)
                    else -> storage.contentsMatch(mob, player, options, name == "acorestorageempty")
                }
            }
            if (Bukkit.isPrimaryThread()) evaluate() else {
                var task: java.util.concurrent.Future<Boolean>? = null
                try {
                    task = plugin.server.scheduler.callSyncMethod(plugin, java.util.concurrent.Callable { evaluate() })
                    task.get(200, TimeUnit.MILLISECONDS)
                } catch (e: Exception) {
                    task?.cancel(false)
                    if (e is InterruptedException) Thread.currentThread().interrupt()
                    plugin.logger.log(Level.WARNING, "Cannot evaluate storage condition on the server thread", e)
                    false
                }
            }
        })
    }

    private fun settings(config: MythicLineConfig): StorageSettings? {
        val base = defaults ?: return null
        val personal = when (config.getString("type", "shared").lowercase()) {
            "shared" -> false
            "personal" -> true
            else -> return null
        }
        val id = config.getString("id", "").ifEmpty { null }
        if (personal && id == null || id != null && !id.matches(validId)) return null
        val size = config.getInteger("size", base.size)
        val delay = config.getInteger("delayticks", 0)
        val scopeName = config.getString("delayscope", "PLAYER")
        val scope = DelayScope.entries.firstOrNull { it.name.equals(scopeName, true) } ?: return null
        if (size !in 1..StorageSettings.CAPACITY || delay < 0) return null
        val title = config.getString("title")?.let { SkillString.parseMessageSpecialChars(it.removeSurrounding("\"")) }
        return base.copy(size = size, title = title ?: base.title,
            id = id, delayTicks = delay, delayScope = scope, personal = personal)
    }

    companion object {
        private val validId = Regex("[a-z0-9_-]{1,64}")
        private val conditions = setOf("acorestorageopen", "acorestorageviewers", "acorestorageready",
            "acorestorageempty", "acorestoragefull")

        fun registerTriggers() {
            for (suffix in listOf("OPEN", "CLOSE", "FIRSTOPEN", "LASTCLOSE")) {
                val name = "ACORESTORAGE$suffix"
                if (SkillTrigger.get(name)?.name() != name) SkillTrigger.create(name).register()
            }
        }
    }
}
