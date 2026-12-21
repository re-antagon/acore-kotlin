package org.antagon.acore.feature.mobstorage

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.sql.SQLException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.logging.Logger

internal enum class StorageState { LOADING, OPEN, SAVING, CLOSED, RECOVERY }

internal class StorageSession(val key: StorageKey) {
    @Volatile var state = StorageState.LOADING
        private set
    @Volatile var revision = -1L
    @Volatile var pending: ByteArray? = null

    fun opened() {
        check(state == StorageState.LOADING)
        state = StorageState.OPEN
    }

    fun beginSaving(): Boolean {
        if (state != StorageState.OPEN && state != StorageState.LOADING) return false
        state = StorageState.SAVING
        pending = null
        return true
    }

    fun complete(success: Boolean) {
        state = if (success) StorageState.CLOSED else StorageState.RECOVERY
    }
}

/**
 * The server thread owns state transitions. A single worker owns revisions and SQLite
 * Shutdown waits only for that worker, including releases queued behind unfinished loads
 */
internal class StorageQueue(
    private val dao: MobStorageDao,
    private val recovery: File,
    private val logger: Logger
) {
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "acore-storage").apply { isDaemon = true } }
    private val callbacks = ConcurrentLinkedQueue<() -> Unit>()
    private val unsaved = ConcurrentHashMap<StorageSession, ByteArray>()

    fun poll() {
        while (true) (callbacks.poll() ?: break).invoke()
    }

    private fun reserve(session: StorageSession): StorageRecord {
        if (File(recovery, session.key.uuid.toString()).exists()) {
            throw StorageConflict("local recovery snapshot exists")
        }
        return dao.reserve(session.key).also { session.revision = it.revision }
    }

    fun load(session: StorageSession, result: (Result<StorageRecord>) -> Unit) {
        worker.execute {
            if (session.state != StorageState.LOADING) return@execute
            val record = runCatching { reserve(session) }
            callbacks.add { if (session.state == StorageState.LOADING) result(record) }
        }
    }

    fun checkpoint(session: StorageSession, snapshot: ByteArray, onFailure: () -> Unit) {
        session.pending = snapshot
        worker.execute {
            if (session.pending !== snapshot || session.state != StorageState.OPEN) return@execute
            try {
                save(session, snapshot, false)
            } catch (e: Exception) {
                logFailure(session, "checkpoint", e)
                callbacks.add { if (session.state == StorageState.OPEN) onFailure() }
            }
        }
    }

    fun finish(session: StorageSession, final: ByteArray?, done: (Boolean) -> Unit) {
        if (!session.beginSaving()) return
        if (final != null) unsaved[session] = final
        worker.execute {
            val success = try {
                if (final == null) {
                    if (session.revision >= 0) dao.release(session.key, session.revision)
                } else {
                    try {
                        save(session, final, true)
                    } catch (e: SQLException) {
                        logFailure(session, "final write, retrying", e)
                        save(session, final, true)
                    }
                    unsaved.remove(session)
                }
                true
            } catch (e: Exception) {
                logFailure(session, "close, manual recovery required", e)
                if (final != null) backup(session, final)
                false
            }
            callbacks.add {
                session.complete(success)
                done(success)
            }
        }
    }

    /**
     * Queued behind the last viewer's save, even when death and closing occur in the same tick
     * The reservation stays on disk until the server has spawned every stack. On an interrupted
     * or partial drop the administrator must reconcile it, replaying the whole chest could duplicate items
     */
    fun drop(uuid: UUID, spawn: (StorageRecord) -> Unit) {
        val session = StorageSession(StorageKey(uuid))
        worker.execute {
            val record = try {
                reserve(session)
            } catch (e: Exception) {
                logFailure(session, "cannot reserve death drops", e)
                return@execute
            }
            callbacks.add {
                try {
                    spawn(record)
                    worker.execute {
                        try {
                            dao.confirmDrop(session.key, record.revision)
                        } catch (e: Exception) {
                            logFailure(session, "items dropped but reservation not removed", e)
                        }
                    }
                } catch (e: Exception) {
                    logFailure(session, "death drops incomplete, check before restoring", e)
                }
            }
        }
    }

    private fun save(session: StorageSession, snapshot: ByteArray, final: Boolean) {
        dao.save(session.key, session.revision, snapshot, final)
        session.revision++
    }

    private fun backup(session: StorageSession, snapshot: ByteArray) {
        val key = session.key
        try {
            val folder = File(recovery, key.uuid.toString())
            Files.createDirectories(folder.toPath())
            val name = "v${SlotFormat.VERSION}_${session.revision}_${key.token}.bin"
            val path = File(folder, name).toPath()
            val temp = Files.createTempFile(folder.toPath(), "snapshot-", ".part")
            Files.write(temp, snapshot)
            Files.move(temp, path, StandardCopyOption.ATOMIC_MOVE)
            logger.severe("Mob storage recovery snapshot saved to $path")
        } catch (e: Exception) {
            logFailure(session, "recovery file", e)
        }
    }

    private fun logFailure(session: StorageSession, action: String, e: Exception) {
        logger.severe("Mob storage $action uuid=${session.key.uuid} revision=${session.revision} " +
            "session=${session.key.token} ${e.message}")
    }

    fun shutdown() {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        val finished = try {
            // Finish reservations, deliver any pending death drops here on the server thread,
            // then drain their confirmations before the shared database closes
            worker.submit {}.get(10, TimeUnit.SECONDS)
            poll()
            worker.shutdown()
            worker.awaitTermination(deadline - System.nanoTime(), TimeUnit.NANOSECONDS)
        } catch (_: TimeoutException) {
            false
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            false
        }
        if (!finished) {
            dao.expired = true
            worker.shutdownNow()
            logger.severe("Mob storage shutdown timed out. Check outstanding active_session values.")
            unsaved.forEach { (session, snapshot) -> backup(session, snapshot) }
        }
    }
}