package com.drdisagree.xmorphclock.domain.model

data class ClockSettings(
    val clockEnabled: Boolean,
    val faceStyle: Int,
    val burnInProtection: Boolean,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val composition: Composition = Composition(),
    val shortcutLeft: String = SystemShortcut.DEFAULT_LEFT.id,
    val shortcutRight: String = SystemShortcut.DEFAULT_RIGHT.id,
    val wallpaperPreviewEnabled: Boolean = true,
    val lyricsOnline: Boolean = true
)
