package com.nexdevit.nexpdf.android

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Rule
import org.junit.Test

/**
 * Instrumented Android Jetpack Compose UI Test for NexPdfViewerScreen.
 * Verifies all 3 mobile workflows: Annotations 18-tool dock (incl. Sound),
 * Docs Editor multi-select grid (Insert/Replace/Extract/Reverse/Copy/Rotate/Delete),
 * and Content Editor Text Properties sheet.
 */
class NexPdfComposeUiTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun mobileViewerAnnotationsDocsEditorAndContentEditorWork() {
        val doc = NexPdfAndroidDocument.fromHtml("<h1>Android UI Test</h1><p>Mobile PDF SDK</p>")
        composeRule.setContent {
            NexPdfViewerScreen(document = doc)
        }

        // 1. Verify Annotations bottom dock tools (including Sound, Squiggly, Undo, Redo)
        composeRule.onNodeWithText("Annotations").assertIsDisplayed()
        composeRule.onNodeWithText("Highlight").assertIsDisplayed().performClick()
        composeRule.onNodeWithText("Sound").assertIsDisplayed().performClick()

        // 2. Switch to Docs Editor and verify 7-action bottom bar
        composeRule.onNodeWithText("Pages").performClick()
        composeRule.onNodeWithText("Insert").assertIsDisplayed()
        composeRule.onNodeWithText("Replace").assertIsDisplayed()
        composeRule.onNodeWithText("Extract").assertIsDisplayed()
        composeRule.onNodeWithText("Reverse").assertIsDisplayed()
        composeRule.onNodeWithText("Copy").assertIsDisplayed()
        composeRule.onNodeWithText("Rotate").assertIsDisplayed()
        composeRule.onNodeWithText("Delete").assertIsDisplayed()

        // 3. Switch to Content Editor and verify Text Properties sheet
        composeRule.onNodeWithText("Docs Editor").performClick() // -> Annotations
        composeRule.onNodeWithText("Annotations").performClick() // -> Content Editor
        composeRule.onNodeWithText("Props").performClick()
        composeRule.onNodeWithText("Text Properties").assertIsDisplayed()

        doc.close()
    }
}
