package de.alek.gitmc.git

import de.alek.gitmc.git.model.*
import org.eclipse.jgit.api.Git
import org.eclipse.jgit.api.ResetCommand
import org.eclipse.jgit.api.errors.NoHeadException
import org.eclipse.jgit.api.ListBranchCommand
import org.eclipse.jgit.lib.Constants
import org.eclipse.jgit.lib.Repository
import org.eclipse.jgit.revwalk.RevCommit
import org.eclipse.jgit.revwalk.RevWalk
import org.eclipse.jgit.transport.RemoteRefUpdate
import org.eclipse.jgit.transport.URIish
import org.eclipse.jgit.transport.UsernamePasswordCredentialsProvider
import org.eclipse.jgit.treewalk.TreeWalk
import org.slf4j.LoggerFactory
import java.nio.file.Path
import java.time.Instant

/**
 * Low-level JGit wrapper. All methods are blocking — call only from IO dispatcher.
 * Use GitManager for the higher-level coroutine-safe API.
 */
class GitRepository(private val worldPath: Path) {

    private val logger = LoggerFactory.getLogger("gitmc/repo")
    private val gitDir = worldPath.resolve(".git").toFile()
    private var git: Git? = null

    val isInitialized: Boolean get() = gitDir.exists()

    // ─── Lifecycle ───────────────────────────────────────────────────────────

    fun open(): Boolean {
        if (!isInitialized) return false
        return runCatching {
            git = Git.open(worldPath.toFile())
            true
        }.getOrElse { e ->
            logger.error("Failed to open git repo at $worldPath", e)
            false
        }
    }

    fun init(authorName: String = "GitMC"): GitOperationResult<Unit> = runCatching {
        git = Git.init().setDirectory(worldPath.toFile()).call()
        writeGitignore()
        // Create an initial commit so HEAD always points to a real ref.
        // Without this, any status/branch call on an empty repo throws
        // "HEAD cannot be resolved" because refs/heads/main doesn't exist yet.
        val g = git!!
        g.add().addFilepattern(".").call()
        g.commit()
            .setMessage("Initial snapshot")
            .setAuthor(authorName, "$authorName@gitmc")
            .call()
        GitOperationResult.Success(Unit)
    }.getOrElse { GitOperationResult.Failure("Failed to init repository: ${it.message}", it) }

    fun close() {
        git?.close()
        git = null
    }

    // ─── Core Git Operations ─────────────────────────────────────────────────

    fun status(): GitOperationResult<GitStatus> = withGit { g ->
        val branch = try { g.repository.branch ?: "main" } catch (_: Exception) { "main" }
        // On a freshly-initialised repo (no commits) JGit throws because HEAD
        // cannot be resolved yet. Treat that as a clean empty working tree.
        val s = try {
            g.status().call()
        } catch (_: NoHeadException) {
            return@withGit GitOperationResult.Success(
                GitStatus(currentBranch = branch, added = emptyList(), modified = emptyList(),
                    deleted = emptyList(), untracked = emptyList(), isClean = true)
            )
        } catch (e: Exception) {
            if (e.message?.contains("cannot be resolved") == true || e.message?.contains("HEAD") == true) {
                return@withGit GitOperationResult.Success(
                    GitStatus(currentBranch = branch, added = emptyList(), modified = emptyList(),
                        deleted = emptyList(), untracked = emptyList(), isClean = true)
                )
            }
            throw e
        }
        GitOperationResult.Success(
            GitStatus(
                currentBranch = branch,
                added = s.added.toList(),
                modified = s.modified.toList() + s.changed.toList(),
                deleted = s.removed.toList() + s.missing.toList(),
                untracked = s.untracked.toList(),
                isClean = s.isClean
            )
        )
    }

    fun commit(message: String, authorName: String = "GitMC Player"): GitOperationResult<CommitInfo> = withGit { g ->
        g.add().addFilepattern(".").call()
        val commit = g.commit()
            .setMessage(message)
            .setAuthor(authorName, "$authorName@gitmc")
            .setAll(true)
            .call()
        GitOperationResult.Success(commit.toCommitInfo())
    }

