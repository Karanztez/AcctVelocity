package acct.database

import acct.api.PlayerAccount
import acct.AcctVelocity
import acct.DatabaseConfig
import com.mongodb.ConnectionString
import com.mongodb.MongoClientSettings
import com.mongodb.client.MongoClient
import com.mongodb.client.MongoClients
import com.mongodb.client.MongoCollection
import com.mongodb.client.model.Filters
import com.mongodb.client.model.IndexOptions
import com.mongodb.client.model.Indexes
import com.mongodb.client.model.Updates
import com.velocitypowered.api.proxy.Player
import org.bson.Document
import org.bson.UuidRepresentation
import java.util.Optional
import java.util.UUID

class MongoDbDatabaseManager : DatabaseManager {

    private lateinit var mongoClient: MongoClient
    private lateinit var accountsCollection: MongoCollection<Document>
    private lateinit var bannedIpsCollection: MongoCollection<Document>
    private lateinit var spamBanCollection: MongoCollection<Document>


    override fun connect(config: Any): Boolean {
        if (config !is DatabaseConfig) return false
        val mongoConfig = config.mongodb

        return try {
            val settings = MongoClientSettings.builder()
                .applyConnectionString(ConnectionString(mongoConfig.connectionString))
                .uuidRepresentation(UuidRepresentation.STANDARD)
                .build()

            mongoClient = MongoClients.create(settings)
            
            val databaseName = mongoConfig.database
            val database = mongoClient.getDatabase(databaseName)
            
            accountsCollection = database.getCollection("Account")
            bannedIpsCollection = database.getCollection("BannedIPs")
            spamBanCollection = database.getCollection("SpamBan")


            // สร้าง Index เพื่อความเร็วในการค้นหา
            accountsCollection.createIndex(Indexes.ascending("uuid"), IndexOptions().unique(true))
            accountsCollection.createIndex(Indexes.ascending("name"), IndexOptions().unique(true))
            accountsCollection.createIndex(Indexes.ascending("xuid"))
            bannedIpsCollection.createIndex(Indexes.ascending("ip"), IndexOptions().unique(true))


            // อัปเดตคอลัมน์ถ้ายังไม่มี (คล้ายฟังก์ชัน checkAndAlterTable)
            checkAndAlterTable()

            AcctVelocity.plugin.logger.info("[Database] Successfully connected to MongoDB (Database: $databaseName, Collection: Account).")
            true
        } catch (e: Exception) {
            AcctVelocity.plugin.logger.severe("[Database] Failed to connect to MongoDB: ${e.message}")
            e.printStackTrace()
            false
        }
    }
    
    private fun checkAndAlterTable() {
        try {
            accountsCollection.updateMany(Filters.exists("discordId", false), Updates.set("discordId", ""))
            accountsCollection.updateMany(Filters.exists("skinName", false), Updates.set("skinName", ""))
            accountsCollection.updateMany(Filters.exists("xuid", false), Updates.set("xuid", ""))
        } catch (e: Exception) {
            AcctVelocity.plugin.logger.warning("[Database] Error while checking fields in MongoDB: ${e.message}")
        }
    }

    override fun disconnect() {
        if (::mongoClient.isInitialized) {
            mongoClient.close()
            AcctVelocity.plugin.logger.info("[Database] Disconnected from MongoDB.")
        }
    }

    private fun runAsync(runnable: Runnable) {
        try {
            AcctVelocity.plugin.server.scheduler.buildTask(AcctVelocity.plugin, runnable).schedule()
        } catch (e: Exception) {
            AcctVelocity.plugin.logger.severe("Error scheduling async task: " + e.message)
            e.printStackTrace()
        }
    }

    private fun fetchDocument(uuid: UUID): Document? {
        return accountsCollection.find(Filters.eq("uuid", uuid.toString())).first()
    }

    private fun fetchDocument(playerName: String): Document? {
        return accountsCollection.find(Filters.eq("name", playerName.lowercase())).first()
    }

