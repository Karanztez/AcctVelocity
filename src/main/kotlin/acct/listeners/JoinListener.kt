package acct.listeners

import acct.AcctVelocity
import acct.database.DatabaseManager
import acct.manager.DiscordManager
import com.velocitypowered.api.event.Subscribe
import com.velocitypowered.api.event.connection.DisconnectEvent
import com.velocitypowered.api.event.player.KickedFromServerEvent
import com.velocitypowered.api.event.player.ServerPostConnectEvent
import com.velocitypowered.api.proxy.Player
import com.velocitypowered.api.proxy.ProxyServer
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
import org.geysermc.floodgate.api.FloodgateApi
import acct.security.PluginMessageSigner
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.logging.Logger

class JoinListener(
    private val proxy: ProxyServer,
    private val logger: Logger,
    private val discordManager: DiscordManager?,
    private val dbManager: DatabaseManager
) {
    private val kickReasons = ConcurrentHashMap<UUID, String>()

    @Subscribe
    fun onServerConnect(event: ServerPostConnectEvent) {
        val player = event.player

        if (event.previousServer == null && AcctVelocity.plugin.isProxyCommandListenerReady()) {
            AcctVelocity.plugin.proxyCommandListener.setCommandBlocked(player.uniqueId, true)
        }

        // --- IMPORTANT: Send ProxyAuthData immediately ---
        sendProxyAuthData(player)

        // --- Schedule BedrockData to be sent slightly later ---
        // This gives ProxyAuth a head start to be processed on the backend.
        proxy.scheduler.buildTask(AcctVelocity.plugin, Runnable {
            handleBedrockData(player)
        }).delay(50, TimeUnit.MILLISECONDS).schedule()


        // Log only on initial join to avoid spam
        if (event.previousServer == null) {
            logger.info("Player ${player.username} (${player.uniqueId}) joined the network.")
            discordManager?.sendJoinMessage(player.username, player.uniqueId)
        }
    }

    private fun handleBedrockData(player: Player) {
        try {
            if (!player.isActive) return // Don't process if player has disconnected

            val floodgate = FloodgateApi.getInstance()
            if (floodgate.isFloodgatePlayer(player.uniqueId)) {
                val fPlayer = floodgate.getPlayer(player.uniqueId)
                val xuid = fPlayer.xuid.toString()
                val os = fPlayer.deviceOs.name

                // Async DB write
                CompletableFuture.runAsync {
                    dbManager.updateXuid(player.uniqueId, xuid)
                    logger.info("[Database] Asynchronously updated XUID for ${player.username} ($xuid)")
                }.exceptionally { e ->
                    logger.severe("[Database] Failed to update XUID for ${player.username}: ${e.message}")
                    null
                }

                // Send sync data to backend
                sendBedrockSyncData(player, xuid, os)
                logger.info("[Sync] Sent XUID ($xuid) for Bedrock player ${player.username} to backend.")
            }
        } catch (_: NoClassDefFoundError) {
            // Floodgate not installed, ignore.
        } catch (_: IllegalStateException) {
            // Floodgate not initialized, ignore.
        } catch (e: Exception) {
            logger.warning("[Bedrock] Error processing Floodgate data for ${player.username}: ${e.message}")
        }
    }

    private fun sendProxyAuthData(player: Player) {
        // Check if the plugin is fully initialized before proceeding
        if (!AcctVelocity.isPluginInitialized() || !AcctVelocity.isDbManagerInitialized()) {
            logger.warning("[ProxyAuth] Plugin not fully initialized. Skipping auth data for ${player.username}.")
            return
        }

        val secret = AcctVelocity.plugin.mainConfig.proxySecret
        if (!PluginMessageSigner.isSecretConfigured(secret)) {
            logger.severe("[ProxyAuth] Proxy secret is not configured! This is a critical security risk.")
            return
        }

        val payload = PluginMessageSigner.writeSigned(secret, "ProxyAuth", player.uniqueId.toString())
        player.currentServer.ifPresent { server ->
            server.sendPluginMessage(AcctVelocity.API_CHANNEL, payload)
            logger.info("[ProxyAuth] Sent authentication token for ${player.username} to ${server.serverInfo.name}.")
        }
    }

    private fun sendBedrockSyncData(player: Player, xuid: String, os: String) {
        val secret = AcctVelocity.plugin.mainConfig.proxySecret
        if (!PluginMessageSigner.isSecretConfigured(secret)) return

        val payload = PluginMessageSigner.writeSigned(
            secret,
            "SyncBedrockData",
            player.uniqueId.toString(),
            xuid,
            os
        )
        player.currentServer.ifPresent { server ->
            server.sendPluginMessage(AcctVelocity.API_CHANNEL, payload)
        }
    }

    @Subscribe
    fun onKicked(event: KickedFromServerEvent) {
        event.serverKickReason.ifPresent { reasonComponent ->
            val reason = PlainTextComponentSerializer.plainText().serialize(reasonComponent)
            kickReasons[event.player.uniqueId] = reason
        }
    }

    @Subscribe
    fun onDisconnect(event: DisconnectEvent) {
        // Check if the session manager is initialized before trying to access its properties.
        // This is the safest check to prevent crashes during startup/shutdown.
        if (!AcctVelocity.isSessionManagerInitialized()) {
            return
        }

        val player = event.player
        val reason = kickReasons.remove(player.uniqueId)

        if (AcctVelocity.plugin.isProxyCommandListenerReady()) {
            AcctVelocity.plugin.proxyCommandListener.clear(player.uniqueId)
        } else {
            AcctVelocity.plugin.authenticatedSessions.invalidate(player.uniqueId)
        }
        logger.info("Player ${player.username} left the network (Reason: ${reason ?: "Logged out"}). Session invalidated.")

        discordManager?.sendLeaveMessage(player.username, player.uniqueId, reason)
        sendNetworkLeaveSignal(player.uniqueId)
    }

    private fun sendNetworkLeaveSignal(playerUuid: UUID) {
        val secret = AcctVelocity.plugin.mainConfig.proxySecret
        if (!PluginMessageSigner.isSecretConfigured(secret)) return

        val payload = PluginMessageSigner.writeSigned(secret, "PlayerNetworkLeave", playerUuid.toString())
        val targets = proxy.allServers.filter { it.playersConnected.isNotEmpty() }.ifEmpty {
            listOfNotNull(proxy.getServer("lobby").orElse(null) ?: proxy.allServers.firstOrNull())
        }
        targets.forEach { it.sendPluginMessage(AcctVelocity.API_CHANNEL, payload) }
    }
}