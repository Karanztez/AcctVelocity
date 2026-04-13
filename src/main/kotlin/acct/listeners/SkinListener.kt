package acct.listeners

import acct.AcctVelocity
import acct.database.DatabaseManager
import acct.manager.SkinBridgeManager
import com.velocitypowered.api.event.Subscribe
import com.velocitypowered.api.event.player.ServerPostConnectEvent
import org.geysermc.floodgate.api.FloodgateApi
import java.util.concurrent.CompletableFuture

class SkinListener(private val dbManager: DatabaseManager) {

    @Subscribe
    fun onServerPostConnect(event: ServerPostConnectEvent) {
        val player = event.player

        // ทำงานเฉพาะตอนที่ผู้เล่นเชื่อมต่อเข้าเซิร์ฟเวอร์ครั้งแรก (ตอนผ่าน Proxy)
        if (event.previousServer != null) return

        CompletableFuture.runAsync {
            try {
                // 1. ตรวจสอบก่อนว่าผู้เล่นคนนี้เป็นผู้เล่น Bedrock (Floodgate) หรือไม่
                // ถ้าเป็น ให้ข้ามการดึงสกิน เพื่อป้องกันไม่ให้ SkinsRestorer ไปกวน Geyser
                try {
                    val floodgate = FloodgateApi.getInstance()
                    if (floodgate != null && floodgate.isFloodgatePlayer(player.uniqueId)) {
                        return@runAsync
                    }
                } catch (_: NoClassDefFoundError) {
                    // หากไม่มีปลั๊กอิน Floodgate ติดตั้งอยู่ ให้ปล่อยผ่านไปทำงานต่อได้ปกติ
                }

                // 2. ดึงข้อมูลสกินจาก Database
                val accountOpt = dbManager.getPlayerAccount(player.uniqueId)
                var targetSkin = player.username // ค่าเริ่มต้นคือให้ดึงตามชื่อผู้เล่นเลย (สมมติว่าเป็นไอดีแท้)

                if (accountOpt.isPresent) {
                    val account = accountOpt.get()
                    val customSkinName = account.skinName

                    // หากพบว่าผู้เล่นมีการตั้งค่า Premium Skin Name ไว้ ให้ใช้ชื่อนั้นแทน
                    if (!customSkinName.isNullOrBlank()) {
                        targetSkin = customSkinName
                    }
                }

                // 3. ส่งข้อมูลไปที่ SkinBridgeManager เพื่อเปลี่ยนสกินให้ทันที
                AcctVelocity.plugin.logger.info("[SkinListener] Synchronizing skin '$targetSkin' for ${player.username}")
                SkinBridgeManager.applySkin(player, targetSkin)

            } catch (e: Exception) {
                AcctVelocity.plugin.logger.warning("[SkinListener] Error during skin sync for ${player.username}: ${e.message}")
            }
        }
    }
}