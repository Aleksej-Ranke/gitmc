package de.alek.gitmc.screen.tab

import de.alek.gitmc.git.GitManager
import de.alek.gitmc.git.model.CommitInfo
import de.alek.gitmc.screen.GitMainScreen
import de.alek.gitmc.screen.widget.GitButton
import de.alek.gitmc.util.McCoroutines
import de.alek.gitmc.util.WorldHelper
import kotlinx.coroutines.launch
import net.minecraft.client.gui.DrawContext

/**
 * Region Restore tab.
 * Shows a visual grid of region files in the current world, lets the player
 * select which ones to restore from a chosen commit.
 */
class RegionTab(screen: GitMainScreen) : BaseTab(screen) {
    override val label = "Restore"

    private var commits: List<CommitInfo> = emptyList()
    private var selectedCommitIndex = -1
    private var regionFiles: List<RegionFile> = emptyList()
    private val selectedRegions = mutableSetOf<String>()
    private var statusMsg = ""
    private var commitScrollOffset = 0

    private lateinit var restoreButton: GitButton
    private lateinit var selectAllButton: GitButton
    private lateinit var clearButton: GitButton

    private data class RegionFile(val path: String, val label: String)

    private val commitListW get() = (tabW * 0.4f).toInt()
    private val regionGridX get() = tabX + GitMainScreen.PANEL_PADDING + commitListW + 8
    private val regionGridW get() = tabW - GitMainScreen.PANEL_PADDING * 2 - commitListW - 8
    private val contentY get() = tabY + GitMainScreen.PANEL_PADDING + 14
    private val contentH get() = tabH - GitMainScreen.PANEL_PADDING * 2 - 14 - 28

    override fun onInit() {
        val btnY = tabY + tabH - GitMainScreen.PANEL_PADDING - 14
        restoreButton = addWidget(
            GitButton(regionGridX, btnY, 100, 14, "Restore Selected") { doRestore() }
        )
        selectAllButton = addWidget(
            GitButton(regionGridX + 104, btnY, 60, 14, "Select All") {
                selectedRegions.addAll(regionFiles.map { it.path })
            }
        )
        clearButton = addWidget(
            GitButton(regionGridX + 168, btnY, 40, 14, "Clear") { selectedRegions.clear() }
        )
    }

    override fun onActivated() {
        loadCommits()
        loadRegionFiles()
    }

    private fun loadCommits() {
        McCoroutines.scope.launch {
            val result = GitManager.log(30)
            McCoroutines.runOnMainThread {
                commits = result.getOrNull() ?: emptyList()
            }
        }
    }

    private fun loadRegionFiles() {
        val worldPath = WorldHelper.currentWorldPath() ?: return
        val regions = mutableListOf<RegionFile>()
        // Scan overworld, nether, end region folders
        listOf(
            "region" to "Overworld",
            "DIM-1/region" to "Nether",
            "DIM1/region" to "End"
        ).forEach { (subPath, dimName) ->
            val dir = worldPath.resolve(subPath).toFile()
            if (dir.exists() && dir.isDirectory) {
                dir.listFiles { f -> f.extension == "mca" }?.forEach { f ->
                    regions += RegionFile("$subPath/${f.name}", "${dimName}: ${f.nameWithoutExtension}")
                }
            }
        }
        regionFiles = regions.sortedBy { it.path }
    }

    private fun doRestore() {
        val commit = commits.getOrNull(selectedCommitIndex) ?: return
        if (selectedRegions.isEmpty()) { statusMsg = "Select at least one region file."; return }
        statusMsg = "Restoring ${selectedRegions.size} region(s) from ${commit.shortHash}..."
        McCoroutines.scope.launch {
            val result = GitManager.restoreRegion(commit.hash, selectedRegions.toList())
            McCoroutines.runOnMainThread {
                statusMsg = if (result.isSuccess)
                    "✓ Restored ${selectedRegions.size} region(s). Restart the world to see changes."
                else
                    result.errorOrNull() ?: "Restore failed"
            }
        }
    }

