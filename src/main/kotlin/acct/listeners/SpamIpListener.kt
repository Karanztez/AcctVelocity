package acct.listeners

import acct.AcctVelocity
import com.velocitypowered.api.event.Subscribe
import com.velocitypowered.api.event.connection.PreLoginEvent
import net.kyori.adventure.text.Component

class SpamIpListener(private val plugin: AcctVelocity) {

    @Subscribe
    fun onPreLogin(event: PreLoginEvent) {
        val ip = event.connection.remoteAddress.address.hostAddress
        val ban = plugin.spamIpManager.isBanned(ip) ?: return
        event.result = PreLoginEvent.PreLoginComponentResult.denied(
            Component.text(plugin.langConfig.spamIpKickMessage)
        )
        plugin.logger.info("[Anti-Spam] Blocked ${event.username} from spam-banned IP $ip (until ${ban.expiresAt})")
    }
}
