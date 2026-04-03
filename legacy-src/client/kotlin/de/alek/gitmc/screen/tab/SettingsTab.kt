package de.alek.gitmc.screen.tab

import de.alek.gitmc.config.AutoCommitScheduler
import de.alek.gitmc.config.ConfigManager
import de.alek.gitmc.config.GitMcConfig
import de.alek.gitmc.screen.GitMainScreen
import de.alek.gitmc.screen.widget.GitButton
import de.alek.gitmc.screen.widget.GitToggle
import net.minecraft.client.gui.DrawContext

class SettingsTab(screen: GitMainScreen) : BaseTab(screen) {
    override val label = "Settings"

    private lateinit var autoCommitToggle: GitToggle
    private lateinit var onSleepToggle: GitToggle
    private lateinit var onExitToggle: GitToggle
    private lateinit var intervalButtons: List<GitButton>
    private lateinit var saveButton: GitButton

    private val intervals = listOf(15, 30, 60, 120, 240)
    private var selectedInterval = 60
    private var statusMsg = ""

    override fun onInit() {
        val cfg = ConfigManager.config
        selectedInterval = cfg.autoCommitIntervalMinutes
        val cx = tabX + GitMainScreen.PANEL_PADDING
        var y = tabY + GitMainScreen.PANEL_PADDING + 24

        autoCommitToggle = addWidget(GitToggle(cx, y, "Enable Auto-Commit", cfg.autoCommitEnabled))
        y += 22
        onSleepToggle = addWidget(GitToggle(cx, y, "Commit on Sleep", cfg.autoCommitOnSleep))
        y += 22
        onExitToggle = addWidget(GitToggle(cx, y, "Commit on World Exit", cfg.autoCommitOnWorldExit))
        y += 30

        // Interval buttons
        var bx = cx
        intervalButtons = intervals.map { mins ->
            val label = if (mins < 60) "${mins}m" else "${mins / 60}h"
            val btn = addWidget(GitButton(bx, y, 36, 14, label) {
                selectedInterval = mins
                updateIntervalButtonStyles()
            })
            bx += 40
            btn
        }
        y += 26

        saveButton = addWidget(GitButton(cx, y, 70, 16, "Save") { doSave() })
    }

    override fun onActivated() {
        val cfg = ConfigManager.config
        autoCommitToggle.value = cfg.autoCommitEnabled
        onSleepToggle.value = cfg.autoCommitOnSleep
        onExitToggle.value = cfg.autoCommitOnWorldExit
        selectedInterval = cfg.autoCommitIntervalMinutes
        updateIntervalButtonStyles()
    }

    private fun updateIntervalButtonStyles() {
        intervalButtons.forEachIndexed { i, btn ->
            btn.isHighlighted = intervals[i] == selectedInterval
        }
    }

    private fun doSave() {
        ConfigManager.update {
            copy(
                autoCommitEnabled = autoCommitToggle.value,
                autoCommitOnSleep = onSleepToggle.value,
                autoCommitOnWorldExit = onExitToggle.value,
                autoCommitIntervalMinutes = selectedInterval,
                autoCommitMode = when {
                    !autoCommitToggle.value -> GitMcConfig.AutoCommitMode.MANUAL
                    onSleepToggle.value && onExitToggle.value -> GitMcConfig.AutoCommitMode.INTERVAL_AND_EVENTS
                    onSleepToggle.value -> GitMcConfig.AutoCommitMode.ON_SLEEP
                    onExitToggle.value -> GitMcConfig.AutoCommitMode.ON_EXIT
                    else -> GitMcConfig.AutoCommitMode.INTERVAL
                }
            )
        }
        // Restart scheduler with new settings
        AutoCommitScheduler.stop()
        if (ConfigManager.config.autoCommitEnabled) AutoCommitScheduler.start()
        statusMsg = "✓ Settings saved"
    }

    override fun render(ctx: DrawContext, mouseX: Int, mouseY: Int, delta: Float) {
        val cx = tabX + GitMainScreen.PANEL_PADDING
        var y = tabY + GitMainScreen.PANEL_PADDING

        drawSectionHeader(ctx, "Auto-Commit", cx, y)
        y += 24 + 22 + 22 // header + 2 toggles drawn by widgets

        y += 22
        drawLabel(ctx, "Interval", cx, y + 6)
        y += 22

        // Interval label above buttons (already drawn, skip)
        y += 14

        drawLabel(ctx, "(minutes/hours between automatic commits)", cx, y + 14, GitMainScreen.COL_TEXT_SECONDARY)

        if (statusMsg.isNotEmpty()) {
            drawLabel(ctx, statusMsg, cx, tabY + tabH - GitMainScreen.PANEL_PADDING - 14, GitMainScreen.COL_TEXT_GREEN)
        }
    }
}
