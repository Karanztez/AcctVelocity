package acct.listeners

import AcctAPI.AcctAPI
import acct.AcctVelocity
import acct.database.DatabaseManager
import acct.manager.DiscordManager
import com.google.common.io.ByteArrayDataOutput
import com.google.common.io.ByteStreams
import com.velocitypowered.api.event.Subscribe
import com.velocitypowered.api.event.connection.DisconnectEvent
import com.velocitypowered.api.event.player.KickedFromServerEvent
import com.velocitypowered.api.event.player.ServerPostConnectEvent
import com.velocitypowered.api.proxy.Player
import com.velocitypowered.api.proxy.ProxyServer
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
import org.geysermc.floodgate.api.FloodgateApi
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.logging.Logger

class JoinListener(
    private val proxy: ProxyServer,
    private val logger: Logger,
    private val discordManager: DiscordManager?,
    private val dbManager: DatabaseManager
) {
    private val kickReasons = ConcurrentHashMap<UUID, String>()

    @Subscribe
    fun onInitialServerConnect(event: ServerPostConnectEvent) {
        val player = event.player

        // Only run on first connection to the proxy, not on server switches
        if (event.previousServer != null) return

        // --- Hybrid Bedrock Player Data Handling ---
        handleBedrockData(player)

        logger.info("Player ${player.username} (${player.uniqueId}) joined the network.")

        // Send Discord message if enabled
        discordManager?.sendJoinMessage(player.username, player.uniqueId)
    }

    private fun handleBedrockData(player: Player) {
        try {
            // Check if Floodgate API is available and initialized
            val floodgate = FloodgateApi.getInstance()
            if (floodgate != null && floodgate.isFloodgatePlayer(player.uniqueId)) {
                val fPlayer = floodgate.getPlayer(player.uniqueId)
                val xuid = fPlayer.xuid
                val os = fPlayer.deviceOs.name

                // --- NEW: Direct Database Write (Async) ---
                CompletableFuture.runAsync {
                    dbManager.updateXuid(player.uniqueId, xuid)
                    logger.info("[Database] Asynchronously updated XUID for ${player.username} ($xuid)")
                }.exceptionally { e ->
                    logger.severe("[Database] Failed to update XUID for ${player.username}: ${e.message}")
                    null
                }

                // --- LEGACY: AcctAPI Cache & Plugin Message ---
                AcctAPI.setCacheXuid(player.uniqueId, xuid)
                sendBedrockSyncData(player, xuid, os)
                logger.info("[Legacy-Sync] Cached and sent XUID ($xuid) for ${player.username} to backend.")
            }
        } catch (e: NoClassDefFoundError) {
            // Floodgate API class not found (plugin not installed), safely ignore
        } catch (e: NullPointerException) {
            // Floodgate API is present but getInstance() returned null or internal NPE occurred
            logger.warning("[Bedrock] Could not fetch Floodgate data for ${player.username}: Floodgate API is not fully initialized.")
        } catch (e: Exception) {
            logger.warning("[Bedrock] Error processing Floodgate data: ${e.message}")
        }
    }

    private fun sendBedrockSyncData(player: Player, xuid: String, os: String) {
        val out: ByteArrayDataOutput = ByteStreams.newDataOutput()
        out.writeUTF("SyncBedrockData")
        out.writeUTF(player.uniqueId.toString())
        out.writeUTF(xuid)
        out.writeUTF(os)

        player.currentServer.ifPresent { server ->
            server.sendPluginMessage(AcctVelocity.API_CHANNEL, out.toByteArray())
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
        val player = event.player
        val reason = kickReasons.remove(player.uniqueId)

        logger.info("Player ${player.username} left the network (Reason: ${reason ?: "Logged out"}).")

        discordManager?.sendLeaveMessage(player.username, player.uniqueId, reason)
        sendNetworkLeaveSignal(player.uniqueId)
    }

    private fun sendNetworkLeaveSignal(playerUuid: UUID) {
        val out: ByteArrayDataOutput = ByteStreams.newDataOutput()
        out.writeUTF("PlayerNetworkLeave")
        out.writeUTF(playerUuid.toString())

        val targetServer = proxy.getServer("lobby").orElse(null)
            ?: proxy.allServers.firstOrNull()

        targetServer?.sendPluginMessage(AcctVelocity.API_CHANNEL, out.toByteArray())
    }
}
