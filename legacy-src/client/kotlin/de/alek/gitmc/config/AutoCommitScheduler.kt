package de.alek.gitmc.config

import de.alek.gitmc.advancement.GitCriteria
import de.alek.gitmc.git.GitManager
import de.alek.gitmc.util.McCoroutines
import kotlinx.coroutines.*
import net.minecraft.client.MinecraftClient
import org.slf4j.LoggerFactory
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

object AutoCommitScheduler {
    private val logger = LoggerFactory.getLogger("gitmc/autocommit")
    private var intervalJob: Job? = null
    private val timestampFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

    /** Start the interval scheduler (if configured). */
    fun start() {
        stop()
        val cfg = ConfigManager.config
        if (!cfg.autoCommitEnabled) return
        if (cfg.autoCommitMode != GitMcConfig.AutoCommitMode.INTERVAL &&
            cfg.autoCommitMode != GitMcConfig.AutoCommitMode.INTERVAL_AND_EVENTS
        ) return

        val intervalMs = cfg.autoCommitIntervalMinutes * 60_000L
        intervalJob = McCoroutines.scope.launch {
            while (isActive) {
                delay(intervalMs)
                triggerAutoCommit("interval")
            }
        }
        logger.info("Auto-commit scheduler started (every ${cfg.autoCommitIntervalMinutes}min)")

        // Fire the SAFETY_NET advancement once auto-commit is active
        McCoroutines.runOnMainThread {
            GitCriteria.SAFETY_NET.trigger(MinecraftClient.getInstance().player)
        }
    }

    fun stop() {
        intervalJob?.cancel()
        intervalJob = null
    }

    /** Called from mixin when player sleeps successfully. */
    fun onPlayerSlept() {
        val cfg = ConfigManager.config
        if (!cfg.autoCommitEnabled) return
        if (cfg.autoCommitOnSleep ||
            cfg.autoCommitMode == GitMcConfig.AutoCommitMode.ON_SLEEP ||
            cfg.autoCommitMode == GitMcConfig.AutoCommitMode.INTERVAL_AND_EVENTS
        ) {
            McCoroutines.runGitOp { triggerAutoCommit("sleep") }
        }
    }

    /** Called from mixin/event when player leaves the world. */
    fun onWorldExit() {
        val cfg = ConfigManager.config
        if (!cfg.autoCommitEnabled) return
        if (cfg.autoCommitOnWorldExit ||
            cfg.autoCommitMode == GitMcConfig.AutoCommitMode.ON_EXIT ||
            cfg.autoCommitMode == GitMcConfig.AutoCommitMode.INTERVAL_AND_EVENTS
        ) {
            // This must run synchronously-ish since the world is closing
            McCoroutines.scope.launch {
                triggerAutoCommit("world-exit")
            }
        }
    }

    private suspend fun triggerAutoCommit(trigger: String) {
        if (!GitManager.isRepoOpen) return
        val timestamp = LocalDateTime.now().format(timestampFormatter)
        val template = ConfigManager.config.autoCommitMessage
        val message = template.replace("{timestamp}", timestamp).replace("{trigger}", trigger)

        val result = GitManager.commit(message)
        if (result.isSuccess) {
            logger.info("Auto-commit ($trigger): ${result.getOrNull()?.shortHash}")
        } else {
            logger.warn("Auto-commit ($trigger) failed: ${result.errorOrNull()}")
        }
    }
}
