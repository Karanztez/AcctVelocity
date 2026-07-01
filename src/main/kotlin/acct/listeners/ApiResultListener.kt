package acct.listeners

import AcctAPI.api.PlayerAccount
import acct.AcctVelocity
import acct.manager.PendingRequestManager
import com.velocitypowered.api.event.Subscribe
import com.velocitypowered.api.event.connection.PluginMessageEvent
import com.velocitypowered.api.proxy.ServerConnection
import java.io.ByteArrayInputStream
import java.io.DataInputStream
import java.util.*
import java.util.concurrent.CompletableFuture

class ApiResultListener {

    @Subscribe
    fun onPluginMessage(event: PluginMessageEvent) {
        if (event.identifier != AcctVelocity.API_CHANNEL) return
        if (event.source !is ServerConnection) return

        val stream = DataInputStream(ByteArrayInputStream(event.data))
        try {
            val subChannel = stream.readUTF()

            // --- NEW: Handle AuthSuccess from backend ---
            if (subChannel == "AuthSuccess") {
                val uuid = UUID.fromString(stream.readUTF())
                AcctVelocity.plugin.authenticatedSessions.put(uuid, true)
                AcctVelocity.plugin.logger.info("[ProxyAuth] Received AuthSuccess for $uuid from backend.")
                return
            }

            val requestIdStr = stream.readUTF()

            if (requestIdStr == "FIRE_AND_FORGET") return

            val requestId = UUID.fromString(requestIdStr)
            val future = PendingRequestManager.getAndRemove(requestId) ?: return

            when (subChannel) {
                "isRegistered", "isRegisteredUUID", "isAuthenticated" -> {
                    safelyComplete(future, stream.readBoolean())
                }

                "getPlayerAccount", "getPlayerAccountUUID" -> {
                    handleGetPlayerAccount(stream, future)
                }

                "getUuidByDiscordId" -> {
                    val found = stream.readBoolean()
                    val result = if (found) Optional.of(UUID.fromString(stream.readUTF())) else Optional.empty<UUID>()
                    safelyComplete(future, result)
                }

                "getDiscordId", "getDiscordIdByUUID", "getXuid", "getXuidByUUID" -> {
                    val found = stream.readBoolean()
                    val result = if (found) Optional.of(stream.readUTF()) else Optional.empty<String>()
                    safelyComplete(future, result)
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    /**
     * Helper function to safely complete a CompletableFuture with an unchecked cast.
     * This is necessary because the type information is lost due to type erasure
     * when futures are stored in the PendingRequestManager.
     */
    private fun <T> safelyComplete(future: CompletableFuture<*>, value: T) {
        @Suppress("UNCHECKED_CAST")
        (future as CompletableFuture<T>).complete(value)
    }

    private fun handleGetPlayerAccount(stream: DataInputStream, future: CompletableFuture<*>) {
        val found = stream.readBoolean()
        if (found) {
            try {
                // 🌟 อัปเกรด: อ่านครบ 9 ฟิลด์ตาม Record PlayerAccount ตัวใหม่
                val account = PlayerAccount(
                    UUID.fromString(stream.readUTF()), // 1. uuid
                    stream.readUTF(),                 // 2. username
                    stream.readUTF(),                 // 3. realName
                    stream.readUTF(),                 // 4. ipAddress
                    stream.readLong(),                // 5. regDate
                    stream.readLong(),                // 6. lastLogin
                    stream.readUTF(),                 // 7. discordId
                    stream.readUTF(),                 // 8. skinName
                    stream.readUTF()                  // 9. xuid (ตัวใหม่!)
                )
                safelyComplete(future, Optional.of(account))
            } catch (e: Exception) {
                future.completeExceptionally(e)
            }
        } else {
            safelyComplete(future, Optional.empty<PlayerAccount>())
        }
    }
}