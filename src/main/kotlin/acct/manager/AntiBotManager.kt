package acct.manager

import acct.AcctVelocity
import acct.AntiBotConfig
import com.google.common.cache.Cache
import com.google.common.cache.CacheBuilder
import java.net.InetAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

enum class ConnectionResult {
    ALLOWED,
    DENIED_RATE_LIMIT,
    DENIED_TEMP_BANNED,
    DENIED_PERM_BANNED
}

class AntiBotManager(
    private val config: AntiBotConfig,
    private val dbManager: acct.database.DatabaseManager
) {

    // Tier 1: Rate Limiting
    private val connectionCounts: Cache<InetAddress, Int> = CacheBuilder.newBuilder()
        .expireAfterWrite(config.rateLimitWindowSeconds, TimeUnit.SECONDS)
        .build()

    // Tier 2: Temporary Ban Strikes
    private val tempBanStrikes: Cache<InetAddress, Int> = CacheBuilder.newBuilder()
        .expireAfterWrite(config.tempBan.strikeWindowMinutes, TimeUnit.MINUTES)
        .build()

    private val temporarilyBannedIPs: Cache<InetAddress, Boolean> = CacheBuilder.newBuilder()
        .expireAfterWrite(config.tempBan.banDurationMinutes, TimeUnit.MINUTES)
        .build()

    // Tier 3: Permanent Ban
    private val permBanStrikes: Cache<InetAddress, Int> = CacheBuilder.newBuilder()
        .expireAfterWrite(config.permanentBan.permabanStrikeWindowHours, TimeUnit.HOURS)
        .build()
    
    private val permanentlyBannedIPs: MutableSet<String> = ConcurrentHashMap.newKeySet()

    init {
        // Load permanent bans from the database into memory for fast lookups
        permanentlyBannedIPs.addAll(dbManager.loadPermanentBans())
        if (permanentlyBannedIPs.isNotEmpty()) {
            AcctVelocity.plugin.logger.info("[Anti-Bot] Loaded ${permanentlyBannedIPs.size} permanently banned IPs from the database.")
        }
    }

    fun checkConnection(address: InetAddress): ConnectionResult {
        val ipString = address.hostAddress

        // 1. Check for permanent ban (highest priority)
        if (config.permanentBan.enabled && permanentlyBannedIPs.contains(ipString)) {
            return ConnectionResult.DENIED_PERM_BANNED
        }

        // 2. Check for temporary ban
        if (config.tempBan.enabled && temporarilyBannedIPs.getIfPresent(address) == true) {
            return ConnectionResult.DENIED_TEMP_BANNED
        }

        // 3. Process rate limiting (Tier 1)
        val count = (connectionCounts.getIfPresent(address) ?: 0) + 1
        connectionCounts.put(address, count)

        if (count <= config.rateLimit) {
            return ConnectionResult.ALLOWED
        }

        // --- If rate limit is exceeded, start punishment logic ---
        
        // This is a "strike" for a temporary ban
        handleTempBanStrike(address)

        return ConnectionResult.DENIED_RATE_LIMIT
    }

    private fun handleTempBanStrike(address: InetAddress) {
        if (!config.tempBan.enabled) return

        val currentStrikes = (tempBanStrikes.getIfPresent(address) ?: 0) + 1
        tempBanStrikes.put(address, currentStrikes)
        
        AcctVelocity.plugin.logger.warning("[Anti-Bot] IP ${address.hostAddress} exceeded rate limit. Strike ${currentStrikes}/${config.tempBan.strikesForTempBan}.")

        if (currentStrikes >= config.tempBan.strikesForTempBan) {
            // Issue a temporary ban
            temporarilyBannedIPs.put(address, true)
            tempBanStrikes.invalidate(address) // Reset strikes after ban
            AcctVelocity.plugin.logger.severe("[Anti-Bot] IP ${address.hostAddress} has been temporarily banned for ${config.tempBan.banDurationMinutes} minutes.")

            // This temporary ban also counts as a "major strike" for a permanent ban
            handlePermBanStrike(address)
        }
    }

    private fun handlePermBanStrike(address: InetAddress) {
        if (!config.permanentBan.enabled) return

        val currentStrikes = (permBanStrikes.getIfPresent(address) ?: 0) + 1
        permBanStrikes.put(address, currentStrikes)

        AcctVelocity.plugin.logger.warning("[Anti-Bot] IP ${address.hostAddress} received a major strike for permanent ban. Major Strike ${currentStrikes}/${config.permanentBan.strikesForPermaban}.")

        if (currentStrikes >= config.permanentBan.strikesForPermaban) {
            // Issue a permanent ban
            val ipString = address.hostAddress
            permanentlyBannedIPs.add(ipString)
            permBanStrikes.invalidate(address) // Reset strikes
            
            val reason = "Automatic ban: Exceeded ${config.permanentBan.strikesForPermaban} temporary bans within ${config.permanentBan.permabanStrikeWindowHours} hours."
            dbManager.permanentlyBanIp(ipString, reason)
            
            AcctVelocity.plugin.logger.severe("[Anti-Bot] IP ${address.hostAddress} has been PERMANENTLY BANNED.")
        }
    }

    /**
     * Called by an admin command to unban an IP.
     * @return `true` if the IP was unbanned, `false` if it was not found.
     */
    fun unbanIp(ipAddress: String): Boolean {
        if (permanentlyBannedIPs.remove(ipAddress)) {
            return dbManager.unbanIp(ipAddress)
        }
        return false
    }
}