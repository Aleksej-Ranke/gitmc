package de.alek.gitmc.util

import net.minecraft.client.MinecraftClient
import net.minecraft.server.integrated.IntegratedServer
import java.nio.file.Path

object WorldHelper {

    /** Returns the root directory of the current singleplayer world, or null if not in a world. */
    fun currentWorldPath(): Path? {
        val server: IntegratedServer = MinecraftClient.getInstance().server ?: return null
        return server.getSavePath(net.minecraft.util.WorldSavePath.ROOT).parent
    }

    /** Returns the world's save name (folder name), e.g. "New World". */
    fun currentWorldName(): String? {
        val client = MinecraftClient.getInstance()
        return client.server?.saveProperties?.levelName
    }

    /** True if the player is currently in a loaded singleplayer world. */
    fun isInSingleplayerWorld(): Boolean {
        val client = MinecraftClient.getInstance()
        return client.server != null && !client.server!!.isRemote
    }
}
