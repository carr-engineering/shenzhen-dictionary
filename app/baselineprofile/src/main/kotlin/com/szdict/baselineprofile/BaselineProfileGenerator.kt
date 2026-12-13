package com.szdict.baselineprofile

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * PERF-010: the journeys the baseline profile covers — launch to the Word of the Day, a search,
 * opening entries and moving through their tabs, and the HSK grid. Screens are reached through the
 * app's own intents and links, so the journeys do not depend on where things sit on screen.
 */
@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {
    @get:Rule
    val rule = BaselineProfileRule()

    private val device: UiDevice = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())

    @Test
    fun generate() = rule.collect(packageName = PACKAGE, includeInStartupProfile = true) {
        pressHome()
        startActivityAndWait()
        journey()
    }

    /**
     * The same journey without the profile rule, for devices whose broadcast queue never delivers
     * the rule's "save profile" request (seen on HyperOS after many installs). Run it with
     * `-e class ...#journeyOnly`, wait for ART to save the profile, then read it with
     * `pm dump-profiles --dump-classes-and-methods engineering.carr.szdict`.
     */
    @Test
    fun journeyOnly() {
        device.executeShellCommand("am start -W -n $PACKAGE/$ACTIVITY")
        journey()
    }

    private fun journey() {
        device.wait(Until.hasObject(By.textContains("Word of the Day")), 20_000)
        device.waitForIdle()

        // Search: set a query through accessibility (some systems block injected input, even to tests).
        device.findObject(By.clazz("android.widget.EditText"))?.let { field ->
            field.text = "ni hao"
            device.waitForIdle()
            Thread.sleep(1_500)
            scrollForward()
        }

        // Entries: random ones, each scrolled and its other tabs visited.
        repeat(6) {
            device.executeShellCommand("am start -a $PACKAGE_ACTIONS.RANDOM_WORD -n $PACKAGE/$ACTIVITY")
            device.waitForIdle()
            Thread.sleep(1_200)
            scrollForward()
            for (tab in listOf("STROKES", "WORDS", "DICT")) {
                clickText(tab)
                device.waitForIdle()
                Thread.sleep(400)
            }
        }

        // The HSK grid, scrolled through a few screens.
        device.executeShellCommand("am start -a android.intent.action.VIEW -d https://szdict.com/zh/hsk -n $PACKAGE/$ACTIVITY")
        device.waitForIdle()
        Thread.sleep(2_000)
        repeat(3) {
            scrollForward()
            device.waitForIdle()
        }
    }

    private fun nodes(): List<AccessibilityNodeInfo> {
        val root = InstrumentationRegistry.getInstrumentation().uiAutomation.rootInActiveWindow ?: return emptyList()
        val out = ArrayList<AccessibilityNodeInfo>()
        fun walk(n: AccessibilityNodeInfo) {
            out.add(n)
            for (i in 0 until n.childCount) n.getChild(i)?.let(::walk)
        }
        walk(root)
        return out
    }

    /** Clicks the first clickable node showing [text], or its nearest clickable ancestor. */
    private fun clickText(text: String) {
        var node = nodes().firstOrNull { it.text?.toString() == text } ?: return
        while (!node.isClickable) node = node.parent ?: return
        node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
    }

    /** Scrolls the largest scrollable container forward by one page. */
    private fun scrollForward() {
        val rect = Rect()
        nodes().filter { it.isScrollable }
            .maxByOrNull { it.getBoundsInScreen(rect); rect.width() * rect.height() }
            ?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
    }

    private companion object {
        const val PACKAGE = "engineering.carr.szdict"
        const val PACKAGE_ACTIONS = "com.szdict.app.action"
        const val ACTIVITY = "com.szdict.app.MainActivity"
    }
}
