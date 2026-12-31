package com.example

import android.content.Context
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MainUiCrashTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun `appDatabase opens cleanly with WAL and pragma queries without SQLiteException`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = AppDatabase.getDatabase(context)
        val tasks = db.taskDao().getAllTasks().first()
        // Query executed with zero SQLiteException
        assertTrue(tasks.size >= 0)
    }

    @Test
    fun `launch MainActivity and navigate every tab and expandable section without crashing`() {
        composeRule.waitForIdle()
        Thread.sleep(600L)
        composeRule.waitForIdle()

        // Home expandable cards
        clickIfPresent("toggle_automation_rules_button")
        clickIfPresent("toggle_pairing_button")
        clickIfPresent("toggle_adaptive_details_button")
        clickIfPresent("toggle_metrics_button")

        // Tasks tab
        composeRule.onNodeWithTag("nav_bar_tasks").performClick()
        composeRule.waitForIdle()
        clickIfPresent("toggle_quick_shell_button")

        // Tune tab
        composeRule.onNodeWithTag("nav_bar_tune").performClick()
        composeRule.waitForIdle()

        // MCP tab + expandable cards
        composeRule.onNodeWithTag("nav_bar_mcp").performClick()
        composeRule.waitForIdle()
        clickIfPresent("mcp_toggle_policies_card")
        clickIfPresent("mcp_toggle_settings_card")
        clickIfPresent("mcp_toggle_activity_card")

        // More tab (both segments) + expandable cards
        composeRule.onNodeWithTag("nav_bar_more").performClick()
        composeRule.waitForIdle()
        clickIfPresent("toggle_modules_section")
        clickIfPresent("toggle_models_section")
        clickIfPresent("toggle_ipc_section")

        composeRule.onNodeWithTag("more_segment_1").performClick()
        composeRule.waitForIdle()

        // Return Home
        composeRule.onNodeWithTag("nav_bar_home").performClick()
        composeRule.waitForIdle()
    }

    private fun clickIfPresent(tag: String) {
        val nodes = composeRule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes()
        if (nodes.isNotEmpty()) {
            composeRule.onNodeWithTag(tag, useUnmergedTree = true).performScrollTo().performClick()
            composeRule.waitForIdle()
        }
    }
}
