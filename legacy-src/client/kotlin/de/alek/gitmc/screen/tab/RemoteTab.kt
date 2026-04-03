package de.alek.gitmc.screen.tab

import de.alek.gitmc.config.ConfigManager
import de.alek.gitmc.git.GitManager
import de.alek.gitmc.screen.GitMainScreen
import de.alek.gitmc.screen.widget.GitButton
import de.alek.gitmc.screen.widget.GitTextInput
import de.alek.gitmc.util.McCoroutines
import kotlinx.coroutines.launch
import net.minecraft.client.gui.DrawContext

class RemoteTab(screen: GitMainScreen) : BaseTab(screen) {
    override val label = "Remote"

    private lateinit var remoteUrlInput: GitTextInput
    private lateinit var tokenInput: GitTextInput
    private lateinit var setRemoteButton: GitButton
    private lateinit var pushButton: GitButton
    private lateinit var pullButton: GitButton
    private var statusMsg = ""

    override fun onInit() {
        val cx = tabX + GitMainScreen.PANEL_PADDING
        var y = tabY + GitMainScreen.PANEL_PADDING + 28

        remoteUrlInput = addWidget(GitTextInput(cx, y, tabW - GitMainScreen.PANEL_PADDING * 2 - 90, 14, "https://github.com/user/repo.git"))
        setRemoteButton = addWidget(GitButton(cx + tabW - GitMainScreen.PANEL_PADDING * 2 - 86, y, 84, 14, "Set Remote") { doSetRemote() })
        y += 24

        tokenInput = addWidget(GitTextInput(cx, y, tabW - GitMainScreen.PANEL_PADDING * 2, 14, "GitHub Personal Access Token"))
        tokenInput.isPassword = true
        y += 24

        pushButton = addWidget(GitButton(cx, y, 60, 14, "Push") { doPush() })
        pullButton = addWidget(GitButton(cx + 64, y, 60, 14, "Pull") { doPull() })
    }

    override fun onActivated() {
        val cfg = ConfigManager.config
        remoteUrlInput.text = GitManager.remoteUrl() ?: cfg.remoteUrl
        if (cfg.githubToken.isNotEmpty()) tokenInput.text = cfg.githubToken
    }

    private fun doSetRemote() {
        val url = remoteUrlInput.text.trim()
        if (url.isEmpty()) { statusMsg = "Enter a remote URL first."; return }
        McCoroutines.scope.launch {
            val result = GitManager.setRemote(url)
            McCoroutines.runOnMainThread {
                if (result.isSuccess) {
                    ConfigManager.update { copy(remoteUrl = url) }
                    statusMsg = "✓ Remote set to: $url"
                } else {
                    statusMsg = result.errorOrNull() ?: "Failed"
                }
            }
        }
    }

    private fun saveToken() {
        val token = tokenInput.text.trim()
        if (token.isNotEmpty()) ConfigManager.update { copy(githubToken = token) }
    }

    private fun doPush() {
        saveToken()
        val token = tokenInput.text.trim()
        if (token.isEmpty()) { statusMsg = "Enter your GitHub token first."; return }
        statusMsg = "Pushing..."
        McCoroutines.scope.launch {
            val result = GitManager.push(token)
            McCoroutines.runOnMainThread {
                statusMsg = if (result.isSuccess) "✓ Push successful!" else result.errorOrNull() ?: "Push failed"
            }
        }
    }

    private fun doPull() {
        saveToken()
        val token = tokenInput.text.trim()
        if (token.isEmpty()) { statusMsg = "Enter your GitHub token first."; return }
        statusMsg = "Pulling..."
        McCoroutines.scope.launch {
            val result = GitManager.pull(token)
            McCoroutines.runOnMainThread {
                statusMsg = if (result.isSuccess) "✓ Pull successful!" else result.errorOrNull() ?: "Pull failed"
            }
        }
    }

    override fun render(ctx: DrawContext, mouseX: Int, mouseY: Int, delta: Float) {
        val cx = tabX + GitMainScreen.PANEL_PADDING
        var y = tabY + GitMainScreen.PANEL_PADDING

        drawSectionHeader(ctx, "GitHub Remote", cx, y)
        y += 14

        drawLabel(ctx, "Repository URL", cx, y)
        y += 18 // input is drawn by widget

        drawLabel(ctx, "Access Token", cx, y + 6)
        y += 24

        // Token hint
        drawLabel(ctx, "Generate at: github.com → Settings → Developer Settings → Personal Access Tokens", cx, y + 20, 0xFF_484F58.toInt())

        // Status
        if (statusMsg.isNotEmpty()) {
            val color = if (statusMsg.startsWith("✓")) GitMainScreen.COL_TEXT_GREEN else GitMainScreen.COL_TEXT_RED
            drawLabel(ctx, statusMsg, cx, tabY + tabH - GitMainScreen.PANEL_PADDING - 14, color)
        }

        // Current remote display
        val currentRemote = GitManager.remoteUrl()
        if (currentRemote != null) {
            val infoY = tabY + tabH - GitMainScreen.PANEL_PADDING - 28
            drawLabel(ctx, "Current remote: ", cx, infoY, GitMainScreen.COL_TEXT_SECONDARY)
            ctx.drawText(tr, currentRemote, cx + tr.getWidth("Current remote: "), infoY, GitMainScreen.COL_TEXT_PRIMARY, false)
        }
    }
}

