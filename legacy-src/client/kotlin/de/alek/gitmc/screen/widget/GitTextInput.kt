package de.alek.gitmc.screen.widget

import de.alek.gitmc.screen.GitMainScreen
import net.minecraft.client.MinecraftClient
import net.minecraft.client.gui.DrawContext
import net.minecraft.client.gui.widget.ClickableWidget
import net.minecraft.client.gui.widget.Widget
import net.minecraft.text.Text
import org.lwjgl.glfw.GLFW

class GitTextInput(
    x: Int, y: Int, w: Int, h: Int,
    private val placeholder: String
) : ClickableWidget(x, y, w, h, Text.empty()) {

    var text: String = ""
    var isPassword = false
    private var isFocused = false
    private var cursorPos = 0
    private var blinkTick = 0

    override fun renderWidget(context: DrawContext, mouseX: Int, mouseY: Int, delta: Float) {
        val tr = MinecraftClient.getInstance().textRenderer
        val bg = GitMainScreen.COL_INPUT_BG
        val border = if (isFocused) GitMainScreen.COL_TAB_ACTIVE else GitMainScreen.COL_BORDER

        context.fill(x, y, x + width, y + height, bg)
        context.fill(x, y, x + width, y + 1, border)
        context.fill(x, y + height - 1, x + width, y + height, border)
        context.fill(x, y, x + 1, y + height, border)
        context.fill(x + width - 1, y, x + width, y + height, border)

        val ty = y + (height - 8) / 2
        val displayText = if (isPassword && text.isNotEmpty()) "•".repeat(text.length) else text

        if (text.isEmpty() && !isFocused) {
            context.drawText(tr, placeholder, x + 4, ty, 0xFF_484F58.toInt(), false)
        } else {
            context.drawText(tr, displayText, x + 4, ty, GitMainScreen.COL_TEXT_PRIMARY, false)
        }

        // Cursor blink
        if (isFocused) {
            blinkTick++
            if (blinkTick % 20 < 10) {
                val cursorX = x + 4 + tr.getWidth(displayText.take(cursorPos))
                context.fill(cursorX, ty, cursorX + 1, ty + 9, GitMainScreen.COL_TEXT_PRIMARY)
            }
        }
    }

    override fun mouseClicked(mouseX: Double, mouseY: Double, button: Int): Boolean {
        val wasHandled = super.mouseClicked(mouseX, mouseY, button)
        isFocused = isMouseOver(mouseX, mouseY)
        if (isFocused) {
            cursorPos = text.length
        }
        return isFocused || wasHandled
    }

    override fun keyPressed(keyCode: Int, scanCode: Int, modifiers: Int): Boolean {
        if (!isFocused) return false
        when (keyCode) {
            GLFW.GLFW_KEY_BACKSPACE -> {
                if (cursorPos > 0) {
                    text = text.removeRange(cursorPos - 1, cursorPos)
                    cursorPos--
                }
            }
            GLFW.GLFW_KEY_DELETE -> {
                if (cursorPos < text.length) text = text.removeRange(cursorPos, cursorPos + 1)
            }
            GLFW.GLFW_KEY_LEFT -> if (cursorPos > 0) cursorPos--
            GLFW.GLFW_KEY_RIGHT -> if (cursorPos < text.length) cursorPos++
            GLFW.GLFW_KEY_HOME -> cursorPos = 0
            GLFW.GLFW_KEY_END -> cursorPos = text.length
            GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER -> isFocused = false
            GLFW.GLFW_KEY_ESCAPE -> isFocused = false
            else -> return false
        }
        return true
    }

    override fun charTyped(chr: Char, modifiers: Int): Boolean {
        if (!isFocused) return false
        if (chr.code < 32) return false
        text = text.take(cursorPos) + chr + text.drop(cursorPos)
        cursorPos++
        return true
    }

    override fun isFocused() = isFocused
    override fun onPress() { isFocused = true; cursorPos = text.length }
    override fun getNarrationMessage() = Text.literal(text)
}
