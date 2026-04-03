package de.alek.gitmc.command

import com.mojang.brigadier.CommandDispatcher
import com.mojang.brigadier.arguments.StringArgumentType
import com.mojang.brigadier.context.CommandContext
import de.alek.gitmc.git.GitManager
import de.alek.gitmc.git.model.GitOperationResult
import de.alek.gitmc.util.McCoroutines
import kotlinx.coroutines.launch
import net.fabricmc.fabric.api.client.command.v2.ClientCommands.argument
import net.fabricmc.fabric.api.client.command.v2.ClientCommands.literal
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource
import net.minecraft.text.Text
import net.minecraft.util.Formatting

object GitCommand {

    fun register(dispatcher: CommandDispatcher<FabricClientCommandSource>) {
        dispatcher.register(
            literal("git")
                // /git
                .executes { ctx ->
                    // Open UI
                    McCoroutines.runOnMainThread {
                        net.minecraft.client.MinecraftClient.getInstance().setScreen(
                            de.alek.gitmc.screen.GitMainScreen()
                        )
                    }
                    1
                }
                // /git init
                .then(literal("init").executes { ctx ->
                    ctx.runAsync("Initializing repository...") {
                        GitManager.init()
                    }
                })
                // /git status
                .then(literal("status").executes { ctx ->
                    ctx.runAsync("Checking status...") {
                        val result = GitManager.status()
                        if (result.isSuccess) {
                            val s = result.getOrNull()!!
                            ctx.sendFeedback(buildString {
                                appendLine(colored("── GitMC Status ──", Formatting.GOLD))
                                appendLine("Branch: ${colored(s.currentBranch, Formatting.AQUA)}")
                                if (s.isClean) {
                                    append(colored("✓ Working tree clean", Formatting.GREEN))
                                } else {
                                    if (s.modified.isNotEmpty()) appendLine("  Modified (${s.modified.size}): ${s.modified.take(3).joinToString()}")
                                    if (s.added.isNotEmpty()) appendLine("  Added (${s.added.size}): ${s.added.take(3).joinToString()}")
                                    if (s.deleted.isNotEmpty()) appendLine("  Deleted (${s.deleted.size}): ${s.deleted.take(3).joinToString()}")
                                    if (s.untracked.isNotEmpty()) append("  Untracked: ${s.untracked.size} files")
                                }
                            })
                        }
                        result.map { Unit }
                    }
                })
                // /git commit "message"
                .then(
                    literal("commit")
                        .then(
                            argument("message", StringArgumentType.greedyString())
                                .executes { ctx ->
                                    val msg = StringArgumentType.getString(ctx, "message")
                                    ctx.runAsync("Committing...") { GitManager.commit(msg).map { Unit } }
                                }
                        )
                        .executes { ctx ->
                            ctx.sendError("Usage: /git commit \"<message>\"")
                            0
                        }
                )
                // /git log
                .then(literal("log").executes { ctx ->
                    ctx.runAsync("Loading log...") {
                        val result = GitManager.log(15)
                        if (result.isSuccess) {
                            val commits = result.getOrNull()!!
                            ctx.sendFeedback(colored("── GitMC Log (last ${commits.size}) ──", Formatting.GOLD))
                            commits.forEach { c ->
                                ctx.sendFeedback(
                                    "${colored(c.shortHash, Formatting.YELLOW)}  ${c.message}  " +
                                    colored("(${c.author})", Formatting.GRAY)
                                )
                            }
                        }
                        result.map { Unit }
                    }
                })
                // /git branch <name>
                .then(
                    literal("branch")
                        .executes { ctx ->
                            ctx.runAsync("Loading branches...") {
                                val result = GitManager.branches()
                                if (result.isSuccess) {
                                    val branches = result.getOrNull()!!
                                    ctx.sendFeedback(colored("── Branches ──", Formatting.GOLD))
                                    branches.forEach { b ->
                                        val prefix = if (b.isCurrent) colored("* ", Formatting.GREEN) else "  "
                                        ctx.sendFeedback("$prefix${b.name}  ${colored(b.tipCommitHash, Formatting.DARK_GRAY)}")
                                    }
                                }
                                result.map { Unit }
                            }
                        }
                        .then(
                            argument("name", StringArgumentType.word())
                                .executes { ctx ->
                                    val name = StringArgumentType.getString(ctx, "name")
                                    ctx.runAsync("Creating branch '$name'...") { GitManager.createBranch(name) }
                                }
                        )
                )
                // /git checkout <branch-or-hash>
                .then(
                    literal("checkout")
                        .then(
                            argument("ref", StringArgumentType.word())
                                .executes { ctx ->
                                    val ref = StringArgumentType.getString(ctx, "ref")
                                    ctx.runAsync("Checking out '$ref'...") { GitManager.checkout(ref) }
                                }
                        )
                        .executes { ctx -> ctx.sendError("Usage: /git checkout <branch>"); 0 }
                )
                // /git push
                .then(literal("push").executes { ctx ->
                    val token = de.alek.gitmc.config.ConfigManager.config.githubToken
                    if (token.isBlank()) {
                        ctx.sendError("No GitHub token set. Open the GitMC UI (G) → Remote to configure.")
                        return@executes 0
                    }
                    ctx.runAsync("Pushing to remote...") { GitManager.push(token) }
                })
                // /git pull
                .then(literal("pull").executes { ctx ->
                    val token = de.alek.gitmc.config.ConfigManager.config.githubToken
                    if (token.isBlank()) {
                        ctx.sendError("No GitHub token set. Open the GitMC UI (G) → Remote to configure.")
                        return@executes 0
                    }
                    ctx.runAsync("Pulling from remote...") { GitManager.pull(token) }
                })
                // /git stash
                .then(
                    literal("stash")
                        .executes { ctx -> ctx.runAsync("Stashing changes...") { GitManager.stash() } }
                        .then(literal("pop").executes { ctx ->
                            ctx.runAsync("Applying stash...") { GitManager.stashPop() }
                        })
                )
                // /git tag <name>
                .then(
                    literal("tag")
                        .then(
                            argument("name", StringArgumentType.word())
                                .executes { ctx ->
                                    val name = StringArgumentType.getString(ctx, "name")
                                    ctx.runAsync("Creating tag '$name'...") { GitManager.createTag(name) }
                                }
                        )
                        .executes { ctx ->
                            ctx.runAsync("Loading tags...") {
                                val result = GitManager.tags()
                                if (result.isSuccess) {
                                    ctx.sendFeedback(colored("Tags: ", Formatting.GOLD) + result.getOrNull()!!.joinToString(", "))
                                }
                                result.map { Unit }
                            }
                        }
                )
                // /git diff
                .then(literal("diff").executes { ctx ->
                    ctx.runAsync("Calculating diff...") {
                        val result = GitManager.diffSummary()
                        if (result.isSuccess) ctx.sendFeedback(colored("Changes: ", Formatting.GOLD) + result.getOrNull()!!)
                        result.map { Unit }
                    }
                })
        )
    }

    // ─── Helpers ──────────────────────────────────────────────────────────────

    private fun CommandContext<FabricClientCommandSource>.runAsync(
        startMsg: String,
        block: suspend () -> GitOperationResult<Unit>
    ): Int {
        sendFeedback(colored(startMsg, Formatting.GRAY))
        McCoroutines.scope.launch {
            val result = block()
            McCoroutines.runOnMainThread {
                when (result) {
                    is GitOperationResult.Success -> sendFeedback(colored("✓ Done", Formatting.GREEN))
                    is GitOperationResult.Failure -> sendError(result.message)
                }
            }
        }
        return 1
    }

    private fun CommandContext<FabricClientCommandSource>.sendFeedback(msg: String) {
        source.sendFeedback(Text.literal(msg))
    }

    private fun CommandContext<FabricClientCommandSource>.sendError(msg: String) {
        source.sendError(Text.literal(colored("✗ $msg", Formatting.RED)))
    }

    private fun colored(text: String, color: Formatting) = "§${color.code}$text§r"
}
