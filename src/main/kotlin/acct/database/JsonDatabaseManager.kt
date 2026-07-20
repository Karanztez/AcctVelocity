package acct.database

import AcctAPI.api.PlayerAccount
import acct.AcctVelocity
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.velocitypowered.api.proxy.Player
import java.io.File
import java.util.Optional
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * A simple data class for GSON serialization, decoupling from the API's PlayerAccount.
 */
data class JsonPlayerAccount(
    var uuid: UUID,
    var name: String,
    var realName: String? = null,
    var passwordHash: String? = null,
    var ip: String? = null,
    var lastLogin: Long = 0,
    var regDate: Long = 0, // Changed from registrationDate
    var discordId: String? = null,
    var skinName: String? = null, // Changed from skin
    var xuid: String? = null,
    var isBedrock: Boolean = false
) {
    fun toApiAccount(): PlayerAccount {
        return PlayerAccount(
            uuid, 
            name, 
            realName ?: name, 
            ip ?: "", 
            regDate, 
            lastLogin, 
            discordId ?: "", 
            skinName ?: "", 
            xuid ?: ""
        )
    }
}

data class BannedIpInfo(
    val reason: String,
    val timestamp: Long
)

class JsonDatabaseManager : DatabaseManager {

    private val gson: Gson = AcctVelocity.plugin.gson
    private lateinit var dataFile: File
    private lateinit var bannedIpsFile: File
    private var database: ConcurrentHashMap<UUID, JsonPlayerAccount> = ConcurrentHashMap()
    private var bannedIps: ConcurrentHashMap<String, BannedIpInfo> = ConcurrentHashMap()


    override fun connect(config: Any): Boolean {
        val dataFolder = AcctVelocity.plugin.dataDirectory.resolve("data")
        dataFolder.toFile().mkdirs()
        dataFile = dataFolder.resolve("accounts.json").toFile()
        bannedIpsFile = dataFolder.resolve("banned-ips.json").toFile()


        try {
            if (dataFile.exists() && dataFile.length() > 0) {
                val type = object : TypeToken<ConcurrentHashMap<UUID, JsonPlayerAccount>>() {}.type
                dataFile.reader().use {
                    database = gson.fromJson(it, type) ?: ConcurrentHashMap()
                }
                AcctVelocity.plugin.logger.info("[Database] Loaded ${database.size} accounts from JSON.")
            } else {
                AcctVelocity.plugin.logger.info("[Database] No existing JSON file found. A new one will be created.")
            }

            if (bannedIpsFile.exists() && bannedIpsFile.length() > 0) {
                val type = object : TypeToken<ConcurrentHashMap<String, BannedIpInfo>>() {}.type
                bannedIpsFile.reader().use {
                    bannedIps = gson.fromJson(it, type) ?: ConcurrentHashMap()
                }
                AcctVelocity.plugin.logger.info("[Database] Loaded ${bannedIps.size} permanently banned IPs from JSON.")
            }

            return true
        } catch (e: Exception) {
            AcctVelocity.plugin.logger.severe("[Database] Error loading JSON database: ${e.message}")
            e.printStackTrace()
            return false
        }
    }

    override fun disconnect() {
        saveAll()
        AcctVelocity.plugin.logger.info("[Database] JSON database saved and disconnected.")
    }

    private fun saveAll() {
        AcctVelocity.plugin.server.scheduler.buildTask(AcctVelocity.plugin, Runnable {
            try {
                dataFile.writer().use {
                    gson.toJson(database, it)
                }
                bannedIpsFile.writer().use {
                    gson.toJson(bannedIps, it)
                }
            } catch (e: Exception) {
                AcctVelocity.plugin.logger.severe("[Database] Could not save JSON database: ${e.message}")
            }
        }).schedule()
    }

    private fun getAccount(uuid: UUID): JsonPlayerAccount? = database[uuid]
    private fun getAccount(playerName: String): JsonPlayerAccount? = database.values.firstOrNull { it.name.equals(playerName, ignoreCase = true) }

    override fun isRegistered(uuid: UUID): Boolean = database.containsKey(uuid)
    override fun isRegistered(playerName: String): Boolean = database.values.any { it.name.equals(playerName, ignoreCase = true) }

    override fun isAuthenticated(uuid: UUID): Boolean = false

