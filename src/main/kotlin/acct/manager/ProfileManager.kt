package acct.manager

import java.util.UUID
import java.util.concurrent.CompletableFuture

/**
 * คลาสสำหรับดึงข้อมูลโปรไฟล์จาก mcprofile.io สำหรับทั้ง Java และ Bedrock
 */
object ProfileManager {
    fun getAvatar(uuid: UUID, playerName: String, xuid: String?): CompletableFuture<AvatarResult> {
        if (!xuid.isNullOrEmpty()) {
            // --- BEDROCK PLAYER ---
            return BedrockSkinManager.getAvatar(xuid)
        } else {
            // --- JAVA PLAYER ---
            return JavaSkinManager.getAvatar(uuid, playerName)
        }
    }
}
