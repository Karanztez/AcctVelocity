package acct.database

import acct.api.PlayerAccount
import com.velocitypowered.api.proxy.Player
import java.util.Optional
import java.util.UUID

/**
 * Interface สำหรับจัดการข้อมูลบน Velocity (Virtual Bridge Mode)
 * ข้อมูลบัญชีที่ส่งผ่านช่อง `acct:api` ของ AcctMN (รวม XUID)
 * * หมายเหตุ: เนื่องจาก Velocity ไม่ได้ใช้ Database โดยตรง
 * Implementation ของคลาสนี้จะเป็นการส่ง Plugin Message ไปถาม Spigot แทน
 */
interface DatabaseManager {

    /**
     * เริ่มต้นระบบเชื่อมต่อข้อมูล (สำหรับ Proxy อาจจะเป็นการเตรียม Plugin Channels)
     */
    fun connect(config: Any): Boolean

    /**
     * ปิดการเชื่อมต่อหรือเคลียร์ข้อมูล
     */
    fun disconnect()

    // --- Check Functions ---

    fun isRegistered(uuid: UUID): Boolean
    fun isRegistered(playerName: String): Boolean


    /**
     * ตรวจสอบว่าผู้เล่นทำการ Login ผ่านขั้นตอนของ Acct แล้วหรือยัง (Authenticated)
     */
    fun isAuthenticated(uuid: UUID): Boolean

    // --- Action Functions ---

    fun registerUser(player: Player, password: String): Boolean
    fun checkPassword(playerName: String, password: String): Boolean

    /**
     * อัปเดตข้อมูลการเข้าเล่นล่าสุด (ส่งสัญญาณไปบันทึกที่ Spigot)
     */
    fun updateLastLogin(player: Player)

    /**
     * เปลี่ยนรหัสผ่าน
     */
    fun updatePassword(uuid: UUID, newPlainPassword: String)
    fun updatePassword(playerName: String, newPlainPassword: String)

    /**
     * ลบบัญชีผู้เล่น
     */
    fun deleteAccount(uuid: UUID)
    fun deleteAccount(playerName: String)

    // --- Account Retrieval ---

    /**
     * ดึงข้อมูลบัญชีผู้เล่น (Record 9 Fields: รวมถึง XUID)
     */
    fun getPlayerAccount(uuid: UUID): Optional<PlayerAccount>
    fun getPlayerAccount(playerName: String): Optional<PlayerAccount>

    /**
     * บันทึกข้อมูลโปรไฟล์ทั้งหมด (ใช้ตอน Sync ข้อมูล)
     */
    fun savePlayerAccount(account: PlayerAccount)

    // --- Discord Integration ---

    fun updateDiscordId(uuid: UUID, discordId: String)
    fun updateDiscordId(playerName: String, discordId: String)

    fun getDiscordId(uuid: UUID): String?
    fun getDiscordId(playerName: String): String?

    /**
     * ค้นหา UUID ของผู้เล่นจาก Discord ID
     */
    fun getPlayerUUIDFromDiscord(discordId: String): UUID?

    // --- Skin System ---

    fun updateSkinName(uuid: UUID, skinName: String)
    fun updateSkinName(playerName: String, skinName: String)

    fun getSkinName(uuid: UUID): String?
    fun getSkinName(playerName: String): String?

    // --- 🌟 Bedrock/XUID System (เพิ่มใหม่) 🌟 ---

    /**
     * อัปเดต XUID ของผู้เล่น (สำคัญมากสำหรับระบบรูปภาพ Thumbnail ใน Discord ของ Proxy)
     */
    fun updateXuid(uuid: UUID, xuid: String)
    fun updateXuid(playerName: String, xuid: String)

    /**
     * ดึงข้อมูล XUID ของผู้เล่น
     */
    fun getXuid(uuid: UUID): String?
    fun getXuid(playerName: String): String?

    // --- 💀 Anti-Bot Permanent Ban System 💀 ---

    /**
     * โหลดรายชื่อ IP ที่ถูกแบนถาวรทั้งหมดขึ้นมาในหน่วยความจำ
     * @return A Set of banned IP addresses.
     */
    fun loadPermanentBans(): Set<String>

    /**
     * เพิ่ม IP ลงในรายชื่อที่ถูกแบนถาวร
     * @param ipAddress The IP address to ban.
     * @param reason A description of why the ban was issued.
     */
    fun permanentlyBanIp(ipAddress: String, reason: String)

    /**
     * ลบ IP ออกจากรายชื่อที่ถูกแบนถาวร
     * @param ipAddress The IP address to unban.
     * @return `true` if the IP was found and unbanned, `false` otherwise.
     */
    fun unbanIp(ipAddress: String): Boolean

    fun saveSpamBan(name: String, uuid: String, ip: String, expiresAt: Long)
    fun clearSpamBanByName(name: String): Boolean
    fun loadSpamBans(): List<SpamBanRecord>
}

data class SpamBanRecord(
    val uuid: String,
    val name: String,
    val ip: String,
    val expiresAt: Long
)