package acct

import AcctAPI.AcctAPI
import acct.database.DatabaseManager
import acct.database.JsonDatabaseManager
import acct.database.MongoDbDatabaseManager
import acct.database.SqlDatabaseManager
import acct.handler.VelocityApiHandler
import acct.listeners.ApiResultListener
import acct.listeners.JoinListener
import acct.listeners.SkinListener
import acct.manager.DiscordManager
import acct.manager.SkinBridgeManager
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.inject.Inject
import com.velocitypowered.api.event.Subscribe
import com.velocitypowered.api.event.proxy.ProxyInitializeEvent
import com.velocitypowered.api.event.proxy.ProxyShutdownEvent
import com.velocitypowered.api.plugin.Plugin
import com.velocitypowered.api.plugin.annotation.DataDirectory
import com.velocitypowered.api.proxy.ProxyServer
import com.velocitypowered.api.proxy.messages.MinecraftChannelIdentifier
import java.nio.file.Path
import java.util.logging.Logger
import java.util.concurrent.TimeUnit

@Plugin(
    id = "acctvelocity",
    name = "AcctVelocity",
    version = "1.2.0",
    authors = ["Karanztez"]
)
class AcctVelocity @Inject constructor(
    val server: ProxyServer,
    val logger: Logger,
    @param:DataDirectory val dataDirectory: Path
) {

    companion object {
        val API_CHANNEL: MinecraftChannelIdentifier = MinecraftChannelIdentifier.from("acct:api")

        @Volatile
        lateinit var plugin: AcctVelocity
            private set

        lateinit var dbManager: DatabaseManager
            private set
            
        fun isDbManagerInitialized() = ::dbManager.isInitialized
    }

    lateinit var mainConfig: MainConfig
        private set
    lateinit var langConfig: LangConfig
        private set

    private var discordManager: DiscordManager? = null
    private lateinit var apiHandler: VelocityApiHandler
    val gson: Gson = GsonBuilder().setPrettyPrinting().create()

    @Subscribe
    fun onProxyInitialization(@Suppress("UNUSED_PARAMETER") event: ProxyInitializeEvent) {
        plugin = this

        logger.info("----------------------------------------")
        logger.info("   AcctVelocity v1.2.0 - Initializing   ")
        logger.info("   MySQL, SQLite, MongoDB & Xuid Support    ")
        logger.info("----------------------------------------")

        // 1. Load configurations
        if (!loadConfigs()) {
            logger.severe("CRITICAL: Failed to load config files. AcctVelocity will not enable.")
            return
        }

        // 2. Initialize Database Manager
        if (!initializeDatabase()) {
            logger.severe("CRITICAL: Failed to initialize database. AcctVelocity will not enable.")
            return
        }
        
        // 2.5 Hook into SkinsRestorer (If available) - Delay initialization slightly to ensure SR is fully loaded
        server.scheduler.buildTask(this, Runnable {
            SkinBridgeManager.init()
        }).delay(2, TimeUnit.SECONDS).schedule()

        // 3. Set up API Handler for legacy support (if needed)
        apiHandler = VelocityApiHandler(server)
        AcctAPI.setHandler(apiHandler)
        server.channelRegistrar.register(API_CHANNEL)
        logger.info("[Network] Plugin Channel registered for legacy API: ${API_CHANNEL.id}")

        // 4. Start Discord Integration (if enabled)
        if (mainConfig.discord.enabled) {
            discordManager = DiscordManager(mainConfig.discord, langConfig, logger)
            discordManager?.start()
        }

        // 5. Register Listeners
        server.eventManager.register(this, JoinListener(server, logger, discordManager, dbManager))
        server.eventManager.register(this, ApiResultListener()) // For legacy support
        server.eventManager.register(this, SkinListener(dbManager)) // Skin syncing system

        logger.info("SUCCESS: AcctVelocity v1.2.0 is now ONLINE.")
    }

    private fun initializeDatabase(): Boolean {
        dbManager = when (mainConfig.database.type) {
            DatabaseType.JSON -> JsonDatabaseManager()
            DatabaseType.MONGODB -> MongoDbDatabaseManager()
            DatabaseType.MYSQL, DatabaseType.SQLITE -> SqlDatabaseManager()
        }
        logger.info("[Database] Using ${mainConfig.database.type} driver.")
        return dbManager.connect(mainConfig.database)
    }

    @Subscribe
    fun onProxyShutdown(@Suppress("UNUSED_PARAMETER") event: ProxyShutdownEvent) {
        logger.info("Shutting down AcctVelocity...")

        // Shutdown Database
        if (isDbManagerInitialized()) {
            dbManager.disconnect()
        }

        // Shutdown Discord Bot
        discordManager?.stop()

        // Shutdown legacy API
        AcctAPI.shutdown()

        logger.info("AcctVelocity has been safely disabled.")
    }

    private fun loadConfigs(): Boolean {
        return try {
            mainConfig = ConfigManager.loadConfig(dataDirectory)
            langConfig = ConfigManager.loadLangConfig(dataDirectory, mainConfig.discord.language)
            logger.info("Configurations loaded successfully [DB: ${mainConfig.database.type}, Lang: ${mainConfig.discord.language}]")
            true
        } catch (e: Exception) {
            logger.severe("Failed to load configurations: ${e.message}")
            e.printStackTrace()
            false
        }
    }
}
