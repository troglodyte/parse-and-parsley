package com.recipeapp.core.shopping

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CleanLineTest {
    private fun check(
        raw: String, key: String, unit: String? = null, min: Double? = null, max: Double? = null,
        name: String? = null, size: String? = null,
    ) {
        val c = cleanLine(raw)
        assertTrue(c.understood, "not understood: $raw")
        assertEquals(key, c.nameKey, raw)
        assertEquals(unit, c.unit, raw)
        assertEquals(min, c.min, raw)
        assertEquals(max, c.max, raw)
        assertEquals(size, c.size, raw)
        if (name != null) assertEquals(name, c.name, raw)
    }

    private fun unclear(vararg raws: String) = raws.forEach { raw ->
        val c = cleanLine(raw)
        assertFalse(c.understood, "understood: $raw -> $c")
        assertEquals(raw, c.name)
        assertEquals(listOf(null, null, null, null), listOf(c.size, c.unit, c.min, c.max), raw)
    }

    @Test fun garlicCloves() {
        check("3 garlic cloves, minced", "garlic", "clove", 3.0, name = "Garlic")
        check("4 cloves garlic, crushed", "garlic", "clove", 4.0, name = "Garlic")
        check("2 large garlic cloves", "garlic", "clove", 2.0)
        check("garlic cloves", "garlic clove")
    }

    @Test fun onlyGarlicSwapsCloves() = check("2 onion cloves", "onion clove", min = 2.0)

    @Test fun onions() {
        check("1 large onion, finely chopped", "onion", min = 1.0, name = "Onion")
        check("2 onions", "onion", min = 2.0, name = "Onions")
        check("½ red onion, sliced thin", "red onion", min = 0.5)
    }

    @Test fun pepper() {
        check("1 teaspoon freshly ground black pepper", "pepper", "teaspoon", 1.0)
        check("1 teaspoon pepper", "pepper", "teaspoon", 1.0)
        check("1 teaspoon ground black pepper", "ground black pepper", "teaspoon", 1.0)
    }

    @Test fun productWordsStay() {
        check("1/2 teaspoon ground ginger", "ground ginger", "teaspoon", 0.5)
        check("1 teaspoon minced fresh thyme", "thyme", "teaspoon", 1.0)
        check("1 teaspoon dried thyme", "dried thyme", "teaspoon", 1.0)
        check("4 tablespoons unsalted butter", "unsalted butter", "tablespoon", 4.0, name = "Unsalted butter")
        check("4 tablespoons butter, unsalted", "unsalted butter", "tablespoon", 4.0, name = "Unsalted butter")
        check("1 tablespoon butter, preferably unsalted", "unsalted butter", "tablespoon", 1.0)
        check("1 onion, red", "red onion", min = 1.0)
        check("1 tablespoon unsalted butter, unsalted", "unsalted butter", "tablespoon", 1.0)
    }

    @Test fun instructionsAfterTheCommaAreDropped() {
        check("2 cups spinach, washed and dried", "spinach", "cup", 2.0)
        check("1 cup butter, sliced, frozen", "butter", "cup", 1.0)
        check("1 cup potato water, plus more as needed", "potato water", "cup", 1.0)
    }

    @Test fun freshIsDroppedForHerbsOnly() {
        check("2 sprigs fresh thyme", "thyme", "sprig", 2.0)
        check("1 cup coarsely chopped fresh parsley", "parsley", "cup", 1.0, name = "Parsley")
        check("1 cup fresh basil leaves", "basil leaf", "cup", 1.0)
        check("1 pound fresh mozzarella", "fresh mozzarella", "pound", 1.0)
    }

    @Test fun preparationWords() {
        check("1/2 cup finely diced celery", "celery", "cup", 0.5)
        check("1 cup thinly sliced leeks", "leek", "cup", 1.0, name = "Leeks")
        check("1 cup grated Parmesan", "parmesan", "cup", 1.0, name = "Parmesan")
        check("1 cup finely ground almonds", "finely ground almond", "cup", 1.0)
    }

    @Test fun freshlyGoesOnlyWithAPreparationWord() {
        check("1 cup freshly grated Parmesan", "parmesan", "cup", 1.0, name = "Parmesan")
        check("1 cup freshly squeezed lemon juice", "freshly squeezed lemon juice", "cup", 1.0)
    }

    @Test fun oddCharacters() {
        check("2\u00a0large\u00a0onions", "onion", min = 2.0)
        check("3 cups all\u2010purpose flour", "all purpose flour", "cup", 3.0)
    }

    @Test fun sizeBeforeAUnit() = check("1 (2-inch) stick cinnamon", "cinnamon", "stick", 1.0, size = "2-inch")

    @Test fun aMeasuredAmountOfGarlicClovesKeepsItsUnit() =
        check("1 cup garlic cloves", "garlic clove", "cup", 1.0)

    @Test fun cans() {
        check("2 (15-ounce) cans cannellini beans, undrained", "canned cannellini bean", "can", 2.0, size = "15-ounce")
        check("1 can (15 ounces) cannellini beans", "canned cannellini bean", "can", 1.0, size = "15-ounce", name = "Cannellini beans")
        check("1 (15 oz.) can cannellini beans", "canned cannellini bean", "can", 1.0, size = "15-ounce")
        check("1 can (about 15 ounces) cannellini beans", "canned cannellini bean", "can", 1.0, size = "about 15-ounce")
        check("1 can (28 ounces) tomatoes", "canned tomato", "can", 1.0, size = "28-ounce")
        check("1 1/2 cups canned crushed tomatoes", "canned crushed tomato", "cup", 1.5)
        check("1 can diced tomatoes", "canned diced tomato", "can", 1.0, name = "Diced tomatoes")
    }

    @Test fun bracketsAfterOtherUnitsAreEquivalents() {
        check("1 lb (500 g) skinless wild salmon fillets", "skinless wild salmon fillet", "pound", 1.0)
        check("1 pound (about 3) potatoes", "potato", "pound", 1.0)
        check("2 (8-ounce) bottle clam juice", "bottle clam juice", min = 2.0, size = "8-ounce")
    }

    @Test fun sourceMarks() {
        check("7 tablespoons ice cold *water", "ice cold water", "tablespoon", 7.0, name = "Ice cold water")
        check("†2 cups ‡flour", "flour", "cup", 2.0, name = "Flour")
    }

    @Test fun handfuls() {
        check("1 handful basil leaves", "basil leaf", "handful", 1.0, name = "Basil leaves")
    }

    @Test fun heads() {
        check("1 head garlic, top sliced off", "garlic", "head", 1.0, name = "Garlic")
        check("2 heads of romaine lettuce", "romaine lettuce", "head", 2.0, name = "Romaine lettuce")
        check("1 large head cauliflower, cut into florets", "cauliflower", "head", 1.0, name = "Cauliflower")
        check("1 pound head-on shrimp", "head on shrimp", "pound", 1.0)
        unclear("2 heads")
    }

    @Test fun pinchAndCloves() {
        check("pinch cayenne", "cayenne", "pinch", 1.0)
        check("Pinch cayenne", "cayenne", "pinch", 1.0)
        check("3 cloves", "clove", min = 3.0, name = "Cloves")
        check("1 teaspoon cloves", "clove", "teaspoon", 1.0)
    }

    @Test fun rangesAndNoAmount() {
        check("3-4 boiled potatoes", "boiled potato", min = 3.0, max = 4.0)
        check("salt", "salt")
        check("oil, for frying", "oil")
    }

    @Test fun unclearLines() = unclear(
        "Salt and pepper to season",
        "1 tablespoon chopped fresh dill or 1 teaspoon dried",
        "2 tablespoons soft butter plus ½ cup cold butter, divided",
        "1 bunch beets, stems removed, diced; plus 1 cup chopped leaves",
        "2 cups (500) ml fish stock",
        "1 cup flour, plus one tablespoon for dusting",
        "salt & pepper",
        "1 chicken (about 4 pounds)",
        "2 cups",
    )

    // Each of these would otherwise be read as a different, mergeable ingredient.
    @Test fun halfReadLinesAreUnclear() = unclear(
        "2-inch piece ginger",
        "3½-pound chicken",
        "2 boneless, skinless chicken thighs",
        "2 large, ripe tomatoes",
        "4 bone-in, skin-on chicken thighs",
        "1 large bunch kale",
        "2 heaping tablespoons sugar",
        "8 fl oz milk",
    )

    @Test fun halfAndHalfIsOneProduct() = check("1 cup half-and-half", "half and half", "cup", 1.0)

    @Test fun plurals() {
        mapOf(
            "cherries" to "cherry", "tomatoes" to "tomato", "peaches" to "peach", "bay leaves" to "bay leaf",
            "asparagus" to "asparagus", "hummus" to "hummus", "molasses" to "molasses", "olives" to "olive",
            "watercress" to "watercress", "cookies" to "cookie", "chiles" to "chile", "radishes" to "radish", "cos" to "cos",
        ).forEach { (word, key) -> assertEquals(key, cleanLine(word).nameKey, word) }
    }

    @Test fun differentCanSizes() =
        assertNotEquals(cleanLine("1 can (28 ounces) tomatoes").size, cleanLine("1 (15-ounce) can tomatoes").size)

    @Test fun noSizeWithoutADigit() = assertNull(cleanLine("1 (large) can tomatoes").size)

    @Test
    fun `a preparation word stays when it names a different product`() {
        assertEquals("crushed red pepper", cleanLine("1/2 teaspoon crushed red pepper").nameKey)
        assertEquals("red pepper", cleanLine("2 red peppers, chopped").nameKey)
        assertEquals("red pepper flake", cleanLine("1 teaspoon crushed red pepper flakes").nameKey)
        assertEquals("minced beef", cleanLine("1 pound minced beef").nameKey)
        assertEquals("beef", cleanLine("1 pound chopped beef").nameKey)
        assertEquals("garlic", cleanLine("2 tablespoons minced garlic").nameKey)
    }

    // Everything after the first comma used to be dropped as preparation.
    @Test fun severalIngredientsOnOneLineAreUnclear() = unclear(
        "Salt, pepper, and nutmeg to taste",
        "milk, eggs, bread",
        "2 eggs, milk",
        "1 tablespoon oil, salt and pepper",
    )

    @Test fun aNameLostToACommaIsUnclear() = unclear(
        "1 cup unsweetened, shredded coconut",
        "1 cup plain, full-fat Greek yogurt",
        "1 cup artisanal, stone-ground cornmeal",
    )

    @Test fun aSecondAmountIsUnclearHoweverItIsWritten() = unclear(
        "1 cup (plus 2 tablespoons) flour",
        "3 tablespoons olive oil, + 2 tablespoons for drizzling",
        "1 cup flour, plus up to ¼ cup for kneading",
        "1 cup flour, plus an extra ¼ cup",
        "1 cup flour, plus at least 2 tablespoons for dusting",
        "1 cup flour, and 2 tablespoons for dusting",
    )

    @Test fun ordinaryInstructionsAreStillUnderstood() {
        check("salt, to taste", "salt")
        check("vegetable oil, for frying chicken", "vegetable oil")
        check("Parmesan, such as cheese from Parma", "parmesan")
        check("2 carrots, cut into 1- and 2-inch pieces", "carrot", min = 2.0)
        check("1 pound (3 or 4) potatoes", "potato", "pound", 1.0)
    }

    @Test fun aProductNamedAfterTheCommaStaysApart() {
        check("1 pound beef, minced", "minced beef", "pound", 1.0, name = "Minced beef")
        check("1 pound beef, finely minced", "minced beef", "pound", 1.0)
        check("1 can tomatoes, crushed", "canned crushed tomato", "can", 1.0)
        check("1 can tomatoes, diced", "canned diced tomato", "can", 1.0)
        check("2 cups diced tomatoes, canned", "canned diced tomato", "cup", 2.0)
        check("2 cups tomatoes, diced, canned", "canned diced tomato", "cup", 2.0)
        check("1 can chickpeas, crushed", "canned chickpea", "can", 1.0)
        check("2 tomatoes, diced", "tomato", min = 2.0)
    }

    @Test fun packagedCutsKeepTheirWord() {
        check("28 ounces crushed tomatoes", "crushed tomato", "ounce", 28.0, name = "Crushed tomatoes")
        check("14 ounces diced tomatoes", "diced tomato", "ounce", 14.0)
        check("1 cup crushed pineapple", "crushed pineapple", "cup", 1.0)
        check("1/2 cup sliced almonds", "sliced almond", "cup", 0.5)
        check("1 cup diced tomatoes", "tomato", "cup", 1.0)
        assertEquals(StoreCategory.CANNED, guessCategory(cleanLine("28 ounces crushed tomatoes")))
    }
}
