package de.alek.gitmc.config

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import net.fabricmc.loader.api.FabricLoader
import org.slf4j.LoggerFactory
import java.nio.file.Path

data class GitMcConfig(
    // Auto-commit settings
    val autoCommitEnabled: Boolean = false,
    val autoCommitMode: AutoCommitMode = AutoCommitMode.MANUAL,
    val autoCommitIntervalMinutes: Int = 60,
    val autoCommitOnSleep: Boolean = true,
    val autoCommitOnWorldExit: Boolean = true,
    val autoCommitMessage: String = "Auto-commit: {timestamp}",

    // Remote / GitHub
    val remoteUrl: String = "",
    val githubToken: String = "",   // stored locally, never committed

    // UI
    val openKeyCode: Int = 34, // G key (GLFW key code)
    val checkoutPositionMode: String? = "smart", // smart | spawn | strict
) {
    enum class AutoCommitMode {
        MANUAL,     // Only manual commits
        INTERVAL,   // Every N minutes
        ON_SLEEP,   // When sleeping in a bed
        ON_EXIT,    // When leaving the world
        INTERVAL_AND_EVENTS // Interval + sleep + exit
    }
}

object ConfigManager {
    private val logger = LoggerFactory.getLogger("gitmc/config")
    private val gson: Gson = GsonBuilder().setPrettyPrinting().create()
    private val configPath: Path = FabricLoader.getInstance()
        .configDir.resolve("gitmc.json")

    var config: GitMcConfig = GitMcConfig()
        private set

    fun load() {
        val file = configPath.toFile()
        config = if (file.exists()) {
            runCatching {
                gson.fromJson(file.readText(), GitMcConfig::class.java) ?: GitMcConfig()
            }.getOrElse {
                logger.error("Failed to load config, using defaults", it)
                GitMcConfig()
            }
        } else {
            GitMcConfig().also { save(it) }
        }
        logger.info("GitMC config loaded")
    }

    fun save(updated: GitMcConfig = config) {
        config = updated
        runCatching {
            configPath.toFile().writeText(gson.toJson(updated))
        }.getOrElse {
            logger.error("Failed to save config", it)
        }
    }

    fun update(block: GitMcConfig.() -> GitMcConfig) {
        save(config.block())
    }

    fun checkoutPositionModeValue(): String =
        normalizeCheckoutPositionMode(config.checkoutPositionMode)

    fun setCheckoutPositionMode(mode: String) {
        update { copy(checkoutPositionMode = normalizeCheckoutPositionMode(mode)) }
    }

    private fun normalizeCheckoutPositionMode(raw: String?): String =
        when (raw?.trim()?.lowercase()) {
            "spawn" -> "spawn"
            "strict" -> "strict"
            else -> "smart"
        }
}
