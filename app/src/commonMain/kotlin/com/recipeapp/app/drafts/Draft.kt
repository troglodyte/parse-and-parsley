package com.recipeapp.app.drafts

import com.recipeapp.app.editor.RecipeForm
import com.recipeapp.app.review.ReviewMemo

/** Unsaved work, as kept on disk so that it outlives the process. */
sealed interface Draft {
    /** May be blank: a new recipe need not have a title yet. */
    val title: String

    /** [baseRating] is the recipe's rating when editing began, to tell whether the user changed it here. */
    class Edit(val recipeId: String, val form: RecipeForm, val baseRating: Int) : Draft {
        override val title get() = form.title
    }

    /** A new import on the Review screen. */
    class Review(val memo: ReviewMemo) : Draft {
        override val title get() = memo.form.title
    }
}
