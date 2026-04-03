package de.alek.gitmc.util

import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.minecraft.client.Minecraft
import net.minecraft.network.chat.Component
import net.minecraft.resources.Identifier
import net.minecraft.server.bossevents.CustomBossEvent
import net.minecraft.util.RandomSource
import net.minecraft.world.BossEvent

/**
 * Shows a boss-bar progress indicator at the top of the screen during slow Git operations.
 *
 * Lifecycle:
 *   start("Committing…")    → blue bar, animates to ~85% while work runs
 *   success("Saved abc123") → snaps to 100% green ✔, fades after 2.5s
 *   error("Push failed")    → snaps to 100% red ✘, fades after 4s
 *   dismiss()               → removes the bar immediately (call on world unload)
 *
 * All public methods are thread-safe — they dispatch to the MC main thread internally.
 */
object GitProgressBar {

    private val BAR_ID = Identifier.fromNamespaceAndPath("gitmc", "progress")

    @Volatile private var currentBar: CustomBossEvent? = null
    @Volatile private var animJob: Job? = null

    // ─── Public API ───────────────────────────────────────────────────────────

    fun start(title: String) {
        animJob?.cancel()
        McCoroutines.runOnMainThread {
            val server = Minecraft.getInstance().singleplayerServer ?: return@runOnMainThread

            // Remove stale bars (by instance and by fixed id) before creating a new one.
            currentBar?.let { old ->
                old.removeAllPlayers()
                server.customBossEvents.remove(old)
            }
            server.customBossEvents.get(BAR_ID)?.let { old ->
                old.removeAllPlayers()
                server.customBossEvents.remove(old)
            }

            val bar = server.customBossEvents.create(
                RandomSource.create(),
                BAR_ID,
                Component.literal(title)
            )
            bar.setColor(BossEvent.BossBarColor.BLUE)
            bar.setOverlay(BossEvent.BossBarOverlay.PROGRESS)
            bar.setProgress(0.03f)
            server.playerList.players.forEach { bar.addPlayer(it) }
            currentBar = bar

            // Start fake-progress animation only after bar is confirmed created
            animJob = McCoroutines.scope.launch {
                var p = 0.03f
                while (p < 0.85f) {
                    delay(90)
                    p = (p + 0.018f).coerceAtMost(0.85f)
                    val snap = p
                    McCoroutines.runOnMainThread { currentBar?.setProgress(snap) }
                }
            }
        }
    }

    /** Snaps to 100 % green with ✔ message, then auto-dismisses after 2.5 s. */
    fun success(message: String) {
        animJob?.cancel()
        McCoroutines.runOnMainThread {
            currentBar?.let { bar ->
                bar.setColor(BossEvent.BossBarColor.GREEN)
                bar.setProgress(1f)
                bar.setName(Component.literal("\u2714 $message"))
            }
        }
        McCoroutines.scope.launch {
            delay(2500)
            McCoroutines.runOnMainThread { dismiss() }
        }
    }

    /** Snaps to 100 % red with ✘ message, then auto-dismisses after 4 s. */
    fun error(message: String) {
        animJob?.cancel()
        McCoroutines.runOnMainThread {
            currentBar?.let { bar ->
                bar.setColor(BossEvent.BossBarColor.RED)
                bar.setProgress(1f)
                bar.setName(Component.literal("\u2718 $message"))
            }
        }
        McCoroutines.scope.launch {
            delay(4000)
            McCoroutines.runOnMainThread { dismiss() }
        }
    }

    /**
     * Removes the boss bar immediately.
     * Safe to call from any thread; always clears local state even if the server
     * is already gone (e.g. called during world disconnect).
     */
    fun dismiss() {
        animJob?.cancel()
        animJob = null
        val bar = currentBar ?: return
        currentBar = null   // always clear — even when server is already gone

        // Best-effort server-side cleanup; the bar is gone with the old server on reload anyway.
        val server = Minecraft.getInstance().singleplayerServer ?: return
        bar.removeAllPlayers()
        server.customBossEvents.remove(bar)
        server.customBossEvents.get(BAR_ID)?.let {
            it.removeAllPlayers()
            server.customBossEvents.remove(it)
        }
    }
}
