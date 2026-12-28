package com.recipeapp.app.editor

import com.recipeapp.core.model.IngredientGroup
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The edit operations on a [RecipeForm]. It holds no repository and no source panel, so the review screen (new
 * import) and edit mode (existing recipe) both use it: build it with `RecipeEditor(RecipeForm.fromRecipe(r))`.
 * Indexes out of range are ignored. Moves take `-1` (up) or `+1` (down).
 */
class RecipeEditor(initial: RecipeForm) {
    private var original = initial
    private val _form = MutableStateFlow(initial)
    val form: StateFlow<RecipeForm> = _form

    /** What [isDirty] compares with. */
    val baseline: RecipeForm get() = original

    /** True when the form differs from what it started as (or was last [replace]d with). */
    val isDirty: Boolean get() = _form.value != original

    /** Swaps in a new form, e.g. after an AI retry. */
    fun replace(form: RecipeForm) { original = form; _form.value = form }

    /** Puts back unsaved work: [form] as the user left it, [baseline] as it had started. */
    fun restore(baseline: RecipeForm, form: RecipeForm) { original = baseline; _form.value = form }

    private fun edit(f: (RecipeForm) -> RecipeForm) { _form.value = f(_form.value) }

    // ---- plain fields ----
    fun setTitle(v: String) = edit { it.copy(title = v) }
    fun setYield(v: String) = edit { it.copy(yield = v) }
    fun setPrepTime(v: String) = edit { it.copy(prepTime = v) }
    fun setCookTime(v: String) = edit { it.copy(cookTime = v) }
    fun setTotalTime(v: String) = edit { it.copy(totalTime = v) }
    fun setDescription(v: String) = edit { it.copy(description = v) }
    fun setHeroImage(ref: com.recipeapp.importer.model.ImageRef?) = edit { it.copy(heroImage = ref) }
    fun setNotes(v: String) = edit { it.copy(notes = v) }
    fun setSourceUrl(v: String) = edit { it.copy(sourceUrl = v.ifBlank { null }) }
    /** Tapping the current rating clears it. */
    fun setRating(stars: Int) = edit { it.copy(rating = if (stars == it.rating) 0 else stars.coerceIn(0, 5)) }
    /** Comma separated, as typed in the tags box. */
    fun setTagsText(text: String) = edit { f -> f.copy(tags = splitTags(text)) }

    // ---- ingredient groups ----
    fun addGroup(name: String? = "") = edit { it.copy(groups = it.groups + IngredientGroup(name, emptyList())) }
    fun renameGroup(g: Int, name: String) = editGroup(g) { it.copy(name = name.ifEmpty { null }) }
    fun moveGroup(g: Int, by: Int) = edit { it.copy(groups = it.groups.moved(g, by)) }
    fun removeGroup(g: Int) = edit { f ->
        val rest = f.groups.filterIndexed { i, _ -> i != g }
        f.copy(groups = rest.ifEmpty { listOf(IngredientGroup(null, emptyList())) })
    }

    // ---- ingredients ----
    fun addIngredient(g: Int, raw: String = "") = editGroup(g) { it.copy(ingredients = it.ingredients + parseIngredient(raw)) }
    /** Stores the text and re-parses quantity, unit, name and preparation from it. */
    fun setIngredient(g: Int, i: Int, raw: String) = editGroup(g) { grp ->
        grp.copy(ingredients = grp.ingredients.mapIndexed { n, old -> if (n == i) parseIngredient(raw, old) else old })
    }
    fun moveIngredient(g: Int, i: Int, by: Int) = editGroup(g) { it.copy(ingredients = it.ingredients.moved(i, by)) }
    fun removeIngredient(g: Int, i: Int) = editGroup(g) { grp -> grp.copy(ingredients = grp.ingredients.filterIndexed { n, _ -> n != i }) }

    private fun editGroup(g: Int, f: (IngredientGroup) -> IngredientGroup) = edit { form ->
        form.copy(groups = form.groups.mapIndexed { n, old -> if (n == g) f(old) else old })
    }

    // ---- steps ----
    fun addStep(text: String = "") = edit { it.copy(steps = it.steps + text) }
    fun setStep(i: Int, text: String) = edit { f -> f.copy(steps = f.steps.mapIndexed { n, old -> if (n == i) text else old }) }
    fun removeStep(i: Int) = edit { f -> f.copy(steps = f.steps.filterIndexed { n, _ -> n != i }) }
    fun moveStep(i: Int, by: Int) = edit { it.copy(steps = it.steps.moved(i, by)) }

    /** Splits step [i] at character [offset] into two steps (each trimmed). Does nothing if either half would be empty. */
    fun splitStep(i: Int, offset: Int) = edit { f ->
        val text = f.steps.getOrNull(i) ?: return@edit f
        if (offset !in 1 until text.length) return@edit f
        val head = text.substring(0, offset).trim()
        val tail = text.substring(offset).trim()
        if (head.isEmpty() || tail.isEmpty()) return@edit f
        f.copy(steps = f.steps.take(i) + head + tail + f.steps.drop(i + 1))
    }

    /** Joins step [i] onto the end of the step before it, with one space. Does nothing for the first step. */
    fun mergeStepUp(i: Int) = edit { f ->
        if (i < 1 || i >= f.steps.size) return@edit f
        val joined = (f.steps[i - 1].trimEnd() + " " + f.steps[i].trimStart()).trim()
        f.copy(steps = f.steps.take(i - 1) + joined + f.steps.drop(i + 1))
    }
}

private fun <T> List<T>.moved(index: Int, by: Int): List<T> {
    val to = index + by
    if (index !in indices || to !in indices) return this
    return toMutableList().also { it.add(to, it.removeAt(index)) }
}

/** The tags in a comma separated text. */
internal fun splitTags(text: String): List<String> = text.split(',').map { it.trim() }.filter { it.isNotEmpty() }
