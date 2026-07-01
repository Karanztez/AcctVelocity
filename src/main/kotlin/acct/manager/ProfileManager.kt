package acct.manager

import java.util.UUID
import java.util.concurrent.CompletableFuture

/**
 * คลาสสำหรับดึงข้อมูลโปรไฟล์จาก mcprofile.io สำหรับทั้ง Java และ Bedrock
 */
object ProfileManager {
    fun getAvatar(uuid: UUID, playerName: String, xuid: String?): CompletableFuture<AvatarResult> {
        return if (!xuid.isNullOrEmpty()) {
            // --- BEDROCK PLAYER ---
            BedrockSkinManager.getAvatar(xuid)
        } else {
            // --- JAVA PLAYER ---
            JavaSkinManager.getAvatar(uuid, playerName)
        }
    }
}