    override fun isRegistered(uuid: UUID): Boolean = fetchDocument(uuid) != null
    override fun isRegistered(playerName: String): Boolean = fetchDocument(playerName) != null

    override fun isAuthenticated(uuid: UUID): Boolean = false

    override fun registerUser(player: Player, password: String): Boolean {
        if (isRegistered(player.uniqueId)) return false
        val now = System.currentTimeMillis()
        
        val ipAddress = player.remoteAddress.address.hostAddress ?: "127.0.0.1"

        val doc = Document("uuid", player.uniqueId.toString())
            .append("name", player.username.lowercase())
            .append("realName", player.username)
            .append("password", password)
            .append("ip", ipAddress)
            .append("regDate", now)
            .append("lastLogin", now)
            .append("discordId", "")
            .append("skinName", "")
            .append("xuid", "")

        runAsync {
            accountsCollection.insertOne(doc)
        }
        return true
    }

    override fun checkPassword(playerName: String, password: String): Boolean {
        val user = fetchDocument(playerName) ?: return false
        val hash = user.getString("password")
        return hash == password
    }

    override fun updateLastLogin(player: Player) {
        runAsync {
            accountsCollection.updateOne(
                Filters.eq("uuid", player.uniqueId.toString()),
                Updates.combine(
                    Updates.set("lastLogin", System.currentTimeMillis()),
                    Updates.set("ip", player.remoteAddress.address.hostAddress ?: "127.0.0.1")
                )
            )
        }
    }

    override fun updatePassword(uuid: UUID, newPlainPassword: String) {
        runAsync {
            accountsCollection.updateOne(
                Filters.eq("uuid", uuid.toString()), 
                Updates.set("password", newPlainPassword)
            )
        }
    }

    override fun updatePassword(playerName: String, newPlainPassword: String) {
        runAsync {
            accountsCollection.updateOne(
                Filters.eq("name", playerName.lowercase()), 
                Updates.set("password", newPlainPassword)
            )
        }
    }

    override fun deleteAccount(uuid: UUID) {
        runAsync { accountsCollection.deleteOne(Filters.eq("uuid", uuid.toString())) }
    }

    override fun deleteAccount(playerName: String) {
        runAsync { accountsCollection.deleteOne(Filters.eq("name", playerName.lowercase())) }
    }

    private fun mapDocumentToAccount(user: Document?): PlayerAccount? {
        if (user == null) return null
        return PlayerAccount(
            UUID.fromString(user.getString("uuid")),
            user.getString("name"),
            user.getString("realName") ?: user.getString("name"),
            user.getString("ip"),
            user.getLong("regDate") ?: 0L,
            user.getLong("lastLogin") ?: 0L,
            user.getString("discordId") ?: "",
            user.getString("skinName") ?: "",
            user.getString("xuid") ?: ""
        )
    }

    override fun getPlayerAccount(uuid: UUID): Optional<PlayerAccount> {
        return Optional.ofNullable(mapDocumentToAccount(fetchDocument(uuid)))
    }

    override fun getPlayerAccount(playerName: String): Optional<PlayerAccount> {
        return Optional.ofNullable(mapDocumentToAccount(fetchDocument(playerName)))
    }

    override fun savePlayerAccount(account: PlayerAccount) {
        runAsync {
            accountsCollection.updateOne(
                Filters.eq("uuid", account.uuid.toString()),
                Updates.combine(
                    Updates.set("name", account.username.lowercase()),
                    Updates.set("realName", account.realName ?: account.username),
                    Updates.set("ip", account.ipAddress),
                    Updates.set("lastLogin", account.lastLoginDate),
                    Updates.set("discordId", account.discordId ?: ""),
                    Updates.set("skinName", account.skinName ?: ""),
                    Updates.set("xuid", account.xuid ?: "")
                )
            )
        }
    }

    override fun updateDiscordId(uuid: UUID, discordId: String) {
        runAsync {
            accountsCollection.updateOne(Filters.eq("uuid", uuid.toString()), Updates.set("discordId", discordId))
        }
    }

