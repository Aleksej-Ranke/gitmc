package de.alek.gitmc.git

import de.alek.gitmc.advancement.GitCriteria
import de.alek.gitmc.config.ConfigManager
import de.alek.gitmc.git.model.BranchInfo
import de.alek.gitmc.git.model.CommitInfo
import de.alek.gitmc.git.model.GitOperationResult
import de.alek.gitmc.git.model.GitStatus
import de.alek.gitmc.util.GitProgressBar
import de.alek.gitmc.util.GitToast
import de.alek.gitmc.util.McCoroutines
import de.alek.gitmc.util.WorldHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.minecraft.client.Minecraft
import net.minecraft.core.BlockPos
import net.minecraft.core.registries.Registries
import net.minecraft.resources.ResourceKey
import net.minecraft.resources.Identifier
import net.minecraft.server.level.ServerLevel
import java.nio.file.Path
import java.util.concurrent.CompletableFuture
import org.slf4j.LoggerFactory

object GitManager {
    private val logger = LoggerFactory.getLogger("gitmc/manager")
    private const val POSITION_RESTORE_MAX_TICKS = 20 * 10

    private var repo: GitRepository? = null
    private var currentWorldPath: Path? = null
    private var _currentBranch: String = "main"
    private var _lastStatus: GitStatus? = null
    private var pendingPositionRestore: PendingPositionRestore? = null
    private var pendingPositionRestoreTicks: Int = 0
    private var pendingCheckoutFeedbackWorldId: String? = null

    private enum class CheckoutPositionMode {
        SMART,
        SPAWN,
        STRICT
    }

    private data class PendingPositionRestore(
        val worldId: String,
        val dimensionId: Identifier,
        val x: Double,
        val y: Double,
        val z: Double,
        val yaw: Float,
        val pitch: Float
    )

    val currentBranch: String get() = _currentBranch
    val lastStatus: GitStatus? get() = _lastStatus
    val isRepoOpen: Boolean get() = repo?.isInitialized == true

    fun onWorldLoaded(worldPath: Path) {
        McCoroutines.scope.launch {
            val normalizedWorldPath = normalizeWorldPath(worldPath)
            runCatching {
                if (currentWorldPath != null && currentWorldPath != normalizedWorldPath) {
                    onWorldUnloaded()
                }
                if (repo != null && currentWorldPath == normalizedWorldPath) {
                    repo?.close()
                    repo = null
                }
                val repository = GitRepository(worldPath)
                if (repository.isInitialized) {
                    if (!repository.open()) {
                        onWorldUnloaded()
                        logger.warn("Repository exists at {} but could not be opened.", worldPath)
                        return@runCatching
                    }
                    repo = repository
                    currentWorldPath = normalizedWorldPath
                    // Silently keep .gitignore up to date — no user action needed
                    repository.syncGitignore()
                    refreshStatus()
                    logger.info("Opened repository at {}", worldPath)
                } else {
                    onWorldUnloaded()
                    currentWorldPath = normalizedWorldPath
                    logger.info("No repository found at {}. Use /git init.", worldPath)
                }
            }.onFailure {
                onWorldUnloaded()
                logger.error("Failed to load repository at {}", worldPath, it)
            }
        }
    }

    fun onWorldUnloaded() {
        repo?.close()
        repo = null
        currentWorldPath = null
        _lastStatus = null
        _currentBranch = "main"
        clearPendingPositionRestore()
        pendingCheckoutFeedbackWorldId = null
    }

    fun onClientTick(client: Minecraft) {
        val pending = pendingPositionRestore
        val feedbackWorldId = pendingCheckoutFeedbackWorldId
        if (pending == null && feedbackWorldId == null) return

        val targetWorldId = pending?.worldId ?: feedbackWorldId ?: return

        if (pending != null) {
            pendingPositionRestoreTicks++
            if (pendingPositionRestoreTicks > POSITION_RESTORE_MAX_TICKS) {
                clearPendingPositionRestore()
                completePendingCheckoutFeedback()
                return
            }
        }

        val currentWorldId = resolveCurrentWorldId()
        if (currentWorldId.isNullOrBlank() || currentWorldId != targetWorldId) {
            return
        }

        if (pending != null) {
            val player = client.player ?: return
            val server = client.singleplayerServer
            val targetLevel = if (server != null) resolveServerLevel(client, pending.dimensionId) else null
            if (server != null && targetLevel != null &&
                isSafeStandLocation(targetLevel, pending.x, pending.y, pending.z)) {
                val captured = pending
                runCatching {
                    // Use the server API directly — avoids the vanilla "Teleported X to Y" feedback message.
                    server.execute {
                        val serverPlayer = server.playerList.getPlayer(player.uuid) ?: return@execute
                        // mutableSetOf() inferred as Set<Relative> by the compiler.
                        // resetCamera = false keeps the camera orientation intact.
                        serverPlayer.teleportTo(
                            targetLevel, captured.x, captured.y, captured.z,
                            mutableSetOf(), captured.yaw, captured.pitch, false
                        )
                    }
                }.onFailure {
                    logger.debug("Position restore failed after checkout", it)
                }
            }
            clearPendingPositionRestore()
        }

        completePendingCheckoutFeedback()
    }

