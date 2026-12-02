package com.drdisagree.xmorphclock.domain.usecase

import com.drdisagree.xmorphclock.domain.repository.LyricsRepository
import kotlinx.coroutines.flow.Flow

class ObserveLyricsNetworkUseCase(private val repository: LyricsRepository) {
    operator fun invoke(): Flow<Boolean> = repository.networkAllowed
}
