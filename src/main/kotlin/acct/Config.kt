package acct

import com.google.gson.annotations.SerializedName
import org.yaml.snakeyaml.Yaml
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Path

// --- Main Configuration Class ---

data class MainConfig(
    val database: DatabaseConfig = DatabaseConfig(),
    val discord: DiscordConfig = DiscordConfig(),
    @SerializedName("proxy-secret")
    val proxySecret: String = "",
    @SerializedName("allowed-pre-login-commands")
    val allowedPreLoginCommands: List<String>? = listOf("login", "l", "register", "reg"),
    @SerializedName("anti-bot")
    val antiBot: AntiBotConfig = AntiBotConfig()
)

// --- Anti-Bot Configuration ---

data class AntiBotConfig(
    val enabled: Boolean = true,
    // Tier 1: Rate Limiting (Kick)
    @SerializedName("rate-limit")
    val rateLimit: Int = 3,
    @SerializedName("rate-limit-window-seconds")
    val rateLimitWindowSeconds: Long = 5,

    // Tier 2: Temporary Ban
    @SerializedName("temp-ban")
    val tempBan: TempBanConfig = TempBanConfig(),

    // Tier 3: Permanent Ban
    @SerializedName("permanent-ban")
    val permanentBan: PermanentBanConfig = PermanentBanConfig()
)

data class TempBanConfig(
    val enabled: Boolean = true,
    @SerializedName("strikes-for-temp-ban")
    val strikesForTempBan: Int = 5,
    @SerializedName("strike-window-minutes")
    val strikeWindowMinutes: Long = 1,
    @SerializedName("ban-duration-minutes")
    val banDurationMinutes: Long = 15
)

data class PermanentBanConfig(
    val enabled: Boolean = true,
    @SerializedName("strikes-for-permaban")
    val strikesForPermaban: Int = 3,
    @SerializedName("permaban-strike-window-hours")
    val permabanStrikeWindowHours: Long = 24
)


// --- Database Configuration ---

data class DatabaseConfig(
    val type: DatabaseType = DatabaseType.SQLITE,
    val mysql: MySqlConfig = MySqlConfig(),
    val mongodb: MongoDbConfig = MongoDbConfig(),
    val sqlite: SqliteConfig = SqliteConfig()
    // MariaDB can use the MySQL config
)

enum class DatabaseType {
    MYSQL,
    MONGODB,
    SQLITE,
    JSON
}

data class MySqlConfig(
    val host: String = "localhost",
    val port: Int = 3306,
    val database: String = "magnusdb",
    val username: String = "root",
    val password: String = "password",
    val useSSL: Boolean = false
)

data class MongoDbConfig(
    @SerializedName("connection-string")
    val connectionString: String = "mongodb://localhost:27017",
    val database: String = "magnusdb"
)

data class SqliteConfig(
    val file: String = "database.db"
)


// --- Discord Integration Configuration ---

data class DiscordConfig(
    val enabled: Boolean = false,
    @SerializedName("bot-token")
    val botToken: String = "YOUR_BOT_TOKEN_HERE",
    @SerializedName("guild-id")
    val guildId: String = "YOUR_GUILD_ID_HERE",
    @SerializedName("channel-id")
    val channelId: String = "YOUR_CHANNEL_ID_HERE",
    val language: String = "en"
)

// --- Language File Configuration ---

data class LangConfig(
    @SerializedName("join_message_title")
    val joinMessageTitle: String = "{player} joined the network!",
    @SerializedName("join_message_description")
    val joinMessageDescription: String = "Welcome to the server!",
    @SerializedName("join_message_color")
    val joinMessageColor: String = "#00FF00",
    @SerializedName("leave_message_title")
    val leaveMessageTitle: String = "{player} left the network!",
    @SerializedName("leave_message_description")
    val leaveMessageDescription: String = "See you next time!",
    @SerializedName("leave_message_color")
    val leaveMessageColor: String = "#FF0000",
    @SerializedName("leave_message_with_reason_title")
    val leaveMessageWithReasonTitle: String = "{player} was disconnected!",
    @SerializedName("leave_message_with_reason_description")
    val leaveMessageWithReasonDescription: String = "Reason: {reason}",
    @SerializedName("leave_message_with_reason_color")
    val leaveMessageWithReasonColor: String = "#FFA500",

    // AntiBot Messages
    @SerializedName("antibot_kick_message")
    val antibotKickMessage: String = "Too many connections, please try again in a few moments.",
    @SerializedName("antibot_tempban_message")
    val antibotTempbanMessage: String = "You have been temporarily banned for suspicious activity.",
    @SerializedName("antibot_permaban_message")
    val antibotPermabanMessage: String = "You have been permanently banned for suspicious activity.",
    @SerializedName("spam_ip_kick_message")
    val spamIpKickMessage: String = "This IP is spam-banned. Try again later."
)

// --- Config Loading Utility ---

object ConfigManager {
    private val yaml = Yaml()

    fun loadConfig(dataDirectory: Path): MainConfig {
        val configFile = setupFile(dataDirectory, "config.yml")
        val configMap = configFile.reader().use { yaml.load<Map<String, Any>>(it) }
        // A bit of a hack to make SnakeYAML and GSON play nice with nested objects
        val json = AcctVelocity.plugin.gson.toJson(configMap)
        return AcctVelocity.plugin.gson.fromJson(json, MainConfig::class.java)
    }

    fun loadLangConfig(dataDirectory: Path, lang: String): LangConfig {
        val langFile = setupFile(dataDirectory, "lang/$lang.json")
        return langFile.reader().use { AcctVelocity.plugin.gson.fromJson(it, LangConfig::class.java) }
    }

    fun setupFile(dataDirectory: Path, filePath: String): File {
        val file = dataDirectory.resolve(filePath).toFile()
        if (!file.exists()) {
            file.parentFile.mkdirs()
            AcctVelocity.plugin.getResourceAsStream(filePath)?.use { input ->
                Files.copy(input, file.toPath())
            } ?: throw IllegalStateException("Resource not found in JAR: $filePath")
        }
        return file
    }

    private fun AcctVelocity.getResourceAsStream(path: String): InputStream? {
        return this::class.java.classLoader.getResourceAsStream(path)
    }
}