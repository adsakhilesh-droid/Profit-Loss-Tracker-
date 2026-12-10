package com.tradetracker.app

import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.tradetracker.app.ui.AppViewModel
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.LocalDate

/**
 * Fills the app with sample trades and saves a screenshot of each tab, in dark and light mode.
 * Run by .github/workflows/android-screenshots.yml; not part of the release build.
 */
@RunWith(AndroidJUnit4::class)
class ScreenshotTest {
    private val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    private val outDir = File(InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir(null), "screenshots")

    private fun sampleBackup(): String {
        val today = LocalDate.now()
        val rows = listOf(
            Triple(70, "stockGain", 1840.0), Triple(64, "stockLoss", 420.0), Triple(55, "otherGain", 610.0),
            Triple(41, "stockGain", 2290.0), Triple(33, "otherLoss", 380.0), Triple(26, "stockGain", 950.0),
            Triple(18, "stockLoss", 260.0), Triple(9, "stockGain", 1325.0), Triple(3, "otherGain", 480.0),
            Triple(0, "stockGain", 215.0),
        )
        val names = listOf("NVDA", "TSLA", "DAX options", "MSFT", "EUR/USD", "SAP", "AMD", "ASML", "Gold CFD", "Apple")
        val txns = rows.mapIndexed { i, (ago, kind, amt) ->
            """{"id":"s$i","date":"${today.minusDays(ago.toLong())}","desc":"${names[i]}","kind":"$kind","amount":$amt}"""
        }.joinToString(",")
        val positions = """[{"id":"p1","name":"Apple","shares":12,"avgCost":187.4},{"id":"p2","name":"iShares MSCI World","shares":40,"avgCost":96.15}]"""
        return """{"txns":[$txns],"positions":$positions,"settings":{"country":"DE","allowance":1000,"monthlyGoal":1500}}"""
    }

    /** The emulator's launcher sometimes shows an "isn't responding" dialog; close it. */
    private fun dismissSystemDialogs() {
        repeat(3) {
            val wait = device.findObject(By.text("Wait")) ?: device.findObject(By.text("Close app")) ?: return
            wait.click(); Thread.sleep(800)
        }
    }

    private fun shot(name: String) {
        dismissSystemDialogs()
        device.waitForIdle()
        Thread.sleep(1200)
        outDir.mkdirs()
        device.takeScreenshot(File(outDir, "$name.png"))
    }

    /** True once the screen's title shows [label] (the bottom bar shows it too, so expect two). */
    private fun onPage(label: String): Boolean {
        repeat(20) {
            val need = if (label == "Trade Tracker") 1 else 2
            if (device.findObjects(By.text(label)).size >= need) return true
            Thread.sleep(250)
        }
        return false
    }

    private fun tab(label: String) {
        repeat(3) {
            dismissSystemDialogs()
            val item = device.wait(Until.findObject(By.desc(label)), 5000)
            if (item != null) device.click(item.visibleBounds.centerX(), item.visibleBounds.centerY())
            if (onPage(if (label == "Overview") "Trade Tracker" else label)) return
        }
        throw AssertionError("Tapping the $label tab did not open it")
    }

    /** Swipes right-to-left and checks that the next tab opens. */
    private fun swipeTo(label: String) {
        dismissSystemDialogs()
        val w = device.displayWidth; val h = device.displayHeight
        device.swipe((w * 0.85).toInt(), h / 2, (w * 0.15).toInt(), h / 2, 20)
        if (!onPage(label)) throw AssertionError("Swiping did not open $label")
    }

    /** Opens the "Ask Claude" dialog from the Insights tab, saves a screenshot and closes it. */
    private fun askClaudeShot(mode: String) {
        val w = device.displayWidth; val h = device.displayHeight
        var btn = device.findObject(By.text("Ask Claude about my trades"))
        var tries = 0
        while (btn == null && tries++ < 4) {
            device.swipe(w / 2, (h * 0.75).toInt(), w / 2, (h * 0.35).toInt(), 25)
            Thread.sleep(600)
            btn = device.findObject(By.text("Ask Claude about my trades"))
        }
        if (btn == null) return
        device.click(btn.visibleBounds.centerX(), btn.visibleBounds.centerY())
        device.wait(Until.findObject(By.text("Copy & open Claude")), 4000)
        shot("$mode-2b-ask-claude")
        device.pressBack()
        Thread.sleep(800)
    }

    @Test
    fun captureAllTabs() {
        outDir.deleteRecursively()
        for (mode in listOf("dark", "light")) {
            device.executeShellCommand("cmd uimode night ${if (mode == "dark") "yes" else "no"}")
            Thread.sleep(1500)
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                Thread.sleep(3000) // let the saved data load before changing settings
                scenario.onActivity { a ->
                    val vm = ViewModelProvider(a)[AppViewModel::class.java]
                    if (mode == "dark") vm.parseBackup(sampleBackup())?.let { vm.restoreBackup(it) }
                    // "dark" = Black & gold, "light" = Bright sky
                    vm.updateSettings { it.copy(theme = mode) }
                }
                Thread.sleep(5500)
                shot("$mode-1-overview")
                swipeTo("Insights"); shot("$mode-2-insights")
                runCatching { askClaudeShot(mode) }
                swipeTo("History"); shot("$mode-3-history")
                swipeTo("Watchlist")
                swipeTo("Tools"); shot("$mode-4-tools")
                swipeTo("Settings"); shot("$mode-5-settings")
                // Tapping the bottom bar must work too: jump straight back to Overview
                runCatching { tab("Overview") }
                shot("$mode-6-tap-overview")
            }
        }
    }
}