    override fun updateDiscordId(playerName: String, discordId: String) {
        runAsync {
            accountsCollection.updateOne(Filters.eq("name", playerName.lowercase()), Updates.set("discordId", discordId))
        }
    }

    override fun getDiscordId(uuid: UUID): String? {
        return fetchDocument(uuid)?.getString("discordId")
    }

    override fun getDiscordId(playerName: String): String? {
        return fetchDocument(playerName)?.getString("discordId")
    }

    override fun getPlayerUUIDFromDiscord(discordId: String): UUID? {
        val u = accountsCollection.find(Filters.eq("discordId", discordId)).first()
        return if (u != null && u.containsKey("uuid")) UUID.fromString(u.getString("uuid")) else null
    }

    override fun updateSkinName(uuid: UUID, skinName: String) {
        runAsync {
            accountsCollection.updateOne(Filters.eq("uuid", uuid.toString()), Updates.set("skinName", skinName))
        }
    }

    override fun updateSkinName(playerName: String, skinName: String) {
        runAsync {
            accountsCollection.updateOne(Filters.eq("name", playerName.lowercase()), Updates.set("skinName", skinName))
        }
    }

    override fun getSkinName(uuid: UUID): String? {
        return fetchDocument(uuid)?.getString("skinName")
    }

    override fun getSkinName(playerName: String): String? {
        return fetchDocument(playerName)?.getString("skinName")
    }

    override fun updateXuid(uuid: UUID, xuid: String) {
        runAsync {
            accountsCollection.updateOne(Filters.eq("uuid", uuid.toString()), Updates.set("xuid", xuid))
        }
    }

    override fun updateXuid(playerName: String, xuid: String) {
        runAsync {
            accountsCollection.updateOne(Filters.eq("name", playerName.lowercase()), Updates.set("xuid", xuid))
        }
    }

    override fun getXuid(uuid: UUID): String? {
        return fetchDocument(uuid)?.getString("xuid")
    }

    override fun getXuid(playerName: String): String? {
        return fetchDocument(playerName)?.getString("xuid")
    }

    override fun loadPermanentBans(): Set<String> {
        return bannedIpsCollection.find().mapNotNull { it.getString("ip") }.toSet()
    }

    override fun permanentlyBanIp(ipAddress: String, reason: String) {
        runAsync {
            val doc = Document("ip", ipAddress)
                .append("reason", reason)
                .append("timestamp", System.currentTimeMillis())
            bannedIpsCollection.updateOne(Filters.eq("ip", ipAddress), Document("\$set", doc), com.mongodb.client.model.UpdateOptions().upsert(true))
        }
    }

    override fun unbanIp(ipAddress: String): Boolean {
        val result = bannedIpsCollection.deleteOne(Filters.eq("ip", ipAddress))
        return result.deletedCount > 0
    }

    override fun saveSpamBan(name: String, uuid: String, ip: String, expiresAt: Long) {
        val doc = Document("uuid", uuid)
            .append("name", name.lowercase())
            .append("ip", ip)
            .append("expiresAt", expiresAt)
        spamBanCollection.updateOne(
            Filters.eq("uuid", uuid),
            Document("\$set", doc),
            com.mongodb.client.model.UpdateOptions().upsert(true)
        )
    }

    override fun clearSpamBanByName(name: String): Boolean {
        val result = spamBanCollection.deleteMany(Filters.eq("name", name.lowercase()))
        return result.deletedCount > 0
    }

    override fun loadSpamBans(): List<SpamBanRecord> {
        val now = System.currentTimeMillis()
        return spamBanCollection.find(Filters.gt("expiresAt", now)).mapNotNull { doc ->
            val uuid = doc.getString("uuid") ?: return@mapNotNull null
            val n = doc.getString("name") ?: return@mapNotNull null
            val ip = doc.getString("ip") ?: return@mapNotNull null
            val exp = doc.getLong("expiresAt") ?: return@mapNotNull null
            SpamBanRecord(uuid, n, ip, exp)
        }.toList()
    }
}