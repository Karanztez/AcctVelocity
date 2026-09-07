package acct.listeners

import acct.AcctVelocity
import acct.api.PlayerAccount
import acct.manager.PendingRequestManager
import acct.security.PluginMessageSigner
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
        event.result = PluginMessageEvent.ForwardResult.handled()

        val stream = DataInputStream(ByteArrayInputStream(event.data))
        try {
            val subChannel = stream.readUTF()

            if (subChannel == "AuthSuccess") {
                val uuid = UUID.fromString(stream.readUTF())
                if (AcctVelocity.plugin.isProxyCommandListenerReady()) {
                    AcctVelocity.plugin.proxyCommandListener.markAuthenticated(uuid)
                } else {
                    AcctVelocity.plugin.authenticatedSessions.put(uuid, true)
                }
                AcctVelocity.plugin.logger.info("[AcctMN] AuthSuccess for $uuid")
                return
            }

            if (subChannel == "UpdateCommandBlock") {
                val uuid = UUID.fromString(stream.readUTF())
                val block = stream.readBoolean()
                if (AcctVelocity.plugin.isProxyCommandListenerReady()) {
                    AcctVelocity.plugin.proxyCommandListener.setCommandBlocked(uuid, block)
                }
                AcctVelocity.plugin.logger.info("[AcctMN] UpdateCommandBlock uuid=$uuid block=$block")
                return
            }

            if (subChannel == "SpamIpBan" || subChannel == "SpamIpUnban") {
                val timestamp = stream.readLong()
                val hmac = stream.readUTF()
                val secret = AcctVelocity.plugin.mainConfig.proxySecret
                if (subChannel == "SpamIpBan") {
                    val uuid = stream.readUTF()
                    val name = stream.readUTF()
                    val ip = stream.readUTF()
                    val expiresAt = stream.readUTF().toLong()
                    if (!PluginMessageSigner.verify(secret, hmac, subChannel, timestamp.toString(), uuid, name, ip, expiresAt.toString())) {
                        AcctVelocity.plugin.logger.warning("[Anti-Spam] Dropped unsigned SpamIpBan")
                        return
                    }
                    AcctVelocity.plugin.spamIpManager.ban(uuid, name, ip, expiresAt)
                } else {
                    val name = stream.readUTF()
                    if (!PluginMessageSigner.verify(secret, hmac, subChannel, timestamp.toString(), name)) {
                        AcctVelocity.plugin.logger.warning("[Anti-Spam] Dropped unsigned SpamIpUnban")
                        return
                    }
                    AcctVelocity.plugin.spamIpManager.unban(name)
                }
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