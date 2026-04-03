package de.alek.gitmc.screen.widget

import de.alek.gitmc.screen.GitMainScreen
import net.minecraft.client.MinecraftClient
import net.minecraft.client.gui.DrawContext
import net.minecraft.client.gui.widget.ClickableWidget
import net.minecraft.client.sound.SoundManager
import net.minecraft.sound.SoundEvents
import net.minecraft.text.Text

class GitToggle(
    x: Int, y: Int,
    private val label: String,
    initialValue: Boolean = false
) : ClickableWidget(x, y, 200, 14, Text.literal(label)) {

    var value: Boolean = initialValue

    private val toggleW = 28
    private val toggleH = 12

    override fun renderWidget(context: DrawContext, mouseX: Int, mouseY: Int, delta: Float) {
        val tr = MinecraftClient.getInstance().textRenderer
        val ty = y + (height - 8) / 2

        // Toggle track
        val trackColor = if (value) GitMainScreen.COL_TAB_ACTIVE else GitMainScreen.COL_BUTTON
        val trackBorder = if (value) GitMainScreen.COL_TEXT_GREEN else GitMainScreen.COL_BORDER
        context.fill(x, y + 1, x + toggleW, y + toggleH + 1, trackColor)
        context.fill(x, y + 1, x + toggleW, y + 2, trackBorder)
        context.fill(x, y + toggleH, x + toggleW, y + toggleH + 1, trackBorder)
        context.fill(x, y + 1, x + 1, y + toggleH + 1, trackBorder)
        context.fill(x + toggleW - 1, y + 1, x + toggleW, y + toggleH + 1, trackBorder)

        // Toggle knob
        val knobX = if (value) x + toggleW - 8 else x + 2
        context.fill(knobX, y + 2, knobX + 8, y + toggleH, GitMainScreen.COL_TEXT_PRIMARY)

        // Label
        context.drawText(tr, label, x + toggleW + 6, ty, GitMainScreen.COL_TEXT_PRIMARY, false)
    }

    override fun onPress() { value = !value }

    override fun playDownSound(soundManager: SoundManager) {
        soundManager.play(net.minecraft.client.sound.PositionedSoundInstance.master(SoundEvents.UI_BUTTON_CLICK, 1.0f))
    }

    override fun getNarrationMessage() = Text.literal("$label: ${if (value) "on" else "off"}")
}
