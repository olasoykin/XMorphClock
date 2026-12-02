package com.drdisagree.xmorphclock.domain.model

data class NowPlayingLyrics(
    val key: String,
    val title: String,
    val artist: String?,
    val album: String?,
    val durationMs: Long,
    val origin: LyricsOrigin,
    val networkBlocked: Boolean = false,
    val tuning: LyricsTuning = LyricsTuning()
)
