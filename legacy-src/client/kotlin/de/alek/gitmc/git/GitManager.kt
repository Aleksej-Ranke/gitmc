package de.alek.gitmc.git

import de.alek.gitmc.advancement.GitCriteria
import de.alek.gitmc.git.model.*
import de.alek.gitmc.util.McCoroutines
import de.alek.gitmc.util.WorldHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.minecraft.client.MinecraftClient
import net.minecraft.text.Text
import org.slf4j.LoggerFactory
import java.nio.file.Path

/**
 * High-level Git manager. Provides coroutine-wrapped Git operations,
 * manages the active repository, and handles player feedback messages.
 * This is the main API used by commands and UI screens.
 */
object GitManager {

    private val logger = LoggerFactory.getLogger("gitmc/manager")
    private var repo: GitRepository? = null
    private var _currentBranch: String = "main"
    private var _lastStatus: GitStatus? = null

    val currentBranch: String get() = _currentBranch
    val lastStatus: GitStatus? get() = _lastStatus
    val isRepoOpen: Boolean get() = repo?.isInitialized == true

    // ─── World Lifecycle ─────────────────────────────────────────────────────

    /** Called when a singleplayer world loads. Opens or inits the repo. */
    fun onWorldLoaded(worldPath: Path) {
        McCoroutines.runGitOp(onError = { logger.error("Failed to load git repo", it) }) {
            val r = GitRepository(worldPath)
            if (r.isInitialized) {
                r.open()
                repo = r
                refreshStatus()
                logger.info("GitMC: Opened existing repository at $worldPath")
            } else {
                logger.info("GitMC: No repository at $worldPath — use /git init to start tracking")
            }
        }
    }

    /** Called when the world unloads. Closes the repo cleanly. */
    fun onWorldUnloaded() {
        repo?.close()
        repo = null
        _lastStatus = null
    }

    // ─── Git Operations (all async, with player feedback) ────────────────────

    suspend fun init(): GitOperationResult<Unit> = withContext(Dispatchers.IO) {
        val path = WorldHelper.currentWorldPath()
            ?: return@withContext GitOperationResult.Failure("Not in a singleplayer world")
        val r = GitRepository(path)
        val result = r.init()
        if (result.isSuccess) {
            r.open()
            repo = r
            refreshStatus()
        }
        result
    }

    suspend fun commit(message: String): GitOperationResult<CommitInfo> = withContext(Dispatchers.IO) {
        val r = repo ?: return@withContext GitOperationResult.Failure("No repository open. Run /git init first.")
        val playerName = MinecraftClient.getInstance().session?.username ?: "Player"
        val result = r.commit(message, playerName)
        if (result.isSuccess) {
            refreshStatus()
            McCoroutines.runOnMainThread {
                GitCriteria.FIRST_COMMIT.trigger(MinecraftClient.getInstance().player)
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
                GitCriteria.BRANCHING_OUT.trigger(MinecraftClient.getInstance().player)
            }
        }
        result
    }

    suspend fun deleteBranch(name: String): GitOperationResult<Unit> = withContext(Dispatchers.IO) {
        repo?.deleteBranch(name) ?: GitOperationResult.Failure("No repository open.")
    }

    suspend fun checkout(branchOrHash: String): GitOperationResult<Unit> = withContext(Dispatchers.IO) {
        val result = repo?.checkout(branchOrHash) ?: GitOperationResult.Failure("No repository open.")
        if (result.isSuccess) {
            refreshStatus()
            McCoroutines.runOnMainThread {
                GitCriteria.TIME_TRAVELER.trigger(MinecraftClient.getInstance().player)
            }
        }
        result
    }

    suspend fun branches(includeRemote: Boolean = false): GitOperationResult<List<BranchInfo>> = withContext(Dispatchers.IO) {
        repo?.branches(includeRemote) ?: GitOperationResult.Failure("No repository open.")
    }

    suspend fun stash(): GitOperationResult<Unit> = withContext(Dispatchers.IO) {
        val result = repo?.stash() ?: GitOperationResult.Failure("No repository open.")
        if (result.isSuccess) {
            McCoroutines.runOnMainThread {
                GitCriteria.STASH_MASTER.trigger(MinecraftClient.getInstance().player)
            }
        }
        result
    }

    suspend fun stashPop(): GitOperationResult<Unit> = withContext(Dispatchers.IO) {
        repo?.stashPop() ?: GitOperationResult.Failure("No repository open.")
    }

    suspend fun createTag(name: String, message: String = ""): GitOperationResult<Unit> = withContext(Dispatchers.IO) {
        val result = repo?.createTag(name, message) ?: GitOperationResult.Failure("No repository open.")
        if (result.isSuccess) {
            McCoroutines.runOnMainThread {
                GitCriteria.TAG_YOU_RE_IT.trigger(MinecraftClient.getInstance().player)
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
                GitCriteria.PUSH_TO_THE_WORLD.trigger(MinecraftClient.getInstance().player)
            }
        }
        result
    }

    suspend fun pull(token: String): GitOperationResult<Unit> = withContext(Dispatchers.IO) {
        repo?.pull(token) ?: GitOperationResult.Failure("No repository open.")
    }

    suspend fun restoreRegion(commitHash: String, regionFiles: List<String>): GitOperationResult<Unit> = withContext(Dispatchers.IO) {
        val result = repo?.restoreRegionFiles(commitHash, regionFiles) ?: GitOperationResult.Failure("No repository open.")
        if (result.isSuccess) {
            McCoroutines.runOnMainThread {
                GitCriteria.REGION_RESTORE.trigger(MinecraftClient.getInstance().player)
            }
        }
        result
    }

    // ─── Private ─────────────────────────────────────────────────────────────

    private suspend fun refreshStatus() {
        val result = repo?.status()
        if (result is GitOperationResult.Success) {
            _currentBranch = result.value.currentBranch
            _lastStatus = result.value
        }
    }
}
