package acct.handler

import acct.AcctVelocity
import acct.api.PlayerAccount
import acct.manager.PendingRequestManager
import acct.security.PluginMessageSigner
import com.velocitypowered.api.proxy.ProxyServer
import java.util.Optional
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * Asks the AcctMN Paper backend over `acct:api` and waits for a reply.
 */
class VelocityApiHandler(private val server: ProxyServer) {

    private fun <T> createAndSendRequest(subChannel: String, vararg args: String): CompletableFuture<T> {
        val future = CompletableFuture<T>()
        val requestId = UUID.randomUUID()

        val bridgeServer = server.allServers.firstOrNull { it.playersConnected.isNotEmpty() }
        if (bridgeServer == null) {
            future.completeExceptionally(
                IllegalStateException("No downstream servers with players available to bridge API request.")
            )
            return future
        }

        val secret = AcctVelocity.plugin.mainConfig.proxySecret
        if (!PluginMessageSigner.isSecretConfigured(secret)) {
            future.completeExceptionally(IllegalStateException("proxy-secret is not configured."))
            return future
        }

        PendingRequestManager.add(requestId, future)
        val payload = PluginMessageSigner.writeSigned(
            secret,
            subChannel,
            requestId.toString(),
            *args
        )
        bridgeServer.sendPluginMessage(AcctVelocity.API_CHANNEL, payload)

        server.scheduler.buildTask(AcctVelocity.plugin, Runnable {
            PendingRequestManager.getAndRemove(requestId)?.let {
                if (!it.isDone) {
                    it.completeExceptionally(
                        TimeoutException("AcctMN API request '$subChannel' (ID: $requestId) timed out after 5 seconds.")
                    )
                }
            }
        }).delay(5, TimeUnit.SECONDS).schedule()

        return future
    }

    private fun sendFireAndForget(subChannel: String, vararg args: String): CompletableFuture<Void> {
        val bridgeServer = server.allServers.firstOrNull { it.playersConnected.isNotEmpty() }
        val secret = AcctVelocity.plugin.mainConfig.proxySecret
        if (bridgeServer != null && PluginMessageSigner.isSecretConfigured(secret)) {
            val payload = PluginMessageSigner.writeSigned(
                secret,
                subChannel,
                "FIRE_AND_FORGET",
                *args
            )
            bridgeServer.sendPluginMessage(AcctVelocity.API_CHANNEL, payload)
        }
        return CompletableFuture.completedFuture(null)
    }

    fun isRegistered(playerName: String): CompletableFuture<Boolean> =
        createAndSendRequest("isRegistered", playerName)

    fun isRegistered(uuid: UUID): CompletableFuture<Boolean> =
        createAndSendRequest("isRegisteredUUID", uuid.toString())

    fun getPlayerAccount(playerName: String): CompletableFuture<Optional<PlayerAccount>> =
        createAndSendRequest("getPlayerAccount", playerName)

    fun getPlayerAccount(uuid: UUID): CompletableFuture<Optional<PlayerAccount>> =
        createAndSendRequest("getPlayerAccountUUID", uuid.toString())

    fun isAuthenticated(uuid: UUID): CompletableFuture<Boolean> =
        createAndSendRequest("isAuthenticated", uuid.toString())

    fun getUuidByDiscordId(discordId: String): CompletableFuture<Optional<UUID>> =
        createAndSendRequest("getUuidByDiscordId", discordId)

    fun getDiscordId(playerName: String): CompletableFuture<Optional<String>> =
        createAndSendRequest("getDiscordId", playerName)

    fun getDiscordId(playerUUID: UUID): CompletableFuture<Optional<String>> =
        createAndSendRequest("getDiscordIdByUUID", playerUUID.toString())

    fun getXuid(playerName: String): CompletableFuture<Optional<String>> =
        createAndSendRequest("getXuid", playerName)

    fun getXuid(playerUUID: UUID): CompletableFuture<Optional<String>> =
        createAndSendRequest("getXuidByUUID", playerUUID.toString())

    fun forceChangePassword(playerName: String, newPassword: String): CompletableFuture<Void> =
        sendFireAndForget("forceChangePassword", playerName, newPassword)

    fun forceChangePassword(uuid: UUID, newPassword: String): CompletableFuture<Void> =
        sendFireAndForget("forceChangePasswordUUID", uuid.toString(), newPassword)

    fun forceDeleteAccount(playerName: String): CompletableFuture<Void> =
        sendFireAndForget("forceDeleteAccount", playerName)

    fun forceDeleteAccount(uuid: UUID): CompletableFuture<Void> =
        sendFireAndForget("forceDeleteAccountUUID", uuid.toString())

    fun shutdown() {
        PendingRequestManager.forceCompleteAll(IllegalStateException("AcctVelocity API is shutting down."))
    }
}
