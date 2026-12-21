package org.antagon.acore.core

import org.bukkit.plugin.java.JavaPlugin
import java.io.File
import java.sql.Connection
import java.sql.DriverManager
import java.sql.SQLException
import java.util.Properties
import java.util.concurrent.locks.ReentrantLock
import java.util.logging.Logger
import kotlin.concurrent.withLock

class DatabaseManager internal constructor(private val dataFolder: File, private val logger: Logger) {
    constructor(plugin: JavaPlugin) : this(plugin.dataFolder, plugin.logger)

    private val dbFile = File(dataFolder, "data.db")
    private var connection: Connection? = null
    private val lock = ReentrantLock()

    fun initialize() {
        if (!dataFolder.exists()) {
            dataFolder.mkdirs()
        }

        try {
            Class.forName("org.sqlite.JDBC")
            val url = "jdbc:sqlite:${dbFile.absolutePath}"

            val properties = Properties().apply {
                setProperty("busy_timeout", "5000")
            }

            connection = DriverManager.getConnection(url, properties)

            // Configure essential performance & safety pragmas
            connection?.createStatement()?.use { stmt ->
                stmt.execute("PRAGMA busy_timeout = 5000;")
                stmt.execute("PRAGMA foreign_keys = ON;")
                stmt.execute("PRAGMA temp_store = MEMORY;")
                stmt.execute("PRAGMA synchronous = NORMAL;")
            }

            logger.info("SQLite database (data.db) connection established successfully.")

            runMigrations()
        } catch (e: Exception) {
            logger.severe("Failed to initialize SQLite database: ${e.message}")
            throw RuntimeException("Database initialization failure", e)
        }
    }

