package com.recipeapp.app.ui

import androidx.compose.runtime.Composable

/** Keeps the screen from sleeping for as long as this is in the composition. Does nothing on desktop. */
@Composable
expect fun KeepScreenOn()
