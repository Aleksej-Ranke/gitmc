package de.alek.gitmc.screen

import de.alek.gitmc.screen.tab.*
import net.minecraft.client.gui.DrawContext
import net.minecraft.client.gui.screen.Screen
import net.minecraft.text.Text

/**
 * Main GitMC screen — a floating panel with a tab bar.
 * Opens via G keybind or /git command.
 *
 * Layout:
 *  ┌─────────────────────────────────────────────┐
 *  │  GitMC  [Dashboard][Log][Branches][Remote][Settings] │
 *  ├─────────────────────────────────────────────┤
 *  │                                             │
 *  │            (active tab content)             │
 *  │                                             │
 *  └─────────────────────────────────────────────┘
 */
class GitMainScreen : Screen(Text.translatable("screen.gitmc.title")) {

    // Panel dimensions (computed in init)
    private var panelX = 0
    private var panelY = 0
    private var panelW = 0
    private var panelH = 0

    private val tabs: List<BaseTab> by lazy {
        listOf(
            DashboardTab(this),
            HistoryTab(this),
            BranchesTab(this),
            RegionTab(this),
            RemoteTab(this),
            SettingsTab(this)
        )
    }
    private var activeTabIndex = 0
    private val activeTab get() = tabs[activeTabIndex]

    companion object {
        // Design tokens
        const val PANEL_PADDING = 10
        const val TAB_BAR_H = 24
        const val HEADER_H = 30

        // Colours (ARGB)
        val COL_BACKGROUND = 0xF0_0D1117.toInt()     // GitHub dark bg
        val COL_PANEL = 0xFF_161B22.toInt()           // Panel bg
        val COL_BORDER = 0xFF_30363D.toInt()          // Border
        val COL_TAB_ACTIVE = 0xFF_238636.toInt()      // GitHub green accent
        val COL_TAB_HOVER = 0xFF_21262D.toInt()       // Tab hover
        val COL_TAB_INACTIVE = 0xFF_161B22.toInt()    // Tab default
        val COL_TEXT_PRIMARY = 0xFF_E6EDF3.toInt()    // Primary text
        val COL_TEXT_SECONDARY = 0xFF_8B949E.toInt()  // Secondary text
        val COL_TEXT_GREEN = 0xFF_3FB950.toInt()      // Success green
        val COL_TEXT_RED = 0xFF_F85149.toInt()        // Error red
        val COL_TEXT_YELLOW = 0xFF_D29922.toInt()     // Warning yellow
        val COL_INPUT_BG = 0xFF_0D1117.toInt()        // Input field bg
        val COL_BUTTON = 0xFF_21262D.toInt()          // Button bg
        val COL_BUTTON_PRIMARY = 0xFF_238636.toInt()  // Primary button
        val COL_SCROLLBAR = 0xFF_30363D.toInt()       // Scrollbar
    }

    override fun init() {
        panelW = (width * 0.72f).toInt().coerceIn(400, 680)
        panelH = (height * 0.78f).toInt().coerceIn(280, 520)
        panelX = (width - panelW) / 2
        panelY = (height - panelH) / 2

        tabs.forEach { it.init(panelX, panelY + HEADER_H + TAB_BAR_H, panelW, panelH - HEADER_H - TAB_BAR_H) }
        tabs.forEach { tab -> tab.widgets().forEach { addDrawableChild(it) } }
        activateTab(activeTabIndex)
    }

    override fun render(context: DrawContext, mouseX: Int, mouseY: Int, delta: Float) {
        // Dim the world behind the screen
        renderBackground(context, mouseX, mouseY, delta)

        drawPanel(context)
        drawHeader(context)
        drawTabBar(context, mouseX, mouseY)
        activeTab.render(context, mouseX, mouseY, delta)

        super.render(context, mouseX, mouseY, delta)
    }

