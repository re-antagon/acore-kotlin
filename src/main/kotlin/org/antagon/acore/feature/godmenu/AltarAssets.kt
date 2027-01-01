package org.antagon.acore.feature.godmenu

import org.antagon.acore.Acore
import org.bukkit.configuration.ConfigurationSection
import org.bukkit.event.HandlerList
import org.bukkit.event.Listener
import java.nio.file.Files
import java.util.logging.Level

internal class AltarAssets(private val plugin: Acore) {
    companion object {
        const val GLYPHS = "glyphs/god_altars/god_altars.yml"
        // Scaled visible bitmap width plus one pixel of spacing.
        val menuAdvances = mapOf(
            "mater_menu" to 207, "mater_menu_overlay" to 189, "bellum_menu" to 207, "cosm_menu" to 251,
            "distorta_menu" to 250, "finis_menu" to 217, "fungus_menu" to 244,
            "infinitum_menu" to 234
        )
    }

    private val root = plugin.dataFolder.toPath().resolve("god-altars")
    private val files = listOf(GLYPHS) + (listOf(
        "font/god_total.json", "items/confirm.json",
        "textures/font/god_total.png", "textures/font/lmb.png", "textures/font/signs.png"
    ) + menuAdvances.keys.map { "textures/menu/$it.png" }).map { "pack/assets/god_altars/$it" }

    private var hook: Listener? = null
    private var mythicWorker: Thread? = null
    private var worker: Thread? = null

    fun bind(config: ConfigurationSection) {
        if (!config.getBoolean("install-assets", true)) return
        val manager = plugin.server.pluginManager
        manager.getPlugin("MythicMobs")?.takeIf { it.isEnabled }?.let {
            installMythic(it.dataFolder.toPath().resolve("packs/god_altars"))
        }
        val nexo = manager.getPlugin("Nexo")?.takeIf { it.isEnabled } ?: return
        val missing = files.filterNot { Files.isRegularFile(root.resolve(it)) }

        fun attach() {
            try {
                val listener = NexoAssetsHook(nexo, root)
                manager.registerEvents(listener, plugin)
                hook = listener
            } catch (e: Exception) {
                plugin.logger.log(Level.WARNING, "Cannot load altar pack from $root", e)
            } catch (e: LinkageError) {
                plugin.logger.log(Level.WARNING, "Incompatible Nexo API", e)
            }
        }

        if (missing.isEmpty()) return attach()
        val scheduler = plugin.server.scheduler
        val logger = plugin.logger
        worker = Thread.ofVirtual().unstarted {
            val current = Thread.currentThread()
            try {
                val legacy = root.resolve("glyphs.yml")
                if (GLYPHS in missing && Files.isRegularFile(legacy)) {
                    val target = root.resolve(GLYPHS)
                    Files.createDirectories(target.parent)
                    Files.copy(legacy, target)
                }
                val needed = missing.filterNot { Files.isRegularFile(root.resolve(it)) }
                if (!AssetDownload.fetch("Nexo", root, needed, logger) || current.isInterrupted) return@unstarted
                scheduler.runTask(plugin, Runnable {
                    if (worker !== current || !nexo.isEnabled) return@Runnable
                    attach()
                    if (hook != null) logger.info("Altar assets ready. Regenerate the Nexo pack.")
                })
            } catch (_: InterruptedException) {
                current.interrupt()
            } catch (e: Exception) {
                if (!current.isInterrupted) logger.log(Level.WARNING, "Cannot prepare altar assets", e)
            }
        }.also { it.start() }
    }

    private fun installMythic(folder: java.nio.file.Path) {
        val missing = listOf(
            "assets/modelengine/bellum_temple_relic.bbmodel",
            "assets/modelengine/distorta_altar.bbmodel",
            "assets/modelengine/end_globe.bbmodel",
            "assets/modelengine/ending_altar.bbmodel",
            "assets/modelengine/fungus-altar.bbmodel",
            "assets/modelengine/infinitum_altar.bbmodel",
            "assets/modelengine/mater_temple_relic.bbmodel",
            "items/openGodMenu.yml",
            "mobs/god_altars.yml",
            "packinfo.yml",
            "skills/infinitum_altar_steam.yml"
        ).filterNot { Files.isRegularFile(folder.resolve(it)) }
        if (missing.isEmpty()) return
        val logger = plugin.logger
        mythicWorker = Thread.startVirtualThread {
            try {
                if (AssetDownload.fetch("MythicMobs/packs/god_altars", folder, missing, logger)) {
                    logger.info("Altar pack installed in $folder. Reload MythicMobs and regenerate the ModelEngine pack.")
                }
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            } catch (e: Exception) {
                logger.log(Level.WARNING, "Cannot prepare MythicMobs altar pack", e)
            }
        }
    }

    fun close() {
        mythicWorker?.interrupt()
        mythicWorker = null
        worker?.interrupt()
        worker = null
        hook?.let { HandlerList.unregisterAll(it) }
        hook = null
    }
}
