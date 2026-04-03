package de.alek.gitmc.screen.widget

import de.alek.gitmc.screen.GitMainScreen
import net.minecraft.client.MinecraftClient
import net.minecraft.client.gui.DrawContext
import net.minecraft.client.gui.widget.ClickableWidget
import net.minecraft.client.gui.widget.Widget
import net.minecraft.client.sound.SoundManager
import net.minecraft.sound.SoundEvents
import net.minecraft.text.Text

class GitButton(
    x: Int, y: Int, w: Int, h: Int,
    private val text: String,
    private val onClick: () -> Unit
) : ClickableWidget(x, y, w, h, Text.literal(text)) {

    var isHighlighted = false
    var isPrimary = false

    override fun renderWidget(context: DrawContext, mouseX: Int, mouseY: Int, delta: Float) {
        val hovered = isMouseOver(mouseX.toDouble(), mouseY.toDouble())
        val bg = when {
            isPrimary || isHighlighted -> if (hovered) 0xFF_2EA043.toInt() else GitMainScreen.COL_BUTTON_PRIMARY
            hovered -> 0xFF_30363D.toInt()
            else -> GitMainScreen.COL_BUTTON
        }
        val border = if (isPrimary || isHighlighted) GitMainScreen.COL_TEXT_GREEN else GitMainScreen.COL_BORDER

        context.fill(x, y, x + width, y + height, bg)
        // border
        context.fill(x, y, x + width, y + 1, border)
        context.fill(x, y + height - 1, x + width, y + height, border)
        context.fill(x, y, x + 1, y + height, border)
        context.fill(x + width - 1, y, x + width, y + height, border)

        val tr = MinecraftClient.getInstance().textRenderer
        val tw = tr.getWidth(text)
        val tx = x + (width - tw) / 2
        val ty = y + (height - 8) / 2
        val textColor = if (active) GitMainScreen.COL_TEXT_PRIMARY else GitMainScreen.COL_TEXT_SECONDARY
        context.drawText(tr, text, tx, ty, textColor, false)
    }

    override fun onPress() = onClick()

    override fun playDownSound(soundManager: SoundManager) {
        soundManager.play(net.minecraft.client.sound.PositionedSoundInstance.master(SoundEvents.UI_BUTTON_CLICK, 1.0f))
    }

    override fun getNarrationMessage() = Text.literal(text)
}
