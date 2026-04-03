package de.alek

import de.alek.gitmc.advancement.GitCriteria
import de.alek.gitmc.config.ConfigManager
import net.fabricmc.api.ModInitializer
import org.slf4j.LoggerFactory

object GitMc : ModInitializer {
    const val MOD_ID = "gitmc"
    private val logger = LoggerFactory.getLogger(MOD_ID)

    override fun onInitialize() {
        logger.info("GitMC initializing...")
        ConfigManager.load()
        GitCriteria.registerAll()
        logger.info("GitMC initialized.")
    }
}