    suspend fun init(): GitOperationResult<Unit> = withContext(Dispatchers.IO) {
        val path = WorldHelper.currentWorldPath()
            ?: return@withContext GitOperationResult.Failure("Not in a singleplayer world.")

        val repository = GitRepository(path)
        val result = repository.init(authorName = Minecraft.getInstance().user.name)
        if (result.isSuccess) {
            repository.open()
            repo = repository
            currentWorldPath = normalizeWorldPath(path)
            refreshStatus()
        }
        result
    }

    suspend fun commit(message: String): GitOperationResult<CommitInfo> = withContext(Dispatchers.IO) {
        val repository = repo ?: return@withContext GitOperationResult.Failure("No repository open.")
        val userName = Minecraft.getInstance().user.name
        val result = repository.commit(message, userName)
        if (result.isSuccess) {
            refreshStatus()
            McCoroutines.runOnMainThread {
                GitCriteria.FIRST_COMMIT.trigger(Minecraft.getInstance().player)
            }
        }
        result
    }

    suspend fun log(maxCount: Int = 50): GitOperationResult<List<CommitInfo>> = withContext(Dispatchers.IO) {
        repo?.log(maxCount) ?: GitOperationResult.Failure("No repository open.")
    }

    suspend fun status(): GitOperationResult<GitStatus> = withContext(Dispatchers.IO) {
        val result = repo?.status() ?: return@withContext GitOperationResult.Failure("No repository open.")
        if (result.isSuccess) _lastStatus = result.getOrNull()
        result
    }

    suspend fun createBranch(name: String): GitOperationResult<Unit> = withContext(Dispatchers.IO) {
        val result = repo?.createBranch(name) ?: GitOperationResult.Failure("No repository open.")
        if (result.isSuccess) {
            McCoroutines.runOnMainThread {
                GitCriteria.BRANCHING_OUT.trigger(Minecraft.getInstance().player)
            }
        }
        result
    }

    suspend fun deleteBranch(name: String): GitOperationResult<Unit> = withContext(Dispatchers.IO) {
        repo?.deleteBranch(name) ?: GitOperationResult.Failure("No repository open.")
    }

