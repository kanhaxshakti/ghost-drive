package com.ghostsensei.drive.ui

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Diagnostic control, not a replacement for the production metadata acceptance tests. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w320dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MetadataFieldDiagnosticTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    @Test fun plainOutlinedFieldInDialogSettlesWithoutFormEffectsOrScroll() {
        rule.setContent { MaterialTheme(colorScheme = darkColorScheme()) {
            var name by remember { mutableStateOf("Neutral video.mp4") }
            AlertDialog(onDismissRequest = {}, title = { Text("Edit") }, text = {
                Column {
                    OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("diagnostic_name"))
                }
            }, confirmButton = { TextButton(onClick = {}) { Text("Save") } })
        } }
        rule.onNodeWithTag("diagnostic_name").assertIsDisplayed()
    }
}
