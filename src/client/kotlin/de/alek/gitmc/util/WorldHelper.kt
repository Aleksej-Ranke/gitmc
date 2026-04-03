package de.alek.gitmc.util

import net.minecraft.client.Minecraft
import net.minecraft.server.MinecraftServer
import net.minecraft.world.level.storage.LevelResource
import org.slf4j.LoggerFactory
import java.lang.reflect.Field
import java.nio.file.Files
import java.nio.file.Path

object WorldHelper {
    private val logger = LoggerFactory.getLogger("gitmc/world")

    fun currentWorldPath(): Path? {
        val server = Minecraft.getInstance().singleplayerServer ?: return null
        val root = server.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize()
        if (isWorldDirectory(root)) return root

        val worldId = currentWorldId(server)
        if (!worldId.isNullOrBlank()) {
            val fromSaves = root.resolve("saves").resolve(worldId).toAbsolutePath().normalize()
            if (isWorldDirectory(fromSaves)) return fromSaves

            val parent = root.parent
            if (parent?.fileName?.toString() == "saves") {
                val sibling = parent.resolve(worldId).toAbsolutePath().normalize()
                if (isWorldDirectory(sibling)) return sibling
            }
        }

        return root
    }

    fun currentWorldId(): String? {
        val server = Minecraft.getInstance().singleplayerServer ?: return null
        currentWorldId(server)?.let { return it }

        val root = server.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize()
        if (root.parent?.fileName?.toString() == "saves") {
            return root.fileName?.toString()
        }
        return null
    }

    fun isInSingleplayerWorld(): Boolean {
        val client = Minecraft.getInstance()
        return client.level != null && client.isLocalServer
    }

    private fun currentWorldId(server: MinecraftServer): String? {
        return runCatching {
            val field = findField(server.javaClass, "storageSource") ?: return@runCatching null
            field.isAccessible = true
            val storageAccess = field.get(server) ?: return@runCatching null

            val method = storageAccess.javaClass.methods.firstOrNull {
                it.name == "getLevelId" && it.parameterCount == 0
            } ?: storageAccess.javaClass.getDeclaredMethod("getLevelId").also { it.isAccessible = true }

            (method.invoke(storageAccess) as? String)?.trim()?.takeIf { it.isNotEmpty() }
        }.onFailure {
            logger.debug("Could not resolve current world id from storage source", it)
        }.getOrNull()
    }

    private fun findField(type: Class<*>, fieldName: String): Field? {
        var current: Class<*>? = type
        while (current != null) {
            try {
                return current.getDeclaredField(fieldName)
            } catch (_: NoSuchFieldException) {
                current = current.superclass
            }
        }
        return null
    }

    private fun isWorldDirectory(path: Path): Boolean =
        Files.isDirectory(path) && Files.isRegularFile(path.resolve("level.dat"))
}