    /**
     * Checkout and immediately reload the current singleplayer world so disk changes become visible in-game.
     * This provides a loading/progress transition instead of leaving stale chunks loaded in memory.
     */
    suspend fun checkoutAndReload(ref: String): GitOperationResult<Unit> = withContext(Dispatchers.IO) {
        val mc = Minecraft.getInstance()
        val server = mc.singleplayerServer
        val worldId = resolveCurrentWorldId()
        val checkoutPositionMode = resolveCheckoutPositionMode()
        clearPendingPositionRestore()
        pendingCheckoutFeedbackWorldId = null

        // saveEverything must run on the server thread — schedule it there and
        // wait for completion before touching any files via git checkout.
        if (server != null) {
            val saveFuture = CompletableFuture<Unit>()
            server.execute {
                runCatching { server.saveEverything(true, true, true) }
                    .onFailure { logger.warn("Failed to flush world before checkout", it) }
                saveFuture.complete(Unit)
            }
            runCatching { saveFuture.get() } // block IO thread until save is done
        }

        // Auto-commit any uncommitted changes before switching so nothing is lost.
        // The player never needs to remember to commit before a branch switch.
        val statusBefore = repo?.status()
        if (statusBefore is GitOperationResult.Success && !statusBefore.value.isClean) {
            val userName = mc.user.name
            val autoMsg = "Auto-save before switching to \"$ref\""
            val autoCommitResult = repo?.commit(autoMsg, userName) ?: GitOperationResult.Failure("No repository open.")
            if (autoCommitResult is GitOperationResult.Failure) {
                logger.warn("Auto-commit before checkout of '{}' failed: {}", ref, autoCommitResult.message)
                return@withContext GitOperationResult.Failure(
                    "Could not auto-save your changes before switching: ${autoCommitResult.message}. Checkout cancelled to avoid data loss.",
                    autoCommitResult.cause
                )
            }
            logger.info("Auto-committed {} change(s) before checkout of '{}'",
                statusBefore.value.totalChanges, ref)
        }

        val result = repo?.checkout(ref) ?: GitOperationResult.Failure("No repository open.")
        if (result.isSuccess) {
            refreshStatus()

            if (server != null && worldId.isNullOrBlank()) {
                logger.warn("Checkout completed but world reload was skipped: unable to resolve world id")
                return@withContext GitOperationResult.Failure(
                    "Checkout applied, but automatic world reload failed (world id not resolved). Re-enter the world manually."
                )
            }

            if (server != null && !worldId.isNullOrBlank()) {
                pendingCheckoutFeedbackWorldId = worldId
                if (checkoutPositionMode != CheckoutPositionMode.SPAWN) {
                    capturePendingPositionRestore(mc, worldId)
                }
            }

            McCoroutines.runOnMainThread {
                GitCriteria.TIME_TRAVELER.trigger(mc.player)

                if (server != null) {
                    // Dismiss BEFORE disconnect — server must still be alive so
                    // removeAllPlayers() can send the remove-packet to the client.
                    // Calling dismiss() after disconnect means singleplayerServer is
                    // already null and the client never receives the packet, leaving
                    // the boss bar stuck on screen.
                    GitProgressBar.dismiss()
                    mc.disconnectWithProgressScreen()
                    mc.execute {
                        mc.createWorldOpenFlows().openWorld(worldId!!) {}
                    }
                }
            }
        } else {
            clearPendingPositionRestore()
            pendingCheckoutFeedbackWorldId = null
        }
        result
    }

    private fun resolveCurrentWorldId(): String? {
        WorldHelper.currentWorldId()?.let { helperId ->
            if (helperId.isNotBlank() && !helperId.equals("run", ignoreCase = true)) {
                return helperId
            }
        }

        val fromHelper = WorldHelper.currentWorldPath()?.let(::normalizeWorldPath)
        val resolved = fromHelper ?: currentWorldPath?.let(::normalizeWorldPath) ?: return null

        val candidate = if (resolved.fileName?.toString() == ".") resolved.parent else resolved
        if (candidate == null) return null

        // Expected singleplayer layout: .../saves/<world-id>
        if (candidate.parent?.fileName?.toString() == "saves") {
            return candidate.fileName?.toString()
        }

        val name = candidate.fileName?.toString()
        return if (name.isNullOrBlank() || name.equals("run", ignoreCase = true) || name == ".") null else name
    }

    private fun normalizeWorldPath(path: Path): Path {
        val normalized = path.toAbsolutePath().normalize()
        return if (normalized.fileName?.toString() == ".") normalized.parent ?: normalized else normalized
    }

    suspend fun branches(includeRemote: Boolean = false): GitOperationResult<List<BranchInfo>> = withContext(Dispatchers.IO) {
        repo?.branches(includeRemote) ?: GitOperationResult.Failure("No repository open.")
    }

    suspend fun stash(): GitOperationResult<Unit> = withContext(Dispatchers.IO) {
        val result = repo?.stash() ?: GitOperationResult.Failure("No repository open.")
        if (result.isSuccess) {
            McCoroutines.runOnMainThread {
                GitCriteria.STASH_MASTER.trigger(Minecraft.getInstance().player)
            }
        }
        result
    }

    suspend fun stashPop(): GitOperationResult<Unit> = withContext(Dispatchers.IO) {
        repo?.stashPop() ?: GitOperationResult.Failure("No repository open.")
    }

    suspend fun createTag(name: String): GitOperationResult<Unit> = withContext(Dispatchers.IO) {
        val result = repo?.createTag(name) ?: GitOperationResult.Failure("No repository open.")
        if (result.isSuccess) {
            McCoroutines.runOnMainThread {
                GitCriteria.TAG_YOU_RE_IT.trigger(Minecraft.getInstance().player)
            }
        }
        result
    }

    suspend fun tags(): GitOperationResult<List<String>> = withContext(Dispatchers.IO) {
        repo?.tags() ?: GitOperationResult.Failure("No repository open.")
    }

