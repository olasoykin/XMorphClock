package com.drdisagree.xmorphclock.ui.home

import com.drdisagree.xmorphclock.domain.editor.LockTarget
import com.drdisagree.xmorphclock.domain.editor.WidgetGrids
import com.drdisagree.xmorphclock.domain.editor.WidgetZone
import com.drdisagree.xmorphclock.domain.model.ClockFace
import com.drdisagree.xmorphclock.domain.model.Composition
import com.drdisagree.xmorphclock.domain.model.CompositionItem
import com.drdisagree.xmorphclock.domain.model.FaceKind
import com.drdisagree.xmorphclock.domain.model.FacePlacement
import com.drdisagree.xmorphclock.domain.model.FacePreset
import com.drdisagree.xmorphclock.domain.model.ItemState
import com.drdisagree.xmorphclock.domain.model.LockscreenAffordance
import com.drdisagree.xmorphclock.domain.model.ModuleStatus
import com.drdisagree.xmorphclock.domain.model.ShortcutSlot
import com.drdisagree.xmorphclock.domain.model.SystemShortcut

data class HomeUiState(
    val tab: FaceTab = FaceTab.CLOCK,
    val faces: Map<FaceKind, List<FacePreset>> = emptyMap(),
    val presetPreviews: Map<Int, ClockFace> = emptyMap(),
    val clockStyle: Int = -1,
    val composition: Composition = Composition(),
    val preview: ClockFace? = null,
    val clockEnabled: Boolean = true,
    val moduleStatus: ModuleStatus = ModuleStatus.INACTIVE,
    val previewMode: PreviewMode = PreviewMode.LARGE,
    val editingStyle: Int? = null,
    val activeTarget: LockTarget? = null,
    val selectedItem: Int? = null,
    val focusedLayer: String? = null,
    val dragging: Boolean = false,
    val availableAffordances: List<LockscreenAffordance> = LockscreenAffordance.defaults(),
    val shortcutLeft: LockscreenAffordance = LockscreenAffordance(SystemShortcut.DEFAULT_LEFT.id),
    val shortcutRight: LockscreenAffordance = LockscreenAffordance(SystemShortcut.DEFAULT_RIGHT.id),
    val activeShortcutSlot: ShortcutSlot = ShortcutSlot.LEFT,
    val sheetOpen: Boolean = false
) {
    private val faceByStyle: Map<Int, ClockFace> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        buildMap {
            faces.values.forEach { list ->
                list.forEach { preset -> put(preset.style, preset.face) }
            }
        }
    }

    val clockPreset: FacePreset? by lazy(LazyThreadSafetyMode.PUBLICATION) {
        faces[FaceKind.CLOCK].orEmpty().let { list -> list.firstOrNull { it.style == clockStyle } ?: list.firstOrNull() }
    }

    val gridWidgets: List<CompositionItem> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        WidgetGrids.gridItems(composition, ::faceOf)
    }

    val inlineWidgets: List<CompositionItem> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        WidgetGrids.inlineItems(composition, ::faceOf)
    }

    val gridCellsUsed: Int by lazy(LazyThreadSafetyMode.PUBLICATION) {
        WidgetGrids.usedGridCells(composition, ::faceOf)
    }

    val inlineCount: Int
        get() = inlineWidgets.size

    fun isChecked(preset: FacePreset): Boolean = when (FaceKind.of(preset.style)) {
        FaceKind.CLOCK -> composition.clockItem != null && preset.style == clockPreset?.style
        null -> false
        else -> preset.style in composition.widgetStyles
    }

    fun facesOf(tab: FaceTab): List<FacePreset> = when (tab) {
        FaceTab.CLOCK -> library(FaceKind.CLOCK)
        FaceTab.WIDGETS -> library(FaceKind.WIDGET) + library(FaceKind.WEATHER)
        FaceTab.MINE -> faces[FaceKind.CLOCK].orEmpty().filter { FaceKind.CLOCK.isMine(it.style) }
    }

    fun clockCarousels(): List<FaceSection> {
        val mine = facesOf(FaceTab.MINE)
        val library = facesOf(FaceTab.CLOCK)
        val all = if (mine.isEmpty()) library else mine + library
        return sectionsOf(all)
    }

    fun widgetCarousels(zone: WidgetZone): List<FaceSection> {
        val all = facesOf(FaceTab.WIDGETS).filter { preset ->
            WidgetGrids.zoneOf(preset.face) == zone
        }
        return sectionsOf(all)
    }

    private fun library(kind: FaceKind): List<FacePreset> = faces[kind].orEmpty().filterNot { kind.isMine(it.style) }

    fun faceOf(style: Int): ClockFace? = faceByStyle[style]

    fun clockPlacement(itemState: ItemState): FacePlacement {
        composition.clockItem?.placement(itemState)?.let { return it }
        val face = clockPreset?.face ?: return FacePlacement()
        val node = when (itemState) {
            ItemState.LARGE -> face.large
            ItemState.SMALL -> face.small
            ItemState.AOD_LARGE -> face.aodLarge ?: face.large
            ItemState.AOD_SMALL -> face.aodSmall ?: face.small
        }
        return node.placement
    }
}
