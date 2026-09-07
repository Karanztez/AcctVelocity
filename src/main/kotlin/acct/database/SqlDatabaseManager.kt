package acct.database

import acct.api.PlayerAccount
import acct.AcctVelocity
import acct.DatabaseConfig
import acct.DatabaseType
import com.velocitypowered.api.proxy.Player
import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import java.sql.Connection
import java.util.Optional
import java.util.UUID

class SqlDatabaseManager : DatabaseManager {
    private var dataSource: HikariDataSource? = null

    override fun connect(config: Any): Boolean {
        if (config !is DatabaseConfig) return false

        return try {
            val hikariConfig = HikariConfig()

            when (config.type) {
                DatabaseType.MYSQL -> {
                    hikariConfig.jdbcUrl = "jdbc:mysql://${config.mysql.host}:${config.mysql.port}/${config.mysql.database}?useSSL=${config.mysql.useSSL}&autoReconnect=true"
                    hikariConfig.username = config.mysql.username
                    hikariConfig.password = config.mysql.password
                    hikariConfig.driverClassName = "com.mysql.cj.jdbc.Driver"
                }
                DatabaseType.SQLITE -> {
                    val dbFile = AcctVelocity.plugin.dataDirectory.resolve(config.sqlite.file).toFile()
                    dbFile.parentFile.mkdirs()
                    hikariConfig.jdbcUrl = "jdbc:sqlite:${dbFile.absolutePath}"
                    hikariConfig.driverClassName = "org.sqlite.JDBC"
                }
                else -> return false // Not an SQL type
            }

            hikariConfig.maximumPoolSize = 10
            hikariConfig.minimumIdle = 2
            hikariConfig.idleTimeout = 30000
            hikariConfig.maxLifetime = 1800000
            hikariConfig.connectionTimeout = 10000

            dataSource = HikariDataSource(hikariConfig)
            createTables()
            
            AcctVelocity.plugin.logger.info("[Database] Connected to ${config.type} successfully.")
            true
        } catch (e: Exception) {
            AcctVelocity.plugin.logger.severe("[Database] Failed to connect to SQL database: ${e.message}")
            e.printStackTrace()
            false
        }
    }

    private fun createTables() {
        val createAccountTableQuery = """
            CREATE TABLE IF NOT EXISTS Account (
                uuid VARCHAR(36) PRIMARY KEY,
                name VARCHAR(16) NOT NULL,
                realName VARCHAR(16) NOT NULL,
                password VARCHAR(255),
                ip VARCHAR(45),
                regDate BIGINT NOT NULL,
                lastLogin BIGINT NOT NULL,
                discordId VARCHAR(32) DEFAULT '',
                skinName VARCHAR(64) DEFAULT '',
                xuid VARCHAR(32) DEFAULT ''
            )
        """.trimIndent()
        execute(createAccountTableQuery)

        val createBannedIpsTableQuery = """
            CREATE TABLE IF NOT EXISTS BannedIPs (
                ip VARCHAR(45) PRIMARY KEY,
                reason VARCHAR(255),
                timestamp BIGINT NOT NULL
            )
        """.trimIndent()
        execute(createBannedIpsTableQuery)

        execute(
            """
            CREATE TABLE IF NOT EXISTS SpamBan (
                uuid VARCHAR(36) PRIMARY KEY,
                name VARCHAR(16) NOT NULL,
                ip VARCHAR(45) NOT NULL,
                expiresAt BIGINT NOT NULL
            )
            """.trimIndent()
        )

        checkAndAlterTable()
    }
    
    private fun checkAndAlterTable() {
        try { execute("ALTER TABLE Account ADD COLUMN realName VARCHAR(16) NOT NULL DEFAULT ''") } catch (_: Exception) {}
        try { execute("ALTER TABLE Account ADD COLUMN discordId VARCHAR(32) DEFAULT ''") } catch (_: Exception) {}
        try { execute("ALTER TABLE Account ADD COLUMN skinName VARCHAR(64) DEFAULT ''") } catch (_: Exception) {}
        try { execute("ALTER TABLE Account ADD COLUMN xuid VARCHAR(32) DEFAULT ''") } catch (_: Exception) {}
    }

