package acct.listeners

import acct.AcctVelocity
import acct.security.PluginMessageSigner
import com.velocitypowered.api.command.SimpleCommand
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor

class CommandListener(private val acct: AcctVelocity) : SimpleCommand {

    override fun execute(invocation: SimpleCommand.Invocation) {
        val args = invocation.arguments()
        val sender = invocation.source()

        if (args.isEmpty()) {
            sender.sendMessage(Component.text("Usage: /acct <subcommand>", NamedTextColor.RED))
            return
        }

        when (args[0].lowercase()) {
            "unbanip" -> handleUnbanIp(sender, args)
            "unspam" -> handleUnspam(sender, args)
            else -> sender.sendMessage(Component.text("Unknown subcommand: ${args[0]}", NamedTextColor.RED))
        }
    }

    private fun handleUnbanIp(sender: com.velocitypowered.api.command.CommandSource, args: Array<String>) {
        if (!sender.hasPermission("acct.admin.unbanip")) {
            sender.sendMessage(Component.text("You do not have permission to use this command.", NamedTextColor.RED))
            return
        }

        if (args.size < 2) {
            sender.sendMessage(Component.text("Usage: /acct unbanip <ip_address>", NamedTextColor.RED))
            return
        }

        val ipToUnban = args[1]
        
        // Access AntiBotManager through the main plugin instance
        val unbanned = acct.antiBotManager?.unbanIp(ipToUnban) ?: false

        if (unbanned) {
            sender.sendMessage(Component.text("Successfully unbanned IP: $ipToUnban", NamedTextColor.GREEN))
            acct.logger.info("IP $ipToUnban was manually unbanned by ${sender}.")
        } else {
            sender.sendMessage(Component.text("Could not unban IP: $ipToUnban. It might not be in the permanent ban list.", NamedTextColor.RED))
        }
    }

    override fun suggest(invocation: SimpleCommand.Invocation): List<String> {
        val args = invocation.arguments()
        if (args.isEmpty() || args.size == 1) {
            return listOf("unbanip", "unspam").filter { it.startsWith(args.getOrElse(0) { "" }, ignoreCase = true) }
        }
        if (args.size == 2 && args[0].equals("unspam", ignoreCase = true)) {
            val prefix = args[1].lowercase()
            return acct.server.allPlayers.map { it.username }.filter { it.lowercase().startsWith(prefix) }
        }
        return emptyList()
    }

    private fun handleUnspam(sender: com.velocitypowered.api.command.CommandSource, args: Array<String>) {
        if (!sender.hasPermission("acct.admin.unspam") && !sender.hasPermission("acct.admin.unbanip")) {
            sender.sendMessage(Component.text("You do not have permission to use this command.", NamedTextColor.RED))
            return
        }
        if (args.size < 2) {
            sender.sendMessage(Component.text("Usage: /acct unspam <player>", NamedTextColor.RED))
            return
        }
        val name = args[1]
        val cleared = acct.spamIpManager.unban(name)
        broadcastUnspam(name)
        if (cleared) {
            sender.sendMessage(Component.text("Unspam: $name", NamedTextColor.GREEN))
        } else {
            sender.sendMessage(Component.text("No local spam ban for $name. Asked all backends to clear anyway.", NamedTextColor.YELLOW))
        }
        acct.logger.info("Spam ban lift requested for $name by $sender")
    }

    private fun broadcastUnspam(name: String) {
        val secret = acct.mainConfig.proxySecret
        if (!PluginMessageSigner.isSecretConfigured(secret)) return
        val payload = PluginMessageSigner.writeSigned(secret, "SpamIpUnban", name)
        acct.server.allServers.filter { it.playersConnected.isNotEmpty() }.forEach { server ->
            server.sendPluginMessage(AcctVelocity.API_CHANNEL, payload)
        }
    }
}