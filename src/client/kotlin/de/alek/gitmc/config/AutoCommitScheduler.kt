package de.alek.gitmc.config

import de.alek.gitmc.advancement.GitCriteria
import de.alek.gitmc.git.GitManager
import de.alek.gitmc.git.model.GitOperationResult
import de.alek.gitmc.util.GitToast
import de.alek.gitmc.util.McCoroutines
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import net.minecraft.client.Minecraft
import org.slf4j.LoggerFactory
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

object AutoCommitScheduler {
    private val logger = LoggerFactory.getLogger("gitmc/autocommit")
    private var intervalJob: Job? = null
    private val timestampFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

    enum class StartResult {
        DISABLED,
        SCHEDULED_ONLY,
        SCHEDULED_AND_EVENTS,
        EVENTS_ONLY,
        ENABLED_BUT_NO_TRIGGERS
    }

    val isRunning: Boolean
        get() = intervalJob?.isActive == true

    fun start(): StartResult {
        stop()
        val cfg = ConfigManager.config
        if (!cfg.autoCommitEnabled) return StartResult.DISABLED

        val intervalEnabled = cfg.autoCommitMode == GitMcConfig.AutoCommitMode.INTERVAL ||
            cfg.autoCommitMode == GitMcConfig.AutoCommitMode.INTERVAL_AND_EVENTS
        val eventsEnabled = cfg.autoCommitOnSleep ||
            cfg.autoCommitOnWorldExit ||
            cfg.autoCommitMode == GitMcConfig.AutoCommitMode.ON_SLEEP ||
            cfg.autoCommitMode == GitMcConfig.AutoCommitMode.ON_EXIT ||
            cfg.autoCommitMode == GitMcConfig.AutoCommitMode.INTERVAL_AND_EVENTS

        if (intervalEnabled) {
            val intervalMs = cfg.autoCommitIntervalMinutes * 60_000L
            intervalJob = McCoroutines.scope.launch {
                while (isActive) {
                    delay(intervalMs)
                    triggerAutoCommit("interval")
                }
            }

            McCoroutines.runOnMainThread {
                GitCriteria.SAFETY_NET.trigger(Minecraft.getInstance().player)
            }

            return if (eventsEnabled) StartResult.SCHEDULED_AND_EVENTS else StartResult.SCHEDULED_ONLY
        }

        return if (eventsEnabled) StartResult.EVENTS_ONLY else StartResult.ENABLED_BUT_NO_TRIGGERS
    }

    fun stop() {
        intervalJob?.cancel()
        intervalJob = null
    }

    fun onPlayerSlept() {
        val cfg = ConfigManager.config
        if (!cfg.autoCommitEnabled) return
        if (cfg.autoCommitOnSleep ||
            cfg.autoCommitMode == GitMcConfig.AutoCommitMode.ON_SLEEP ||
            cfg.autoCommitMode == GitMcConfig.AutoCommitMode.INTERVAL_AND_EVENTS
        ) {
            McCoroutines.scope.launch { triggerAutoCommit("sleep") }
        }
    }

    fun onWorldExit() {
        val cfg = ConfigManager.config
        if (!cfg.autoCommitEnabled) return
        if (cfg.autoCommitOnWorldExit ||
            cfg.autoCommitMode == GitMcConfig.AutoCommitMode.ON_EXIT ||
            cfg.autoCommitMode == GitMcConfig.AutoCommitMode.INTERVAL_AND_EVENTS
        ) {
            // runBlocking is intentional here: this is called during CLIENT_STOPPING,
            // immediately before McCoroutines.shutdown(). A regular launch would be
            // cancelled before the commit has a chance to run.
            runBlocking { triggerAutoCommit("world-exit") }
        }
    }

    private suspend fun triggerAutoCommit(trigger: String) {
        if (!GitManager.isRepoOpen) return

        when (val status = GitManager.status()) {
            is GitOperationResult.Success -> {
                if (status.value.isClean) {
                    logger.debug("Auto-commit ({}) skipped: working tree clean", trigger)
                    return
                }
            }
            is GitOperationResult.Failure -> {
                logger.warn("Auto-commit ({}) skipped: could not read status ({})", trigger, status.message)
                return
            }
        }

        val timestamp = LocalDateTime.now().format(timestampFormatter)
        val message = ConfigManager.config.autoCommitMessage
            .replace("{timestamp}", timestamp)
            .replace("{trigger}", trigger)

        val result = GitManager.commit(message)
        if (result.isSuccess) {
            val hash = result.getOrNull()?.shortHash ?: ""
            logger.info("Auto-commit ({}) {}", trigger, hash)
            // Skip toast on world-exit — MC screen is already transitioning, toast won't render.
            if (trigger != "world-exit") {
                GitToast.info("Auto-saved", "$hash  $trigger")
            }
        } else {
            logger.warn("Auto-commit ({}) failed: {}", trigger, result.errorOrNull())
        }
    }
}
