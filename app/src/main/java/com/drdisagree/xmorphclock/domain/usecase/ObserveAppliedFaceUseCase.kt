package com.drdisagree.xmorphclock.domain.usecase

import com.drdisagree.xmorphclock.domain.editor.FaceComposer
import com.drdisagree.xmorphclock.domain.model.ClockFace
import com.drdisagree.xmorphclock.domain.model.ComposedFaces
import com.drdisagree.xmorphclock.domain.model.Composition
import com.drdisagree.xmorphclock.domain.model.FaceKind
import com.drdisagree.xmorphclock.domain.repository.FaceRepository
import com.drdisagree.xmorphclock.domain.repository.SettingsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

class ObserveAppliedFaceUseCase(
    private val settings: SettingsRepository,
    private val faces: FaceRepository
) {
    operator fun invoke(draft: Flow<Composition?> = flowOf(null)): Flow<ClockFace?> {
        val widgetCatalog = combine(
            faces.faces(FaceKind.WEATHER),
            faces.faces(FaceKind.WIDGET)
        ) { weathers, widgets ->
            buildMap(weathers.size + widgets.size) {
                weathers.forEach { put(it.style, it.face) }
                widgets.forEach { put(it.style, it.face) }
            }
        }
        val layoutSettings = settings.settings
            .map { it.faceStyle to it.composition }
            .distinctUntilChanged()
        return combine(
            layoutSettings,
            faces.faces(FaceKind.CLOCK),
            widgetCatalog,
            draft
        ) { (faceStyle, currentComposition), clocks, catalog, pending ->
            val clock = (clocks.firstOrNull { it.style == faceStyle } ?: clocks.firstOrNull())?.face ?: return@combine null
            val composition = pending ?: currentComposition
            val used = buildMap {
                composition.widgetStyles.forEach { style ->
                    catalog[style]?.let { put(style, it) }
                }
            }
            val retained = if (composition.items.all { it.clock || it.style in used }) {
                composition
            } else {
                composition.retain(used.keys)
            }
            FaceComposer.compose(ComposedFaces(clock, used, retained))
        }
    }
}
