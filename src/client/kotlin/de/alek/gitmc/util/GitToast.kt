package de.alek.gitmc.util

import net.minecraft.ChatFormatting
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.components.toasts.SystemToast
import net.minecraft.network.chat.Component

/**
 * Thin wrapper around [SystemToast] for GitMC notifications.
 *
 * Toasts appear in the top-right corner — the same style as world-backup or
 * resource-pack messages. They auto-dismiss after ~5 s and never clutter chat.
 *
 * Design rules:
 *  - Fast operations (commit, init, stash, branch, tag): Toast only
 *  - Slow operations (push, pull, restore-region): Boss bar → Toast on finish
 *  - Branch switch: Boss bar during reload → Toast after world loads
 *  - Auto-commit: info() Toast (subtle, non-blocking)
 *  - Errors: error() Toast + detailed message still goes to chat
 *
 * All public methods dispatch to the MC main thread automatically.
 */
object GitToast {

    // Reuse WORLD_BACKUP id so toasts replace each other instead of stacking.
    private val ID = SystemToast.SystemToastId.WORLD_BACKUP

    // ── Public API ────────────────────────────────────────────────────────────

    /** ✔ Green — operation completed successfully. */
    fun success(title: String, subtitle: String? = null) = show(
        prefix    = "\u2714 ",   // ✔
        titleFmt  = ChatFormatting.GREEN,
        title     = title,
        subtitle  = subtitle
    )

    /** ✘ Red — operation failed. */
    fun error(title: String, subtitle: String? = null) = show(
        prefix    = "\u2718 ",   // ✘
        titleFmt  = ChatFormatting.RED,
        title     = title,
        subtitle  = subtitle
    )

    /** ◆ Aqua — background / informational, no user action needed. */
    fun info(title: String, subtitle: String? = null) = show(
        prefix    = "\u25c6 ",   // ◆
        titleFmt  = ChatFormatting.AQUA,
        title     = title,
        subtitle  = subtitle
    )

    // ── Internal ──────────────────────────────────────────────────────────────

    private fun show(prefix: String, titleFmt: ChatFormatting, title: String, subtitle: String?) {
        McCoroutines.runOnMainThread {
            val mc = Minecraft.getInstance()
            val titleComp = Component.literal(prefix).withStyle(titleFmt)
                .append(Component.literal(title).withStyle(ChatFormatting.WHITE))
            val subComp = subtitle?.let {
                Component.literal(it).withStyle(ChatFormatting.GRAY)
            }
            SystemToast.addOrUpdate(mc.toastManager, ID, titleComp, subComp)
        }
    }
}
