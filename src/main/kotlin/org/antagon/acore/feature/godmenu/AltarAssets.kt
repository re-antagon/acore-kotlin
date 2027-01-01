package org.antagon.acore.feature.godmenu

import org.antagon.acore.Acore
import org.bukkit.configuration.ConfigurationSection
import org.bukkit.event.HandlerList
import org.bukkit.event.Listener
import java.nio.file.Files
import java.util.logging.Level

internal class AltarAssets(private val plugin: Acore) {
    companion object {
        // Scaled visible bitmap width plus one pixel of spacing.
        val menuAdvances = mapOf(
            "mater_menu" to 166, "bellum_menu" to 207, "cosm_menu" to 251,
            "distorta_menu" to 250, "finis_menu" to 217, "fungus_menu" to 244,
            "infinitum_menu" to 234
        )
    }

    private val root = plugin.dataFolder.toPath().resolve("god-altars")
    private val files = listOf("glyphs.yml") + (listOf(
        "font/god_total.json", "items/confirm.json",
        "textures/font/god_total.png", "textures/font/lmb.png", "textures/font/signs.png"
    ) + menuAdvances.keys.map { "textures/menu/$it.png" }).map { "pack/assets/god_altars/$it" }

    private var hook: Listener? = null
    private var worker: Thread? = null

    fun bind(config: ConfigurationSection) {
        if (!config.getBoolean("install-assets", true)) return
        val manager = plugin.server.pluginManager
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
                if (!AssetDownload.fetch(root, missing, logger) || current.isInterrupted) return@unstarted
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

    fun close() {
        worker?.interrupt()
        worker = null
        hook?.let { HandlerList.unregisterAll(it) }
        hook = null
    }
}
