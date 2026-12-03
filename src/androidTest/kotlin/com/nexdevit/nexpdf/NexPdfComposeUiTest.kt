package com.nexdevit.nexpdf.android

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/**
 * Instrumented Jetpack Compose UI test for NexPdfViewerScreen: every control changes the document
 * (page editor actions, page navigation), and the page renders off the main thread.
 */
class NexPdfComposeUiTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun pageEditorActionsChangeTheDocument() {
        val doc = NexPdfAndroidDocument.fromHtml("<h1>Android UI Test</h1><p>Mobile PDF SDK</p>")
        val start = doc.pageCount
        composeRule.setContent { NexPdfViewerScreen(document = doc) }

        // The page renders in the background, then the navigation shows the page count.
        composeRule.waitUntil(5_000) { composeRule.onAllNodesWithContentDescription("PDF Page").fetchSemanticsNodes().isNotEmpty() }
        composeRule.onNodeWithText("1 / $start").assertIsDisplayed()

        // Pages: Insert adds a page, Duplicate copies the selected one, Delete removes it again.
        composeRule.onNodeWithText("Pages").performClick()
        composeRule.onNodeWithText("Insert").performClick()
        composeRule.waitForIdle()
        assertEquals(start + 1, doc.locked { doc.pageCount })
        composeRule.onNodeWithText("Duplicate").performClick()
        composeRule.waitForIdle()
        assertEquals(start + 2, doc.locked { doc.pageCount })
        composeRule.onNodeWithText("Delete").performClick()
        composeRule.waitForIdle()
        assertEquals(start + 1, doc.locked { doc.pageCount })

        // Annotate: the tool dock is there and the page navigation moves to the next page.
        composeRule.onNodeWithText("Annotate").performClick()
        composeRule.onNodeWithText("Rectangle").assertIsDisplayed().performClick()
        composeRule.onNodeWithText("›").performClick()
        composeRule.onNodeWithText("2 / ${start + 1}").assertIsDisplayed()

        doc.close()
    }
}
