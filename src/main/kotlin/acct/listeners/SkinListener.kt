package acct.listeners

import acct.AcctVelocity
import acct.database.DatabaseManager
import acct.manager.SkinBridgeManager
import com.velocitypowered.api.event.Subscribe
import com.velocitypowered.api.event.connection.PostLoginEvent
import com.velocitypowered.api.proxy.Player
import org.geysermc.floodgate.api.FloodgateApi

class SkinListener(private val dbManager: DatabaseManager) {

    /**
     * ใช้ PostLoginEvent เพื่อให้แน่ใจว่า API อื่นๆ (เช่น Floodgate) พร้อมใช้งานแล้ว
     * ก่อนที่จะดำเนินการเกี่ยวกับสกิน
     */
    @Subscribe
    fun onPlayerPostLogin(event: PostLoginEvent) {
        val player = event.player
        val uuid = player.uniqueId.toString()

        AcctVelocity.plugin.logger.info("[SkinListener] -----------------------------------------")
        AcctVelocity.plugin.logger.info("[SkinListener] Checking player: ${player.username} (UUID: $uuid)")
        
        // ตรวจสอบและข้ามการทำงานถ้าเป็นผู้เล่น Bedrock (Floodgate)
        if (isFloodgatePlayer(player)) {
            AcctVelocity.plugin.logger.info("[SkinListener] > Identified as Bedrock player. Skipping skin apply.")
            AcctVelocity.plugin.logger.info("[SkinListener] -----------------------------------------")
            return
        }

        // การทำงานสำหรับผู้เล่น Java เท่านั้น
        AcctVelocity.plugin.logger.info("[SkinListener] > Identified as Java player. Proceeding with skin check.")
        
        try {
            // 1. ดึงข้อมูลสกินจาก Database ของเรา
            val accountOpt = dbManager.getPlayerAccount(player.uniqueId)
            var targetSkin = player.username // ค่าเริ่มต้น: ใช้ชื่อตัวเอง

            if (accountOpt.isPresent) {
                val customSkinName = accountOpt.get().skinName
                if (!customSkinName.isNullOrBlank()) {
                    targetSkin = customSkinName // ถ้ามีใน DB ให้ใช้ค่าจาก DB
                    AcctVelocity.plugin.logger.info("[SkinListener]   > Found custom skin in DB: $targetSkin")
                } else {
                    AcctVelocity.plugin.logger.info("[SkinListener]   > No custom skin in DB. Using default: $targetSkin")
                }
            } else {
                AcctVelocity.plugin.logger.info("[SkinListener]   > Account not found in DB. Using default: $targetSkin")
            }

            // 2. สั่งให้ SkinBridgeManager "ยัด" สกินใส่ผู้เล่นโดยตรง
            AcctVelocity.plugin.logger.info("[SkinListener] > Preparing to apply skin '$targetSkin' for ${player.username}.")
            SkinBridgeManager.applySkin(player, targetSkin)

        } catch (e: Exception) {
            AcctVelocity.plugin.logger.warning("[SkinListener] Error during post-login skin sync for ${player.username}: ${e.message}")
        }
        
        AcctVelocity.plugin.logger.info("[SkinListener] -----------------------------------------")
    }

    /**
     * Helper function to safely check for a Floodgate player.
     * This is the most robust method, checking the UUID format first.
     */
    private fun isFloodgatePlayer(player: Player): Boolean {
        val uuidStr = player.uniqueId.toString()
        AcctVelocity.plugin.logger.info("[SkinListener]   > Checking Floodgate status...")

        // 1. ตรวจสอบจาก UUID (วิธีที่น่าเชื่อถือและเร็วที่สุด)
        //    UUID ของผู้เล่น Floodgate จะมีรูปแบบเฉพาะที่ขึ้นต้นด้วย "00000000-0000-0000-"
        if (uuidStr.startsWith("00000000-0000-0000-")) {
            AcctVelocity.plugin.logger.info("[SkinListener]     -> Matched Bedrock UUID pattern (Starts with 00000000-0000-0000-)")
            return true
        }
        
        // สำหรับ UUID v3/v4 ปกติของ Java จะไม่ขึ้นต้นด้วย 00000000-0000-0000-
        AcctVelocity.plugin.logger.info("[SkinListener]     -> Did not match Bedrock UUID pattern.")

        // 2. ตรวจสอบผ่าน API เป็นวิธีสำรอง
        return try {
            val isFloodgateApi = FloodgateApi.getInstance()?.isFloodgatePlayer(player.uniqueId) ?: false
            AcctVelocity.plugin.logger.info("[SkinListener]     -> Floodgate API result: $isFloodgateApi")
            isFloodgateApi
        } catch (e: NoClassDefFoundError) {
            AcctVelocity.plugin.logger.info("[SkinListener]     -> Floodgate API not found (NoClassDefFoundError).")
            false
        } catch (e: IllegalStateException) {
            AcctVelocity.plugin.logger.warning("[SkinListener]     -> Floodgate API was not ready.")
            false
        }
    }
}
