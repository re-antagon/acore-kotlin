package org.antagon.acore.feature.mobstorage

import net.kyori.adventure.text.minimessage.MiniMessage
import org.antagon.acore.Acore
import org.antagon.acore.util.ConfigItem
import org.bukkit.Material
import org.bukkit.entity.LivingEntity
import org.bukkit.entity.Player
import org.bukkit.event.inventory.InventoryAction
import org.bukkit.inventory.Inventory
import org.bukkit.inventory.InventoryHolder
import org.bukkit.inventory.ItemStack
import java.util.UUID
import java.util.logging.Level

internal class MobStorageService(
    private val plugin: Acore,
    private val trigger: (LivingEntity, Player, String) -> Unit
) {
    private inner class Chest(val address: StorageAddress, val settings: StorageSettings) : InventoryHolder {
        val top: Inventory
        val overflow: Boolean
        val blocked: Set<Int>
        init {
            val initial = data.read(address)
            val last = initial.lastSlot()
            overflow = last >= settings.size
            top = plugin.server.createInventory(this, settings.visibleSize(last),
                MiniMessage.miniMessage().deserialize(settings.title))
            val slots = initial.copyOf(top.size)
            blocked = (settings.size until top.size).filterTo(mutableSetOf()) { slots[it] == null }
            if (blocked.isNotEmpty()) {
                val filler = ConfigItem.create(settings.blockedSlotItem) ?: run {
                    if (warnedItem != settings.blockedSlotItem) {
                        plugin.logger.warning("Unknown blockedSlotItem '${settings.blockedSlotItem}', using BARRIER")
                        warnedItem = settings.blockedSlotItem
                    }
                    ItemStack.of(Material.BARRIER)
                }
                // Vanilla shift-click cannot merge into a full, unstackable placeholder.
                filler.amount = 1
                check(filler.editMeta { it.setMaxStackSize(1) }) { "Cannot protect blocked slots" }
                for (slot in blocked) slots[slot] = filler.clone()
            }
            top.contents = slots
        }
        fun contents() = top.contents.copyOf().also { items -> blocked.forEach { items[it] = null } }
        override fun getInventory() = top
        var viewers = 0
        var dirty = false
        var failed = false
    }

    private data class View(val chest: Chest, val mob: LivingEntity?)
    private val data = StorageData(plugin)
    private var warnedItem: String? = null
    private val chests = mutableMapOf<StorageAddress, Chest>()
    private val views = mutableMapOf<Player, View>()
    private val transitioning = mutableSetOf<Player>()
    private val delays = mutableMapOf<Pair<String, UUID?>, Int>()
    var accepting = false

    private fun Array<ItemStack?>.lastSlot() = indexOfLast { it != null && !it.isEmpty }

    fun viewers(mob: LivingEntity?, player: Player?, settings: StorageSettings, byStorage: Boolean): Int {
        if (!byStorage && mob != null) return views.values.count { it.mob === mob }
        val address = data.address(mob, player, settings) ?: return -1
        return chests[address]?.viewers ?: 0
    }

    fun contentsMatch(mob: LivingEntity?, player: Player?, settings: StorageSettings, empty: Boolean): Boolean {
        val address = data.address(mob, player, settings) ?: return false
        val chest = chests[address]
        if (chest?.failed == true) return false
        return try {
            val items = chest?.contents() ?: data.read(address)
            if (empty) items.lastSlot() < 0 else {
                val size = chest?.settings?.size ?: settings.size
                (0 until size).all { items.getOrNull(it)?.isEmpty == false }
            }
        } catch (_: Exception) { false }
    }

    private fun permitted(player: Player, mob: LivingEntity?, settings: StorageSettings): Boolean =
        player.isOnline && !player.isDead && player.hasPermission(PERMISSION) &&
            (settings.id != null || (mob != null && mob.isValid && !mob.isDead && player.world === mob.world &&
                player.location.distanceSquared(mob.location) <= 64.0))

    private fun delayKey(mob: LivingEntity?, player: Player, settings: StorageSettings): Pair<String, UUID?> {
        val source = if (mob != null && (settings.delayScope == DelayScope.MOB || settings.id == null))
            mob.uniqueId.toString() else "${settings.personal}/${settings.id}"
        return source to if (settings.delayScope == DelayScope.PLAYER) player.uniqueId else null
    }

    private fun remaining(mob: LivingEntity?, player: Player, settings: StorageSettings): Int {
        val until = delays[delayKey(mob, player, settings)] ?: return 0
        return until - plugin.server.currentTick
    }

    fun ready(mob: LivingEntity?, player: Player, settings: StorageSettings): Boolean {
        val address = data.address(mob, player, settings) ?: return false
        return accepting && player !in transitioning && player !in views && permitted(player, mob, settings) &&
            chests[address]?.failed != true && remaining(mob, player, settings) <= 0
    }

    fun open(mob: LivingEntity?, player: Player, settings: StorageSettings): Boolean {
        val address = data.address(mob, player, settings) ?: return false
        if (!ready(mob, player, settings)) {
            val wait = remaining(mob, player, settings)
            when {
                !player.hasPermission(PERMISSION) -> message(player, "no-access")
                chests[address]?.failed == true -> message(player, "recovery")
                wait > 0 -> player.sendActionBar(plugin.localizationManager.getComponent(
                    "mob-storage-wait", player, mapOf("ticks" to wait.toString())))
                player !in views -> message(player, "busy")
            }
            return false
        }
        transitioning.add(player)
        try {
            val chest = chests.getOrPut(address) { Chest(address, settings) }
            if (player.openInventory(chest.top)?.topInventory?.holder !== chest ||
                player.openInventory.topInventory.holder !== chest) return false
            if (!accepting || !permitted(player, mob, settings) || chests[address] !== chest) {
                player.closeInventory()
                return false
            }
            views[player] = View(chest, mob)
            chest.viewers++
            if (settings.delayTicks > 0) delays[delayKey(mob, player, settings)] = plugin.server.currentTick + settings.delayTicks
            if (chest.overflow) message(player, "overflow")
            if (mob != null) {
                if (views.values.count { it.mob === mob } == 1) trigger(mob, player, "FIRSTOPEN")
                if (views[player]?.chest === chest) trigger(mob, player, "OPEN")
            }
            return true
        } catch (e: Exception) {
            plugin.logger.log(Level.WARNING, "Cannot open ${address.key}", e)
            message(player, "load-failed")
            return false
        } finally {
            transitioning.remove(player)
        }
    }

    fun close(mob: LivingEntity?, player: Player): Boolean {
        val view = views[player] ?: return false
        if (mob != null && view.mob !== mob) return false
        leave(player)
        return true
    }

    fun leave(player: Player, closed: Inventory? = null) {
        val view = views[player] ?: return
        val chest = view.chest
        if (closed != null && closed.holder !== chest) return
        views.remove(player)
        chest.viewers--
        val added = transitioning.add(player)
        try {
            if (closed == null && player.openInventory.topInventory.holder === chest) player.closeInventory()
            view.mob?.let { mob ->
                trigger(mob, player, "CLOSE")
                if (views.values.none { it.mob === mob }) trigger(mob, player, "LASTCLOSE")
            }
        } finally {
            if (added) transitioning.remove(player)
            save(chest)
            // Other close listeners can still move items before the event returns.
            if (closed != null) chest.dirty = true
        }
    }

    private inline fun allowed(player: Player, top: Inventory, check: (Chest) -> Boolean): Boolean {
        val chest = top.holder as? Chest ?: return true
        val view = views[player] ?: return false
        if (view.chest !== chest || chest.failed || !permitted(player, view.mob, chest.settings) || !check(chest)) return false
        chest.dirty = true
        return true
    }

    fun allowed(player: Player, top: Inventory, slot: Int, action: InventoryAction) = allowed(player, top) { chest ->
        slot !in chest.blocked && chest.settings.allows(top.size, slot, action, chest.overflow)
    }

    fun allowDrag(player: Player, top: Inventory, slots: Set<Int>) = allowed(player, top) { chest ->
        slots.none { it in chest.settings.size until top.size }
    }

    private fun save(chest: Chest) {
        try {
            data.write(chest.address, chest.contents())
            chest.dirty = false
            chest.failed = false
        } catch (e: Exception) {
            if (!chest.failed) {
                plugin.logger.log(Level.SEVERE, "Storage write failed for ${chest.address}", e)
                chest.failed = true
                runCatching { data.markFailed(chest.address) }.onFailure {
                    plugin.logger.log(Level.SEVERE, "Could not lock stale storage ${chest.address}", it)
                }
                views.filterValues { it.chest === chest }.keys.forEach { message(it, "save-failed") }
            }
        }
    }

    fun tick() {
        val now = plugin.server.currentTick
        if (now % 80 == 0) delays.values.removeIf { it - now <= 0 }
        if (chests.isEmpty()) return
        if (now % 5 == 0) views.filter { (player, view) ->
            view.chest.failed || !permitted(player, view.mob, view.chest.settings) ||
                player.openInventory.topInventory.holder !== view.chest
        }.keys.forEach { leave(it) }
        chests.values.removeIf { chest ->
            val due = if (chest.failed) now % 80 == 0 else chest.dirty
            if (due) save(chest)
            !chest.failed && chest.viewers == 0
        }
    }

    fun quit(player: Player) {
        leave(player)
        chests.values.removeIf { chest ->
            if (chest.address.owner !== player) return@removeIf false
            if (chest.dirty || chest.failed) save(chest)
            true
        }
    }

    fun remove(mob: LivingEntity) {
        if (chests.isEmpty()) return
        views.filterValues { it.mob === mob }.keys.forEach { leave(it) }
        chests.remove(data.bagOf(mob))?.let { if (it.dirty || it.failed) save(it) }
    }

    fun death(mob: LivingEntity, drops: MutableList<ItemStack>) {
        val address = data.bagOf(mob)
        val chest = chests[address]
        remove(mob)
        try {
            val items = chest?.contents() ?: data.read(address)
            drops.addAll(items.filterNotNull().filterNot { it.isEmpty })
        } catch (e: Exception) {
            plugin.logger.log(Level.SEVERE, "Cannot drop storage of ${mob.uniqueId}", e)
        }
    }

    private fun message(player: Player, reason: String) {
        if (player.isOnline) plugin.localizationManager.send(player, "mob-storage-$reason")
    }

    fun pause() {
        accepting = false
        views.keys.toList().forEach { leave(it) }
        chests.values.removeIf {
            if (it.dirty || it.failed) save(it)
            !it.failed
        }
    }

    companion object {
        const val PERMISSION = "acore.storage.use"
    }
}
