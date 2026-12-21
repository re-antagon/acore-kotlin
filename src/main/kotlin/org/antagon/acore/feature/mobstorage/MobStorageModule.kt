package org.antagon.acore.feature.mobstorage

import org.antagon.acore.Acore
import org.antagon.acore.core.AcoreModule
import org.antagon.acore.util.DependencyHandler
import org.bukkit.event.EventHandler
import org.bukkit.event.HandlerList
import org.bukkit.event.Listener
import org.bukkit.event.server.PluginDisableEvent

class MobStorageModule : AcoreModule, Listener {
    override val name = "Mob storage"
    private val plugin get() = Acore.instance
    private var service: MobStorageService? = null

    override fun shouldEnable(): Boolean {
        if (plugin.configManager.mobStorage?.enabled != true) return false
        val version = plugin.server.pluginManager.getPlugin("zMenu")?.pluginMeta?.version
        if (!DependencyHandler.isPluginEnabled("zMenu") || version != SUPPORTED) {
            val reason = when {
                version == null -> "not installed"
                version != SUPPORTED -> "incompatible"
                else -> "disabled"
            }
            warnOnce("zMenu ${version ?: "unknown"} is $reason, expected $SUPPORTED")
            return false
        }
        if (!DependencyHandler.isPluginEnabled("MythicMobs")) {
            warnOnce("MythicMobs is missing or disabled")
            return false
        }
        return true
    }

    override fun enable() {
        if (service != null || !shouldEnable()) return
        val settings = checkNotNull(plugin.configManager.mobStorage)
        try {
            val bridge = ZMenuStorageBridge(plugin, settings)
            val storage = MobStorageService(plugin, settings, bridge)
            service = storage
            storage.start()
            registerEvents(plugin)
            lastWarning = null
        } catch (failure: Throwable) {
            if (failure !is Exception && failure !is LinkageError) throw failure
            disable()
            throw IllegalStateException("Mob storage failed to initialize. ${failure.message}", failure)
        }
    }

    @EventHandler
    fun onDisable(event: PluginDisableEvent) {
        if (event.plugin.name == "zMenu" || event.plugin.name == "MythicMobs") {
            warnOnce("${event.plugin.name} ${event.plugin.pluginMeta.version} was disabled")
            disable()
        }
    }

    override fun disable() {
        val storage = service ?: return
        service = null
        HandlerList.unregisterAll(this)
        storage.shutdown()
    }

    private fun warnOnce(message: String) {
        if (lastWarning != message) plugin.logger.warning("Mob storage unavailable. $message")
        lastWarning = message
    }

    companion object {
        private const val SUPPORTED = "1.1.2.1"
        private var lastWarning: String? = null
    }
}