// SPDX-License-Identifier: GPL-3.0-only
package com.xpdustry.imperium.backend.security

import com.xpdustry.imperium.backend.misc.Embed
import com.xpdustry.imperium.backend.misc.await
import com.xpdustry.imperium.backend.service.DiscordService
import com.xpdustry.imperium.common.application.ImperiumApplication
import com.xpdustry.imperium.common.config.ImperiumConfig
import com.xpdustry.imperium.common.database.IdentifierCodec
import com.xpdustry.imperium.common.dependency.Inject
import com.xpdustry.imperium.common.message.MessageService
import com.xpdustry.imperium.common.message.subscribe
import com.xpdustry.imperium.common.misc.LoggerDelegate
import com.xpdustry.imperium.common.misc.MindustryUUIDAsLong
import com.xpdustry.imperium.common.misc.toCRC32Muuid
import com.xpdustry.imperium.common.security.Identity
import com.xpdustry.imperium.common.security.Punishment
import com.xpdustry.imperium.common.security.PunishmentManager
import com.xpdustry.imperium.common.security.PunishmentMessage
import com.xpdustry.imperium.common.time.TimeRenderer
import com.xpdustry.imperium.common.user.User
import com.xpdustry.imperium.common.user.UserManager
import java.awt.Color
import kotlin.time.Duration
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel

@Inject
class PunishmentListener(
    private val config: ImperiumConfig,
    private val discord: DiscordService,
    private val punishments: PunishmentManager,
    private val users: UserManager,
    private val messenger: MessageService,
    private val renderer: TimeRenderer,
    private val codec: IdentifierCodec,
) : ImperiumApplication.Listener {

    override fun onImperiumInit() {
        messenger.subscribe<PunishmentMessage> { (author, type, id, server, metadata) ->
            val punishment = punishments.findById(id)!!
            val user = punishment.target.let { users.findById(it) }!!
            (getNotificationChannel() ?: return@subscribe)
                .sendMessageEmbeds(
                    Embed {
                        author {
                            when (author) {
                                is Identity.Mindustry -> name = author.name
                                is Identity.Server -> name = "AUTO-MOD"
                                is Identity.Discord -> {
                                    val member = discord.getMainServer().getMemberById(author.id)
                                    if (member == null) {
                                        name = "unknown"
                                    } else {
                                        name = member.effectiveName
                                        iconUrl = member.avatarUrl
                                    }
                                }
                            }
                        }

                        // TODO Move embed creation to a single method for "/punishment info"
                        when (type) {
                            PunishmentMessage.Type.CREATE -> {
                                color = Color.RED.rgb
                                title = "Punishment"
                                field("Target", user.toLastNameWithId())
                                field("Type", punishment.type.toString())
                                field(
                                    "Duration",
                                    if (
                                        punishment.type == Punishment.Type.KICK && punishment.duration == Duration.ZERO
                                    ) {
                                        "None"
                                    } else {
                                        renderer.renderDuration(punishment.duration)
                                    },
                                )
                                if (server != config.server.name) field("Server", server)
                                field("Reason", punishment.reason, false)

                                when (metadata) {
                                    is Punishment.Metadata.None -> Unit
                                    is Punishment.Metadata.Votekick -> {
                                        field(
                                            "Votekick starter",
                                            users.findByUuid(metadata.starter.toCRC32Muuid()).toLastNameWithId(),
                                        )
                                        field("Yes votes", renderPlayerList(metadata.yes))
                                    }
                                }
                            }
                            PunishmentMessage.Type.MODIFY -> {
                                color = Color.ORANGE.rgb
                                title = "Punishment Edit"
                                field("Target", user.toLastNameWithId())
                                field("Type", punishment.type.toString())
                                field("Duration", renderer.renderDuration(punishment.duration))
                                field("Reason", punishment.reason, false)
                            }
                            PunishmentMessage.Type.PARDON -> {
                                color = Color.GREEN.rgb
                                title = "Pardon"
                                field("Target", user.lastName)
                                field("Type", punishment.type.toString())
                                field("Reason", punishment.pardon?.reason ?: "`<UNKNOWN>`", false)
                            }
                        }

                        footer(codec.encode(punishment.id))
                    }
                )
                .await()
        }
    }

    private suspend fun renderPlayerList(players: Collection<MindustryUUIDAsLong>) = buildString {
        if (players.isEmpty()) {
            appendLine("`none`")
        } else {
            for (player in players) {
                appendLine("- ${users.findByUuid(player.toCRC32Muuid()).toLastNameWithId()}")
            }
        }
    }

    private fun getNotificationChannel(): TextChannel? {
        val channel = discord.getMainServer().getTextChannelById(config.discord.channels.notifications)
        if (channel == null) {
            LOGGER.error("Could not find notifications channel")
        }
        return channel
    }

    private fun User?.toLastNameWithId() = if (this == null) "unknown" else "$lastName / `${codec.encode(id)}`"

    companion object {
        private val LOGGER by LoggerDelegate()
    }
}
