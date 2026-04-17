package acct.manager

import acct.AcctVelocity
import com.velocitypowered.api.proxy.Player
import net.skinsrestorer.api.SkinsRestorerProvider
import net.skinsrestorer.api.exception.DataRequestException

object SkinBridgeManager {
    private var hasSkinsRestorer = false
    private var apiChecked = false

    fun init() {
        // ให้แจ้งเตือนเฉยๆ ไม่ต้องรีบเช็คและบล็อคถาวรตอนเปิดเซิร์ฟเวอร์
        // เพราะ SkinsRestorer ต้องใช้เวลาเชื่อมต่อ MongoDB ก่อน API ถึงจะพร้อม
        AcctVelocity.plugin.logger.info("⏳ [SkinBridge] SkinBridge initialized. API will be hooked when the first player joins.")
    }

    // สร้างฟังก์ชันเช็ค API แบบหน้างาน (ทำครั้งเดียวตอนมีคนเข้าเกม)
    private fun checkApiReady(): Boolean {
        if (hasSkinsRestorer) return true

        try {
            Class.forName("net.skinsrestorer.api.SkinsRestorerProvider")
            SkinsRestorerProvider.get() // แค่เรียกเพื่อเช็คว่า Exception ไหม ไม่ต้องเก็บตัวแปร

            if (!apiChecked) {
                AcctVelocity.plugin.logger.info("✅ [SkinBridge] Successfully hooked into SkinsRestorer API v15+.")
                apiChecked = true
            }
            hasSkinsRestorer = true
            return true
        } catch (_: IllegalStateException) {
            // ถ้ายังไม่พร้อม ให้รอไปก่อน อย่าเพิ่ง false ถาวร
            AcctVelocity.plugin.logger.warning("⏳ [SkinBridge] SkinsRestorer is still loading its database... Waiting for it to be ready.")
            return false
        } catch (e: Exception) {
            if (!apiChecked) {
                AcctVelocity.plugin.logger.warning("❌ [SkinBridge] SkinsRestorer API not found or error: ${e.message}")
                apiChecked = true
            }
            return false
        }
    }

    /**
     * สั่ง Apply สกินให้ผู้เล่นโดยตรงผ่าน API ของ SkinsRestorer ที่อยู่บน Velocity
     */
    fun applySkin(player: Player, skinName: String) {
        // เช็คก่อนว่า API ของ SkinsRestorer โหลดเสร็จหรือยัง
        if (!checkApiReady()) {
            AcctVelocity.plugin.logger.warning("⚠️ [SkinBridge] Cannot apply skin, SkinsRestorer is still loading or not available.")
            return
        }

        try {
            val api = SkinsRestorerProvider.get()
            val skinApplier = api.getSkinApplier(Player::class.java)
            val skinDataOpt = api.skinStorage.findOrCreateSkinData(skinName)

            if (skinDataOpt.isPresent) {
                val skinIdentifier = skinDataOpt.get().identifier
                skinApplier.applySkin(player, skinIdentifier)
                AcctVelocity.plugin.logger.info("✅ [SkinBridge] Applied skin '$skinName' directly to ${player.username}.")
            } else {
                AcctVelocity.plugin.logger.warning("⚠️ [SkinBridge] Could not find or create skin data for '$skinName'.")
            }
        } catch (e: IllegalStateException) {
            AcctVelocity.plugin.logger.severe("🔥 [SkinBridge] CRITICAL: ${e.message}. Is 'Proxy: Enabled' set to 'false' in Velocity's SkinsRestorer config?")
        } catch (e: DataRequestException) {
            AcctVelocity.plugin.logger.warning("⚠️ [SkinBridge] Data request failed for skin '$skinName': ${e.message}")
        } catch (e: Exception) {
            AcctVelocity.plugin.logger.warning("🔥 [SkinBridge] An unexpected error occurred while applying skin for ${player.username}: ${e.message}")
        }
    }
}