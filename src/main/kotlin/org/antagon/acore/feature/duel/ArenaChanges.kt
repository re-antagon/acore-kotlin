package org.antagon.acore.feature.duel

import org.antagon.acore.Acore
import org.bukkit.Bukkit
import org.bukkit.Material
import org.bukkit.World
import org.bukkit.block.BlockState
import org.bukkit.block.TileState
import org.bukkit.block.data.Bisected
import org.bukkit.block.data.BlockData
import org.bukkit.block.data.type.Stairs
import org.bukkit.block.data.type.TrapDoor
import org.bukkit.block.data.type.Bed
import java.io.File
import java.util.UUID

/** Write the original block once, before the server commits the edit. Never replay loot. */
internal class ArenaChanges(private val world: World, private val arena: String?) {
    private val file = File(Acore.instance.dataFolder, "duel-rollback/${UUID.randomUUID()}.log")
    private val recorded = mutableSetOf<Triple<Int, Int, Int>>()

    private fun multiBlock(data: BlockData) = data is Bed ||
        (data is Bisected && data !is Stairs && data !is TrapDoor)

    fun record(states: List<BlockState>): Boolean {
        // BlockData cannot recreate a container's contents, sign text, spawner settings, etc.
        if (states.any {
            it is TileState || it.block.state is TileState || it.block.type == Material.TNT ||
                it.block.type.hasGravity() || multiBlock(it.blockData) || multiBlock(it.block.blockData)
        }) return false
        val new = states.filter { Triple(it.x, it.y, it.z) !in recorded }
        if (new.isEmpty()) return true
        return runCatching {
            file.parentFile.mkdirs()
            val lines = buildString {
                if (!file.exists()) appendLine("${world.uid} ${arena.orEmpty()}")
                for (s in new) appendLine("${s.x} ${s.y} ${s.z} ${s.blockData.asString}")
            }
            file.appendText(lines)
            new.forEach { recorded.add(Triple(it.x, it.y, it.z)) }
            true
        }.onFailure { Acore.instance.logger.severe("Cannot journal duel edit: $it") }.getOrDefault(false)
    }

    fun restore(plugin: Acore) {
        if (file.exists()) replay(plugin, file)
    }

    companion object {
        private val locked = mutableSetOf<String>()
        fun pending(name: String) = name in locked

        fun recover(plugin: Acore) {
            locked.clear()
            File(plugin.dataFolder, "duel-rollback").listFiles()?.filter { it.extension == "log" }
                ?.forEach { replay(plugin, it) }
        }

        private fun replay(plugin: Acore, file: File) {
            runCatching {
                val lines = file.readLines()
                val name = lines.first().substringAfter(' ')
                if (name.isNotEmpty()) locked.add(name)
                val world = requireNotNull(Bukkit.getWorld(UUID.fromString(lines.first().substringBefore(' '))))
                for (line in lines.drop(1)) {
                    val (x, y, z, data) = line.split(' ', limit = 4)
                    val block = world.getBlockAt(x.toInt(), y.toInt(), z.toInt())
                    check(block.state !is TileState) { "Unexpected block entity at ${block.location}" }
                    block.setBlockData(Bukkit.createBlockData(data), false)
                }
                check(file.delete())
                locked.remove(name)
            }.onFailure { plugin.logger.severe("Duel rollback failed, retained $file: $it") }
        }
    }
}
