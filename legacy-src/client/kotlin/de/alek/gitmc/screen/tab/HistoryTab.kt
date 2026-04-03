package de.alek.gitmc.screen.tab

import de.alek.gitmc.git.GitManager
import de.alek.gitmc.git.model.CommitInfo
import de.alek.gitmc.screen.GitMainScreen
import de.alek.gitmc.screen.widget.GitButton
import de.alek.gitmc.util.McCoroutines
import kotlinx.coroutines.launch
import net.minecraft.client.gui.DrawContext
import java.time.ZoneId
import java.time.format.DateTimeFormatter

class HistoryTab(screen: GitMainScreen) : BaseTab(screen) {
    override val label = "History"

    private var commits: List<CommitInfo> = emptyList()
    private var selectedIndex = -1
    private var scrollOffset = 0
    private var statusMsg = "Loading..."
    private lateinit var checkoutButton: GitButton

    private val dateFormatter = DateTimeFormatter.ofPattern("MMM dd HH:mm").withZone(ZoneId.systemDefault())

    private val listX get() = tabX + GitMainScreen.PANEL_PADDING
    private val listY get() = tabY + GitMainScreen.PANEL_PADDING + 16
    private val listW get() = tabW - GitMainScreen.PANEL_PADDING * 2
    private val listH get() = tabH - GitMainScreen.PANEL_PADDING * 2 - 16 - 24
    private val itemH = 28

    override fun onInit() {
        val btnY = tabY + tabH - GitMainScreen.PANEL_PADDING - 16
        checkoutButton = addWidget(
            GitButton(tabX + GitMainScreen.PANEL_PADDING, btnY, 100, 16, "Checkout Selected") {
                doCheckout()
            }
        )
        checkoutButton.visible = false
    }

    override fun onActivated() {
        loadHistory()
    }

    private fun loadHistory() {
        statusMsg = "Loading history..."
        McCoroutines.scope.launch {
            val result = GitManager.log(50)
            McCoroutines.runOnMainThread {
                if (result.isSuccess) {
                    commits = result.getOrNull()!!
                    statusMsg = if (commits.isEmpty()) "No commits yet." else ""
                } else {
                    statusMsg = result.errorOrNull() ?: "Failed to load history"
                }
            }
        }
    }

    private fun doCheckout() {
        if (selectedIndex < 0 || selectedIndex >= commits.size) return
        val commit = commits[selectedIndex]
        statusMsg = "Checking out ${commit.shortHash}..."
        McCoroutines.scope.launch {
            val result = GitManager.checkout(commit.hash)
            McCoroutines.runOnMainThread {
                statusMsg = if (result.isSuccess) "✓ Checked out ${commit.shortHash}" else result.errorOrNull() ?: "Checkout failed"
                loadHistory()
            }
        }
    }

