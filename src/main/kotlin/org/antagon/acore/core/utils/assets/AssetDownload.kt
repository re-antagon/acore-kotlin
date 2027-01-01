package org.antagon.acore.core.utils.assets

import org.bukkit.plugin.Plugin
import java.io.IOException
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.util.logging.Level

internal object AssetDownload {
    private val base = URI.create("https://raw.githubusercontent.com/re-antagon/acore-kotlin/master/assets/")

    fun install(
        plugin: Plugin,
        source: String,
        root: Path,
        files: List<String>,
        onReady: () -> Unit
    ): Installation {
        val installation = Installation(plugin, source, root, files, onReady)
        installation.start()
        return installation
    }

    fun fetch(source: String, root: Path, missing: List<String>, logger: java.util.logging.Logger): Boolean {
        var failures = 0
        HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build().use { client ->
            for (file in missing) {
                if (Thread.interrupted()) throw InterruptedException()
                val url = base.resolve("$source/$file")
                try {
                    val request = HttpRequest.newBuilder(url).timeout(Duration.ofSeconds(15)).build()
                    val response = client.send(request, HttpResponse.BodyHandlers.ofByteArray())
                    val status = response.statusCode()
                    if (status != 200) {
                        val reason = when (status) {
                            403 -> "access denied"
                            404 -> "file missing from repository"
                            429 -> "rate limited"
                            in 500..599 -> "GitHub server error"
                            else -> "unexpected response"
                        }
                        val detail = response.body().decodeToString().take(160).replace('\n', ' ').replace('\r', ' ')
                        throw IOException("HTTP $status ($reason) $detail")
                    }
                    if (response.body().isEmpty()) throw IOException("empty response")
                    save(root.resolve(file), response.body())
                } catch (e: IOException) {
                    logger.warning("Cannot download $url: ${e.message}")
                    failures++
                }
            }
        }
        if (failures > 0) logger.warning("Asset download incomplete ($failures failures). Retry with /acore reload.")
        return failures == 0
    }

    private fun save(target: Path, bytes: ByteArray) {
        Files.createDirectories(target.parent)
        val temp = Files.createTempFile(target.parent, ".acore-", ".tmp")
        try {
            Files.write(temp, bytes)
            Files.move(temp, target)
        } catch (e: FileAlreadyExistsException) {
            if (!Files.isRegularFile(target)) throw e
        } finally {
            Files.deleteIfExists(temp)
        }
    }

    internal class Installation internal constructor(
        private val plugin: Plugin,
        private val source: String,
        private val root: Path,
        private val files: List<String>,
        private val onReady: () -> Unit
    ) {
        @Volatile private var active = true
        @Volatile private var worker: Thread? = null

        internal fun start() {
            val missing = files.distinct().filterNot { Files.isRegularFile(root.resolve(it)) }
            if (missing.isEmpty()) {
                complete()
                return
            }
            val current = Thread.ofVirtual().unstarted {
                try {
                    if (!fetch(source, root, missing, plugin.logger) || Thread.currentThread().isInterrupted) return@unstarted
                    plugin.server.scheduler.runTask(plugin, Runnable { complete() })
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                } catch (e: Exception) {
                    if (active) plugin.logger.log(Level.WARNING, "Cannot prepare assets from $source", e)
                }
            }
            worker = current
            current.start()
        }

        private fun complete() {
            if (!active || !plugin.isEnabled) return
            try {
                onReady()
            } catch (e: Exception) {
                plugin.logger.log(Level.WARNING, "Cannot install assets from $source", e)
            } catch (e: LinkageError) {
                plugin.logger.log(Level.WARNING, "Incompatible plugin API while installing assets from $source", e)
            }
        }

        fun close() {
            active = false
            worker?.interrupt()
            worker = null
        }
    }
}
