package com.drdisagree.xmorphclock.ui.settings

data class LyricsNetworkUiState(
    val allowed: Boolean = false,
    val status: LyricsNetworkStatus = LyricsNetworkStatus.IDLE
)
