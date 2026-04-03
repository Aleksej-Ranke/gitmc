package de.alek.gitmc.screen.tab

import de.alek.gitmc.git.GitManager
import de.alek.gitmc.git.model.GitStatus
import de.alek.gitmc.screen.GitMainScreen
import de.alek.gitmc.screen.widget.GitButton
import de.alek.gitmc.screen.widget.GitTextInput
import de.alek.gitmc.util.McCoroutines
import kotlinx.coroutines.launch
import net.minecraft.client.gui.DrawContext

class DashboardTab(screen: GitMainScreen) : BaseTab(screen) {
    override val label = "Dashboard"

    private var status: GitStatus? = null
    private var statusMessage = "Loading..."
    private var lastCommitMessage = ""
    private lateinit var commitMsgInput: GitTextInput
    private lateinit var commitButton: GitButton
    private lateinit var initButton: GitButton
    private lateinit var refreshButton: GitButton

    override fun onInit() {
        val cx = tabX + GitMainScreen.PANEL_PADDING
        val inputY = tabY + tabH - 40

        commitMsgInput = addWidget(
            GitTextInput(cx, inputY, tabW - GitMainScreen.PANEL_PADDING * 2 - 70, 16, "Commit message...")
        )
        commitButton = addWidget(
            GitButton(cx + tabW - GitMainScreen.PANEL_PADDING * 2 - 66, inputY, 64, 16, "Commit") {
                doCommit()
            }
        )
        initButton = addWidget(
            GitButton(cx, inputY - 22, 80, 16, "Init Repo") {
                McCoroutines.scope.launch {
                    val result = GitManager.init()
                    McCoroutines.runOnMainThread {
                        statusMessage = if (result.isSuccess) "Repository initialized!" else result.errorOrNull() ?: "Error"
                        refreshStatus()
                    }
                }
            }
        )
        refreshButton = addWidget(
            GitButton(cx + 84, inputY - 22, 60, 16, "Refresh") {
                refreshStatus()
            }
        )
    }

    override fun onActivated() {
        refreshStatus()
    }

    private fun refreshStatus() {
        statusMessage = "Loading..."
        McCoroutines.scope.launch {
            val result = GitManager.status()
            McCoroutines.runOnMainThread {
                if (result.isSuccess) {
                    status = result.getOrNull()
                    statusMessage = ""
                } else {
                    statusMessage = result.errorOrNull() ?: "No repository"
                    status = null
                }
                updateWidgetVisibility()
            }
        }
    }

    private fun updateWidgetVisibility() {
        val hasRepo = GitManager.isRepoOpen
        initButton.visible = !hasRepo
        commitButton.visible = hasRepo
        commitMsgInput.visible = hasRepo
    }

    private fun doCommit() {
        val msg = commitMsgInput.text.trim()
        if (msg.isEmpty()) {
            statusMessage = "Please enter a commit message."
            return
        }
        statusMessage = "Committing..."
        McCoroutines.scope.launch {
            val result = GitManager.commit(msg)
            McCoroutines.runOnMainThread {
                if (result.isSuccess) {
                    lastCommitMessage = "✓ Committed: ${result.getOrNull()?.shortHash}"
                    commitMsgInput.text = ""
                    refreshStatus()
                } else {
                    statusMessage = result.errorOrNull() ?: "Commit failed"
                }
            }
        }
    }

    override fun render(ctx: DrawContext, mouseX: Int, mouseY: Int, delta: Float) {
        val cx = tabX + GitMainScreen.PANEL_PADDING
        var y = tabY + GitMainScreen.PANEL_PADDING

        // ── Status info ──
        drawSectionHeader(ctx, "Status", cx, y)
        y += 14

        val s = status
        if (s == null) {
            drawLabel(ctx, statusMessage, cx, y, GitMainScreen.COL_TEXT_SECONDARY)
        } else {
            // Branch row
            drawLabel(ctx, "Branch", cx, y)
            drawBadge(ctx, " ${s.currentBranch} ", cx + 70, y - 1, 0xFF_21262D.toInt(), GitMainScreen.COL_TEXT_GREEN)
            y += 16

            // Clean / dirty indicator
            if (s.isClean) {
                drawBadge(ctx, " ✓ Clean ", cx, y - 1, 0xFF_1A3A23.toInt(), GitMainScreen.COL_TEXT_GREEN)
            } else {
                drawBadge(ctx, " ${s.totalChanges} changes ", cx, y - 1, 0xFF_3A1A1A.toInt(), GitMainScreen.COL_TEXT_RED)
            }
            y += 18

            // Change breakdown
            if (!s.isClean) {
                drawSectionHeader(ctx, "Changes", cx, y)
                y += 14
                if (s.modified.isNotEmpty()) {
                    drawLabel(ctx, "~ Modified (${s.modified.size})", cx + 4, y, GitMainScreen.COL_TEXT_YELLOW)
                    y += 11
                    s.modified.take(5).forEach { f ->
                        drawLabel(ctx, "  $f", cx + 12, y, GitMainScreen.COL_TEXT_SECONDARY)
                        y += 10
                    }
                    if (s.modified.size > 5) { drawLabel(ctx, "  ...and ${s.modified.size - 5} more", cx + 12, y, GitMainScreen.COL_TEXT_SECONDARY); y += 10 }
                }
                if (s.added.isNotEmpty()) {
                    drawLabel(ctx, "+ Added (${s.added.size})", cx + 4, y, GitMainScreen.COL_TEXT_GREEN)
                    y += 11
                }
                if (s.deleted.isNotEmpty()) {
                    drawLabel(ctx, "- Deleted (${s.deleted.size})", cx + 4, y, GitMainScreen.COL_TEXT_RED)
                    y += 11
                }
                if (s.untracked.isNotEmpty()) {
                    drawLabel(ctx, "? Untracked (${s.untracked.size})", cx + 4, y, GitMainScreen.COL_TEXT_SECONDARY)
                }
            }
        }

        // Success/error message
        if (lastCommitMessage.isNotEmpty()) {
            drawLabel(ctx, lastCommitMessage, cx, tabY + tabH - 54, GitMainScreen.COL_TEXT_GREEN)
        }
    }
}

