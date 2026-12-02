package com.drdisagree.xmorphclock.domain.usecase

import com.drdisagree.xmorphclock.domain.repository.LyricsRepository

class AllowLyricsNetworkUseCase(private val repository: LyricsRepository) {
    suspend operator fun invoke(): Boolean = repository.allowNetwork()
}