    private fun getConnection(): Connection {
        return dataSource?.connection ?: throw IllegalStateException("Database is not connected")
    }

    private fun execute(sql: String, vararg params: Any) {
        AcctVelocity.plugin.server.scheduler.buildTask(AcctVelocity.plugin, Runnable {
            try {
                getConnection().use { connection ->
                    connection.prepareStatement(sql).use { statement ->
                        params.forEachIndexed { index, param ->
                            statement.setObject(index + 1, param)
                        }
                        statement.executeUpdate()
                    }
                }
            } catch (e: Exception) {
                if (!sql.startsWith("ALTER TABLE")) {
                    AcctVelocity.plugin.logger.severe("[Database] Failed to execute query: ${e.message}")
                }
            }
        }).schedule()
    }

    private fun <T> query(sql: String, vararg params: Any, processor: (java.sql.ResultSet) -> T): T? {
        return try {
            getConnection().use { connection ->
                connection.prepareStatement(sql).use { statement ->
                    params.forEachIndexed { index, param ->
                        statement.setObject(index + 1, param)
                    }
                    statement.executeQuery().use { resultSet ->
                        if (resultSet.next()) processor(resultSet) else null
                    }
                }
            }
        } catch (e: Exception) {
            AcctVelocity.plugin.logger.severe("[Database] Failed to execute query: ${e.message}")
            null
        }
    }
    
    private fun <T> queryList(sql: String, vararg params: Any, processor: (java.sql.ResultSet) -> T): List<T> {
        val list = mutableListOf<T>()
        try {
            getConnection().use { connection ->
                connection.prepareStatement(sql).use { statement ->
                    params.forEachIndexed { index, param ->
                        statement.setObject(index + 1, param)
                    }
                    statement.executeQuery().use { resultSet ->
                        while (resultSet.next()) {
                            list.add(processor(resultSet))
                        }
                    }
                }
            }
        } catch (e: Exception) {
            AcctVelocity.plugin.logger.severe("[Database] Failed to execute query list: ${e.message}")
        }
        return list
    }

    override fun disconnect() {
        dataSource?.close()
        AcctVelocity.plugin.logger.info("[Database] SQL database disconnected.")
    }

    override fun isRegistered(uuid: UUID): Boolean {
        return query("SELECT 1 FROM Account WHERE uuid = ?", uuid.toString()) { true } ?: false
    }

    override fun isRegistered(playerName: String): Boolean {
        return query("SELECT 1 FROM Account WHERE LOWER(name) = LOWER(?)", playerName) { true } ?: false
    }

    override fun isAuthenticated(uuid: UUID): Boolean = false

    override fun registerUser(player: Player, password: String): Boolean {
        if (isRegistered(player.uniqueId)) return false
        
        val now = System.currentTimeMillis()
        execute(
            "INSERT INTO Account (uuid, name, realName, password, ip, regDate, lastLogin, discordId, skinName, xuid) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
            player.uniqueId.toString(),
            player.username.lowercase(),
            player.username,
            password,
            player.remoteAddress.address.hostAddress ?: "127.0.0.1",
            now,
            now,
            "",
            "",
            ""
        )
        return true
    }

    override fun checkPassword(playerName: String, password: String): Boolean {
        return query("SELECT password FROM Account WHERE LOWER(name) = LOWER(?)", playerName) {
            it.getString("password") == password
        } ?: false
    }

    override fun updateLastLogin(player: Player) {
        execute(
            "UPDATE Account SET lastLogin = ?, ip = ? WHERE uuid = ?",
            System.currentTimeMillis(),
            player.remoteAddress.address.hostAddress ?: "127.0.0.1",
            player.uniqueId.toString()
        )
    }

