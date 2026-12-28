package com.recipeapp.app.review

import com.recipeapp.app.ui.fieldColors
import com.recipeapp.app.ui.fieldBackground
import com.recipeapp.app.ui.SecondaryButton
import com.recipeapp.app.ui.SectionTitle
import kotlin.math.round
import com.recipeapp.app.ui.AppIcons
import com.recipeapp.app.ui.IconAction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.recipeapp.app.editor.RecipeEditor
import com.recipeapp.app.editor.RecipeForm
import com.recipeapp.app.editor.splitTags
import com.recipeapp.app.ui.Stars
import com.recipeapp.app.ui.TagSuggestions
import com.recipeapp.app.ui.completeTag
import com.recipeapp.app.ui.suggestTags
import com.recipeapp.app.ui.tagAt

private val FOUR_FIELDS_WIDTH = 600.dp

/** Inline editor for every field. Works on any [RecipeEditor], so edit mode can use it unchanged. [knownTags] are suggested. */
@Composable
fun EditorPane(editor: RecipeEditor, knownTags: List<String>, modifier: Modifier = Modifier) {
    val f by editor.form.collectAsState()
    Column(modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Field("Title", f.title, editor::setTitle)
        YieldAndTimes(f, editor)
        Field("Description", f.description, editor::setDescription, singleLine = false)

        Heading("Ingredients")
        f.groups.forEachIndexed { g, group ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(0.dp)) {
                Field("Group name (optional)", group.name.orEmpty(), { editor.renameGroup(g, it) }, Modifier.weight(1f))
                IconAction(AppIcons.Up, "Move group $g up", { editor.moveGroup(g, -1) })
                IconAction(AppIcons.Down, "Move group $g down", { editor.moveGroup(g, 1) })
                IconAction(AppIcons.Close, "Remove group $g", { editor.removeGroup(g) })
            }
            group.ingredients.forEachIndexed { i, ing ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(0.dp)) {
                    IngredientField(ing.raw, { editor.setIngredient(g, i, it) }, Modifier.weight(1f).semantics { contentDescription = "Ingredient $g.$i" })
                    IconAction(AppIcons.Up, "Move ingredient up", { editor.moveIngredient(g, i, -1) })
                    IconAction(AppIcons.Down, "Move ingredient down", { editor.moveIngredient(g, i, 1) })
                    IconAction(AppIcons.Close, "Remove ingredient", { editor.removeIngredient(g, i) })
                }
                val parsed = listOfNotNull(ing.quantityMin?.let { q -> ing.quantityMax?.let { "${formatQuantity(q)}–${formatQuantity(it)}" } ?: formatQuantity(q) }, ing.unit, ing.name, ing.preparation?.let { "($it)" })
                if (parsed.isNotEmpty()) Text("→ " + parsed.joinToString(" "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TextButton(onClick = { editor.addIngredient(g) }) { Text("+ Add ingredient") }
        }
        TextButton(onClick = { editor.addGroup() }) { Text("+ Add group") }

        Heading("Steps")
        f.steps.forEachIndexed { i, step ->
            StepRow(i, step, editor)
        }
        TextButton(onClick = { editor.addStep() }) { Text("+ Add step") }

        Heading("Notes, tags and rating")
        Field("Notes", f.notes, editor::setNotes, singleLine = false)
        TagsField(f.tags, knownTags, editor)
        Stars(f.rating, onRate = editor::setRating, size = 28)
        Field("Source link", f.sourceUrl.orEmpty(), editor::setSourceUrl)
    }
}

/** Comma separated. The suggestions are for the tag at the cursor. */
@Composable
internal fun TagsField(tags: List<String>, knownTags: List<String>, editor: RecipeEditor) {
    fun textOf(tags: List<String>) = tags.joinToString(", ").let { TextFieldValue(it, TextRange(it.length)) }
    var value by remember { mutableStateOf(textOf(tags)) }
    var focused by remember { mutableStateOf(false) }
    // Only for tags that changed elsewhere (a restored draft): the text as typed, trailing comma included, stays.
    // [tags] can be a frame behind fast typing, so the text is compared with the form as it is now.
    LaunchedEffect(tags) {
        val now = editor.form.value.tags
        if (splitTags(value.text) != now) value = textOf(now)
    }
    val typed = tagAt(value.text, value.selection.start)
    TagSuggestions(
        if (focused) suggestTags(typed, knownTags, taken = splitTags(value.text)) else emptyList(),
        onPick = { tag ->
            val (text, cursor) = completeTag(value.text, value.selection.start, tag)
            value = TextFieldValue(text, TextRange(cursor))
            editor.setTagsText(text)
        },
    ) {
        OutlinedTextField(
            value, { value = it; editor.setTagsText(it.text) }, label = { Text("Tags (comma separated)") }, singleLine = true,
            modifier = Modifier.fillMaxWidth().fieldBackground().onFocusChanged { focused = it.isFocused }, colors = fieldColors(),
        )
    }
}

/** Four in a row when there is room, two by two on a phone (four would cut off "Serves 4 to 6"). */
@Composable
private fun YieldAndTimes(f: RecipeForm, editor: RecipeEditor) = BoxWithConstraints {
    val perRow = if (maxWidth < FOUR_FIELDS_WIDTH) 2 else 4
    val field = Modifier.width((maxWidth - 8.dp * (perRow - 1)) / perRow)
    FlowRow(maxItemsInEachRow = perRow, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Field("Yield", f.yield, editor::setYield, field)
        Field("Prep time", f.prepTime, editor::setPrepTime, field)
        Field("Cook time", f.cookTime, editor::setCookTime, field)
        Field("Total time", f.totalTime, editor::setTotalTime, field)
    }
}

/** Wraps so a long line can be read whole, but stays one line of text: a typed or pasted line break becomes a space. */
@Composable
private fun IngredientField(value: String, onChange: (String) -> Unit, modifier: Modifier) {
    OutlinedTextField(
        value, { onChange(it.replace("\r\n", " ").replace('\n', ' ')) }, label = { Text("Ingredient") }, modifier = modifier.fieldBackground(),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
        colors = fieldColors(),
    )
}

@Composable
private fun StepRow(i: Int, text: String, editor: RecipeEditor) {
    var value by remember { mutableStateOf(TextFieldValue(text)) }
    if (value.text != text) value = TextFieldValue(text, TextRange(text.length))
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        OutlinedTextField(
            value, { value = it; editor.setStep(i, it.text) }, label = { Text("Step ${i + 1}") },
            modifier = Modifier.fillMaxWidth().fieldBackground().semantics { contentDescription = "Step ${i + 1}" },
            colors = fieldColors(),
        )
        // Wraps: in one row the last button gets no width on a phone.
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            IconAction(AppIcons.Up, "Move step ${i + 1} up", { editor.moveStep(i, -1) })
            IconAction(AppIcons.Down, "Move step ${i + 1} down", { editor.moveStep(i, 1) })
            SecondaryButton(onClick = { editor.splitStep(i, value.selection.start) }, modifier = Modifier.semantics { contentDescription = "Split step ${i + 1} at cursor" }) { Text("Split at cursor") }
            if (i > 0) SecondaryButton(onClick = { editor.mergeStepUp(i) }, modifier = Modifier.semantics { contentDescription = "Merge step ${i + 1} into previous" }) { Text("Merge into previous") }
            IconAction(AppIcons.Close, "Remove step ${i + 1}", { editor.removeStep(i) })
        }
    }
}

@Composable
private fun Heading(text: String) {
    HorizontalDivider(Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
    SectionTitle(text)
}

@Composable
private fun Field(label: String, value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier, singleLine: Boolean = true) {
    OutlinedTextField(value, onChange, label = { Text(label) }, singleLine = singleLine, modifier = modifier.fillMaxWidth().fieldBackground(), colors = fieldColors())
}

/** `2.0` → `2`, `0.5` stays `0.5`, a third is `0.333` rather than all its digits. */
internal fun formatQuantity(q: Double): String {
    val short = round(q * 1000) / 1000
    return if (short == short.toLong().toDouble()) short.toLong().toString() else short.toString()
}
