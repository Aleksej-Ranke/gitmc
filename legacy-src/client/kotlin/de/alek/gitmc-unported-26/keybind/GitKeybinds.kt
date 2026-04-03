package de.alek.gitmc.keybind

import de.alek.gitmc.screen.GitMainScreen
import de.alek.gitmc.util.WorldHelper
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper
import net.minecraft.client.option.KeyBinding
import net.minecraft.client.util.InputUtil
import org.lwjgl.glfw.GLFW

object GitKeybinds {
    private lateinit var openGuiKey: KeyBinding

    fun register() {
        openGuiKey = KeyBindingHelper.registerKeyBinding(
            KeyBinding(
                "key.gitmc.open_gui",       // translation key
                InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_G,            // default: G
                "category.gitmc"            // keybinding category
            )
        )

        ClientTickEvents.END_CLIENT_TICK.register { client ->
            while (openGuiKey.wasPressed()) {
                if (WorldHelper.isInSingleplayerWorld()) {
                    client.setScreen(GitMainScreen())
                }
            }
        }
    }
}
