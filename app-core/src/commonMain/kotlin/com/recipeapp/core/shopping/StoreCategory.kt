package com.recipeapp.core.shopping

/** Aisles, in the order the list shows them. */
enum class StoreCategory(val label: String) {
    PRODUCE("Produce"),
    MEAT("Meat & seafood"),
    DAIRY("Dairy & eggs"),
    BAKERY("Bakery"),
    CANNED("Canned & jarred"),
    DRY_GOODS("Pasta, rice & beans"),
    BAKING("Baking"),
    SPICES("Spices & seasonings"),
    CONDIMENTS("Oils & condiments"),
    FROZEN("Frozen"),
    DRINKS("Drinks"),
    OTHER("Other"),
}

/** Singular words and phrases. The longest one found wins; of two as long, the one ending latest. */
private val table: Map<String, StoreCategory> = buildMap {
    fun add(category: StoreCategory, phrases: String) = phrases.split(',').forEach { put(it.trim(), category) }
    add(
        StoreCategory.PRODUCE,
        "apple, apricot, artichoke, arugula, asparagus, avocado, banana, basil, bean sprout, beet, bell pepper, " +
            "berry, blueberry, bok choy, broccoli, brussels sprout, cabbage, cantaloupe, carrot, cauliflower, celery, " +
            "chard, cherry, chervil, chile, chili, chive, cilantro, corn, cranberry, cucumber, date, dill, eggplant, " +
            "endive, fennel, fig, garlic, ginger, grape, grapefruit, green bean, green pepper, herb, jalapeño, " +
            "jalapeno, kale, leek, lemon, lemon juice, lettuce, lime, lime juice, mango, marjoram, melon, mint, " +
            "mushroom, okra, onion, orange, oregano, parsley, parsnip, pea, peach, pear, pineapple, plum, potato, " +
            "pumpkin, radish, raspberry, red pepper, rhubarb, rosemary, sage, salad green, scallion, serrano pepper, shallot, " +
            "spinach, squash, strawberry, tarragon, thyme, tofu, tomato, turnip, watercress, watermelon, zucchini",
    )
    add(
        StoreCategory.MEAT,
        "anchovy fillet, bacon, beef, brisket, chicken, chorizo, clam, cod, crab, duck, fish, halibut, ham, lamb, " +
            "lobster, meat, monkfish, mussel, oyster, pancetta, pork, prawn, prosciutto, rib, salami, salmon, " +
            "sausage, scallop, shrimp, sirloin, steak, tilapia, trout, tuna, turkey, veal",
    )
    add(
        StoreCategory.DAIRY,
        "butter, buttermilk, cheddar, cheese, cream, crème fraîche, egg, feta, ghee, half and half, mascarpone, " +
            "milk, mozzarella, parmesan, ricotta, yogurt",
    )
    add(
        StoreCategory.BAKERY,
        "bagel, baguette, bread, breadcrumb, brioche, bun, ciabatta, crouton, naan, panko, pie crust, pita, roll, " +
            "tortilla",
    )
    add(
        StoreCategory.CANNED,
        "anchovy, apple sauce, broth, caper, clam juice, coconut milk, marinara, olive, pickle, soup, stock, " +
            "tomato paste, tomato puree, tomato sauce, crushed tomato, diced tomato, crushed pineapple",
    )
    add(
        StoreCategory.DRY_GOODS,
        "barley, bean, chickpea, couscous, farro, fettuccine, gnocchi, lentil, linguine, macaroni, noodle, oat, " +
            "orzo, pasta, penne, polenta, quinoa, rice, spaghetti, tagliatelle",
    )
    add(
        StoreCategory.BAKING,
        "almond, baking powder, baking soda, brown sugar, chocolate, chocolate chip, cocoa, coconut, cornmeal, cornstarch, " +
            "cocoa powder, cream of tartar, dried apple, dried apricot, dried blueberry, dried cherry, " +
            "dried cranberry, dried date, dried fig, dried mango, extract, flour, gelatin, hazelnut, molasses, nut, peanut, pecan, pistachio, raisin, " +
            "shortening, sugar, vanilla, walnut, yeast",
    )
    add(
        StoreCategory.SPICES,
        "allspice, bay leaf, bouillon, cayenne, celery seed, chili powder, cinnamon, cinnamon stick, clove, coriander, " +
            "crushed red pepper, cumin, " +
            "curry powder, dry mustard, fennel seed, garlic powder, ground clove, ground mustard, mustard powder, " +
            "mustard seed, nutmeg, onion powder, paprika, pepper, pepper flake, peppercorn, poppy seed, powder, " +
            "red pepper flake, saffron, salt, seasoning, sesame seed, turmeric",
    )
    add(
        StoreCategory.CONDIMENTS,
        "dressing, honey, hot sauce, jam, jelly, ketchup, lard, mayonnaise, mustard, oil, olive oil, " +
            "peanut butter, red wine vinegar, sauce, syrup, vinaigrette, vinegar, white wine vinegar",
    )
    add(StoreCategory.FROZEN, "ice cream, sorbet")
    add(
        StoreCategory.DRINKS,
        "beer, brandy, cider, coffee, cognac, juice, port, red wine, rum, sherry, soda, sparkling water, tea, " +
            "vermouth, vodka, whiskey, white wine, wine",
    )
    add(StoreCategory.OTHER, "water")
}

private val notLetters = Regex("[^\\p{L}]+")
private val longestPhrase = table.keys.maxOf { it.split(' ').size }

private fun tableWords(text: String): List<String> =
    text.lowercase().split(notLetters).filter { it.isNotEmpty() }.map(::singular)

/** True when some word or phrase of [text] is in the table. */
internal fun mentionsFood(text: String): Boolean = lookUp(tableWords(text)) != null

/** True when all of [text] is one entry of the table. */
internal fun isFood(text: String): Boolean = tableWords(text).joinToString(" ") in table

fun guessCategory(clean: CleanLine): StoreCategory {
    val words = tableWords(clean.nameKey)
    if ("canned" in words) return StoreCategory.CANNED
    if ("frozen" in words) return StoreCategory.FROZEN
    val match = lookUp(words) ?: return StoreCategory.OTHER
    val driedProduce = match == StoreCategory.PRODUCE && words.first() in setOf("dried", "ground")
    return if (driedProduce) StoreCategory.SPICES else match
}

private fun lookUp(words: List<String>): StoreCategory? {
    for (length in minOf(longestPhrase, words.size) downTo 1) {
        for (start in words.size - length downTo 0) {
            table[words.subList(start, start + length).joinToString(" ")]?.let { return it }
        }
    }
    return null
}
