package acct.manager

import java.io.ByteArrayInputStream

/**
 * คลาสสำหรับเก็บผลลัพธ์ของการประมวลผล Avatar
AsImage
AsImage
AsUrl
AsUrl * (Public - เพื่อให้ไฟล์อื่นสามารถเข้าถึงได้)
 */
sealed class AvatarResult {
    data class AsUrl(val url: String) : AvatarResult()
    data class AsImage(val stream: ByteArrayInputStream, val fileName: String) : AvatarResult()
}
