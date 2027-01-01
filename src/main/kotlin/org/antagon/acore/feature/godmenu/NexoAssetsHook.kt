package org.antagon.acore.feature.godmenu

import com.nexomc.nexo.NexoPlugin
import com.nexomc.nexo.api.events.resourcepack.NexoPrePackGenerateEvent
import com.nexomc.nexo.glyphs.Glyph
import org.bukkit.configuration.file.YamlConfiguration
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.plugin.Plugin
import java.nio.file.Path

internal class NexoAssetsHook(plugin: Plugin, root: Path, glyphFile: String) : Listener {
    private val nexo = plugin as NexoPlugin
    private val pack = root.resolve("pack").toFile()
    private val definitions = YamlConfiguration().apply { load(root.resolve(glyphFile).toFile()) }

    init {
        registerMissing()
    }

    private fun registerMissing() {
        val fonts = nexo.fontManager()
        for (id in definitions.getKeys(false)) {
            if (fonts.glyphFromID(id) != null) continue
            val section = requireNotNull(definitions.getConfigurationSection(id))
            fonts.registerGlyph(Glyph(section))
        }
    }

    @EventHandler
    fun beforePackGenerate(event: NexoPrePackGenerateEvent) {
        // A Nexo reload can rebuild the font registry.
        registerMissing()
        event.addResourcePack(pack)
    }
}
