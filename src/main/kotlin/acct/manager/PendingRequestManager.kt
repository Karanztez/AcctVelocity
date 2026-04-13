package acct.manager

import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap

/**
 * 🌟 Manager สำหรับจัดการคำขอ API ที่รอดำเนินการ (Pending Requests)
 * ใช้เพื่อให้ Velocity สามารถรอคำตอบจากเซิร์ฟเวอร์ Spigot ได้แบบ Async
 */
object PendingRequestManager {

    // ใช้ ConcurrentHashMap เพื่อความปลอดภัยในการเข้าถึงจากหลาย Thread
    private val pending: ConcurrentHashMap<UUID, CompletableFuture<*>> = ConcurrentHashMap()

    /**
     * เพิ่ม Request ใหม่เข้าไปในคิว
     */
    fun add(uuid: UUID, future: CompletableFuture<*>) {
        pending[uuid] = future
    }

    /**
     * ดึง Request ออกมาเพื่อจัดการผลลัพธ์ (และลบออกจากคิวทันที)
     */
    fun getAndRemove(uuid: UUID): CompletableFuture<*>? {
        return pending.remove(uuid)
    }

    /**
     * ยกเลิกและจบการทำงานของ Requests ทั้งหมด (ใช้ตอน Shutdown)
     */
    fun forceCompleteAll(exception: Throwable) {
        pending.values.forEach {
            if (!it.isDone) {
                it.completeExceptionally(exception)
            }
        }
        pending.clear()
    }

    /**
     * ตรวจสอบจำนวน Requests ที่ค้างอยู่
     */
    fun getPendingCount(): Int = pending.size
}