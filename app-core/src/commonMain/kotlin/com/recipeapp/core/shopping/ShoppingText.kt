package com.recipeapp.core.shopping

/** What is still to buy, as plain text for the share sheet; "" when that is nothing. */
fun shoppingText(view: ShoppingView): String = view.sections.filter { it.entries.isNotEmpty() }
    .joinToString("\n\n") { section ->
        val items = section.entries.map { entry -> "- ${entry.name}" + entry.amount?.let { ": $it" }.orEmpty() }
        (listOf(section.title) + items).joinToString("\n")
    }