    fun log(maxCount: Int = 50): GitOperationResult<List<CommitInfo>> = withGit { g ->
        val commits = try {
            val refsByCommit = g.repository.refDatabase.getRefsByPrefix(Constants.R_HEADS, Constants.R_REMOTES)
                .filter { it.objectId != null }
                .groupBy { it.objectId.name }
                .mapValues { (_, refs) -> refs.map { Repository.shortenRefName(it.name) }.sorted() }

            g.log().setMaxCount(maxCount).call().map { commit ->
                commit.toCommitInfo(refsByCommit[commit.name].orEmpty())
            }
        } catch (_: NoHeadException) {
            emptyList()
        }
        GitOperationResult.Success(commits)
    }

    fun branches(includeRemote: Boolean = false): GitOperationResult<List<BranchInfo>> = withGit { g ->
        val listMode = if (includeRemote) ListBranchCommand.ListMode.ALL else null
        val cmd = g.branchList()
        if (listMode != null) cmd.setListMode(listMode)
        val currentBranch = try { g.repository.branch } catch (_: Exception) { "" }
        val refs = cmd.call().map { ref ->
            val name = Repository.shortenRefName(ref.name)
            val isRemote = ref.name.startsWith(Constants.R_REMOTES)
            BranchInfo(
                name = name,
                isCurrent = name == currentBranch,
                isRemote = isRemote,
                tipCommitHash = ref.objectId?.name?.take(7) ?: ""
            )
        }
        GitOperationResult.Success(refs)
    }

    fun createBranch(name: String): GitOperationResult<Unit> = withGit { g ->
        g.branchCreate().setName(name).call()
        GitOperationResult.Success(Unit)
    }

    fun deleteBranch(name: String): GitOperationResult<Unit> = withGit { g ->
        g.branchDelete().setBranchNames(name).setForce(false).call()
        GitOperationResult.Success(Unit)
    }

    /**
     * Switches to [branchOrHash] and cleans up the working tree:
     *
     * 1. reset --hard: discards dirty tracked files (e.g. level.dat that
     *    Minecraft rewrites every session) so JGit doesn't throw CheckoutConflictException.
     * 2. checkout: switches branch / detaches HEAD to commit.
     * 3. orphan cleanup: deletes any .mca/.mcr region files that exist on disk but are
     *    NOT tracked in the target commit — prevents chunks from the old branch bleeding
     *    into the new one.
     */
    fun checkout(branchOrHash: String): GitOperationResult<Unit> = withGit { g ->
        // Collect the set of region files tracked in the TARGET commit before switching,
        // so we know which files are supposed to exist afterwards.
        val targetTracked = collectTrackedRegionPaths(g, branchOrHash)

        g.reset().setMode(ResetCommand.ResetType.HARD).call()
        g.checkout().setName(branchOrHash).call()

        // Remove region files that don't belong to the target branch/commit.
        if (targetTracked != null) {
            cleanOrphanedRegionFiles(targetTracked)
        }

        GitOperationResult.Success(Unit)
    }

    fun stash(): GitOperationResult<Unit> = withGit { g ->
        // Pre-populate the index via `add` before stashing.
        // JGit 7.x StashCreateCommand can throw a NullPointerException on DirCache.unlock()
        // when the index hasn't been touched in the current JGit session (e.g. fresh open,
        // many untracked binary .mca files). Running add() first initialises the DirCache
        // cleanly and prevents the NPE.
        g.add().addFilepattern(".").call()
        g.stashCreate().call() ?: return@withGit GitOperationResult.Failure("Nothing to stash.")
        GitOperationResult.Success(Unit)
    }

    fun stashPop(): GitOperationResult<Unit> = withGit { g ->
        g.stashApply().call()
        g.stashDrop().call()
        GitOperationResult.Success(Unit)
    }

    fun createTag(name: String, message: String = ""): GitOperationResult<Unit> = withGit { g ->
        val cmd = g.tag().setName(name)
        if (message.isNotBlank()) cmd.setMessage(message).setAnnotated(true)
        cmd.call()
        GitOperationResult.Success(Unit)
    }

    fun tags(): GitOperationResult<List<String>> = withGit { g ->
        val names = g.tagList().call().map { Repository.shortenRefName(it.name) }
        GitOperationResult.Success(names)
    }

