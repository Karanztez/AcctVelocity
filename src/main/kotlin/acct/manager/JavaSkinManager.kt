package acct.manager

import acct.AcctVelocity
import com.google.gson.Gson
import java.net.HttpURLConnection
import java.net.URI
import java.util.UUID
import java.util.concurrent.CompletableFuture

object JavaSkinManager {
    private val gson = Gson()
    private const val BASE_URL = "https://mcprofile.io/api/v1"

    fun getAvatar(uuid: UUID, playerName: String): CompletableFuture<AvatarResult> {
        return CompletableFuture.supplyAsync {
            try {
                // 1. ดึงชื่อสกิน (Premium Skin Name) จาก Database โดยตรง
                val skinName = AcctVelocity.dbManager.getSkinName(uuid)

                if (!skinName.isNullOrBlank()) {
                    // หากมีชื่อสกินบันทึกอยู่ในฐานข้อมูล สามารถนำไปดึงรูปภาพหัวได้ทันที
                    return@supplyAsync AvatarResult.AsUrl("https://mc-heads.net/avatar/$skinName")
                }

                // 2. ถ้าไม่มีชื่อสกินในฐานข้อมูล ลองใช้ API ของ mcprofile.io ด้วย UUID
                val apiUrl = URI.create("$BASE_URL/java/uuid/$uuid").toURL()
                val conn = apiUrl.openConnection() as HttpURLConnection
                conn.requestMethod = "GET"
                conn.setRequestProperty("User-Agent", "AcctVelocity-Plugin")
                conn.connectTimeout = 5000
                conn.readTimeout = 5000

                if (conn.responseCode == 200) {
                    val response = conn.inputStream.bufferedReader().use { gson.fromJson(it, McProfileJavaResponse::class.java) }
                    val headUrl = response?.textures?.headUrl
                    if (!headUrl.isNullOrBlank()) {
                        return@supplyAsync AvatarResult.AsUrl(headUrl)
                    }
                }
            } catch (e: Exception) {
                AcctVelocity.plugin.logger.warning("Failed to fetch Java profile for $uuid: ${e.message}")
            }
            
            // 3. Fallback: ถ้า API ไม่สำเร็จหรือผู้เล่นเป็น Offline ที่ไม่มีในระบบ ให้ใช้ชื่อผู้เล่นกับ mc-heads (จะดึงหัวถ้าชื่อตรง Premium)
            AvatarResult.AsUrl("https://mc-heads.net/avatar/$playerName")
        }
    }
}
