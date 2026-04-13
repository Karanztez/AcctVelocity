package acct.manager

import acct.AcctVelocity
import com.google.gson.Gson
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.util.concurrent.CompletableFuture
import javax.imageio.ImageIO

/**
 * คลาสสำหรับจัดการสกิน Bedrock โดยใช้ mcprofile.io และโค้ดตัดรูป
 */
object BedrockSkinManager {
    private val gson = Gson()

    fun getAvatar(xuid: String): CompletableFuture<AvatarResult> {
        return CompletableFuture.supplyAsync {
            try {
                // 1. ดึงข้อมูลโปรไฟล์จาก mcprofile.io
                val apiUrl = URI.create("https://mcprofile.io/api/v1/bedrock/xuid/$xuid").toURL()
                val conn = apiUrl.openConnection() as HttpURLConnection
                conn.requestMethod = "GET"
                conn.setRequestProperty("User-Agent", "AcctVelocity-Plugin")

                if (conn.responseCode == 200) {
                    val rawJson = conn.inputStream.bufferedReader().readText()
                    val response = gson.fromJson(rawJson, McProfileBedrockResponse::class.java)

                    if (!response.skin.isNullOrBlank()) {
                        // 2. โหลดรูปสกินเต็มตัวจาก URL ที่ได้มา
                        val skinUrl = URI.create(response.skin).toURL()
                        val fullSkinImage = ImageIO.read(skinUrl)

                        // 3. ตัด (Crop) เฉพาะส่วนหัวและหมวก
                        val headImage = fullSkinImage.getSubimage(8, 8, 8, 8)
                        val headWithOverlay = BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB)
                        val g = headWithOverlay.createGraphics()
                        g.drawImage(headImage, 0, 0, null)
                        g.drawImage(fullSkinImage.getSubimage(40, 8, 8, 8), 0, 0, null)
                        g.dispose()

                        // 4. ขยายขนาดและแปลงเป็น InputStream
                        val scaledHead = headWithOverlay.getScaledInstance(128, 128, java.awt.Image.SCALE_DEFAULT)
                        val outputImage = BufferedImage(128, 128, BufferedImage.TYPE_INT_ARGB)
                        outputImage.graphics.drawImage(scaledHead, 0, 0, null)

                        val os = ByteArrayOutputStream()
                        ImageIO.write(outputImage, "png", os)
                        val inputStream = ByteArrayInputStream(os.toByteArray())

                        return@supplyAsync AvatarResult.AsImage(inputStream, "avatar.png")
                    }
                }
                // ถ้า API ล้มเหลว หรือไม่มี URL สกิน
                throw IllegalStateException("API call failed or skin URL was null/empty.")

            } catch (e: Exception) {
                AcctVelocity.plugin.logger.warning("Failed to process Bedrock skin for XUID $xuid: ${e.message}")
                // ถ้าพลาดทั้งหมด ให้ Fallback ไปที่รูป Steve
                return@supplyAsync AvatarResult.AsUrl("https://mc-heads.net/avatar/MHF_Steve")
            }
        }
    }
}