    suspend fun diffSummary(): GitOperationResult<String> = withContext(Dispatchers.IO) {
        repo?.diffSummary() ?: GitOperationResult.Failure("No repository open.")
    }

    suspend fun setRemote(url: String): GitOperationResult<Unit> = withContext(Dispatchers.IO) {
        repo?.setRemote(url) ?: GitOperationResult.Failure("No repository open.")
    }

    fun remoteUrl(): String? = repo?.remoteUrl()

    suspend fun push(token: String): GitOperationResult<Unit> = withContext(Dispatchers.IO) {
        val result = repo?.push(token) ?: GitOperationResult.Failure("No repository open.")
        if (result.isSuccess) {
            McCoroutines.runOnMainThread {
                GitCriteria.PUSH_TO_THE_WORLD.trigger(Minecraft.getInstance().player)
            }
        }
        result
    }

    suspend fun pull(token: String): GitOperationResult<Unit> = withContext(Dispatchers.IO) {
        repo?.pull(token) ?: GitOperationResult.Failure("No repository open.")
    }

    suspend fun updateGitignore(): GitOperationResult<Unit> = withContext(Dispatchers.IO) {
        repo?.updateGitignore() ?: GitOperationResult.Failure("No repository open.")
    }

    suspend fun restoreRegion(commitHash: String, regionFiles: List<String>): GitOperationResult<Unit> = withContext(Dispatchers.IO) {
        val result = repo?.restoreRegionFiles(commitHash, regionFiles) ?: GitOperationResult.Failure("No repository open.")
        if (result.isSuccess) {
            McCoroutines.runOnMainThread {
                GitCriteria.REGION_RESTORE.trigger(Minecraft.getInstance().player)
            }
        }
        result
    }

    private fun capturePendingPositionRestore(mc: Minecraft, worldId: String) {
        val player = mc.player ?: return
        pendingPositionRestore = PendingPositionRestore(
            worldId = worldId,
            dimensionId = player.level().dimension().identifier(),
            x = player.x,
            y = player.y,
            z = player.z,
            yaw = player.yRot,
            pitch = player.xRot
        )
        pendingPositionRestoreTicks = 0
    }

    private fun clearPendingPositionRestore() {
        pendingPositionRestore = null
        pendingPositionRestoreTicks = 0
    }

    private fun resolveCheckoutPositionMode(): CheckoutPositionMode =
        when (ConfigManager.checkoutPositionModeValue()) {
            "spawn" -> CheckoutPositionMode.SPAWN
            "strict" -> CheckoutPositionMode.STRICT
            else -> CheckoutPositionMode.SMART
        }

    private fun resolveServerLevel(client: Minecraft, dimensionId: Identifier): ServerLevel? {
        val server = client.singleplayerServer ?: return null
        val key = ResourceKey.create(Registries.DIMENSION, dimensionId)
        return server.getLevel(key)
    }

    private fun isSafeStandLocation(level: ServerLevel, x: Double, y: Double, z: Double): Boolean {
        val feet = BlockPos.containing(x, y, z)
        val head = feet.above()
        val below = feet.below()

        if (feet.y < level.minY || head.y > level.maxY) return false
        if (!level.worldBorder.isWithinBounds(feet)) return false
        if (!level.isLoaded(feet)) return false

        val feetState = level.getBlockState(feet)
        val headState = level.getBlockState(head)
        val belowState = level.getBlockState(below)
        val hasSpace = feetState.isAir && headState.isAir
        val hasGround = !belowState.getCollisionShape(level, below).isEmpty
        return hasSpace && hasGround
    }

    private fun completePendingCheckoutFeedback() {
        if (pendingCheckoutFeedbackWorldId == null) return
        pendingCheckoutFeedbackWorldId = null
        notifyCheckoutResult()
    }

    private fun notifyCheckoutResult() {
        val branch = if (_currentBranch.isBlank()) "HEAD" else _currentBranch
        val latestCommit = _lastStatus?.let { repo?.log(1)?.getOrNull()?.firstOrNull() }
        val subtitle = if (latestCommit != null) "${latestCommit.shortHash}  ${latestCommit.message}" else null
        GitToast.success("Switched to $branch", subtitle)
    }

    private suspend fun refreshStatus() {
        val result = repo?.status()
        if (result is GitOperationResult.Success) {
            _currentBranch = result.value.currentBranch
            _lastStatus = result.value
        }
    }
}