    private fun runMigrations() {
        execute { conn ->
            val currentVersion = conn.createStatement().use { stmt ->
                stmt.executeQuery("PRAGMA user_version;").use { rs ->
                    if (rs.next()) rs.getInt(1) else 0
                }
            }

            if (currentVersion < 1) {
                val prevAutoCommit = conn.autoCommit
                conn.autoCommit = false
                try {
                    conn.createStatement().use { stmt ->
                        stmt.executeUpdate(
                            """
                            CREATE TABLE IF NOT EXISTS player_streaks (
                                uuid VARCHAR(36) PRIMARY KEY NOT NULL,
                                current_streak INTEGER NOT NULL DEFAULT 0,
                                highest_streak INTEGER NOT NULL DEFAULT 0,
                                total_logins INTEGER NOT NULL DEFAULT 0,
                                last_login_date TEXT,
                                streak_freezes INTEGER NOT NULL DEFAULT 0
                            );
                            """.trimIndent()
                        )
                        stmt.executeUpdate("PRAGMA user_version = 1;")
                    }
                    conn.commit()
                    logger.info("Applied database migration v1 (player_streaks table).")
                } catch (e: Exception) {
                    conn.rollback()
                    throw e
                } finally {
                    conn.autoCommit = prevAutoCommit
                }
            }

            if (currentVersion < 2) {
                val prevAutoCommit = conn.autoCommit
                conn.autoCommit = false
                try {
                    conn.createStatement().use { stmt ->
                        stmt.executeUpdate(
                            """
                            CREATE TABLE IF NOT EXISTS player_referrals (
                                referral_uuid VARCHAR(36) PRIMARY KEY NOT NULL,
                                inviter_uuid VARCHAR(36) NOT NULL,
                                start_time BIGINT NOT NULL DEFAULT 0,
                                rewarded INTEGER NOT NULL DEFAULT 0,
                                created_at TEXT DEFAULT CURRENT_TIMESTAMP
                            );
                            """.trimIndent()
                        )
                        stmt.executeUpdate(
                            """
                            CREATE INDEX IF NOT EXISTS idx_referrals_inviter ON player_referrals(inviter_uuid);
                            """.trimIndent()
                        )
                        stmt.executeUpdate("PRAGMA user_version = 2;")
                    }
                    conn.commit()
                    logger.info("Applied database migration v2 (player_referrals table).")
                } catch (e: Exception) {
                    conn.rollback()
                    throw e
                } finally {
                    conn.autoCommit = prevAutoCommit
                }
            }

            if (currentVersion < 3) {
                val prevAutoCommit = conn.autoCommit
                conn.autoCommit = false
                try {
                    conn.createStatement().use { stmt ->
                        stmt.executeUpdate(
                            """
                            CREATE TABLE IF NOT EXISTS pending_offline_teleports (
                                uuid VARCHAR(36) PRIMARY KEY NOT NULL,
                                world VARCHAR(64) NOT NULL,
                                x DOUBLE NOT NULL,
                                y DOUBLE NOT NULL,
                                z DOUBLE NOT NULL,
                                yaw FLOAT NOT NULL,
                                pitch FLOAT NOT NULL,
                                created_at BIGINT NOT NULL
                            );
                            """.trimIndent()
                        )
                        stmt.executeUpdate("PRAGMA user_version = 3;")
                    }
                    conn.commit()
                    logger.info("Applied database migration v3 (pending_offline_teleports table).")
                } catch (e: Exception) {
                    conn.rollback()
                    throw e
                } finally {
                    conn.autoCommit = prevAutoCommit
                }
            }
            if (currentVersion < 4) {
                transaction {
                    it.createStatement().use { stmt ->
                        stmt.executeUpdate(
                            """
                            CREATE TABLE IF NOT EXISTS personal_storage (
                                uuid TEXT PRIMARY KEY NOT NULL,
                                revision INTEGER NOT NULL DEFAULT 0,
                                format_version INTEGER NOT NULL,
                                slots BLOB NOT NULL,
                                active_session TEXT,
                                last_change_id TEXT,
                                updated_at INTEGER NOT NULL
                            )
                            """.trimIndent()
                        )
                        stmt.executeUpdate("PRAGMA user_version = 4")
                    }
                }
                logger.info("Applied database migration v4 (personal_storage table).")
            }
            if (currentVersion < 5) {
                // Player UUIDs from v4 must never grant access to items through a public chest
                transaction { connection ->
                    connection.createStatement().use { stmt ->
                        stmt.executeUpdate(
                            """
                            CREATE TABLE IF NOT EXISTS mob_storage (
                                uuid TEXT PRIMARY KEY NOT NULL,
                                revision INTEGER NOT NULL DEFAULT 0,
                                format_version INTEGER NOT NULL,
                                slots BLOB NOT NULL,
                                active_session TEXT,
                                updated_at INTEGER NOT NULL
                            )
                            """.trimIndent()
                        )
                        stmt.executeUpdate("PRAGMA user_version = 5")
                    }
                }
                logger.info("Applied database migration v5 (mob_storage table).")
            }
        }
    }

    internal fun <T> transaction(block: (Connection) -> T): T = execute { conn ->
        check(conn.autoCommit) { "Nested SQLite transaction" }
        conn.autoCommit = false
        try {
            val value = block(conn)
            conn.commit()
            value
        } catch (failure: Throwable) {
            conn.rollback()
            throw failure
        } finally {
            conn.autoCommit = true
        }
    }

    /**
     * Executes an operation safely using the synchronized SQLite connection.
     */
    fun <T> execute(block: (Connection) -> T): T {
        return lock.withLock {
            val conn = connection ?: throw IllegalStateException("Database connection is not open.")
            if (conn.isClosed) {
                throw IllegalStateException("Database connection was closed.")
            }
            block(conn)
        }
    }

    fun close() {
        lock.withLock {
            try {
                connection?.let { conn ->
                    if (!conn.isClosed) {
                        conn.close()
                    }
                }
                logger.info("SQLite database connection closed cleanly.")
            } catch (e: SQLException) {
                logger.severe("Error while closing SQLite database: ${e.message}")
            } finally {
                connection = null
            }
        }
    }
}
