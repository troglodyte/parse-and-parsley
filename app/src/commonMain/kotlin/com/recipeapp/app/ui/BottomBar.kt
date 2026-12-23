package com.recipeapp.app.ui

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector

enum class MainTab { RECIPES, SHOPPING, SETTINGS }

private val MainTab.label get() = when (this) {
    MainTab.RECIPES -> "Recipes"; MainTab.SHOPPING -> "Shopping"; MainTab.SETTINGS -> "Settings"
}

private val MainTab.icon: ImageVector get() = when (this) {
    MainTab.RECIPES -> AppIcons.Recipes; MainTab.SHOPPING -> AppIcons.Shopping; MainTab.SETTINGS -> AppIcons.Settings
}

/** The main screens. Its background reaches the screen's bottom edge; its buttons stay inside the safe area. */
@Composable
fun BottomBar(selected: MainTab, onSelect: (MainTab) -> Unit) {
    NavigationBar(
        containerColor = MaterialTheme.colorScheme.surface,
        windowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom),
    ) {
        MainTab.entries.forEach { tab ->
            NavigationBarItem(
                selected = tab == selected,
                onClick = { onSelect(tab) },
                // The label names the item, so the icon stays silent.
                icon = { Icon(tab.icon, contentDescription = null) },
                label = { Text(tab.label) },
            )
        }
    }
}