    override fun registerUser(player: Player, password: String): Boolean {
        if (isRegistered(player.uniqueId)) return false
        val now = System.currentTimeMillis()
        val newAccount = JsonPlayerAccount(
            uuid = player.uniqueId,
            name = player.username.lowercase(),
            realName = player.username,
            passwordHash = password,
            lastLogin = now,
            regDate = now,
            ip = player.remoteAddress.address.hostAddress ?: "127.0.0.1",
            discordId = "",
            skinName = "",
            xuid = ""
        )
        database[player.uniqueId] = newAccount
        saveAll()
        return true
    }

    override fun checkPassword(playerName: String, password: String): Boolean {
        val account = getAccount(playerName)
        return account?.passwordHash == password
    }

    override fun updateLastLogin(player: Player) {
        getAccount(player.uniqueId)?.let {
            it.lastLogin = System.currentTimeMillis()
            it.ip = player.remoteAddress.address.hostAddress ?: "127.0.0.1"
            saveAll()
        }
    }

    override fun updatePassword(uuid: UUID, newPlainPassword: String) {
        getAccount(uuid)?.passwordHash = newPlainPassword
        saveAll()
    }

    override fun updatePassword(playerName: String, newPlainPassword: String) {
        getAccount(playerName)?.let { updatePassword(it.uuid, newPlainPassword) }
    }

    override fun deleteAccount(uuid: UUID) {
        database.remove(uuid)
        saveAll()
    }

    override fun deleteAccount(playerName: String) {
        getAccount(playerName)?.let { deleteAccount(it.uuid) }
    }

    override fun getPlayerAccount(uuid: UUID): Optional<PlayerAccount> = Optional.ofNullable(getAccount(uuid)?.toApiAccount())
    override fun getPlayerAccount(playerName: String): Optional<PlayerAccount> = Optional.ofNullable(getAccount(playerName)?.toApiAccount())

    override fun savePlayerAccount(account: PlayerAccount) {
        getAccount(account.uuid)?.let {
            it.name = account.username.lowercase()
            it.realName = account.realName ?: account.username
            it.ip = account.ipAddress
            it.lastLogin = account.lastLoginDate
            it.discordId = account.discordId ?: ""
            it.skinName = account.skinName ?: ""
            it.xuid = account.xuid ?: ""
            saveAll()
        }
    }

    override fun updateDiscordId(uuid: UUID, discordId: String) {
        getAccount(uuid)?.discordId = discordId
        saveAll()
    }

    override fun updateDiscordId(playerName: String, discordId: String) {
        getAccount(playerName)?.let { updateDiscordId(it.uuid, discordId) }
    }

    override fun getDiscordId(uuid: UUID): String? = getAccount(uuid)?.discordId
    override fun getDiscordId(playerName: String): String? = getAccount(playerName)?.discordId

    override fun getPlayerUUIDFromDiscord(discordId: String): UUID? =
        database.entries.firstOrNull { it.value.discordId == discordId }?.key

    override fun updateSkinName(uuid: UUID, skinName: String) {
        getAccount(uuid)?.skinName = skinName
        saveAll()
    }

    override fun updateSkinName(playerName: String, skinName: String) {
        getAccount(playerName)?.let { updateSkinName(it.uuid, skinName) }
    }

    override fun getSkinName(uuid: UUID): String? = getAccount(uuid)?.skinName
    override fun getSkinName(playerName: String): String? = getAccount(playerName)?.skinName

    override fun updateXuid(uuid: UUID, xuid: String) {
        getAccount(uuid)?.let {
            it.xuid = xuid
            it.isBedrock = true
            saveAll()
        }
    }
    override fun updateXuid(playerName: String, xuid: String) {
        getAccount(playerName)?.let { updateXuid(it.uuid, xuid) }
    }

    override fun getXuid(uuid: UUID): String? = getAccount(uuid)?.xuid
    override fun getXuid(playerName: String): String? = getAccount(playerName)?.xuid

    override fun loadPermanentBans(): Set<String> {
        return bannedIps.keys.toSet()
    }

    override fun permanentlyBanIp(ipAddress: String, reason: String) {
        bannedIps[ipAddress] = BannedIpInfo(reason, System.currentTimeMillis())
        saveAll()
    }

    override fun unbanIp(ipAddress: String): Boolean {
        val existed = bannedIps.remove(ipAddress) != null
        if (existed) {
            saveAll()
        }
        return existed
    }
}