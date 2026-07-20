package acct.listeners

import acct.LangConfig
import acct.manager.AntiBotManager
import acct.manager.ConnectionResult
import com.velocitypowered.api.event.Subscribe
import com.velocitypowered.api.event.connection.PreLoginEvent
import net.kyori.adventure.text.Component

/**
 * Listener to check incoming connections against the AntiBotManager.
 */
class AntiBotListener(
    private val antiBotManager: AntiBotManager,
    private val lang: LangConfig
) {

    @Subscribe
    fun onPreLogin(event: PreLoginEvent) {
        val address = event.connection.remoteAddress.address

        when (antiBotManager.checkConnection(address)) {
            ConnectionResult.ALLOWED -> {
                // Do nothing, allow the connection
            }
            ConnectionResult.DENIED_RATE_LIMIT -> {
                event.result = PreLoginEvent.PreLoginComponentResult.denied(
                    Component.text(lang.antibotKickMessage)
                )
            }
            ConnectionResult.DENIED_TEMP_BANNED -> {
                event.result = PreLoginEvent.PreLoginComponentResult.denied(
                    Component.text(lang.antibotTempbanMessage)
                )
            }
            ConnectionResult.DENIED_PERM_BANNED -> {
                event.result = PreLoginEvent.PreLoginComponentResult.denied(
                    Component.text(lang.antibotPermabanMessage)
                )
            }
        }
    }
}