    override fun mouseClicked(mouseX: Double, mouseY: Double, button: Int): Boolean {
        // Tab click detection
        val tabY = panelY + HEADER_H
        if (mouseY >= tabY && mouseY < tabY + TAB_BAR_H) {
            val tabW = panelW / tabs.size
            val clickedTab = ((mouseX - panelX) / tabW).toInt().coerceIn(0, tabs.size - 1)
            if (clickedTab != activeTabIndex) {
                activateTab(clickedTab)
                return true
            }
        }
        return activeTab.mouseClicked(mouseX, mouseY, button) || super.mouseClicked(mouseX, mouseY, button)
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, horizontalAmount: Double, verticalAmount: Double): Boolean {
        return activeTab.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount) ||
                super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount)
    }

    override fun keyPressed(keyCode: Int, scanCode: Int, modifiers: Int): Boolean {
        // Tab switching with number keys 1–6
        if (keyCode in 49..54) { // GLFW: 49 = '1', 54 = '6'
            activateTab(keyCode - 49)
            return true
        }
        return activeTab.keyPressed(keyCode, scanCode, modifiers) || super.keyPressed(keyCode, scanCode, modifiers)
    }

    override fun shouldPause() = false  // World keeps ticking
    override fun shouldCloseOnEsc() = true

    // ─── Drawing ─────────────────────────────────────────────────────────────

    private fun drawPanel(ctx: DrawContext) {
        // Shadow
        ctx.fill(panelX + 4, panelY + 4, panelX + panelW + 4, panelY + panelH + 4, 0x55_000000)
        // Background
        ctx.fill(panelX, panelY, panelX + panelW, panelY + panelH, COL_PANEL)
        // Border
        drawBorder(ctx, panelX, panelY, panelW, panelH, COL_BORDER)
    }

    private fun drawHeader(ctx: DrawContext) {
        // Header bg
        ctx.fill(panelX, panelY, panelX + panelW, panelY + HEADER_H, COL_BACKGROUND)
        // Bottom border of header
        ctx.fill(panelX, panelY + HEADER_H - 1, panelX + panelW, panelY + HEADER_H, COL_BORDER)

        // Git icon (text-based) + title
        val titleX = panelX + PANEL_PADDING
        val titleY = panelY + (HEADER_H - 8) / 2
        ctx.drawText(textRenderer, "⎇  GitMC", titleX, titleY, COL_TEXT_PRIMARY, false)

        // Branch badge on the right
        val branch = de.alek.gitmc.git.GitManager.currentBranch
        val branchText = "  $branch  "
        val branchW = textRenderer.getWidth(branchText)
        val branchX = panelX + panelW - branchW - PANEL_PADDING
        ctx.fill(branchX - 2, titleY - 2, branchX + branchW + 2, titleY + 10, 0xFF_21262D.toInt())
        drawBorder(ctx, branchX - 2, titleY - 2, branchW + 4, 12, COL_BORDER)
        ctx.drawText(textRenderer, branchText, branchX, titleY, COL_TEXT_GREEN, false)
    }

    private fun drawTabBar(ctx: DrawContext, mouseX: Int, mouseY: Int) {
        val tabY = panelY + HEADER_H
        ctx.fill(panelX, tabY, panelX + panelW, tabY + TAB_BAR_H, COL_BACKGROUND)
        // Bottom border
        ctx.fill(panelX, tabY + TAB_BAR_H - 1, panelX + panelW, tabY + TAB_BAR_H, COL_BORDER)

        val tabW = panelW / tabs.size
        tabs.forEachIndexed { i, tab ->
            val tx = panelX + i * tabW
            val isActive = i == activeTabIndex
            val isHovered = mouseX in tx..(tx + tabW) && mouseY in tabY..(tabY + TAB_BAR_H)

            val bg = when {
                isActive -> COL_TAB_ACTIVE
                isHovered -> COL_TAB_HOVER
                else -> COL_BACKGROUND
            }
            ctx.fill(tx, tabY, tx + tabW, tabY + TAB_BAR_H, bg)

            // Active tab bottom accent line
            if (isActive) {
                ctx.fill(tx + 2, tabY + TAB_BAR_H - 2, tx + tabW - 2, tabY + TAB_BAR_H, COL_TEXT_GREEN)
            }

            val label = tab.label
            val labelW = textRenderer.getWidth(label)
            val labelX = tx + (tabW - labelW) / 2
            val labelY = tabY + (TAB_BAR_H - 8) / 2
            val textColor = if (isActive) COL_TEXT_PRIMARY else COL_TEXT_SECONDARY
            ctx.drawText(textRenderer, label, labelX, labelY, textColor, false)
        }
    }

    // ─── Helpers ─────────────────────────────────────────────────────────────

    private fun activateTab(index: Int) {
        if (index !in tabs.indices) return
        // Hide all tab widgets, show only active
        tabs.forEachIndexed { i, tab ->
            tab.widgets().forEach { it.visible = (i == index) }
        }
        activeTabIndex = index
        activeTab.onActivated()
    }

    fun drawBorder(ctx: DrawContext, x: Int, y: Int, w: Int, h: Int, color: Int) {
        ctx.fill(x, y, x + w, y + 1, color)         // top
        ctx.fill(x, y + h - 1, x + w, y + h, color) // bottom
        ctx.fill(x, y, x + 1, y + h, color)          // left
        ctx.fill(x + w - 1, y, x + w, y + h, color)  // right
    }

    fun contentX() = panelX + PANEL_PADDING
    fun contentY() = panelY + HEADER_H + TAB_BAR_H + PANEL_PADDING
    fun contentW() = panelW - PANEL_PADDING * 2
    fun contentH() = panelH - HEADER_H - TAB_BAR_H - PANEL_PADDING * 2
}