    override fun render(ctx: DrawContext, mouseX: Int, mouseY: Int, delta: Float) {
        val cx = tabX + GitMainScreen.PANEL_PADDING
        val cy = tabY + GitMainScreen.PANEL_PADDING

        // ── Left: Commit list ──
        drawSectionHeader(ctx, "Select Commit", cx, cy)
        val listY = cy + 14
        val listH = contentH
        val itemH = 22

        ctx.enableScissor(cx, listY, cx + commitListW, listY + listH)
        val visCount = listH / itemH
        val startIdx = commitScrollOffset.coerceIn(0, (commits.size - visCount).coerceAtLeast(0))
        commits.drop(startIdx).take(visCount + 1).forEachIndexed { i, c ->
            val ry = listY + i * itemH
            val absIdx = i + startIdx
            val selected = absIdx == selectedCommitIndex
            if (selected) ctx.fill(cx, ry, cx + commitListW, ry + itemH, 0xFF_21262D.toInt())
            ctx.drawText(tr, c.shortHash, cx + 3, ry + 4, GitMainScreen.COL_TEXT_YELLOW, false)
            ctx.drawText(tr, truncate(c.message, commitListW - 60), cx + 52, ry + 4, GitMainScreen.COL_TEXT_PRIMARY, false)
            ctx.fill(cx, ry + itemH - 1, cx + commitListW, ry + itemH, GitMainScreen.COL_BORDER)
        }
        ctx.disableScissor()

        // Divider between panels
        ctx.fill(regionGridX - 5, cy, regionGridX - 4, cy + contentH + 14, GitMainScreen.COL_BORDER)

        // ── Right: Region grid ──
        drawSectionHeader(ctx, "Region Files (${selectedRegions.size} selected)", regionGridX, cy)

        if (commits.getOrNull(selectedCommitIndex) == null) {
            drawLabel(ctx, "← Select a commit first", regionGridX, listY + 20, GitMainScreen.COL_TEXT_SECONDARY)
        } else {
            val cellW = 120
            val cellH = 16
            val cols = (regionGridW / (cellW + 4)).coerceAtLeast(1)
            ctx.enableScissor(regionGridX, listY, regionGridX + regionGridW, listY + contentH - 20)
            regionFiles.forEachIndexed { i, rf ->
                val col = i % cols
                val row = i / cols
                val rx = regionGridX + col * (cellW + 4)
                val ry = listY + row * (cellH + 3)
                val isSelected = rf.path in selectedRegions
                val bg = if (isSelected) 0xFF_1A3A23.toInt() else 0xFF_0D1117.toInt()
                val border = if (isSelected) GitMainScreen.COL_TEXT_GREEN else GitMainScreen.COL_BORDER
                ctx.fill(rx, ry, rx + cellW, ry + cellH, bg)
                screen.drawBorder(ctx, rx, ry, cellW, cellH, border)
                val label = truncate(rf.label, cellW - 8)
                ctx.drawText(tr, label, rx + 4, ry + 4, if (isSelected) GitMainScreen.COL_TEXT_GREEN else GitMainScreen.COL_TEXT_SECONDARY, false)
            }
            ctx.disableScissor()
        }

        // Status message
        if (statusMsg.isNotEmpty()) {
            val color = if (statusMsg.startsWith("✓")) GitMainScreen.COL_TEXT_GREEN else GitMainScreen.COL_TEXT_SECONDARY
            drawLabel(ctx, statusMsg, cx, tabY + tabH - GitMainScreen.PANEL_PADDING - 28, color)
        }

        restoreButton.visible = selectedCommitIndex >= 0 && selectedRegions.isNotEmpty()
    }

    override fun mouseClicked(mouseX: Double, mouseY: Double, button: Int): Boolean {
        val cx = tabX + GitMainScreen.PANEL_PADDING
        val cy = tabY + GitMainScreen.PANEL_PADDING + 14
        val itemH = 22
        val visCount = contentH / itemH

        // Commit list click
        if (mouseX >= cx && mouseX < cx + commitListW && mouseY >= cy && mouseY < cy + contentH) {
            val startIdx = commitScrollOffset.coerceIn(0, (commits.size - visCount).coerceAtLeast(0))
            val clicked = ((mouseY - cy) / itemH).toInt() + startIdx
            if (clicked in commits.indices) {
                selectedCommitIndex = clicked
                return true
            }
        }

        // Region cell click
        if (selectedCommitIndex >= 0) {
            val cellW = 120; val cellH = 16
            val cols = (regionGridW / (cellW + 4)).coerceAtLeast(1)
            regionFiles.forEachIndexed { i, rf ->
                val col = i % cols; val row = i / cols
                val rx = regionGridX + col * (cellW + 4)
                val ry = cy + row * (cellH + 3)
                if (mouseX >= rx && mouseX < rx + cellW && mouseY >= ry && mouseY < ry + cellH) {
                    if (rf.path in selectedRegions) selectedRegions.remove(rf.path)
                    else selectedRegions.add(rf.path)
                    return true
                }
            }
        }
        return false
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, hAmt: Double, vAmt: Double): Boolean {
        commitScrollOffset = (commitScrollOffset - vAmt.toInt()).coerceIn(0, (commits.size - 1).coerceAtLeast(0))
        return true
    }

    private fun truncate(text: String, maxPx: Int): String {
        if (tr.getWidth(text) <= maxPx) return text
        var s = text
        while (s.isNotEmpty() && tr.getWidth("$s...") > maxPx) s = s.dropLast(1)
        return "$s..."
    }
}