    override fun updatePassword(uuid: UUID, newPlainPassword: String) {
        execute("UPDATE Account SET password = ? WHERE uuid = ?", newPlainPassword, uuid.toString())
    }

    override fun updatePassword(playerName: String, newPlainPassword: String) {
        execute("UPDATE Account SET password = ? WHERE LOWER(name) = LOWER(?)", newPlainPassword, playerName)
    }

    override fun deleteAccount(uuid: UUID) {
        execute("DELETE FROM Account WHERE uuid = ?", uuid.toString())
    }

    override fun deleteAccount(playerName: String) {
        execute("DELETE FROM Account WHERE LOWER(name) = LOWER(?)", playerName)
    }

    private fun resultSetToAccount(resultSet: java.sql.ResultSet): PlayerAccount {
        val name = resultSet.getString("name")
        val realName = try { resultSet.getString("realName") } catch (_: Exception) { name }
        
        return PlayerAccount(
            UUID.fromString(resultSet.getString("uuid")),
            name,
            realName ?: name,
            resultSet.getString("ip") ?: "",
            resultSet.getLong("regDate"),
            resultSet.getLong("lastLogin"),
            resultSet.getString("discordId") ?: "",
            resultSet.getString("skinName") ?: "",
            resultSet.getString("xuid") ?: ""
        )
    }

    override fun getPlayerAccount(uuid: UUID): Optional<PlayerAccount> {
        val account = query("SELECT * FROM Account WHERE uuid = ?", uuid.toString()) { resultSetToAccount(it) }
        return Optional.ofNullable(account)
    }

    override fun getPlayerAccount(playerName: String): Optional<PlayerAccount> {
        val account = query("SELECT * FROM Account WHERE LOWER(name) = LOWER(?)", playerName) { resultSetToAccount(it) }
        return Optional.ofNullable(account)
    }

    override fun savePlayerAccount(account: PlayerAccount) {
        execute(
            """
            UPDATE Account SET 
                name = ?, 
                realName = ?,
                ip = ?, 
                lastLogin = ?, 
                discordId = ?, 
                skinName = ?, 
                xuid = ? 
            WHERE uuid = ?
            """.trimIndent(),
            account.username.lowercase(),
            account.realName ?: account.username,
            account.ipAddress,
            account.lastLoginDate,
            account.discordId ?: "",
            account.skinName ?: "",
            account.xuid ?: "",
            account.uuid.toString()
        )
    }

    override fun updateDiscordId(uuid: UUID, discordId: String) {
        execute("UPDATE Account SET discordId = ? WHERE uuid = ?", discordId, uuid.toString())
    }

    override fun updateDiscordId(playerName: String, discordId: String) {
        execute("UPDATE Account SET discordId = ? WHERE LOWER(name) = LOWER(?)", discordId, playerName)
    }

    override fun getDiscordId(uuid: UUID): String? {
        return query("SELECT discordId FROM Account WHERE uuid = ?", uuid.toString()) { it.getString("discordId") }
    }

    override fun getDiscordId(playerName: String): String? {
        return query("SELECT discordId FROM Account WHERE LOWER(name) = LOWER(?)", playerName) { it.getString("discordId") }
    }

    override fun getPlayerUUIDFromDiscord(discordId: String): UUID? {
        return query("SELECT uuid FROM Account WHERE discordId = ?", discordId) { 
            UUID.fromString(it.getString("uuid")) 
        }
    }

    override fun updateSkinName(uuid: UUID, skinName: String) {
        execute("UPDATE Account SET skinName = ? WHERE uuid = ?", skinName, uuid.toString())
    }

    override fun updateSkinName(playerName: String, skinName: String) {
        execute("UPDATE Account SET skinName = ? WHERE LOWER(name) = LOWER(?)", skinName, playerName)
    }

    override fun getSkinName(uuid: UUID): String? {
        return query("SELECT skinName FROM Account WHERE uuid = ?", uuid.toString()) { it.getString("skinName") }
    }

