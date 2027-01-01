package org.antagon.acore.feature.duel

import com.nexomc.nexo.api.NexoItems
import org.antagon.acore.core.utils.assets.AssetDownload
import org.bukkit.configuration.file.YamlConfiguration
import org.antagon.acore.feature.godmenu.NexoAssetsHook
import io.lumine.mythic.bukkit.MythicBukkit
import org.antagon.acore.Acore
import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.entity.Entity
import org.bukkit.event.HandlerList
import org.bukkit.event.Listener

internal fun hasBlocker(id: String) = Bukkit.getPluginManager().isPluginEnabled("MythicMobs") &&
    runCatching { MythicBukkit.inst().apiHelper.getMythicMob(id) != null }.getOrDefault(false)

internal fun spawnBlocker(id: String, center: Location): Entity? =
    MythicBukkit.inst().apiHelper.spawnMythicMob(id, center)?.apply {
        isInvulnerable = true
        isPersistent = false
        setGravity(false)
        (this as? org.bukkit.entity.LivingEntity)?.setAI(false)
    }

internal class DuelAssets(private val plugin: Acore) {
    private val root = plugin.dataFolder.toPath().resolve("duels")
    private val glyphs = "glyphs/acore/duels.yml"
    private val items = "items/acore/duels.yml"
    private val files = listOf(glyphs, items) + listOf(
        "gui/duel_menu", "gui/ready", "gui/waiting", "item/duel_yes", "item/duel_no", "item/duel_info"
    ).map { "pack/assets/acore/textures/$it.png" }

    private var installation: AssetDownload.Installation? = null
    private var hook: Listener? = null

    fun bind(enabled: Boolean, onReady: () -> Unit) {
        if (!enabled) return
        val nexo = Bukkit.getPluginManager().getPlugin("Nexo")?.takeIf { it.isEnabled } ?: return
        installation = AssetDownload.install(plugin, "Nexo", root, files) {
            if (!nexo.isEnabled) return@install
            val definitions = YamlConfiguration().apply { load(this@DuelAssets.root.resolve(items).toFile()) }
            for (id in definitions.getKeys(false)) {
                NexoItems.registerExternalItem(plugin, requireNotNull(definitions.getConfigurationSection(id)), null, null)
            }
            hook = NexoAssetsHook(nexo, root, glyphs).also { Bukkit.getPluginManager().registerEvents(it, plugin) }
            onReady()
            plugin.logger.info("Duel assets ready. Regenerate the Nexo pack.")
        }
    }

    fun close() {
        installation?.close()
        installation = null
        hook?.let { HandlerList.unregisterAll(it) }
        hook = null
    }
}

// A summon can itself be the parent of another summoned mob.
internal fun summonOwner(entity: Entity): org.bukkit.entity.Player? {
    if (!Bukkit.getPluginManager().isPluginEnabled("MythicMobs")) return null
    val api = MythicBukkit.inst().apiHelper
    val pending = ArrayDeque<Entity>()
    val visited = mutableSetOf<java.util.UUID>()
    pending.add(entity)
    while (pending.isNotEmpty()) {
        val current = pending.removeFirst()
        if (!visited.add(current.uniqueId)) continue
        val mob = api.getMythicMobInstance(current) ?: continue
        // MythicMobs stores owner and parent as direct UUID references. A parent may
        // itself be another MythicMob, so follow both links and stop on cycles.
        val parents = listOf(mob.ownerUUID.orElse(null), mob.parentUUID.orElse(null)).filterNotNull().distinct()
        for (id in parents) {
            Bukkit.getPlayer(id)?.let { return it }
            Bukkit.getEntity(id)?.let(pending::addLast)
        }
    }
    return null
}
