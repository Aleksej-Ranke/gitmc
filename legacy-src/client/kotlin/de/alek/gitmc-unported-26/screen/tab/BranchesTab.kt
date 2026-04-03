package de.alek.gitmc.screen.tab

import de.alek.gitmc.git.GitManager
import de.alek.gitmc.git.model.BranchInfo
import de.alek.gitmc.screen.GitMainScreen
import de.alek.gitmc.screen.widget.GitButton
import de.alek.gitmc.screen.widget.GitTextInput
import de.alek.gitmc.util.McCoroutines
import kotlinx.coroutines.launch
import net.minecraft.client.gui.DrawContext

class BranchesTab(screen: GitMainScreen) : BaseTab(screen) {
    override val label = "Branches"

    private var branches: List<BranchInfo> = emptyList()
    private var selectedIndex = -1
    private var scrollOffset = 0
    private var statusMsg = ""

    private lateinit var newBranchInput: GitTextInput
    private lateinit var createButton: GitButton
    private lateinit var checkoutButton: GitButton
    private lateinit var deleteButton: GitButton

    private val itemH = 20
    private val listX get() = tabX + GitMainScreen.PANEL_PADDING
    private val listY get() = tabY + GitMainScreen.PANEL_PADDING + 16
    private val listW get() = tabW - GitMainScreen.PANEL_PADDING * 2
    private val listH get() = tabH - GitMainScreen.PANEL_PADDING * 2 - 16 - 48

    override fun onInit() {
        val bottomY = tabY + tabH - GitMainScreen.PANEL_PADDING
        val inputY = bottomY - 36
        val btnY = bottomY - 16

        newBranchInput = addWidget(
            GitTextInput(listX, inputY, listW - 70, 14, "New branch name...")
        )
        createButton = addWidget(
            GitButton(listX + listW - 66, inputY, 64, 14, "Create") { doCreateBranch() }
        )
        checkoutButton = addWidget(
            GitButton(listX, btnY, 80, 14, "Checkout") { doCheckout() }
        )
        deleteButton = addWidget(
            GitButton(listX + 84, btnY, 60, 14, "Delete") { doDelete() }
        )
    }

    override fun onActivated() {
        loadBranches()
    }

    private fun loadBranches() {
        McCoroutines.scope.launch {
            val result = GitManager.branches()
            McCoroutines.runOnMainThread {
                branches = result.getOrNull() ?: emptyList()
                statusMsg = result.errorOrNull() ?: ""
                selectedIndex = branches.indexOfFirst { it.isCurrent }
            }
        }
    }

    private fun doCreateBranch() {
        val name = newBranchInput.text.trim()
        if (name.isEmpty()) return
        McCoroutines.scope.launch {
            val result = GitManager.createBranch(name)
            McCoroutines.runOnMainThread {
                statusMsg = if (result.isSuccess) "✓ Branch '$name' created" else result.errorOrNull() ?: "Failed"
                newBranchInput.text = ""
                loadBranches()
            }
        }
    }

    private fun doCheckout() {
        val b = branches.getOrNull(selectedIndex) ?: return
        McCoroutines.scope.launch {
            val result = GitManager.checkout(b.name)
            McCoroutines.runOnMainThread {
                statusMsg = if (result.isSuccess) "✓ Switched to '${b.name}'" else result.errorOrNull() ?: "Failed"
                loadBranches()
            }
        }
    }

    private fun doDelete() {
        val b = branches.getOrNull(selectedIndex) ?: return
        if (b.isCurrent) { statusMsg = "Cannot delete the current branch."; return }
        McCoroutines.scope.launch {
            val result = GitManager.deleteBranch(b.name)
            McCoroutines.runOnMainThread {
                statusMsg = if (result.isSuccess) "✓ Deleted '${b.name}'" else result.errorOrNull() ?: "Failed"
                selectedIndex = -1
                loadBranches()
            }
        }
    }

    override fun render(ctx: DrawContext, mouseX: Int, mouseY: Int, delta: Float) {
        val cx = tabX + GitMainScreen.PANEL_PADDING
        val cy = tabY + GitMainScreen.PANEL_PADDING
        drawSectionHeader(ctx, "Branches (${branches.size})", cx, cy)

        ctx.enableScissor(listX, listY, listX + listW, listY + listH)
        val visibleCount = listH / itemH
        val startIdx = scrollOffset.coerceIn(0, (branches.size - visibleCount).coerceAtLeast(0))

        branches.drop(startIdx).take(visibleCount + 1).forEachIndexed { i, branch ->
            val ry = listY + i * itemH
            val absIdx = i + startIdx
            val isSelected = absIdx == selectedIndex
            val rowBg = if (isSelected) 0xFF_21262D.toInt() else if (i % 2 == 0) 0x10_FFFFFF else 0
            if (rowBg != 0) ctx.fill(listX, ry, listX + listW, ry + itemH, rowBg)

            // Current branch star
            val textX = cx + 14
            if (branch.isCurrent) {
                ctx.drawText(tr, "✱", cx, ry + 6, GitMainScreen.COL_TEXT_GREEN, false)
            }

            // Branch name
            val nameColor = if (branch.isCurrent) GitMainScreen.COL_TEXT_PRIMARY else GitMainScreen.COL_TEXT_SECONDARY
            ctx.drawText(tr, branch.name, textX, ry + 6, nameColor, false)

            // Remote badge
            if (branch.isRemote) {
                val bx = textX + tr.getWidth(branch.name) + 6
                drawBadge(ctx, "remote", bx, ry + 5, 0xFF_1F3A5F.toInt(), 0xFF_58A6FF.toInt())
            }

            // Tip commit hash
            ctx.drawText(tr, branch.tipCommitHash, listX + listW - 60, ry + 6, GitMainScreen.COL_TEXT_SECONDARY, false)

            ctx.fill(listX, ry + itemH - 1, listX + listW, ry + itemH, GitMainScreen.COL_BORDER)
        }
        ctx.disableScissor()

        // Status message
        if (statusMsg.isNotEmpty()) {
            val color = if (statusMsg.startsWith("✓")) GitMainScreen.COL_TEXT_GREEN else GitMainScreen.COL_TEXT_RED
            drawLabel(ctx, statusMsg, cx, listY + listH + 4, color)
        }

        checkoutButton.visible = selectedIndex >= 0 && branches.getOrNull(selectedIndex)?.isCurrent == false
        deleteButton.visible = selectedIndex >= 0 && branches.getOrNull(selectedIndex)?.isCurrent == false
    }

    override fun mouseClicked(mouseX: Double, mouseY: Double, button: Int): Boolean {
        if (mouseX >= listX && mouseX < listX + listW && mouseY >= listY && mouseY < listY + listH) {
            val visibleCount = listH / itemH
            val startIdx = scrollOffset.coerceIn(0, (branches.size - visibleCount).coerceAtLeast(0))
            val clicked = ((mouseY - listY) / itemH).toInt() + startIdx
            if (clicked in branches.indices) {
                selectedIndex = if (selectedIndex == clicked) -1 else clicked
                return true
            }
        }
        return false
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, hAmt: Double, vAmt: Double): Boolean {
        scrollOffset = (scrollOffset - vAmt.toInt()).coerceIn(0, (branches.size - 1).coerceAtLeast(0))
        return true
    }
}

