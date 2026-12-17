package org.antagon.acore.commands

import com.mojang.brigadier.arguments.StringArgumentType
import io.papermc.paper.command.brigadier.Commands
import org.antagon.acore.Acore
import org.antagon.acore.feature.vanish.VanishModule
import org.bukkit.command.CommandSender
import org.bukkit.entity.Player

class VanishCommand(private val plugin: Acore) {
    fun register(commands: Commands) {
        commands.register(
            Commands.literal("vanish")
                .requires { it.sender.hasPermission("acore.vanish") }
                .executes { ctx ->
                    val player = ctx.source.sender as? Player
                    if (player == null) {
                        plugin.localizationManager.send(ctx.source.sender, "only-players")
                        return@executes 0
                    }
                    toggle(player, player)
                }
                .then(
                    Commands.argument("player", StringArgumentType.word())
                        .requires { it.sender.hasPermission("acore.vanish.others") }
                        .suggests { ctx, builder ->
                            val viewer = ctx.source.sender as? Player
                            plugin.server.onlinePlayers
                                .filter { viewer == null || viewer.canSee(it) }
                                .filter { it.name.startsWith(builder.remaining, ignoreCase = true) }
                                .forEach { builder.suggest(it.name) }
                            builder.buildFuture()
                        }
                        .executes { ctx ->
                            val name = StringArgumentType.getString(ctx, "player")
                            val target = plugin.server.getPlayerExact(name)
                            if (target == null) {
                                plugin.localizationManager.send(ctx.source.sender, "vanish-missing")
                                return@executes 0
                            }
                            toggle(ctx.source.sender, target)
                        }
                ).build()
        )
    }

    private fun toggle(sender: CommandSender, target: Player): Int {
        val key = if (VanishModule.vanish.toggle(target)) "vanish-on" else "vanish-off"
        val args = mapOf("player" to target.name)
        plugin.localizationManager.send(target, key, args)
        if (sender != target) plugin.localizationManager.send(sender, key, args)
        return 1
    }
}
