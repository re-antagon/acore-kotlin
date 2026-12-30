package org.antagon.acore.feature.godmenu

import java.io.IOException
import java.io.InputStream
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.Path

internal object AltarAssets {
    private const val ASSETS = "pack/external_packs/god_altars/assets/god_altars/"
    private val files = listOf(
        "glyphs/god_altars/controls.yml",
        "glyphs/god_altars/mater.yml",
        "items/god_altars/empty.yml",
        "${ASSETS}font/god_total.json",
        "${ASSETS}items/confirm.json",
        "${ASSETS}textures/font/god_total.png",
        "${ASSETS}textures/font/lmb.png",
        "${ASSETS}textures/font/signs.png",
        "${ASSETS}textures/menu/mater/mater_menu.png",
        "${ASSETS}textures/menu/mater/mater_menu_crown.png"
    )

    fun installMissing(root: Path, resource: (String) -> InputStream?): Int {
        var installed = 0
        for (file in files) {
            val target = root.resolve(file)
            if (Files.exists(target)) continue
            Files.createDirectories(target.parent)
            val input = resource("nexo/$file") ?: throw IOException("Missing bundled resource nexo/$file")
            try {
                input.use { Files.copy(it, target) }
                installed++
            } catch (e: FileAlreadyExistsException) {
                // Another installer may have created the file since the initial check.
                if (!Files.exists(target)) throw e
            }
        }
        return installed
    }
}
