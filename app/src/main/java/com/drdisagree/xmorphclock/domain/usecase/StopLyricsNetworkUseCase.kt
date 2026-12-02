package com.drdisagree.xmorphclock.domain.usecase

import com.drdisagree.xmorphclock.domain.repository.LyricsRepository

class StopLyricsNetworkUseCase(private val repository: LyricsRepository) {
    suspend operator fun invoke() = repository.stopNetwork()
}
