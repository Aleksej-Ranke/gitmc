package de.alek.gitmc.screen.tab

import de.alek.gitmc.screen.GitMainScreen
import net.minecraft.client.MinecraftClient
import net.minecraft.client.gui.DrawContext
import net.minecraft.client.gui.widget.Widget

abstract class BaseTab(protected val screen: GitMainScreen) {
    abstract val label: String

    protected var tabX = 0
    protected var tabY = 0
    protected var tabW = 0
    protected var tabH = 0

    protected val client: MinecraftClient get() = MinecraftClient.getInstance()
    protected val tr get() = client.textRenderer

    private val _widgets = mutableListOf<Widget>()

    fun init(x: Int, y: Int, w: Int, h: Int) {
        tabX = x; tabY = y; tabW = w; tabH = h
        _widgets.clear()
        onInit()
    }

    fun widgets(): List<Widget> = _widgets

    protected fun <T : Widget> addWidget(widget: T): T {
        _widgets.add(widget)
        return widget
    }

    // Lifecycle
    open fun onInit() {}
    open fun onActivated() {}

    // Rendering
    abstract fun render(ctx: DrawContext, mouseX: Int, mouseY: Int, delta: Float)

    // Input passthrough
    open fun mouseClicked(mouseX: Double, mouseY: Double, button: Int): Boolean = false
    open fun mouseScrolled(mouseX: Double, mouseY: Double, hAmt: Double, vAmt: Double): Boolean = false
    open fun keyPressed(keyCode: Int, scanCode: Int, modifiers: Int): Boolean = false

    // ─── Shared drawing helpers ────────────────────────────────────────────

    protected fun drawSectionHeader(ctx: DrawContext, text: String, x: Int, y: Int) {
        ctx.drawText(tr, text, x, y, GitMainScreen.COL_TEXT_SECONDARY, false)
        ctx.fill(x, y + 10, x + tr.getWidth(text) + 40, y + 11, GitMainScreen.COL_BORDER)
    }

    protected fun drawLabel(ctx: DrawContext, text: String, x: Int, y: Int, color: Int = GitMainScreen.COL_TEXT_SECONDARY) {
        ctx.drawText(tr, text, x, y, color, false)
    }

    protected fun drawValue(ctx: DrawContext, text: String, x: Int, y: Int, color: Int = GitMainScreen.COL_TEXT_PRIMARY) {
        ctx.drawText(tr, text, x, y, color, false)
    }

    protected fun drawBadge(ctx: DrawContext, text: String, x: Int, y: Int, bgColor: Int, textColor: Int) {
        val w = tr.getWidth(text) + 6
        ctx.fill(x, y - 1, x + w, y + 9, bgColor)
        ctx.drawText(tr, text, x + 3, y, textColor, false)
    }

    protected fun drawScrollableList(
        ctx: DrawContext,
        items: List<String>,
        x: Int, y: Int, w: Int, h: Int,
        scrollOffset: Int,
        itemHeight: Int = 12,
        itemColor: Int = GitMainScreen.COL_TEXT_PRIMARY,
        selectedIndex: Int = -1
    ) {
        val visibleCount = h / itemHeight
        val startIdx = scrollOffset.coerceIn(0, (items.size - visibleCount).coerceAtLeast(0))

        ctx.enableScissor(x, y, x + w, y + h)
        items.drop(startIdx).take(visibleCount + 1).forEachIndexed { i, item ->
            val iy = y + i * itemHeight
            if (i + startIdx == selectedIndex) {
                ctx.fill(x, iy - 1, x + w, iy + itemHeight - 1, 0xFF_21262D.toInt())
            }
            ctx.drawText(tr, item, x + 3, iy, itemColor, false)
        }
        ctx.disableScissor()

        // Scrollbar
        if (items.size > visibleCount) {
            val barX = x + w - 3
            val barH = (h * visibleCount.toFloat() / items.size).toInt().coerceAtLeast(10)
            val barY = y + (h - barH) * startIdx / (items.size - visibleCount)
            ctx.fill(barX, y, barX + 2, y + h, GitMainScreen.COL_BORDER)
            ctx.fill(barX, barY, barX + 2, barY + barH, GitMainScreen.COL_SCROLLBAR)
        }
    }
}
