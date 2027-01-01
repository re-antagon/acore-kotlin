package org.antagon.acore.feature.godmenu

import java.io.IOException
import java.io.InputStream
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.Path

internal object AltarAssets {
    private const val ASSETS = "pack/external_packs/god_altars/assets/god_altars/"
    // Scaled visible bitmap width plus one pixel of spacing.
    val menuAdvances = mapOf(
        "mater_menu" to 166, "bellum_menu" to 207, "cosm_menu" to 251,
        "distorta_menu" to 250, "finis_menu" to 217, "fungus_menu" to 244,
        "infinitum_menu" to 234
    )

    private val files = listOf(
        "glyphs/god_altars/god_altars.yml",
        "items/god_altars/empty.yml",
        "${ASSETS}font/god_total.json",
        "${ASSETS}items/confirm.json",
        "${ASSETS}textures/font/god_total.png",
        "${ASSETS}textures/font/lmb.png",
        "${ASSETS}textures/font/signs.png"
    ) + menuAdvances.keys.map { "${ASSETS}textures/menu/$it.png" }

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
