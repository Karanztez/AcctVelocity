package acct.listeners

import acct.AcctVelocity
import com.velocitypowered.api.event.Subscribe
import com.velocitypowered.api.event.command.CommandExecuteEvent
import com.velocitypowered.api.proxy.Player
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Blocks proxy-level commands until AcctMN reports [AuthSuccess] / [UpdateCommandBlock] false.
 */
class ProxyCommandListener(private val plugin: AcctVelocity) {

    private val commandBlocked: MutableSet<UUID> = ConcurrentHashMap.newKeySet()

    fun setCommandBlocked(uuid: UUID, blocked: Boolean) {
        if (blocked) {
            commandBlocked.add(uuid)
            plugin.authenticatedSessions.invalidate(uuid)
        } else {
            commandBlocked.remove(uuid)
            plugin.authenticatedSessions.put(uuid, true)
        }
    }

    fun markAuthenticated(uuid: UUID) {
        commandBlocked.remove(uuid)
        plugin.authenticatedSessions.put(uuid, true)
    }

    fun clear(uuid: UUID) {
        commandBlocked.remove(uuid)
        plugin.authenticatedSessions.invalidate(uuid)
    }

    fun isCommandBlocked(uuid: UUID): Boolean {
        if (plugin.authenticatedSessions.getIfPresent(uuid) == true) return false
        return commandBlocked.contains(uuid) || plugin.authenticatedSessions.getIfPresent(uuid) != true
    }

    @Subscribe
    fun onCommand(event: CommandExecuteEvent) {
        val player = event.commandSource as? Player ?: return
        if (!isCommandBlocked(player.uniqueId)) return

        val command = event.command.trim().split(" ").firstOrNull()?.lowercase()?.removePrefix("/") ?: return
        val allowed = (plugin.mainConfig.allowedPreLoginCommands ?: listOf("login", "l", "register", "reg"))
            .map { it.lowercase().removePrefix("/") }
            .toSet()
        if (command in allowed) return

        event.result = CommandExecuteEvent.CommandResult.denied()
        player.sendMessage(Component.text("You must log in before using this command.", NamedTextColor.RED))
    }
}
