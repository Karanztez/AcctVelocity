package acct

import acct.database.DatabaseManager
import acct.database.MongoDbDatabaseManager
import acct.database.SqlDatabaseManager
import acct.handler.VelocityApiHandler
import acct.listeners.*
import acct.manager.AntiBotManager
import acct.manager.SpamIpManager
import acct.manager.DiscordManager
import acct.manager.SkinBridgeManager
import com.google.common.cache.Cache
import com.google.common.cache.CacheBuilder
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
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.logging.Logger

@Plugin(
    id = "acctvelocity",
    name = "AcctVelocity",
    version = "1.0.5",
    authors = ["GordyX"],
    description = "Velocity companion for AcctMN"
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
            
        fun isPluginInitialized() = ::plugin.isInitialized
        fun isDbManagerInitialized() = ::dbManager.isInitialized
        fun isSessionManagerInitialized() = if (isPluginInitialized()) plugin::authenticatedSessions.isInitialized else false
    }

    lateinit var mainConfig: MainConfig
        internal set
    lateinit var langConfig: LangConfig
        private set
    lateinit var authenticatedSessions: Cache<UUID, Boolean>
        private set

    private var discordManager: DiscordManager? = null
    lateinit var apiHandler: VelocityApiHandler
        private set
    lateinit var proxyCommandListener: ProxyCommandListener
        private set

    fun isProxyCommandListenerReady(): Boolean = this::proxyCommandListener.isInitialized
    var antiBotManager: AntiBotManager? = null
        private set
    lateinit var spamIpManager: SpamIpManager
        private set
    val gson: Gson = GsonBuilder().setPrettyPrinting().create()

    @Subscribe
    fun onProxyInitialization(@Suppress("UNUSED_PARAMETER") event: ProxyInitializeEvent) {
        plugin = this

        logger.info("----------------------------------------")
        logger.info("   AcctVelocity v${projectVersion()} - Initializing")
        logger.info("   Companion proxy plugin for AcctMN    ")
        logger.info("----------------------------------------")

        // 1. Load configurations
        if (!loadConfigs()) {
            logger.severe("CRITICAL: Failed to load config files. AcctVelocity will not enable.")
            return
        }

        // 2. Initialize session cache
        authenticatedSessions = CacheBuilder.newBuilder()
            .expireAfterAccess(1, TimeUnit.DAYS) // A session should not last longer than a day
            .build()

        // 3. Initialize Database Manager (MUST be before Anti-Bot)
        if (!initializeDatabase()) {
            logger.severe("CRITICAL: Failed to initialize database. AcctVelocity will not enable.")
            return
        }

        // 4. Initialize Anti-Bot System
        if (mainConfig.antiBot.enabled) {
            logger.info("[Anti-Bot] System is enabled. Initializing...")
            antiBotManager = AntiBotManager(mainConfig.antiBot, dbManager)
            server.eventManager.register(this, AntiBotListener(antiBotManager!!, langConfig))
        } else {
            logger.info("[Anti-Bot] System is disabled.")
        }

        spamIpManager = SpamIpManager(dbManager)
        spamIpManager.load()
        server.eventManager.register(this, SpamIpListener(this))
        
        // 5. Delay connection to external APIs (SkinsRestorer)
        val initSkinBridgeTask = Runnable { SkinBridgeManager.init() }
        server.scheduler.buildTask(this, initSkinBridgeTask)
            .delay(5, TimeUnit.SECONDS)
            .schedule()

        // 6. Set up API + command blocking for AcctMN Paper backends
        apiHandler = VelocityApiHandler(server)
        proxyCommandListener = ProxyCommandListener(this)
        server.channelRegistrar.register(API_CHANNEL)
        server.eventManager.register(this, proxyCommandListener)
        logger.info("[Network] Plugin Channel registered for AcctMN: ${API_CHANNEL.id}")

        // 7. Start Discord Integration
        if (mainConfig.discord.enabled) {
            discordManager = DiscordManager(mainConfig.discord, langConfig, logger)
            discordManager?.start()
        }

        // 8. Register Commands
        val commandMeta = server.commandManager.metaBuilder("acct")
            .aliases("acctvelocity")
            .plugin(this)
            .build()
        server.commandManager.register(commandMeta, CommandListener(this))


        // 9. Register other Listeners
        server.eventManager.register(this, JoinListener(server, logger, discordManager, dbManager))
        server.eventManager.register(this, ApiResultListener()) // For legacy support
        server.eventManager.register(this, SkinListener(dbManager)) // Skin syncing system

        logger.info("SUCCESS: AcctVelocity v${projectVersion()} is now ONLINE.")
    }

    private fun initializeDatabase(): Boolean {
        val dbConfig = if (mainConfig.database.type == DatabaseType.JSON) {
            logger.warning("[Database] JSON storage was removed. Using SQLITE instead.")
            mainConfig.database.copy(type = DatabaseType.SQLITE)
        } else {
            mainConfig.database
        }
        dbManager = when (dbConfig.type) {
            DatabaseType.MONGODB -> MongoDbDatabaseManager()
            DatabaseType.MYSQL, DatabaseType.SQLITE, DatabaseType.JSON -> SqlDatabaseManager()
        }
        logger.info("[Database] Using ${dbConfig.type} driver.")
        return dbManager.connect(dbConfig)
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

        if (this::apiHandler.isInitialized) {
            apiHandler.shutdown()
        }

        logger.info("AcctVelocity has been safely disabled.")
    }

    private fun projectVersion(): String {
        return try {
            BuildConstants.VERSION
        } catch (_: Throwable) {
            "1.0.5"
        }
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