    fun diffSummary(): GitOperationResult<String> = withGit { g ->
        val s = g.status().call()
        val parts = mutableListOf<String>()
        if (s.added.isNotEmpty()) parts += "+${s.added.size} added"
        if (s.modified.isNotEmpty() || s.changed.isNotEmpty())
            parts += "~${s.modified.size + s.changed.size} modified"
        if (s.removed.isNotEmpty() || s.missing.isNotEmpty())
            parts += "-${s.removed.size + s.missing.size} deleted"
        if (s.untracked.isNotEmpty()) parts += "${s.untracked.size} untracked"
        GitOperationResult.Success(if (parts.isEmpty()) "No changes" else parts.joinToString(", "))
    }

    // ─── Remote (GitHub) ─────────────────────────────────────────────────────

    fun setRemote(url: String, name: String = "origin"): GitOperationResult<Unit> = withGit { g ->
        val config = g.repository.config
        val remoteNames = g.remoteList().call().map { it.name }
        if (name in remoteNames) {
            g.remoteRemove().setRemoteName(name).call()
        }
        g.remoteAdd().setName(name).setUri(URIish(url)).call()
        config.save()
        GitOperationResult.Success(Unit)
    }

    fun remoteUrl(name: String = "origin"): String? {
        val g = git ?: return null
        return g.remoteList().call().firstOrNull { it.name == name }
            ?.urIs?.firstOrNull()?.toString()
    }

    fun push(token: String, remote: String = "origin"): GitOperationResult<Unit> = withGit { g ->
        val creds = UsernamePasswordCredentialsProvider("oauth2", token)
        val results = g.push()
            .setRemote(remote)
            .setCredentialsProvider(creds)
            .setPushAll()
            .call()
        val firstResult = results.firstOrNull()
        val rejected = firstResult?.remoteUpdates?.filter {
            it.status == RemoteRefUpdate.Status.REJECTED_NONFASTFORWARD ||
                it.status == RemoteRefUpdate.Status.REJECTED_OTHER_REASON
        }
        if (!rejected.isNullOrEmpty()) {
            GitOperationResult.Failure("Push rejected: ${rejected.first().message ?: "non-fast-forward"}")
        } else {
            GitOperationResult.Success(Unit)
        }
    }

    fun pull(token: String, remote: String = "origin"): GitOperationResult<Unit> = withGit { g ->
        val creds = UsernamePasswordCredentialsProvider("oauth2", token)
        val result = g.pull()
            .setRemote(remote)
            .setCredentialsProvider(creds)
            .call()
        if (result.isSuccessful) {
            GitOperationResult.Success(Unit)
        } else {
            GitOperationResult.Failure("Pull failed: ${result.mergeResult?.mergeStatus?.name ?: "unknown"}")
        }
    }

    // ─── Region Restore ───────────────────────────────────────────────────────

    /**
     * Restore specific region files from a given commit hash without changing HEAD.
     * regionFiles: relative paths like "region/r.0.0.mca"
     */
    fun restoreRegionFiles(commitHash: String, regionFiles: List<String>): GitOperationResult<Unit> = withGit { g ->
        val cmd = g.checkout().setStartPoint(commitHash)
        regionFiles.forEach { cmd.addPath(it) }
        cmd.call()
        GitOperationResult.Success(Unit)
    }

    // ─── .gitignore management ────────────────────────────────────────────────

    /**
     * Force-overwrites .gitignore with the recommended Minecraft patterns.
     * Called by /git fix to bring old repos up to date.
     */
    fun updateGitignore(): GitOperationResult<Unit> = runCatching {
        writeGitignore(force = true)
        GitOperationResult.Success(Unit)
    }.getOrElse { GitOperationResult.Failure("Failed to update .gitignore: ${it.message}", it) }

    /**
     * Silently updates .gitignore only if it's missing current recommended patterns.
     * Called automatically on world load — no user interaction needed.
     */
    fun syncGitignore() {
        val file = worldPath.resolve(".gitignore").toFile()
        // "players/" is a MC 26.1+ pattern absent from older gitignores — use it as
        // the version sentinel so existing repos auto-upgrade on next world load.
        if (!file.exists() || !file.readText().contains("players/")) {
            runCatching { writeGitignore(force = true) }
                .onSuccess { logger.info("Auto-updated .gitignore with recommended Minecraft 26.1 patterns") }
                .onFailure { logger.warn("Failed to auto-update .gitignore", it) }
        }
    }

