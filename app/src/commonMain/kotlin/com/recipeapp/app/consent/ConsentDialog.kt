package com.recipeapp.app.consent

import com.recipeapp.app.ui.DialogText
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.recipeapp.app.ui.formatDate
import com.recipeapp.core.importing.ConsentAnswer
import com.recipeapp.core.importing.ConsentQuestion

/** Shows the pending cloud-AI question, if any. Place once near the root. */
@Composable
fun ConsentDialog(broker: ConsentBroker) {
    val question by broker.pending.collectAsState()
    when (val q = question) {
        null -> {}
        ConsentQuestion.AskThisTime -> AlertDialog(
            onDismissRequest = { broker.answer(ConsentAnswer.DENY) },
            title = { Text("Use cloud AI?") },
            text = { DialogText("To read this, the recipe text, the page images for a photo or scan, or the video link would be sent to Google's Gemini with your own API key. Nothing is sent unless you allow it.") },
            confirmButton = {
                TextButton(onClick = { broker.answer(ConsentAnswer.ALLOW_ONCE) }) { Text("Allow this time") }
            },
            dismissButton = {
                TextButton(onClick = { broker.answer(ConsentAnswer.DENY) }) { Text("Don't send") }
                TextButton(onClick = { broker.answer(ConsentAnswer.ALLOW_AUTOMATICALLY) }) { Text("Allow without asking for 30 days") }
            },
        )
        is ConsentQuestion.KeepAutomatic -> AlertDialog(
            onDismissRequest = { broker.answer(ConsentAnswer.ASK_EACH_TIME) },
            title = { Text("Keep using cloud AI automatically?") },
            text = { DialogText("Your \"without asking\" setting ran out on ${formatDate(q.expiredAt)}. Keep it for another 30 days, or go back to asking each time?") },
            confirmButton = { TextButton(onClick = { broker.answer(ConsentAnswer.KEEP) }) { Text("Keep") } },
            dismissButton = { TextButton(onClick = { broker.answer(ConsentAnswer.ASK_EACH_TIME) }) { Text("Ask each time") } },
        )
    }
}