    override fun render(ctx: DrawContext, mouseX: Int, mouseY: Int, delta: Float) {
        val cx = tabX + GitMainScreen.PANEL_PADDING
        val cy = tabY + GitMainScreen.PANEL_PADDING

        drawSectionHeader(ctx, "Commit History", cx, cy)

        if (statusMsg.isNotEmpty()) {
            drawLabel(ctx, statusMsg, cx, cy + 16, GitMainScreen.COL_TEXT_SECONDARY)
            return
        }

        // Column headers
        val hdrY = listY - 12
        ctx.drawText(tr, "Hash", cx + 3, hdrY, GitMainScreen.COL_TEXT_SECONDARY, false)
        ctx.drawText(tr, "Message", cx + 55, hdrY, GitMainScreen.COL_TEXT_SECONDARY, false)
        ctx.drawText(tr, "Author", cx + listW - 120, hdrY, GitMainScreen.COL_TEXT_SECONDARY, false)
        ctx.drawText(tr, "Date", cx + listW - 60, hdrY, GitMainScreen.COL_TEXT_SECONDARY, false)

        // Commit rows
        ctx.enableScissor(listX, listY, listX + listW, listY + listH)
        val visibleCount = listH / itemH
        val startIdx = scrollOffset.coerceIn(0, (commits.size - visibleCount).coerceAtLeast(0))

        commits.drop(startIdx).take(visibleCount + 1).forEachIndexed { i, commit ->
            val ry = listY + i * itemH
            val absIndex = i + startIdx

            // Row background
            val bg = when {
                absIndex == selectedIndex -> 0xFF_21262D.toInt()
                i % 2 == 0 -> 0x20_FFFFFF
                else -> 0x00_000000
            }
            if (bg != 0) ctx.fill(listX, ry, listX + listW, ry + itemH, bg)

            // Hash chip
            ctx.fill(cx, ry + 4, cx + 48, ry + 14, 0xFF_161B22.toInt())
            ctx.drawText(tr, commit.shortHash, cx + 3, ry + 6, GitMainScreen.COL_TEXT_YELLOW, false)

            // Message (truncated)
            val maxMsgW = listW - 180
            val msg = truncate(commit.message, maxMsgW)
            ctx.drawText(tr, msg, cx + 55, ry + 6, GitMainScreen.COL_TEXT_PRIMARY, false)

            // Author
            ctx.drawText(tr, truncate(commit.author, 60), cx + listW - 120, ry + 6, GitMainScreen.COL_TEXT_SECONDARY, false)

            // Date
            ctx.drawText(tr, dateFormatter.format(commit.timestamp), cx + listW - 60, ry + 6, GitMainScreen.COL_TEXT_SECONDARY, false)

            // Branch tags
            commit.branchNames.take(2).forEachIndexed { bi, bname ->
                val bx = cx + 55 + tr.getWidth(msg) + 4 + bi * (tr.getWidth(bname) + 8)
                ctx.fill(bx, ry + 3, bx + tr.getWidth(bname) + 6, ry + 14, GitMainScreen.COL_TAB_ACTIVE)
                ctx.drawText(tr, bname, bx + 3, ry + 5, GitMainScreen.COL_TEXT_PRIMARY, false)
            }

            // Row divider
            ctx.fill(listX, ry + itemH - 1, listX + listW, ry + itemH, GitMainScreen.COL_BORDER)
        }
        ctx.disableScissor()

        // Scrollbar
        if (commits.size > visibleCount) {
            val barX = listX + listW - 3
            val barH = (listH * visibleCount.toFloat() / commits.size).toInt().coerceAtLeast(10)
            val barY = listY + ((listH - barH) * startIdx.toFloat() / (commits.size - visibleCount)).toInt()
            ctx.fill(barX, listY, barX + 2, listY + listH, GitMainScreen.COL_BORDER)
            ctx.fill(barX, barY, barX + 2, barY + barH, GitMainScreen.COL_SCROLLBAR)
        }

        checkoutButton.visible = selectedIndex >= 0
    }

    override fun mouseClicked(mouseX: Double, mouseY: Double, button: Int): Boolean {
        if (mouseX >= listX && mouseX < listX + listW && mouseY >= listY && mouseY < listY + listH) {
            val visibleCount = listH / itemH
            val startIdx = scrollOffset.coerceIn(0, (commits.size - visibleCount).coerceAtLeast(0))
            val clickedRow = ((mouseY - listY) / itemH).toInt() + startIdx
            if (clickedRow in commits.indices) {
                selectedIndex = if (selectedIndex == clickedRow) -1 else clickedRow
                return true
            }
        }
        return false
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, hAmt: Double, vAmt: Double): Boolean {
        scrollOffset = (scrollOffset - vAmt.toInt()).coerceIn(0, (commits.size - 1).coerceAtLeast(0))
        return true
    }

    private fun truncate(text: String, maxPx: Int): String {
        if (tr.getWidth(text) <= maxPx) return text
        var s = text
        while (s.isNotEmpty() && tr.getWidth("$s...") > maxPx) s = s.dropLast(1)
        return "$s..."
    }
}

