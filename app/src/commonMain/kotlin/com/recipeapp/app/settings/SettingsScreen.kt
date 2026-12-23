package com.recipeapp.app.settings

import com.recipeapp.app.ui.fieldColors
import com.recipeapp.app.ui.fieldBackground
import com.recipeapp.app.ui.SecondaryButton
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import com.recipeapp.app.ui.SectionTitle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.recipeapp.app.backup.BackupSection
import com.recipeapp.app.backup.BackupState
import com.recipeapp.app.ui.formatDate
import com.recipeapp.app.ui.ScreenHeader

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(state: SettingsState, backup: BackupState, onBack: (() -> Unit)?) {
    val hasKey by state.hasKey.collectAsState()
    val message by state.message.collectAsState()
    val testResult by state.testResult.collectAsState()
    val testing by state.testing.collectAsState()
    val automatic by state.automatic.collectAsState()
    val until by state.automaticUntil.collectAsState()
    // The key lives only in this field while it is being typed.
    var typed by remember { mutableStateOf("") }

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 640.dp).fillMaxSize().padding(horizontal = 16.dp)) {
            ScreenHeader("Settings", onBack)
            Column(
                Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                SectionTitle("Cloud AI key")
                Text(
                    "A Google Gemini key lets the app read recipes that the built-in rules cannot, such as YouTube videos. " +
                        if (hasKey) "A key is set." else "No key is set.",
                )
                if (state.canEdit) {
                    OutlinedTextField(
                        typed, { typed = it }, label = { Text("Gemini API key") }, singleLine = true,
                        visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth().fieldBackground(),
                        colors = fieldColors(),
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { state.saveKey(typed); typed = "" }, enabled = typed.isNotBlank()) { Text("Save key") }
                        SecondaryButton(onClick = { state.testKey(typed) }, enabled = !testing && (typed.isNotBlank() || hasKey)) { Text("Test key") }
                        SecondaryButton(onClick = state::removeKey, enabled = hasKey) { Text("Remove key") }
                    }
                } else {
                    Text(
                        "On this computer the key comes from the GEMINI_API_KEY environment variable. Set it there and restart the app.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    SecondaryButton(onClick = { state.testKey("") }, enabled = !testing && hasKey) { Text("Test key") }
                }
                if (testing) Text("Testing…", style = MaterialTheme.typography.bodySmall)
                testResult?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }

                Text("Get a free key from Google AI Studio", style = MaterialTheme.typography.titleSmall)
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    listOf(
                        "1. Open aistudio.google.com and sign in with a Google account.",
                        "2. Choose “Get API key”, then “Create API key”.",
                        state.walkthroughStep3,
                        "The free tier has a daily limit and is enough for occasional imports. The key stays on this device.",
                    ).forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SectionTitle("Asking before cloud AI")
                Text("Recipe text is sent to Google only when you allow it. By default the app asks every time.")
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Switch(automatic, { state.setAutomatic(it) })
                    Text("Use cloud AI without asking")
                }
                until?.let { Text("Stops on ${formatDate(it)}, then the app asks again.", style = MaterialTheme.typography.bodySmall) }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                BackupSection(backup)

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SectionTitle("On-device AI")
                Text(
                    if (state.onDeviceAvailable) "Available on this device (Gemini Nano). It is tried before the cloud."
                    else "Not used yet.",
                )

                Text(
                    "Parse and Parsley", Modifier.fillMaxWidth().padding(vertical = 16.dp), textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