    override fun getSkinName(playerName: String): String? {
        return query("SELECT skinName FROM Account WHERE LOWER(name) = LOWER(?)", playerName) { it.getString("skinName") }
    }

    override fun updateXuid(uuid: UUID, xuid: String) {
        execute("UPDATE Account SET xuid = ? WHERE uuid = ?", xuid, uuid.toString())
    }

    override fun updateXuid(playerName: String, xuid: String) {
        execute("UPDATE Account SET xuid = ? WHERE LOWER(name) = LOWER(?)", xuid, playerName)
    }

    override fun getXuid(uuid: UUID): String? {
        return query("SELECT xuid FROM Account WHERE uuid = ?", uuid.toString()) { it.getString("xuid") }
    }

    override fun getXuid(playerName: String): String? {
        return query("SELECT xuid FROM Account WHERE LOWER(name) = LOWER(?)", playerName) { it.getString("xuid") }
    }

    override fun loadPermanentBans(): Set<String> {
        return queryList("SELECT ip FROM BannedIPs") { it.getString("ip") }.toSet()
    }

    override fun permanentlyBanIp(ipAddress: String, reason: String) {
        // ใช้ REPLACE INTO หรือ ON DUPLICATE KEY UPDATE สำหรับ MySQL/SQLite เพื่อให้ง่าย
        val sql = if (dataSource?.jdbcUrl?.contains("sqlite") == true) {
            "REPLACE INTO BannedIPs (ip, reason, timestamp) VALUES (?, ?, ?)"
        } else {
            "INSERT INTO BannedIPs (ip, reason, timestamp) VALUES (?, ?, ?) ON DUPLICATE KEY UPDATE reason = VALUES(reason), timestamp = VALUES(timestamp)"
        }
        execute(sql, ipAddress, reason, System.currentTimeMillis())
    }

    override fun unbanIp(ipAddress: String): Boolean {
        var result = 0
        try {
            getConnection().use { connection ->
                connection.prepareStatement("DELETE FROM BannedIPs WHERE ip = ?").use { statement ->
                    statement.setString(1, ipAddress)
                    result = statement.executeUpdate()
                }
            }
        } catch (e: Exception) {
            AcctVelocity.plugin.logger.severe("[Database] Failed to execute unban query: ${e.message}")
        }
        return result > 0
    }

    override fun saveSpamBan(name: String, uuid: String, ip: String, expiresAt: Long) {
        val sql = if (dataSource?.jdbcUrl?.contains("sqlite") == true) {
            "REPLACE INTO SpamBan (uuid, name, ip, expiresAt) VALUES (?, ?, ?, ?)"
        } else {
            "INSERT INTO SpamBan (uuid, name, ip, expiresAt) VALUES (?, ?, ?, ?) ON DUPLICATE KEY UPDATE name = VALUES(name), ip = VALUES(ip), expiresAt = VALUES(expiresAt)"
        }
        execute(sql, uuid, name.lowercase(), ip, expiresAt)
    }

    override fun clearSpamBanByName(name: String): Boolean {
        var result = 0
        try {
            getConnection().use { connection ->
                connection.prepareStatement("DELETE FROM SpamBan WHERE LOWER(name) = LOWER(?)").use { statement ->
                    statement.setString(1, name)
                    result = statement.executeUpdate()
                }
            }
        } catch (e: Exception) {
            AcctVelocity.plugin.logger.severe("[Database] Failed to clear spam ban: ${e.message}")
        }
        return result > 0
    }

    override fun loadSpamBans(): List<SpamBanRecord> {
        val now = System.currentTimeMillis()
        return queryList("SELECT uuid, name, ip, expiresAt FROM SpamBan WHERE expiresAt > ?", now) { rs ->
            SpamBanRecord(
                rs.getString("uuid"),
                rs.getString("name"),
                rs.getString("ip"),
                rs.getLong("expiresAt")
            )
        }
    }
}