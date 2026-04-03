package de.alek.gitmc.util

import kotlinx.coroutines.*
import net.minecraft.client.MinecraftClient

/**
 * Coroutine scope for background Git operations (I/O dispatcher).
 * Never block the main game thread with JGit calls — always use this scope.
 */
object McCoroutines {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * Run a suspending block on the IO dispatcher, then optionally
     * deliver the result back to the main thread.
     */
    fun <T> runGitOp(
        onError: (Throwable) -> Unit = {},
        block: suspend CoroutineScope.() -> T
    ): Job = scope.launch {
        try {
            block()
        } catch (e: Exception) {
            // Switch back to main thread for UI error callbacks
            withContext(Dispatchers.Main) {
                onError(e)
            }
        }
    }

    /** Schedule a callback to run on the next Minecraft tick (main thread). */
    fun runOnMainThread(block: () -> Unit) {
        MinecraftClient.getInstance().execute(block)
    }

    fun shutdown() {
        scope.cancel()
    }
}
