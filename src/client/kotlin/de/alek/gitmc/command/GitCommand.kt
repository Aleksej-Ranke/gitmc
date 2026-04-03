package de.alek.gitmc.command

import com.mojang.brigadier.CommandDispatcher
import com.mojang.brigadier.arguments.IntegerArgumentType
import com.mojang.brigadier.arguments.StringArgumentType
import com.mojang.brigadier.context.CommandContext
import de.alek.gitmc.config.AutoCommitScheduler
import de.alek.gitmc.config.ConfigManager
import de.alek.gitmc.config.GitMcConfig
import de.alek.gitmc.git.GitManager
import de.alek.gitmc.git.model.GitOperationResult
import de.alek.gitmc.util.GitGraph
import de.alek.gitmc.util.GitProgressBar
import de.alek.gitmc.util.GitToast
import de.alek.gitmc.util.McCoroutines
import de.alek.gitmc.util.TextParsing
import kotlinx.coroutines.launch
import net.fabricmc.fabric.api.client.command.v2.ClientCommands.argument
import net.fabricmc.fabric.api.client.command.v2.ClientCommands.literal
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource
import net.minecraft.ChatFormatting
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.MutableComponent
import java.time.ZoneId
import java.time.format.DateTimeFormatter

object GitCommand {

    // Full date for /git log — shown once per entry, worth the space
    private val DATE_FMT       = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault())
    // Compact date for /git graph — saves horizontal space, keeps lines short
    private val DATE_FMT_SHORT = DateTimeFormatter.ofPattern("MM-dd HH:mm").withZone(ZoneId.systemDefault())

    private const val MSG_MAX_LOG   = 42   // max message chars before truncation in /git log
    private const val MSG_MAX_GRAPH = 34   // tighter limit for /git graph (prefix eats space)

    fun register(dispatcher: CommandDispatcher<FabricClientCommandSource>) {
        dispatcher.register(
            literal("git")
                .executes { ctx ->
                    showStatus(ctx)
                    1
                }
                .then(literal("help").executes { ctx ->
                    showHelp(ctx)
                    1
                })
                .then(literal("init").executes { ctx ->
                    ctx.runAsync {
                        GitManager.init().mapMessage { "Repository initialized." }
                    }
                })
                .then(literal("fix").executes { ctx ->
                    ctx.runAsync {
                        GitManager.updateGitignore().mapMessage { "Updated .gitignore with recommended Minecraft patterns." }
                    }
                })
                // /git save — beginner-friendly alias for /git commit
                .then(
                    literal("save")
                        .then(argument("message", StringArgumentType.greedyString()).executes { ctx ->
                            val message = StringArgumentType.getString(ctx, "message")
                            ctx.runAsyncCommit(message, "Saved")
                        })
                        .executes { ctx ->
                            ctx.sendError("Usage: /git save <message>  (saves a snapshot of your current world)")
                            0
                        }
                )
                // /git switch — beginner-friendly alias for /git branch checkout
                .then(
                    literal("switch")
                        .then(argument("name", StringArgumentType.word()).executes { ctx ->
                            val name = StringArgumentType.getString(ctx, "name")
                            ctx.doCheckout(name, "Switched to '$name'.")
                        })
                        .executes { ctx ->
                            ctx.sendError("Usage: /git switch <branch>  (switches to another branch)")
                            0
                        }
                )
                .then(literal("status").executes { ctx ->
                    ctx.runAsyncValue({ GitManager.status() }) { status ->
                        ctx.sendLine(label("Branch:  ") + highlight(status.currentBranch))
                        if (status.isClean) {
                            ctx.sendLine(success("Working tree clean."))
                        } else {
                            ctx.sendLine(warn("${status.totalChanges} uncommitted change(s):"))
                            if (status.added.isNotEmpty())
                                ctx.sendLine(label("  Added:     ") + plain(status.added.joinToString(", ")))
                            if (status.modified.isNotEmpty())
                                ctx.sendLine(label("  Modified:  ") + plain(status.modified.joinToString(", ")))
                            if (status.deleted.isNotEmpty())
                                ctx.sendLine(label("  Deleted:   ") + plain(status.deleted.joinToString(", ")))
                            if (status.untracked.isNotEmpty())
                                ctx.sendLine(label("  Untracked: ") + dim(status.untracked.joinToString(", ")))
                        }
                    }
                })
                .then(
                    literal("commit")
                        .then(argument("message", StringArgumentType.greedyString()).executes { ctx ->
                            val message = StringArgumentType.getString(ctx, "message")
                            ctx.runAsyncCommit(message, "Committed")
                        })
                        .executes { ctx ->
                            ctx.sendError("Usage: /git commit <message>")
                            0
                        }
                )
                .then(
                    literal("log")
                        .executes { ctx -> ctx.showLog(20) }
                        .then(argument("count", IntegerArgumentType.integer(1, 200)).executes { ctx ->
                            ctx.showLog(IntegerArgumentType.getInteger(ctx, "count"))
                        })
                )
                .then(
                    literal("graph")
                        .executes { ctx -> ctx.showGraph(20) }
                        .then(argument("count", IntegerArgumentType.integer(1, 200)).executes { ctx ->
                            ctx.showGraph(IntegerArgumentType.getInteger(ctx, "count"))
                        })
                )
                .then(
                    literal("branch")
                        .executes { ctx ->
                            ctx.runAsyncValue({ GitManager.branches(includeRemote = true) }) { branches ->
                                if (branches.isEmpty()) {
                                    ctx.sendLine(info("No branches found."))
                                } else {
                                    branches.forEach { b ->
                                        val hash = b.tipCommitHash.take(7)
                                        val line: MutableComponent = if (b.isCurrent)
                                            success("* ${b.name}") + dim(" $hash")
                                        else
                                            plain("  ${b.name}") + dim(" $hash")
                                        ctx.sendLine(if (b.isRemote) line + dim(" (remote)") else line)
                                    }
                                }
                            }
                        }
                        .then(
                            literal("create")
                                .then(argument("name", StringArgumentType.word()).executes { ctx ->
                                    val name = StringArgumentType.getString(ctx, "name")
                                    ctx.runAsync {
                                        GitManager.createBranch(name).mapMessage { "Branch '$name' created." }
                                    }
                                })
                        )
                        .then(
                            literal("delete")
                                .then(argument("name", StringArgumentType.word()).executes { ctx ->
                                    val name = StringArgumentType.getString(ctx, "name")
                                    ctx.runAsync {
                                        GitManager.deleteBranch(name).mapMessage { "Branch '$name' deleted." }
                                    }
                                })
                        )
                        .then(
                            literal("checkout")
                                .then(argument("name", StringArgumentType.word()).executes { ctx ->
                                    val name = StringArgumentType.getString(ctx, "name")
                                    ctx.doCheckout(name, "Switched to branch '$name'.")
                                })
                        )
                )
                .then(
                    literal("checkout")
                        .then(argument("ref", StringArgumentType.word()).executes { ctx ->
                            val ref = StringArgumentType.getString(ctx, "ref")
                            ctx.doCheckout(ref, "Checked out '$ref'.")
                        })
                )
                // /git latest — return to the tip of the most recent branch when in detached HEAD
                .then(literal("latest").executes { ctx ->
                    val branch = GitManager.currentBranch
                    if (!branch.isDetachedHead()) {
                        McCoroutines.runOnMainThread {
                            ctx.sendLine(info("Already on branch ") + highlight(branch) + info(" — you're at the latest commit."))
                        }
                        1
                    } else {
                        McCoroutines.scope.launch {
                            val branches = GitManager.branches(includeRemote = false).getOrNull()
                            if (branches.isNullOrEmpty()) {
                                McCoroutines.runOnMainThread {
                                    ctx.sendError("No branches found to switch to.")
                                }
                                return@launch
                            }
                            // Prefer main > master > first branch alphabetically
                            val target = branches.firstOrNull { it.name == "main" }
                                ?: branches.firstOrNull { it.name == "master" }
                                ?: branches.first()
                            McCoroutines.runOnMainThread {
                                ctx.sendLine(info("Returning to latest commit on ") + highlight(target.name) + info("\u2026"))
                            }
                            ctx.doCheckout(target.name, "Back on ${target.name}.")
                        }
                        1
                    }
                })
                .then(
                    literal("diff").executes { ctx ->
                        ctx.runAsyncValue({ GitManager.diffSummary() }) { summary ->
                            if (summary.isBlank())
                                ctx.sendLine(info("No changes."))
                            else
                                summary.lines().forEach { ctx.sendLine(plain(it)) }
                        }
                    }
                )
                .then(
                    literal("stash")
                        .executes { ctx ->
                            ctx.runAsync { GitManager.stash().mapMessage { "Changes stashed." } }
                        }
                        .then(literal("pop").executes { ctx ->
                            ctx.runAsync { GitManager.stashPop().mapMessage { "Stash applied." } }
                        })
                )
                .then(literal("stashpop").executes { ctx ->
                    ctx.runAsync { GitManager.stashPop().mapMessage { "Stash applied." } }
                })
                .then(
                    literal("tag")
                        .executes { ctx ->
                            ctx.runAsyncValue({ GitManager.tags() }) { tags ->
                                if (tags.isEmpty())
                                    ctx.sendLine(info("No tags."))
                                else
                                    ctx.sendLine(label("Tags: ") + plain(tags.joinToString(", ")))
                            }
                        }
                        .then(
                            literal("create")
                                .then(argument("name", StringArgumentType.word()).executes { ctx ->
                                    val name = StringArgumentType.getString(ctx, "name")
                                    ctx.runAsync {
                                        GitManager.createTag(name).mapMessage { "Tag '$name' created." }
                                    }
                                })
                        )
                )
                .then(
                    literal("remote")
                        .then(literal("show").executes { ctx ->
                            val remote = GitManager.remoteUrl() ?: ConfigManager.config.remoteUrl
                            if (remote.isBlank())
                                ctx.sendLine(info("No remote configured. Use /git remote set <url>"))
                            else
                                ctx.sendLine(label("Remote: ") + highlight(remote))
                            1
                        })
                        .then(
                            literal("set")
                                .then(argument("url", StringArgumentType.greedyString()).executes { ctx ->
                                    val url = StringArgumentType.getString(ctx, "url").trim()
                                    if (url.isEmpty()) {
                                        ctx.sendError("Remote URL cannot be empty.")
                                        return@executes 0
                                    }
                                    ConfigManager.update { copy(remoteUrl = url) }
                                    ctx.runAsync {
                                        GitManager.setRemote(url).mapMessage { "Remote set to $url" }
                                    }
                                })
                        )
                )
                .then(
                    literal("token")
                        .executes { ctx ->
                            val token = ConfigManager.config.githubToken
                            if (token.isBlank())
                                ctx.sendLine(info("No token set. Use /git token <your-pat>"))
                            else
                                ctx.sendLine(success("Token configured") + dim(" (${token.length} chars)."))
                            1
                        }
                        .then(argument("value", StringArgumentType.greedyString()).executes { ctx ->
                            val token = StringArgumentType.getString(ctx, "value").trim()
                            if (token.isEmpty()) {
                                ctx.sendError("Token cannot be empty.")
                                return@executes 0
                            }
                            ConfigManager.update { copy(githubToken = token) }
                            GitToast.success("GitHub token saved", "${token.length} chars")
                            1
                        })
                )
                .then(literal("push").executes { ctx ->
                    val token = ConfigManager.config.githubToken
                    if (token.isBlank()) {
                        ctx.sendError("No GitHub token set. Use /git token <your-pat>")
                        return@executes 0
                    }
                    ctx.runAsyncProgress("Pushing to GitHub\u2026") {
                        GitManager.push(token).mapMessage { "Push successful." }
                    }
                })
                .then(literal("pull").executes { ctx ->
                    val token = ConfigManager.config.githubToken
                    if (token.isBlank()) {
                        ctx.sendError("No GitHub token set. Use /git token <your-pat>")
                        return@executes 0
                    }
                    ctx.runAsyncProgress("Pulling from GitHub\u2026") {
                        GitManager.pull(token).mapMessage { "Pull successful." }
                    }
                })
                .then(
                    literal("restore-region")
                        .then(argument("commit", StringArgumentType.word())
                            .then(argument("files", StringArgumentType.greedyString()).executes { ctx ->
                                val commit = StringArgumentType.getString(ctx, "commit")
                                val files = normalizeRegionPaths(
                                    TextParsing.parseCsv(StringArgumentType.getString(ctx, "files"))
                                )
                                if (files.isEmpty()) {
                                    ctx.sendError("No region files specified. Example: /git restore-region abc1234 region/r.0.0.mca,region/r.0.1.mca")
                                    return@executes 0
                                }
                                val invalidFiles = files.filterNot {
                                    val lower = it.lowercase()
                                    lower.endsWith(".mca") || lower.endsWith(".mcr")
                                }
                                if (invalidFiles.isNotEmpty()) {
                                    ctx.sendError("Only .mca/.mcr files can be restored: ${invalidFiles.joinToString(", ")}")
                                    return@executes 0
                                }
                                ctx.runAsyncProgress("Restoring ${files.size} region file(s) from $commit\u2026") {
                                    GitManager.restoreRegion(commit, files)
                                        .mapMessage { "Restored ${files.size} region file(s) from $commit. Re-enter the world to see changes." }
                                }
                            })
                        )
                )
                .then(
                    literal("position-mode")
                        .executes { ctx ->
                            val mode = ConfigManager.checkoutPositionModeValue()
                            ctx.sendLine(label("Position restore mode: ") + highlight(mode))
                            ctx.sendLine(dim(positionModeDescription(mode)))
                            1
                        }
                        .then(literal("smart").executes { ctx -> ctx.setPositionMode("smart") })
                        .then(literal("spawn").executes { ctx -> ctx.setPositionMode("spawn") })
                        .then(literal("strict").executes { ctx -> ctx.setPositionMode("strict") })
                )
                .then(
                    literal("autocommit")
                        .then(literal("status").executes { ctx ->
                            val cfg = ConfigManager.config
                            ctx.sendLine(label("Auto-commit: ") + if (cfg.autoCommitEnabled) success("enabled") else dim("disabled"))
                            ctx.sendLine(label("Mode:     ") + plain(cfg.autoCommitMode.name.lowercase().replace('_', '-')))
                            ctx.sendLine(label("Interval: ") + plain("${cfg.autoCommitIntervalMinutes}m"))
                            ctx.sendLine(label("On sleep: ") + plain(if (cfg.autoCommitOnSleep) "yes" else "no"))
                            ctx.sendLine(label("On exit:  ") + plain(if (cfg.autoCommitOnWorldExit) "yes" else "no"))
                            ctx.sendLine(label("Message:  ") + dim(cfg.autoCommitMessage))
                            1
                        })
                        .then(literal("enable").executes { ctx ->
                            ctx.applyAutoCommit("Auto-commit enabled. Interval mode active.") {
                                copy(autoCommitEnabled = true, autoCommitMode = GitMcConfig.AutoCommitMode.INTERVAL)
                            }
                        })
                        .then(literal("disable").executes { ctx ->
                            ctx.applyAutoCommit("Auto-commit disabled.") {
                                copy(autoCommitEnabled = false, autoCommitMode = GitMcConfig.AutoCommitMode.MANUAL)
                            }
                        })
                        .then(
                            literal("interval")
                                .then(argument("minutes", IntegerArgumentType.integer(1, 24 * 60)).executes { ctx ->
                                    val minutes = IntegerArgumentType.getInteger(ctx, "minutes")
                                    ctx.applyAutoCommit("Auto-commit interval set to ${minutes}m.") {
                                        copy(
                                            autoCommitEnabled = true,
                                            autoCommitIntervalMinutes = minutes,
                                            autoCommitMode = GitMcConfig.AutoCommitMode.INTERVAL
                                        )
                                    }
                                })
                        )
                        .then(
                            literal("message")
                                .then(argument("text", StringArgumentType.greedyString()).executes { ctx ->
                                    val text = StringArgumentType.getString(ctx, "text")
                                    ctx.applyAutoCommit("Auto-commit message updated.") {
                                        copy(autoCommitMessage = text)
                                    }
                                })
                        )
                        .then(
                            literal("sleep")
                                .then(literal("on").executes { ctx ->
                                    ctx.applyAutoCommit("Commit on sleep: enabled.") {
                                        copy(
                                            autoCommitEnabled = true,
                                            autoCommitOnSleep = true,
                                            autoCommitMode = GitMcConfig.AutoCommitMode.INTERVAL_AND_EVENTS
                                        )
                                    }
                                })
                                .then(literal("off").executes { ctx ->
                                    ctx.applyAutoCommit("Commit on sleep: disabled.") {
                                        copy(
                                            autoCommitOnSleep = false,
                                            autoCommitMode = if (autoCommitOnWorldExit)
                                                GitMcConfig.AutoCommitMode.INTERVAL_AND_EVENTS
                                            else
                                                GitMcConfig.AutoCommitMode.INTERVAL
                                        )
                                    }
                                })
                        )
                        .then(
                            literal("exit")
                                .then(literal("on").executes { ctx ->
                                    ctx.applyAutoCommit("Commit on exit: enabled.") {
                                        copy(
                                            autoCommitEnabled = true,
                                            autoCommitOnWorldExit = true,
                                            autoCommitMode = GitMcConfig.AutoCommitMode.INTERVAL_AND_EVENTS
                                        )
                                    }
                                })
                                .then(literal("off").executes { ctx ->
                                    ctx.applyAutoCommit("Commit on exit: disabled.") {
                                        copy(
                                            autoCommitOnWorldExit = false,
                                            autoCommitMode = if (autoCommitOnSleep)
                                                GitMcConfig.AutoCommitMode.INTERVAL_AND_EVENTS
                                            else
                                                GitMcConfig.AutoCommitMode.INTERVAL
                                        )
                                    }
                                })
                        )
                )
        )
    }

    // ── Status overview (/git with no subcommand) ─────────────────────────────

    private fun showStatus(ctx: CommandContext<FabricClientCommandSource>) {
        McCoroutines.scope.launch {
            if (!GitManager.isRepoOpen) {
                McCoroutines.runOnMainThread {
                    ctx.sendLine(info("No repository open. Use /git init to start tracking this world."))
                }
                return@launch
            }
            val result = GitManager.status()
            McCoroutines.runOnMainThread {
                when (result) {
                    is GitOperationResult.Success -> {
                        val s = result.value
                        val state = if (s.isClean) success("clean") else warn("${s.totalChanges} change(s)")
                        ctx.sendLine(
                            label("[GitMC] ") + label("branch: ") + highlight(s.currentBranch) +
                                plain("  ") + state
                        )
                        val cfg = ConfigManager.config
                        if (cfg.autoCommitEnabled)
                            ctx.sendLine(dim("  ${autoCommitSummary(cfg)}  \u2014  /git help for all commands"))
                        else
                            ctx.sendLine(dim("  /git help for all commands"))
                        val mode = ConfigManager.checkoutPositionModeValue()
                        ctx.sendLine(dim("  position restore: $mode"))
                    }
                    is GitOperationResult.Failure ->
                        ctx.sendLine(info("No repository. Use /git init to start. (/git help for all commands)"))
                }
            }
        }
    }

    // ── Help (/git help) ──────────────────────────────────────────────────────

    private fun showHelp(ctx: CommandContext<FabricClientCommandSource>) {
        val cmds: List<Pair<String, String>> = listOf(
            "/git" to "Show branch + status overview",
            "/git init" to "Initialize repository for this world",
            "/git fix" to "Update .gitignore with recommended Minecraft patterns",
            "" to "",
            "/git save <msg>" to "Save a snapshot  \u2192  same as /git commit",
            "/git switch <branch>" to "Switch to a branch (auto-saves first)  \u2192  same as /git branch checkout",
            "" to "",
            "/git status" to "Show branch and changed files",
            "/git commit <msg>" to "Save a snapshot",
            "/git log [n]" to "Show last n commits (default 20)",
            "/git graph [n]" to "Show commit graph with branch lanes (default 20)",
            "/git diff" to "Show changed files summary",
            "" to "",
            "/git branch" to "List branches",
            "/git branch create <name>" to "Create a new branch",
            "/git branch delete <name>" to "Delete a branch",
            "/git branch checkout <name>" to "Switch branch (reloads world)",
            "/git checkout <ref>" to "Switch to branch or commit hash",
            "/git latest" to "Return to the newest commit (exit detached HEAD)",
            "" to "",
            "/git stash" to "Stash uncommitted changes",
            "/git stash pop" to "Re-apply stashed changes",
            "/git tag" to "List tags",
            "/git tag create <name>" to "Tag the current commit",
            "" to "",
            "/git remote show" to "Show configured remote URL",
            "/git remote set <url>" to "Set GitHub remote URL",
            "/git token" to "Check if a token is configured",
            "/git token <pat>" to "Save GitHub personal access token",
            "/git push" to "Push to remote",
            "/git pull" to "Pull from remote",
            "" to "",
            "/git restore-region <hash> <files>" to "Restore region/*.mca or region/*.mcr files from a commit",
            "/git position-mode [smart|spawn|strict]" to "Choose where you appear after branch switch",
            "" to "",
            "/git autocommit status" to "Show auto-commit settings",
            "/git autocommit enable/disable" to "Toggle auto-commit",
            "/git autocommit interval <min>" to "Set commit interval in minutes",
            "/git autocommit sleep on/off" to "Commit automatically when sleeping",
            "/git autocommit exit on/off" to "Commit automatically when leaving the world",
            "/git autocommit message <text>" to "Set commit message template ({timestamp}, {trigger})",
        )
        ctx.sendLine(highlight("\u2500\u2500\u2500 GitMC Commands \u2500\u2500\u2500"))
        for ((cmd, desc) in cmds) {
            if (cmd.isEmpty())
                ctx.sendLine(dim(" "))
            else
                ctx.sendLine(highlight(cmd) + dim("  \u2014  $desc"))
        }
    }

    // ── Log helper ────────────────────────────────────────────────────────────

    private fun CommandContext<FabricClientCommandSource>.showLog(count: Int): Int {
        return runAsyncValue({ GitManager.log(count) }) { commits ->
            if (commits.isEmpty()) {
                sendLine(info("No commits yet."))
                return@runAsyncValue
            }
            commits.forEach { c ->
                // hash  [branch]  message…  date  (author)
                var line = highlight(c.shortHash)
                if (c.branchNames.isNotEmpty())
                    line = line + dim("  ") + info("[${c.branchNames.joinToString(", ")}]")
                line = line + dim("  ") + plain(c.message.truncate(MSG_MAX_LOG))
                line = line + dim("  ${DATE_FMT.format(c.timestamp)}  (${c.author})")
                sendLine(line)
            }
        }
    }

    // ── Graph helper ──────────────────────────────────────────────────────────

    private fun CommandContext<FabricClientCommandSource>.showGraph(count: Int): Int {
        return runAsyncValue({ GitManager.log(count) }) { commits ->
            if (commits.isEmpty()) {
                sendLine(info("No commits yet."))
                return@runAsyncValue
            }
            sendLine(dim("\u2500\u2500\u2500 ") + highlight("GitMC Graph") + dim(" \u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500"))
            val rows = GitGraph.render(commits)
            for (row in rows) {
                val commit = row.commit
                if (commit == null) {
                    // Connector row (|  /  \) — only render if it contains branching
                    // symbols; skip pure vertical-bar rows to avoid empty-looking lines.
                    if (row.prefix.any { it == '/' || it == '\\' })
                        sendLine(colorizeGraphPrefix(row.prefix))
                } else {
                    // prefix hash  [branch]  message…  MM-dd HH:mm
                    var line: MutableComponent = colorizeGraphPrefix(row.prefix)
                        .append(highlight(commit.shortHash))
                    if (commit.branchNames.isNotEmpty())
                        line = line.append(dim("  ")).append(info("[${commit.branchNames.joinToString(", ")}]"))
                    line = line
                        .append(dim("  "))
                        .append(plain(commit.message.truncate(MSG_MAX_GRAPH)))
                        .append(dim("  ${DATE_FMT_SHORT.format(commit.timestamp)}"))
                    sendLine(line)
                }
            }
        }
    }

    /** Colorizes each character of a graph prefix string into a single Component. */
    private fun colorizeGraphPrefix(prefix: String): MutableComponent {
        val root: MutableComponent = Component.literal("")
        for (ch in prefix) {
            val part = when (ch) {
                '*'  -> Component.literal("*").withStyle(ChatFormatting.GOLD)
                '|'  -> Component.literal("|").withStyle(ChatFormatting.DARK_GRAY)
                '/'  -> Component.literal("/").withStyle(ChatFormatting.DARK_GRAY)
                '\\' -> Component.literal("\\").withStyle(ChatFormatting.DARK_GRAY)
                else -> Component.literal(ch.toString()).withStyle(ChatFormatting.DARK_GRAY)
            }
            root.append(part)
        }
        if (prefix.isNotEmpty()) root.append(Component.literal(" "))
        return root
    }

    // ── Checkout ──────────────────────────────────────────────────────────────

    /**
     * Handles branch/commit checkout with transparent auto-save:
     * - If there are uncommitted changes, the player is informed they're being
     *   auto-saved before the switch (GitManager handles the actual commit).
     * - After checkout, orphaned region files are cleaned automatically.
     * - The world reloads so changes are visible immediately.
     */
    private fun CommandContext<FabricClientCommandSource>.doCheckout(
        ref: String,
        successMsg: String
    ): Int {
        McCoroutines.scope.launch {
            // Peek at dirty state to show the right bar title & chat hint.
            // The actual auto-commit happens inside GitManager.checkoutAndReload.
            val status = GitManager.status().getOrNull()
            val barTitle = if (status != null && !status.isClean)
                "Auto-saving & switching to \u2018$ref\u2019\u2026"
            else
                "Switching to \u2018$ref\u2019\u2026"

            McCoroutines.runOnMainThread {
                GitProgressBar.start(barTitle)
                if (status != null && !status.isClean)
                    sendLine(info("Auto-saving ${status.totalChanges} change(s) before switching\u2026"))
                sendLine(info("Switching to \u2018$ref\u2019 \u2014 world will reload\u2026"))
            }

            val result = GitManager.checkoutAndReload(ref).mapMessage { successMsg }
            McCoroutines.runOnMainThread {
                when (result) {
                    // On success the world reloads — bar and chat feedback come from
                    // GitManager.notifyCheckoutResult() after the world finishes loading.
                    is GitOperationResult.Success -> {
                        GitProgressBar.dismiss()
                    }
                    // On failure nothing reloads — show red error bar
                    is GitOperationResult.Failure -> {
                        if (result.message.startsWith("Checkout applied, but automatic world reload failed")) {
                            GitProgressBar.success("Checkout applied. Re-enter the world to load changes.")
                            sendLine(warn(result.message))
                        } else {
                            GitProgressBar.error(result.message)
                            sendError(result.message)
                        }
                    }
                }
            }
        }
        return 1
    }

    // ── Auto-commit helper ────────────────────────────────────────────────────

    private fun CommandContext<FabricClientCommandSource>.applyAutoCommit(
        successMessage: String,
        update: GitMcConfig.() -> GitMcConfig
    ): Int {
        ConfigManager.update(update)
        val subtitle = when (AutoCommitScheduler.start()) {
            AutoCommitScheduler.StartResult.DISABLED                -> "Scheduler stopped"
            AutoCommitScheduler.StartResult.SCHEDULED_ONLY         -> "Interval timer running"
            AutoCommitScheduler.StartResult.SCHEDULED_AND_EVENTS   -> "Interval + event triggers active"
            AutoCommitScheduler.StartResult.EVENTS_ONLY            -> "Event-only mode active"
            AutoCommitScheduler.StartResult.ENABLED_BUT_NO_TRIGGERS -> "⚠ No triggers configured"
        }
        GitToast.success(successMessage, subtitle)
        return 1
    }

    // ── Async runners ─────────────────────────────────────────────────────────

    private fun CommandContext<FabricClientCommandSource>.setPositionMode(mode: String): Int {
        ConfigManager.setCheckoutPositionMode(mode)
        val normalizedMode = ConfigManager.checkoutPositionModeValue()
        GitToast.success("Position mode: $normalizedMode", positionModeDescription(normalizedMode))
        return 1
    }

    private fun positionModeDescription(mode: String): String =
        when (mode) {
            "spawn" -> "spawn: always keep Minecraft default spawn after branch switch."
            "strict" -> "strict: restore old position only if safe; otherwise stay at spawn."
            else -> "smart: restore old position when safe, otherwise fall back to spawn."
        }

    // Private command helpers
    private fun autoCommitSummary(cfg: GitMcConfig): String {
        val intervalEnabled = cfg.autoCommitMode == GitMcConfig.AutoCommitMode.INTERVAL ||
            cfg.autoCommitMode == GitMcConfig.AutoCommitMode.INTERVAL_AND_EVENTS
        val sleepEnabled = cfg.autoCommitOnSleep ||
            cfg.autoCommitMode == GitMcConfig.AutoCommitMode.ON_SLEEP ||
            cfg.autoCommitMode == GitMcConfig.AutoCommitMode.INTERVAL_AND_EVENTS
        val exitEnabled = cfg.autoCommitOnWorldExit ||
            cfg.autoCommitMode == GitMcConfig.AutoCommitMode.ON_EXIT ||
            cfg.autoCommitMode == GitMcConfig.AutoCommitMode.INTERVAL_AND_EVENTS

        val triggers = mutableListOf<String>()
        if (intervalEnabled) triggers += "every ${cfg.autoCommitIntervalMinutes}m"
        if (sleepEnabled) triggers += "on sleep"
        if (exitEnabled) triggers += "on exit"

        return if (triggers.isEmpty())
            "auto-commit enabled (no active trigger)"
        else
            "auto-commit ${triggers.joinToString(", ")}"
    }

    private fun normalizeRegionPaths(files: List<String>): List<String> =
        files.mapNotNull { raw ->
            val normalized = raw.trim().replace('\\', '/').removePrefix("./")
            if (normalized.isEmpty())
                null
            else if (normalized.contains('/'))
                normalized
            else
                "region/$normalized"
        }

    // ── Async runners ─────────────────────────────────────────────────────────
    //
    // Three tiers based on operation speed and importance:
    //
    //  runAsyncProgress      → slow ops (init, push, pull, restore-region)
    //                          Boss bar shows progress; success stays in bar (green ✔);
    //                          error shown in bar (red ✘) AND chat for readability.
    //
    //  runAsyncValueProgress → medium ops with a typed result value (commit/save)
    //                          Same boss bar behaviour; success message includes
    //                          the typed value (e.g. commit hash).
    //
    //  runAsync              → fast ops (branch, stash, tag, fix, remote set …)
    //                          No boss bar — just a toast on success or error.
    //                          Errors also appear in chat so they can be scrolled/read.

    /**
     * Slow network/IO ops: shows a boss bar during execution, then dismisses it
     * and pops a success Toast when done. Errors stay in the bar (red) AND chat.
     */
    /**
     * Slow network/IO ops (push, pull, restore-region):
     * Boss bar shows progress → dismissed on finish.
     * Success: dismiss + Toast green.
     * Failure: dismiss + Toast red + chat (so the full error is scrollable).
     */
    private fun CommandContext<FabricClientCommandSource>.runAsyncProgress(
        barTitle: String,
        block: suspend () -> GitOperationResult<String>
    ): Int {
        GitProgressBar.start(barTitle)
        McCoroutines.scope.launch {
            when (val result = block()) {
                is GitOperationResult.Success -> {
                    GitProgressBar.dismiss()
                    GitToast.success(result.value)
                }
                is GitOperationResult.Failure -> {
                    GitProgressBar.dismiss()
                    GitToast.error("GitMC", result.message)
                    McCoroutines.runOnMainThread { sendError(result.message) }
                }
            }
        }
        return 1
    }

    private fun <T> CommandContext<FabricClientCommandSource>.runAsyncValueProgress(
        barTitle: String,
        block: suspend () -> GitOperationResult<T>,
        toMessage: (T) -> String
    ): Int {
        GitProgressBar.start(barTitle)
        McCoroutines.scope.launch {
            when (val result = block()) {
                is GitOperationResult.Success -> {
                    GitProgressBar.dismiss()
                    GitToast.success(toMessage(result.value))
                }
                is GitOperationResult.Failure -> {
                    GitProgressBar.dismiss()
                    GitToast.error("GitMC", result.message)
                    McCoroutines.runOnMainThread { sendError(result.message) }
                }
            }
        }
        return 1
    }

    /**
     * Fast commit ops: no boss bar — toast title = verb + hash, subtitle = commit message.
     */
    private fun CommandContext<FabricClientCommandSource>.runAsyncCommit(
        commitMessage: String,
        verb: String
    ): Int {
        McCoroutines.scope.launch {
            when (val result = GitManager.commit(commitMessage)) {
                is GitOperationResult.Success ->
                    GitToast.success("$verb ${result.value.shortHash}", commitMessage.truncate(48))
                is GitOperationResult.Failure -> {
                    GitToast.error("Commit failed", result.message)
                    McCoroutines.runOnMainThread { sendError(result.message) }
                }
            }
        }
        return 1
    }

    /** Fast fire-and-forget: no boss bar, result shown as a toast. */
    private fun CommandContext<FabricClientCommandSource>.runAsync(
        block: suspend () -> GitOperationResult<String>
    ): Int {
        McCoroutines.scope.launch {
            when (val result = block()) {
                is GitOperationResult.Success -> GitToast.success(result.value)
                is GitOperationResult.Failure -> {
                    GitToast.error("GitMC", result.message)
                    McCoroutines.runOnMainThread { sendError(result.message) }
                }
            }
        }
        return 1
    }

    private fun <T> CommandContext<FabricClientCommandSource>.runAsyncValue(
        block: suspend () -> GitOperationResult<T>,
        onSuccess: (T) -> Unit
    ): Int {
        McCoroutines.scope.launch {
            val result = block()
            McCoroutines.runOnMainThread {
                when (result) {
                    is GitOperationResult.Success -> onSuccess(result.value)
                    is GitOperationResult.Failure -> sendError(result.message)
                }
            }
        }
        return 1
    }

    // ── Result mapping ────────────────────────────────────────────────────────

    private fun <T> GitOperationResult<T>.mapMessage(onSuccess: (T) -> String): GitOperationResult<String> =
        when (this) {
            is GitOperationResult.Success -> GitOperationResult.Success(onSuccess(value))
            is GitOperationResult.Failure -> GitOperationResult.Failure(message, cause)
        }

    // ── String helpers ────────────────────────────────────────────────────────

    /** Truncates [this] to [max] characters, appending "…" if trimmed. */
    private fun String.truncate(max: Int): String =
        if (length <= max) this else "${take(max - 1)}\u2026"

    /**
     * In JGit, detached HEAD is indicated by [repository.branch] returning the
     * full 40-character commit SHA instead of a branch name.
     */
    private fun String.isDetachedHead(): Boolean = length == 40 && all { it.isLetterOrDigit() }

    // ── Component builders ────────────────────────────────────────────────────

    private fun success(text: String): MutableComponent = Component.literal(text).withStyle(ChatFormatting.GREEN)
    private fun warn(text: String): MutableComponent = Component.literal(text).withStyle(ChatFormatting.YELLOW)
    private fun info(text: String): MutableComponent = Component.literal(text).withStyle(ChatFormatting.AQUA)
    private fun highlight(text: String): MutableComponent = Component.literal(text).withStyle(ChatFormatting.GOLD)
    private fun label(text: String): MutableComponent = Component.literal(text).withStyle(ChatFormatting.GRAY)
    private fun dim(text: String): MutableComponent = Component.literal(text).withStyle(ChatFormatting.DARK_GRAY)
    private fun plain(text: String): MutableComponent = Component.literal(text).withStyle(ChatFormatting.WHITE)

    private operator fun MutableComponent.plus(other: MutableComponent): MutableComponent = this.append(other)

    private fun CommandContext<FabricClientCommandSource>.sendLine(component: MutableComponent) {
        source.sendFeedback(component)
    }

    private fun CommandContext<FabricClientCommandSource>.sendError(message: String) {
        source.sendError(Component.literal(message))
    }
}
