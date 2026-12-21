package org.antagon.acore.feature.mobstorage

import fr.maxlego08.menu.api.Inventory as Template
import fr.maxlego08.menu.api.InventoryListener
import fr.maxlego08.menu.api.MenuPlugin
import fr.maxlego08.menu.api.engine.BaseInventory
import fr.maxlego08.menu.api.engine.InventoryEngine
import fr.maxlego08.menu.api.event.FastEvent
import fr.maxlego08.menu.api.event.events.PlayerOpenInventoryEvent
import org.antagon.acore.Acore
import org.bukkit.Location
import org.bukkit.configuration.file.YamlConfiguration
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.HandlerList
import org.bukkit.event.Listener
import org.bukkit.event.inventory.InventoryOpenEvent
import org.bukkit.inventory.Inventory
import java.io.File
import java.lang.reflect.Method
import java.util.UUID

// Loaded only after checking the optional zMenu dependency
internal class ZMenuStorageBridge(
    private val plugin: Acore,
    private val settings: StorageSettings
) : InventoryListener, Listener, FastEvent() {
    private val manager = (plugin.server.pluginManager.getPlugin("zMenu") as MenuPlugin).inventoryManager
    private val folder = File(plugin.dataFolder, "mob-storage")
    private val templates = mutableMapOf<Int, Template>()
    private val pending = mutableMapOf<UUID, Request>()
    private var opening: Request? = null
    private var joining: Pair<Player, Inventory>? = null
    private var setOrigin: Method? = null

    private class Request(
        val player: Player,
        val template: Template,
        val size: Int,
        val accept: (Inventory?) -> Boolean
    ) {
        var engine: BaseInventory? = null
    }

    fun register() {
        template(settings.size)
        manager.registerInventoryListener(this)
        manager.registerFastEvent(plugin, this)
        plugin.server.pluginManager.registerEvents(this, plugin)
    }

    private fun template(size: Int) = templates.getOrPut(size) {
        val file = File(folder, "acore-mob-storage-$size.yml")
        YamlConfiguration().apply {
            set("name", settings.title)
            set("size", size)
            createSection("items")
            save(file)
        }
        manager.loadInventory(plugin, file)
    }

    fun open(player: Player, size: Int, accept: (Inventory?) -> Boolean) {
        val request = Request(player, template(size), size, accept)
        pending[player.uniqueId] = request
        // zMenu calls pre-open synchronously but schedules the actual Paper window
        opening = request
        try {
            manager.openInventory(player, request.template)
        } finally {
            opening = null
        }
        if (request.engine == null && pending.remove(player.uniqueId, request)) accept(null)
    }

    fun cancel(uuid: UUID) {
        pending.remove(uuid)
    }

    // All additional viewers open the very same zMenu inventory, so Paper serializes competing clicks
    fun join(player: Player, top: Inventory): Boolean {
        val holder = top.holder as InventoryEngine
        // 1.1.2.1 exposes this on VInventory, but omits it from the BaseInventory API.
        if (setOrigin == null) setOrigin = holder.javaClass.getMethod("setOpenLocation", Location::class.java)
        joining = player to top
        try {
            return player.openInventory(top)?.topInventory === top && player.openInventory.topInventory === top
        } finally {
            joining = null
        }
    }

    // zMenu tracks one opening position per inventory. Use the acting viewer's own position
    // for its normal movement and click checks, even after another viewer has left
    fun restoreOrigin(top: Inventory, origin: Location) {
        setOrigin?.invoke(top.holder, origin)
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    override fun onPlayerOpenInventory(event: PlayerOpenInventoryEvent) {
        if (templates.values.none { it === event.inventory }) return
        val request = opening
        if (request == null || request.player !== event.player || request.template !== event.inventory) {
            event.isCancelled = true
        }
    }

    override fun onInventoryPreOpen(player: Player, inventory: BaseInventory, page: Int, vararg args: Any?) {
        val request = opening ?: return
        if (request.player === player && request.template === args.firstOrNull() && request.engine == null) {
            request.engine = inventory
        }
    }

    fun expects(player: Player, top: Inventory): Boolean {
        if (joining?.first === player && joining?.second === top) return true
        val request = pending[player.uniqueId] ?: return false
        val engine = request.engine ?: return false
        return player === request.player && engine === top.holder
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    fun guard(event: InventoryOpenEvent) {
        val engine = event.inventory.holder as? InventoryEngine ?: return
        // A scheduled open may outlive the template cache that created it during a reload
        val template = engine.menuInventory ?: return
        if (template.plugin !== plugin || template.file.absoluteFile.parentFile != folder.absoluteFile) return
        val player = event.player as? Player
        if (player == null || !expects(player, event.inventory)) event.isCancelled = true
    }

    override fun onInventoryPostOpen(player: Player, inventory: BaseInventory) {
        val request = pending[player.uniqueId] ?: return
        if (inventory !== request.engine || player !== request.player) return
        pending.remove(player.uniqueId)
        val top = inventory.spigotInventory
        val valid = inventory is InventoryEngine && inventory.menuInventory === request.template &&
            top.holder === inventory && player.openInventory.topInventory === top &&
            top.size == request.size && inventory.items.isEmpty() && inventory.playerInventoryItems.isEmpty()
        if (request.accept(if (valid) top else null)) {
            inventory.isDisableClick = false
            inventory.isDisablePlayerInventoryClick = false
        } else if (player.openInventory.topInventory === top) {
            player.closeInventory()
        }
    }

    fun unregister() {
        pending.clear()
        HandlerList.unregisterAll(this)
        manager.unregisterInventoryListener(this)
        manager.unregisterListener(plugin)
        templates.values.forEach { manager.deleteInventory(it) }
        templates.clear()
    }
}