package org.antagon.acore.feature.godmenu

import java.io.IOException
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.util.logging.Logger

internal object AssetDownload {
    private val base = URI.create("https://raw.githubusercontent.com/re-antagon/acore-kotlin/master/assets/")

    fun fetch(source: String, root: Path, missing: List<String>, logger: Logger): Boolean {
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
        if (failures > 0) logger.warning("Altar pack incomplete ($failures failures). Retry with /acore reload.")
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
}
