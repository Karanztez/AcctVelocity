package acct.manager

import acct.AcctVelocity
import acct.database.DatabaseManager
import acct.database.SpamBanRecord
import java.util.concurrent.ConcurrentHashMap

class SpamIpManager(private val db: DatabaseManager) {
    private val byIp = ConcurrentHashMap<String, SpamBanRecord>()
    private val byName = ConcurrentHashMap<String, SpamBanRecord>()

    fun load() {
        db.loadSpamBans().forEach { remember(it) }
        val active = byIp.size
        if (active > 0) {
            AcctVelocity.plugin.logger.info("[Anti-Spam] Loaded $active spam-banned IP(s).")
        }
    }

    fun isBanned(ip: String): SpamBanRecord? {
        prune()
        return byIp[ip]?.takeIf { it.expiresAt > System.currentTimeMillis() }
    }

    fun ban(uuid: String, name: String, ip: String, expiresAt: Long) {
        val ban = SpamBanRecord(uuid, name.lowercase(), ip, expiresAt)
        remember(ban)
        db.saveSpamBan(ban.name, ban.uuid, ban.ip, ban.expiresAt)
        AcctVelocity.plugin.logger.info("[Anti-Spam] Banned ${ban.name} / ${ban.ip} until $expiresAt")
    }

    fun unban(name: String): Boolean {
        prune()
        val key = name.lowercase()
        val existing = byName.remove(key)
        if (existing != null) {
            byIp.remove(existing.ip, existing)
        }
        val dbCleared = db.clearSpamBanByName(key)
        return existing != null || dbCleared
    }

    private fun remember(ban: SpamBanRecord) {
        byIp[ban.ip] = ban
        byName[ban.name.lowercase()] = ban
    }

    private fun prune() {
        val now = System.currentTimeMillis()
        byIp.entries.removeIf { it.value.expiresAt <= now }
        byName.entries.removeIf { it.value.expiresAt <= now }
    }
}
