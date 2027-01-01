package org.antagon.acore.feature.duel

import com.sk89q.worldedit.bukkit.BukkitAdapter
import com.sk89q.worldedit.math.BlockVector3
import com.sk89q.worldguard.WorldGuard
import com.sk89q.worldguard.bukkit.event.block.BreakBlockEvent
import com.sk89q.worldguard.bukkit.event.block.PlaceBlockEvent
import org.bukkit.World
import org.bukkit.block.Block
import org.bukkit.event.Event
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.block.BlockBreakEvent
import org.bukkit.event.block.BlockPlaceEvent
import org.bukkit.event.player.PlayerInteractEvent
import org.bukkit.util.BoundingBox

internal class WorldGuardArenas(private val combat: Combat) : Listener {
    private fun manager(world: World) = WorldGuard.getInstance().platform.regionContainer.get(BukkitAdapter.adapt(world))


    fun find(world: World, id: String): ArenaRegion? {
        val region = manager(world)?.getRegion(id) ?: return null
        if (region.id == "__global__") return null
        val min = region.minimumPoint
        val max = region.maximumPoint
        val bounds = BoundingBox(min.x().toDouble(), min.y().coerceAtLeast(world.minHeight).toDouble(), min.z().toDouble(),
            max.x() + 1.0, (max.y().toLong() + 1).coerceAtMost(world.maxHeight.toLong()).toDouble(), max.z() + 1.0)
        return ArenaRegion(region.id, world, bounds, region::contains)
    }

    // Only authorize the arena's own WorldGuard block checks. No global bypass,
    // persisted membership changes or uncancelling another plugin's Bukkit event.
    private fun allowed(event: Event?, blocks: List<Block>): Boolean {
        val player = when (event) {
            is BlockPlaceEvent -> event.player
            is BlockBreakEvent -> event.player
            is PlayerInteractEvent -> event.player
            else -> return false
        }
        val region = combat.buildRegion(player) ?: return false
        val manager = manager(region.world) ?: return false
        val live = manager.getRegion(region.id) ?: return false
        return blocks.isNotEmpty() && blocks.all { b ->
            region.inside(b.location) && live.contains(b.x, b.y, b.z) &&
                manager.getApplicableRegions(BlockVector3.at(b.x, b.y, b.z)).none {
                    it.id != region.id && it.priority >= live.priority
                }
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    fun place(e: PlaceBlockEvent) {
        if (allowed(e.originalEvent, e.blocks)) e.setAllowed(true)
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    fun breakBlock(e: BreakBlockEvent) {
        if (allowed(e.originalEvent, e.blocks)) e.setAllowed(true)
    }
}
