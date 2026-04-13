package acct.manager

import acct.AcctVelocity
import com.velocitypowered.api.proxy.Player
import net.skinsrestorer.api.SkinsRestorerProvider
import java.util.concurrent.CompletableFuture

object SkinBridgeManager {
    private var hasSkinsRestorer = false

    fun init() {
        try {
            // ตรวจสอบว่ามี Class ของ API อยู่จริงไหม
            Class.forName("net.skinsrestorer.api.SkinsRestorerProvider")
            hasSkinsRestorer = true
            AcctVelocity.plugin.logger.info("✅ [SkinBridge] Successfully hooked into SkinsRestorer API v15+")
        } catch (_: ClassNotFoundException) {
            hasSkinsRestorer = false
            AcctVelocity.plugin.logger.warning("❌ [SkinBridge] SkinsRestorer API not found!")
        }
    }

    fun applySkin(player: Player, skinName: String) {
        if (!hasSkinsRestorer) return

        CompletableFuture.runAsync {
            try {
                val api = SkinsRestorerProvider.get()
                val skinStorage = api.skinStorage
                val playerStorage = api.playerStorage

                // 1. ค้นหาหรือสร้างข้อมูลสกินจากชื่อ
                val skinDataOpt = skinStorage.findOrCreateSkinData(skinName)

                if (skinDataOpt.isPresent) {
                    val skinData = skinDataOpt.get()

                    // 2. บันทึก ID สกินลงในฐานข้อมูล/ไฟล์ของผู้เล่น
                    playerStorage.setSkinIdOfPlayer(player.uniqueId, skinData.identifier)

                    // 3. วิธีแก้บัค 'skinApplier': ต้องระบุ Class ของ Player เข้าไปด้วย
                    val applier = api.getSkinApplier(Player::class.java)
                    applier.applySkin(player)

                    AcctVelocity.plugin.logger.info("✨ [SkinBridge] Applied skin '$skinName' to ${player.username}")
                } else {
                    AcctVelocity.plugin.logger.warning("⚠️ [SkinBridge] Could not find skin data for '$skinName'")
                }

            } catch (e: Exception) {
                // เปลี่ยนจาก .error เป็น .warning เพื่อเลี่ยง unresolved reference
                AcctVelocity.plugin.logger.warning("🔥 [SkinBridge] Error applying skin for ${player.username}: ${e.message}")
            }
        }
    }
}
