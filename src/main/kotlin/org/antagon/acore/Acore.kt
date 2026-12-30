package org.antagon.acore

import org.antagon.acore.commands.AcoreCommand
import org.antagon.acore.core.ConfigManager
import org.antagon.acore.core.DatabaseManager
import org.antagon.acore.core.LocalizationManager
import org.antagon.acore.core.AcoreModule
import org.antagon.acore.feature.referral.ReferralDao
import org.antagon.acore.feature.referral.ReferralManager
import org.antagon.acore.feature.streak.StreakDao
import org.antagon.acore.feature.streak.StreakManager
import org.antagon.acore.util.BlockInteractionTracker
import org.antagon.acore.util.DependencyHandler
import org.antagon.acore.util.EntityKillTracker
import org.antagon.acore.feature.vanish.Vanish
import org.antagon.acore.feature.mobstorage.MobStorageModule
import org.antagon.acore.feature.godmenu.GodMenuModule
import org.bukkit.plugin.java.JavaPlugin
import org.bukkit.scheduler.BukkitRunnable
import org.bukkit.scheduler.BukkitTask
import java.io.File

class Acore : JavaPlugin() {

    companion object {
        lateinit var instance: Acore
            private set
    }

    lateinit var configManager: ConfigManager
        private set
    lateinit var localizationManager: LocalizationManager
        private set
    lateinit var referralManager: ReferralManager
        private set
    lateinit var databaseManager: DatabaseManager
        private set
    lateinit var streakManager: StreakManager
        private set

    internal val vanish by lazy { Vanish(this) }
    private var godMenus: GodMenuModule? = null
    private var storage: MobStorageModule? = null

    override fun onLoad() {
        if (server.pluginManager.getPlugin("MythicMobs") != null) {
            try {
                MobStorageModule.registerTriggers()
            } catch (e: LinkageError) {
                logger.log(java.util.logging.Level.SEVERE, "Incompatible MythicMobs API", e)
            }
        }
    }

    override fun onEnable() {
        instance = this
        if (!dataFolder.exists()) {
            if (dataFolder.mkdirs()) {
                logger.info("Created plugin data folder: ${dataFolder.absolutePath}")
            } else {
                logger.severe("Failed to create plugin data folder at ${dataFolder.absolutePath}!")
            }
        }

        // Check optional dependencies
        checkOptionalDependencies()

        // Initialize config
        configManager = ConfigManager.initialize(dataFolder, logger)

        // Initialize LocalizationManager
        localizationManager = LocalizationManager(
            this,
            File(dataFolder, "language"),
            configManager.getString("language", "ru-RU")
        )
        localizationManager.loadLanguages()

        // Initialize SQLite database
        databaseManager = DatabaseManager(this)
        databaseManager.initialize()

        // Initialize StreakManager
        val streakDao = StreakDao(databaseManager)
        streakManager = StreakManager(this, streakDao, configManager)

        // Initialize referral manager
        val referralDao = ReferralDao(databaseManager)
        referralManager = ReferralManager(this, referralDao)

        // Register commands
        AcoreCommand(this, configManager, referralManager, streakManager).register()

        // Auto-discover and enable all modules via reflection
        AcoreModule.reloadModules(this)

        if (DependencyHandler.isPluginEnabled("MythicMobs")) {
            bindMythicModules()
        }

        // Start cleanup task for trackers
        startCleanupTask()

        localizationManager.sendConsole("enable-success")
    }

    // Mythic retains registered skills across /acore reload. Rebind the same owners independently.
    private fun bindMythicModules() {
        DependencyHandler.executeSafely("MythicMobs", "mobStorage", logger = logger) {
            val module = storage ?: MobStorageModule(this).also { storage = it }
            module.bind()
        }
        DependencyHandler.executeSafely("MythicMobs", "godAltarsMenu", logger = logger) {
            val module = godMenus ?: GodMenuModule(this).also { godMenus = it }
            module.bind()
        }
    }

    private var cleanupTask: BukkitTask? = null

    private fun startCleanupTask() {
        cleanupTask?.cancel()
        cleanupTask = object : BukkitRunnable() {
            override fun run() {
                try {
                    BlockInteractionTracker.getInstance().cleanupOldInteractions()
                    EntityKillTracker.getInstance().cleanupOldKills()
                    logger.info("Trackers cleanup completed successfully.")
                } catch (e: Exception) {
                    logger.warning("Failed to run trackers cleanup: " + e.message)
                }
            }
        }.runTaskTimer(this, 12000L, 72000L)
    }

    fun reloadPlugin() {
        configManager.reload()
        localizationManager.loadLanguages()
        godMenus?.shutdown()
        storage?.beforeReload()
        AcoreModule.reloadModules(this) {
            server.scheduler.cancelTasks(this)
        }

        if (DependencyHandler.isPluginEnabled("MythicMobs")) bindMythicModules()
        startCleanupTask()
        localizationManager.sendConsole("reload")
    }

    private fun checkOptionalDependencies() {
        val softDeps = listOf("LuckPerms", "ConditionalEvents", "MythicMobs", "PacketEvents", "PlaceholderAPI")
        for (dep in softDeps) {
            if (DependencyHandler.isPluginEnabled(dep)) {
                logger.info("Optional dependency '$dep' found and enabled.")
            } else {
                logger.info("Optional dependency '$dep' not found. Related features will be safely disabled.")
            }
        }
    }

    override fun onDisable() {
        cleanupTask?.cancel()
        cleanupTask = null
        godMenus?.shutdown()
        storage?.shutdown()
        AcoreModule.disableAll(this)
        streakManager.shutdown()
        referralManager.shutdown()
        databaseManager.close()
        if (::localizationManager.isInitialized) {
            localizationManager.sendConsole("disable-success")
            localizationManager.unregisterTranslator()
        } else {
            logger.info("Acore plugin has been disabled")
        }
    }
}
