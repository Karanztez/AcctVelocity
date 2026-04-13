package acct.manager

import acct.AcctVelocity
import acct.LangConfig
import acct.DiscordConfig
import net.dv8tion.jda.api.EmbedBuilder
import net.dv8tion.jda.api.JDA
import net.dv8tion.jda.api.JDABuilder
import net.dv8tion.jda.api.requests.GatewayIntent
import net.dv8tion.jda.api.utils.FileUpload
import java.awt.Color
import java.time.Instant
import java.util.UUID
import java.util.logging.Logger

class DiscordManager(
    private val mainConfig: DiscordConfig,
    private val langConfig: LangConfig,
    private val logger: Logger
) {
    @Volatile
    private var jda: JDA? = null

    val isEnabled: Boolean
        get() = mainConfig.enabled && jda != null

    fun start() {
        if (!mainConfig.enabled) return

        val token = mainConfig.botToken
        if (token.isBlank() || token == "YOUR_BOT_TOKEN_HERE") return

        try {
            jda = JDABuilder.createDefault(token)
                .enableIntents(
                    GatewayIntent.GUILD_MESSAGES,
                    GatewayIntent.MESSAGE_CONTENT,
                    GatewayIntent.GUILD_MEMBERS
                )
                .build()
                .awaitReady()
            logger.info("Successfully connected to Discord as ${jda?.selfUser?.asTag}")
        } catch (e: Exception) {
            logger.severe("Could not establish Discord connection: ${e.message}")
        }
    }

    fun sendJoinMessage(playerName: String, playerUUID: UUID) {
        if (!isEnabled) return
        buildAndSendEmbed(playerName, playerUUID, true)
    }

    fun sendLeaveMessage(playerName: String, playerUUID: UUID, reason: String? = null) {
        if (!isEnabled) return
        buildAndSendEmbed(playerName, playerUUID, false, reason)
    }

    /**
     * สร้างและส่ง Embed โดยใช้ ProfileManager เพื่อดึง Avatar
     */
    private fun buildAndSendEmbed(playerName: String, playerUUID: UUID, isJoin: Boolean, reason: String? = null) {
        AcctVelocity.plugin.server.scheduler.buildTask(AcctVelocity.plugin, Runnable {
            // ดึง XUID จากฐานข้อมูล (อาจจะเป็น null ถ้าเป็นผู้เล่น Java)
            val xuid = AcctVelocity.dbManager.getXuid(playerUUID)

            // ส่งข้อมูลทั้งหมดให้ ProfileManager จัดการ
            ProfileManager.getAvatar(playerUUID, playerName, xuid).thenAccept { avatarResult ->
                val eb = EmbedBuilder()
                var fileUpload: FileUpload? = null

                when (avatarResult) {
                    is AvatarResult.AsUrl -> { // สำหรับ Java หรือ Fallback
                        eb.setAuthor(getTitle(isJoin, playerName, reason), null, avatarResult.url)
                        eb.setThumbnail(avatarResult.url)
                    }
                    is AvatarResult.AsImage -> { // สำหรับ Bedrock ที่ตัดรูปเอง
                        fileUpload = FileUpload.fromData(avatarResult.stream, avatarResult.fileName)
                        eb.setAuthor(getTitle(isJoin, playerName, reason), null, "attachment://${avatarResult.fileName}")
                        eb.setThumbnail("attachment://${avatarResult.fileName}")
                    }
                }

                eb.setColor(getColor(isJoin, reason))
                eb.setDescription(getDescription(isJoin, playerName, reason))
                eb.setTimestamp(Instant.now())
                eb.setFooter("Network Security", jda?.selfUser?.avatarUrl)

                sendEmbed(eb, fileUpload)
            }
        }).schedule()
    }

    // --- Helper functions to reduce code duplication ---

    private fun getTitle(isJoin: Boolean, playerName: String, reason: String?): String {
        val template = if (isJoin) {
            langConfig.joinMessageTitle
        } else {
            if (!reason.isNullOrEmpty()) langConfig.leaveMessageWithReasonTitle else langConfig.leaveMessageTitle
        }
        return template.replace("{player}", playerName)
    }

    private fun getDescription(isJoin: Boolean, playerName: String, reason: String?): String {
        val template = if (isJoin) {
            langConfig.joinMessageDescription
        } else {
            if (!reason.isNullOrEmpty()) langConfig.leaveMessageWithReasonDescription else langConfig.leaveMessageDescription
        }
        return template.replace("{player}", playerName).let {
            if (reason != null) it.replace("{reason}", reason) else it
        }
    }

    private fun getColor(isJoin: Boolean, reason: String?): Color {
        val hex = if (isJoin) {
            langConfig.joinMessageColor
        } else {
            if (!reason.isNullOrEmpty()) langConfig.leaveMessageWithReasonColor else langConfig.leaveMessageColor
        }
        return safeColor(hex)
    }

    private fun sendEmbed(embedBuilder: EmbedBuilder, fileUpload: FileUpload?) {
        val currentJda = jda ?: return
        val channelIdString = mainConfig.channelId
        if (channelIdString.isBlank() || channelIdString == "YOUR_BOT_TOKEN_HERE") return

        val channelId = try { channelIdString.toLong() } catch (_: NumberFormatException) { return }
        if (channelId <= 0L) return

        val channel = currentJda.getTextChannelById(channelId)
        if (channel != null) {
            val messageAction = channel.sendMessageEmbeds(embedBuilder.build())
            if (fileUpload != null) {
                messageAction.addFiles(fileUpload)
            }
            messageAction.queue(null) { logger.severe("Discord API Error in channel: $channelId") }
        } else {
            logger.warning("Target Discord channel not found (ID: $channelId)")
        }
    }

    private fun safeColor(hex: String?): Color {
        if (hex.isNullOrEmpty()) return Color.GRAY
        return try {
            Color.decode(if (hex.startsWith("#")) hex else "#$hex")
        } catch (_: Exception) {
            Color.GRAY
        }
    }

    fun stop() {
        jda?.shutdown()
    }
}
