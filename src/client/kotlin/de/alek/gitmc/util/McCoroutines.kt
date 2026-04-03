package de.alek.gitmc.util

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import net.minecraft.client.Minecraft

object McCoroutines {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun runOnMainThread(block: () -> Unit) {
        Minecraft.getInstance().execute(block)
    }

    fun shutdown() {
        scope.cancel()
    }
}
