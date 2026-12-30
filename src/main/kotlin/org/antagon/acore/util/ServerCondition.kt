package org.antagon.acore.util

import org.bukkit.Bukkit
import org.bukkit.plugin.Plugin
import java.util.concurrent.Callable
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.logging.Level

/** Mythic can ask for a synchronous answer from a worker thread. */
internal fun Plugin.checkOnServerThread(name: String, evaluate: () -> Boolean): Boolean {
    if (Bukkit.isPrimaryThread()) return evaluate()
    var task: Future<Boolean>? = null
    return try {
        task = server.scheduler.callSyncMethod(this, Callable { evaluate() })
        task.get(200, TimeUnit.MILLISECONDS)
    } catch (e: Exception) {
        task?.cancel(false)
        if (e is InterruptedException) Thread.currentThread().interrupt()
        logger.log(Level.WARNING, "Cannot evaluate $name on the server thread", e)
        false
    }
}
