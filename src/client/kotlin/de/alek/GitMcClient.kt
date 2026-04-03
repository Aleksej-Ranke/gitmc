package de.alek

import de.alek.gitmc.command.GitCommand
import de.alek.gitmc.config.AutoCommitScheduler
import de.alek.gitmc.git.GitManager
import de.alek.gitmc.util.GitProgressBar
import de.alek.gitmc.util.McCoroutines
import de.alek.gitmc.util.WorldHelper
import net.fabricmc.api.ClientModInitializer
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLevelEvents
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents

object GitMcClient : ClientModInitializer {
    private var wasSleeping = false

    override fun onInitializeClient() {
        ClientCommandRegistrationCallback.EVENT.register { dispatcher, _ ->
            GitCommand.register(dispatcher)
        }

        ClientLevelEvents.AFTER_CLIENT_LEVEL_CHANGE.register { _, _ ->
            GitProgressBar.dismiss()
            val path = WorldHelper.currentWorldPath()
            if (path == null) {
                // World is being exited — commit BEFORE closing the repo.
                // CLIENT_STOPPING is too late: by the time it fires,
                // AFTER_CLIENT_LEVEL_CHANGE has already called onWorldUnloaded()
                // which sets repo = null, so isRepoOpen == false and no commit happens.
                AutoCommitScheduler.onWorldExit()
                AutoCommitScheduler.stop()
                GitManager.onWorldUnloaded()
                wasSleeping = false
                return@register
            }
            GitManager.onWorldLoaded(path)
            AutoCommitScheduler.start()
        }

        ClientTickEvents.END_CLIENT_TICK.register { client ->
            GitManager.onClientTick(client)
            val sleepingNow = client.player?.isSleeping == true
            if (sleepingNow && !wasSleeping) {
                AutoCommitScheduler.onPlayerSlept()
            }
            wasSleeping = sleepingNow
        }

        ClientLifecycleEvents.CLIENT_STOPPING.register {
            GitProgressBar.dismiss()
            // onWorldExit() already ran in AFTER_CLIENT_LEVEL_CHANGE when the world
            // was exited. Shutdown the rest of the machinery cleanly.
            AutoCommitScheduler.stop()
            GitManager.onWorldUnloaded()
            wasSleeping = false
            McCoroutines.shutdown()
        }
    }
}
