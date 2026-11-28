package com.farouk.sys

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.example.R
import com.farouk.sys.core.model.BackupModuleType
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class Backup6RobolectricTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun `app_name and all six module cards render on home screen`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals("Backup6", context.getString(R.string.app_name))

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("home_backup_button").assertIsDisplayed()
        composeRule.onNodeWithTag("home_restore_button").assertIsDisplayed()

        for (moduleType in BackupModuleType.entries) {
            val tag = "module_card_${moduleType.id}"
            composeRule.onNodeWithTag("home_grid").performScrollToNode(hasTestTag(tag))
            composeRule.waitForIdle()
            composeRule.onNodeWithTag(tag).assertIsDisplayed()
        }
    }
}
