package acct.api

import java.util.UUID

/**
 * Player account payload shared with AcctMN over the `acct:api` plugin channel.
 * Field order matches [acctMN.common.database.PlayerAccount] on the Paper backend.
 */
data class PlayerAccount(
    val uuid: UUID,
    val username: String,
    val realName: String,
    val ipAddress: String,
    val regDate: Long,
    val lastLoginDate: Long,
    val discordId: String,
    val skinName: String,
    val xuid: String
)