    // ─── Private Helpers ─────────────────────────────────────────────────────

    /**
     * Returns the set of all .mca / .mcr paths (relative to worldPath, forward-slash)
     * that are tracked in the given branch or commit ref.
     * Returns null if the ref cannot be resolved (e.g. repo has no commits yet).
     */
    private fun collectTrackedRegionPaths(g: Git, branchOrHash: String): Set<String>? {
        return runCatching {
            val repository = g.repository
            // Try to resolve as-is first, then as a branch ref
            val objectId = repository.resolve(branchOrHash)
                ?: repository.resolve("refs/heads/$branchOrHash")
                ?: return@runCatching null

            RevWalk(repository).use { revWalk ->
                val commit = revWalk.parseCommit(objectId)
                TreeWalk(repository).use { treeWalk ->
                    treeWalk.addTree(commit.tree)
                    treeWalk.isRecursive = true
                    val paths = mutableSetOf<String>()
                    while (treeWalk.next()) {
                        val p = treeWalk.pathString
                        if (p.endsWith(".mca") || p.endsWith(".mcr")) paths.add(p)
                    }
                    paths
                }
            }
        }.getOrElse { e ->
            logger.warn("Could not collect tracked paths for '{}' — orphan cleanup skipped", branchOrHash, e)
            null
        }
    }

    /**
     * Deletes every .mca / .mcr file on disk that is NOT in [trackedPaths].
     * This prevents region files from the old branch bleeding into the new one.
     */
    private fun cleanOrphanedRegionFiles(trackedPaths: Set<String>) {
        val regionExtensions = setOf("mca", "mcr")
        var removed = 0
        worldPath.toFile().walkTopDown()
            .filter { it.isFile && it.extension in regionExtensions }
            .forEach { file ->
                val relative = file.relativeTo(worldPath.toFile()).path.replace('\\', '/')
                if (relative !in trackedPaths) {
                    if (file.delete()) {
                        logger.info("Removed orphaned region file: {}", relative)
                        removed++
                    }
                }
            }
        if (removed > 0) logger.info("Orphan cleanup: removed {} region file(s) from old branch", removed)
    }

    private fun <T> withGit(block: (Git) -> GitOperationResult<T>): GitOperationResult<T> {
        val g = git ?: return GitOperationResult.Failure("Repository not open. Call open() or init() first.")
        return runCatching { block(g) }
            .getOrElse { GitOperationResult.Failure(it.message ?: "Unknown error", it) }
    }

    private fun RevCommit.toCommitInfo(branchNames: List<String> = emptyList()) = CommitInfo(
        hash = name,
        shortHash = name.take(7),
        message = shortMessage,
        author = authorIdent?.name ?: "Unknown",
        timestamp = Instant.ofEpochSecond(commitTime.toLong()),
        branchNames = branchNames,
        parentHashes = parents.map { it.name }
    )

    private fun writeGitignore(force: Boolean = false) {
        val file = worldPath.resolve(".gitignore").toFile()
        if (file.exists() && !force) return
        file.writeText(
            """
            # GitMC — Minecraft world gitignore
            # Auto-generated. Use /git fix to refresh.

            # Session lock — recreated on every world load
            session.lock

            # Level metadata — LastPlayed, DayTime, Time, RandomSequences change on
            # every session. Tracking this file causes constant noise in /git status.
            level.dat
            level.dat_old

            # Temporary / crash files
            *.tmp
            *.lock

            # Player-specific data — inventory, health, position, XP, etc.
            advancements/
            stats/
            playerdata/
            players/

            # Dimension runtime data — raid counters, patrol data, wandering traders.
            # These reset or tick on every world load and are not meaningful snapshots.
            data/
            dimensions/*/data/
            dimensions/*/*/data/

            # Entity data — mob positions update every game tick, making every
            # session appear dirty even without placing a single block.
            # Remove these lines if you want mob/entity states in your snapshots.
            entities/
            dimensions/*/entities/
            dimensions/*/*/entities/

            # Mod data that doesn't belong to the world snapshot
            serverconfig/
            """.trimIndent()
        )
    }
}
