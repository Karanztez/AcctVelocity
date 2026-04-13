package acct.handler

import AcctAPI.api.ApiHandler
import AcctAPI.api.PlayerAccount
import acct.AcctVelocity
import acct.manager.PendingRequestManager
import com.velocitypowered.api.proxy.ProxyServer
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.util.*
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

@Suppress("unused")
class VelocityApiHandler(private val server: ProxyServer) : ApiHandler {

    /**
     * ตัวช่วยส่ง Request ไปยัง Spigot/Paper และรอรับคำตอบ
     */
    private fun <T> createAndSendRequest(subChannel: String, vararg args: String): CompletableFuture<T> {
        val future = CompletableFuture<T>()
        val requestId = UUID.randomUUID()

        // หาเซิร์ฟเวอร์ที่มีผู้เล่นออนไลน์เพื่อใช้เป็นสะพานส่ง Plugin Message
        val bridgeServer = server.allServers.firstOrNull { it.playersConnected.isNotEmpty() }

        if (bridgeServer == null) {
            future.completeExceptionally(IllegalStateException("No downstream servers with players available to bridge API request."))
            return future
        }

        val stream = ByteArrayOutputStream()
        val out = DataOutputStream(stream)
        out.writeUTF(subChannel)
        out.writeUTF(requestId.toString())
        args.forEach { out.writeUTF(it) }

        PendingRequestManager.add(requestId, future)
        bridgeServer.sendPluginMessage(AcctVelocity.API_CHANNEL, stream.toByteArray())

        // ระบบ Timeout 5 วินาที
        server.scheduler.buildTask(AcctVelocity.plugin, Runnable {
            PendingRequestManager.getAndRemove(requestId)?.let {
                if (!it.isDone) {
                    it.completeExceptionally(TimeoutException("AcctAPI request '$subChannel' (ID: $requestId) timed out after 5 seconds."))
                }
            }
        }).delay(5, TimeUnit.SECONDS).schedule()

        return future
    }

    /**
     * ส่งคำสั่งแบบไม่ต้องรอคำตอบ (Fire and Forget)
     */
    private fun sendFireAndForget(subChannel: String, vararg args: String): CompletableFuture<Void> {
        val bridgeServer = server.allServers.firstOrNull { it.playersConnected.isNotEmpty() }
        if (bridgeServer != null) {
            val stream = ByteArrayOutputStream()
            val out = DataOutputStream(stream)
            out.writeUTF(subChannel)
            out.writeUTF("FIRE_AND_FORGET") // ไม่ต้องมี Request ID จริง
            args.forEach { out.writeUTF(it) }
            bridgeServer.sendPluginMessage(AcctVelocity.API_CHANNEL, stream.toByteArray())
        }
        return CompletableFuture.completedFuture(null)
    }

    // --- Implementation of ApiHandler (v1.0.8) ---

    override fun isRegistered(playerName: String): CompletableFuture<Boolean> = createAndSendRequest("isRegistered", playerName)
    override fun isRegistered(uuid: UUID): CompletableFuture<Boolean> = createAndSendRequest("isRegisteredUUID", uuid.toString())

    override fun getPlayerAccount(playerName: String): CompletableFuture<Optional<PlayerAccount>> = createAndSendRequest("getPlayerAccount", playerName)
    override fun getPlayerAccount(uuid: UUID): CompletableFuture<Optional<PlayerAccount>> = createAndSendRequest("getPlayerAccountUUID", uuid.toString())

    override fun isAuthenticated(uuid: UUID): CompletableFuture<Boolean> = createAndSendRequest("isAuthenticated", uuid.toString())

    override fun getUuidByDiscordId(discordId: String): CompletableFuture<Optional<UUID>> = createAndSendRequest("getUuidByDiscordId", discordId)

    override fun getDiscordId(playerName: String): CompletableFuture<Optional<String>> = createAndSendRequest("getDiscordId", playerName)
    override fun getDiscordId(playerUUID: UUID): CompletableFuture<Optional<String>> = createAndSendRequest("getDiscordIdByUUID", playerUUID.toString())

    // 🌟 เมธอดใหม่สำหรับระบบ Bedrock/XUID 🌟
    override fun getXuid(playerName: String): CompletableFuture<Optional<String>> = createAndSendRequest("getXuid", playerName)
    override fun getXuid(playerUUID: UUID): CompletableFuture<Optional<String>> = createAndSendRequest("getXuidByUUID", playerUUID.toString())

    override fun forceChangePassword(playerName: String, newPassword: String): CompletableFuture<Void> = sendFireAndForget("forceChangePassword", playerName, newPassword)
    override fun forceChangePassword(uuid: UUID, newPassword: String): CompletableFuture<Void> = sendFireAndForget("forceChangePasswordUUID", uuid.toString(), newPassword)

    override fun forceDeleteAccount(playerName: String): CompletableFuture<Void> = sendFireAndForget("forceDeleteAccount", playerName)
    override fun forceDeleteAccount(uuid: UUID): CompletableFuture<Void> = sendFireAndForget("forceDeleteAccountUUID", uuid.toString())

    override fun shutdown() {
        PendingRequestManager.forceCompleteAll(IllegalStateException("AcctAPI is shutting down (Velocity)."))
    }
}