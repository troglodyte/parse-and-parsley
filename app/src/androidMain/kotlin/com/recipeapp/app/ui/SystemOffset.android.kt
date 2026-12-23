package com.recipeapp.app.ui

actual fun systemOffsetMillis(epochMillis: Long): Long = java.util.TimeZone.getDefault().getOffset(epochMillis).toLong()
