package com.drdisagree.xmorphclock.engine

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.Camera
import android.graphics.BitmapShader
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.ComposeShader
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Build
import android.os.SystemClock
import android.text.format.DateFormat
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.animation.PathInterpolator
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.withClip
import androidx.core.graphics.withRotation
import androidx.core.graphics.withScale
import androidx.core.graphics.withTranslation
import com.drdisagree.xmorphclock.domain.editor.FaceComposer
import com.drdisagree.xmorphclock.domain.model.ClockFace
import com.drdisagree.xmorphclock.domain.model.ColumnNode
import com.drdisagree.xmorphclock.domain.model.FaceAlign
import com.drdisagree.xmorphclock.domain.model.FaceBadge
import com.drdisagree.xmorphclock.domain.model.FaceChangeStyle
import com.drdisagree.xmorphclock.domain.model.FaceData
import com.drdisagree.xmorphclock.domain.model.FaceGradient
import com.drdisagree.xmorphclock.domain.model.FaceLayer
import com.drdisagree.xmorphclock.domain.model.FaceLayerType
import com.drdisagree.xmorphclock.domain.model.FaceOverflow
import com.drdisagree.xmorphclock.domain.model.FaceNode
import com.drdisagree.xmorphclock.domain.model.FaceTextEffect
import com.drdisagree.xmorphclock.domain.model.FaceTile
import com.drdisagree.xmorphclock.domain.model.LayerNode
import com.drdisagree.xmorphclock.domain.model.MediaAction
import com.drdisagree.xmorphclock.domain.model.RowNode
import com.drdisagree.xmorphclock.domain.model.StackNode
import com.drdisagree.xmorphclock.engine.render.Axes
import com.drdisagree.xmorphclock.engine.render.BackdropCache
import com.drdisagree.xmorphclock.engine.render.Box
import com.drdisagree.xmorphclock.engine.render.DataPhrases
import com.drdisagree.xmorphclock.engine.render.FaceGlyphs
import com.drdisagree.xmorphclock.engine.render.FaceValues
import com.drdisagree.xmorphclock.engine.render.GlassRenderer
import com.drdisagree.xmorphclock.engine.render.IdleFade
import com.drdisagree.xmorphclock.engine.render.LayerMetrics
import com.drdisagree.xmorphclock.engine.render.LyricText
import com.drdisagree.xmorphclock.engine.render.Leaf
import com.drdisagree.xmorphclock.engine.render.MetricsKey
import com.drdisagree.xmorphclock.engine.render.OutlineKey
import com.drdisagree.xmorphclock.engine.render.RingKey
import com.drdisagree.xmorphclock.engine.render.TextGlassRenderer
import com.drdisagree.xmorphclock.engine.render.Placement
import com.drdisagree.xmorphclock.engine.render.TextTokens
import com.drdisagree.xmorphclock.engine.render.WordPhrases
import com.drdisagree.xmorphclock.engine.render.linear
import com.drdisagree.xmorphclock.engine.render.sumFloats
import com.drdisagree.xmorphclock.engine.render.withRomanNumerals
import java.util.Calendar
import java.util.IdentityHashMap
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

@SuppressLint("ViewConstructor")
class ClockFaceView(
    context: Context,
    face: ClockFace,
    fontContext: Context = context
) : View(context) {

    var face: ClockFace = face
        set(value) {
            if (field == value) return
            val layersChanged = field.layers != value.layers
            if (instantFace || !morphOnChange) {
                morphFrom = null
            } else {
                morphFrom = if (isAttachedToWindow && width > 0) snapshot() else null
                morphStart = SystemClock.uptimeMillis()
            }
            field = value
            if (layersChanged) FaceFont.prewarm(value)
            refreshFace(layersChanged)
        }

    private var instantFace = false

    var morphOnChange = true

    var fitToBounds = false
        set(value) {
            if (field == value) return
            field = value
            invalidateFrames()
            requestLayout()
            invalidate()
        }

    fun editFace(value: ClockFace) {
        instantFace = true
        face = value
        instantFace = false
    }

    private fun refreshFace(layersChanged: Boolean = true) {
        if (layersChanged || texts.size != face.layers.size) {
            layerIndexById = buildLayerIndex(face)
            metrics.clear()
            invalidateFrames()
            texts.clear()
            updateTime()
            syncIdle()
        } else {
            invalidateFrames()
        }
        requestLayout()
        invalidate()
    }

    var data: FaceData = FaceData()
        set(value) {
            if (field == value) return
            field = value
            updateTime()
            syncIdle()
            invalidate()
        }

    var onTileTap: ((FaceTile) -> Unit)? = null
        set(value) {
            field = value
            isClickable = value != null || onMediaAction != null
        }

    var onMediaAction: ((MediaAction) -> Unit)? = null
        set(value) {
            field = value
            isClickable = value != null || onTileTap != null
        }

    private var pressedLayer: FaceLayer? = null
    private var swiping = false
    private var downX = 0f
    private var downY = 0f

    var colorOf: (String) -> Int = { FaceColors.resolve(context, it) }
        set(value) {
            field = value
            inkCache.clear()
            invalidateFrames()
            invalidate()
        }

    var aodColor: Int = Color.WHITE
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    var largeProgress = 1f
        private set

    var sleepProgress = 0f
        private set

    var aodProgress = 0f
        private set

    private var ambient = false

    private val paint = Paint(TEXT_FLAGS).apply { textSize = BASE_SIZE }
    private val outlinePaint = Paint(TEXT_FLAGS).apply {
        textSize = BASE_SIZE
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
    }
    private val measurePaint = Paint(TEXT_FLAGS).apply { textSize = BASE_SIZE }
    private val karaokePaint = Paint(TEXT_FLAGS).apply { textSize = BASE_SIZE }
    private val wrapPaint = Paint(TEXT_FLAGS).apply { textSize = BASE_SIZE }
    private val wraps = HashMap<String, List<String>>()
    private val marqueeStarts = HashMap<Int, Long>()
    private val fadePaint = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) }
    private val fitPaint = Paint(TEXT_FLAGS).apply { textSize = BASE_SIZE }
    private val bounds = Rect()
    private val emptyPath = Path()
    private val backdropSrcRect = RectF()
    private var layerIndexById: Map<String, Int> = buildLayerIndex(face)
    private val outlinePaths = LinkedHashMap<OutlineKey, Path>(MAX_OUTLINE_PATHS, 0.75f, true)
    private val timeGlassPaths = LinkedHashMap<String, Path>(MAX_TIME_GLASS_PATHS, 0.75f, true)
    private val cardRimShaders = LinkedHashMap<Long, LinearGradient>(MAX_RIM_SHADERS, 0.75f, true)
    private var morphFrom: Map<String, Placement>? = null
    private var morphStart = 0L
    private val drawMatrix = Matrix()
    private val glassStretchMatrix = Matrix()
    private val glassStretched = Path()
    private var glassStretchX = 1f
    private var glassStretchY = 1f
    private val tiltMatrix = Matrix()
    private val tiltCamera = Camera()
    private val tiltCorners = FloatArray(TILT_POINTS)
    private val inverseMatrix = Matrix()
    private val shaderMatrix = Matrix()
    private val glassPath = Path()
    private val glassRun = Path()
    private val glassKey = StringBuilder()
    private var drawingEffect = FaceTextEffect.SOLID
    private var drawingInk: Shader? = null
    private var drawingBorderInk: Shader? = null
    private val inkMatrix = Matrix()
    private var handHour = 0
    private var handMinute = 0
    private val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
    }
    private val badgeRect = RectF()
    private val extent = RectF()
    private val cardRect = RectF()
    private val cardPath = Path()
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val gaugePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val handPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val stickerPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ringStroker = Paint().apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
    }
    private val ringPaths = LinkedHashMap<RingKey, Path>(MAX_OUTLINE_PATHS, 0.75f, true)
    private var glassRenderer: GlassRenderer? = null
    private var textGlassRenderer: TextGlassRenderer? = null
    private val glassFilter = ColorMatrixColorFilter(ColorMatrix().apply {
        setScale(GLASS_BRIGHTNESS, GLASS_BRIGHTNESS, GLASS_BRIGHTNESS, 1f)
    })
    private val glassFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val blendFilter = ColorMatrixColorFilter(ColorMatrix().apply {
        setSaturation(BLEND_SATURATION)
        postConcat(ColorMatrix().apply { setScale(BLEND_BRIGHTNESS, BLEND_BRIGHTNESS, BLEND_BRIGHTNESS, 1f) })
    })
    private val backdropFrame = RectF()
    private var blendBitmap: Bitmap? = null
    private var glassBitmap: Bitmap? = null
    private var blendShader: BitmapShader? = null
    private var glassShader: BitmapShader? = null
    private var backdropDim = 0f
    private var backdropReveal = 1f
    private var revealStart = 0L
    private var backdropDimColor = Color.BLACK
    private var dimmedGlass: ComposeShader? = null
    private var dimmedBlend: ComposeShader? = null
    private var depthBitmap: Bitmap? = null
    private var depthOpacity = 0f
    private val depthPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val imagePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val shadowPaint = Paint(TEXT_FLAGS).apply { textSize = BASE_SIZE }
    private val shadowBlurs = HashMap<Int, BlurMaskFilter>()
    private val imageShaders = HashMap<Bitmap, BitmapShader>()
    private val artShaders = HashMap<Bitmap, BitmapShader>()
    private val artPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var artShown: Bitmap? = null
    private var artPrevious: Bitmap? = null
    private var artStart = 0L
    private val imageBounds = RectF()
    private val imageMatrix = Matrix()
    private val monoFilters = HashMap<Int, ColorMatrixColorFilter>()

    private val texts = HashMap<Int, String>()
    private val previousTexts = HashMap<Int, String>()
    private val shownOffsets = HashMap<Int, Float>()
    private val shownSung = HashMap<Int, Float>()
    private val shownClipped = HashSet<Int>()
    private val shownLefts = HashMap<Int, Float>()
    private val shownStartFade = HashMap<Int, Float>()
    private val shownEndFade = HashMap<Int, Float>()
    private val changeStarts = HashMap<Int, LongArray>()

    private val metrics = LinkedHashMap<MetricsKey, LayerMetrics>(MAX_METRICS_CACHE, 0.75f, true)
    private val inkCache = LinkedHashMap<InkKey, Shader>(MAX_INK_CACHE, 0.75f, true)
    @Volatile
    internal var layoutRevision: Int = 0
        private set

    internal val isLayoutAnimating: Boolean
        get() {
            if (morphFrom != null) return true
            if (idleFades.isEmpty()) return false
            val now = SystemClock.uptimeMillis()
            return idleFades.values.any { it.value(now) != it.target }
        }

    private var framesWidth = 0f
    private var framesPalette = -1
    private var framesFitToBounds = false
    private var smallFrames: Map<String, Placement>? = null
    private var largeFrames: Map<String, Placement>? = null
    private var aodSmallFrames: Map<String, Placement>? = null
    private var aodLargeFrames: Map<String, Placement>? = null
    private val measureCache = IdentityHashMap<FaceNode, Box>()
    private var measureCacheWidth = -1f
    private var transitionWidth = -1f
    private var transitionProgress = -1f
    private var transitionPalette = -1
    private var cachedTransition: TransitionFrames? = null

    private val timeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            updateTime()
        }
    }

    private val phrases by lazy { WordPhrases.from(fontContext.resources) }
    private val idleFades = HashMap<String, IdleFade>()
    private var idleGroups: Set<String> = emptySet()
    private val dataPhrases by lazy { DataPhrases.from(fontContext.resources) }

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        FaceFont.init(fontContext)
        FaceFont.prewarm(face)
        updateTime()
        syncIdle()
    }

    fun setLargeProgress(progress: Float) {
        val value = progress.coerceIn(0f, 1f)
        if (value == largeProgress) return
        largeProgress = value
        layoutRevision++
        requestLayout()
        invalidate()
    }

    fun setSleepProgress(progress: Float) {
        val value = progress.coerceIn(0f, 1f)
        if (value == sleepProgress) return
        sleepProgress = value
        invalidate()
    }

    fun setAmbient(value: Boolean) {
        ambient = value
    }

    fun setAodProgress(progress: Float) {
        val value = progress.coerceIn(0f, 1f)
        if (value == aodProgress) return
        aodProgress = value
        if (face.aodLarge != null || face.aodSmall != null) {
            layoutRevision++
            requestLayout()
        }
        invalidate()
    }

    private fun describe(calendar: Calendar) {
        val time = DateFormat.getTimeFormat(context).format(calendar.time)
        val day = DateFormat.format(DateFormat.getBestDateTimePattern(Locale.getDefault(), DAY_PATTERN), calendar).toString()
        val extras = face.layers.mapIndexedNotNull { index, layer ->
            val text = texts[index]?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapIndexedNotNull null
            val spoken = !layer.isTime && !layer.isIcon && !layer.isShape && layer.type != FaceLayerType.DATE && !isSymbol(layer)
            text.takeIf { spoken && groupOf(layer.id) !in idleGroups }
        }
        val next = (listOf(time, day) + extras).distinct().joinToString(DESCRIPTION_SEPARATOR)
        if (contentDescription?.toString() != next) contentDescription = next
    }

    private fun String.cased(caps: Boolean): String = if (caps) uppercase(Locale.getDefault()) else this

    fun updateTime() {
        val calendar = Calendar.getInstance()
        val is24Hour = DateFormat.is24HourFormat(context)
        val hour = if (is24Hour) {
            calendar.get(Calendar.HOUR_OF_DAY)
        } else {
            (calendar.get(Calendar.HOUR) + 11) % 12 + 1
        }
        val prevHandHour = handHour
        val prevHandMinute = handMinute
        handHour = calendar.get(Calendar.HOUR_OF_DAY)
        handMinute = calendar.get(Calendar.MINUTE)
        val hours = TWO_DIGITS[hour.coerceIn(0, TWO_DIGITS.lastIndex)]
        val bareHours = if (hour in 0..9) SINGLE_DIGITS[hour] else TWO_DIGITS[hour.coerceIn(0, TWO_DIGITS.lastIndex)]
        val minutes = TWO_DIGITS[handMinute.coerceIn(0, TWO_DIGITS.lastIndex)]
        var relayout = false
        var textChanged = prevHandHour != handHour || prevHandMinute != handMinute

        face.layers.forEachIndexed { index, layer ->
            val rawText = when (layer.type) {
                FaceLayerType.HOURS -> if (layer.hourZero) hours else bareHours
                FaceLayerType.MINUTES -> minutes
                FaceLayerType.COLON -> ":"
                FaceLayerType.TIME -> (if (layer.hourZero) hours else bareHours) + ":" + minutes
                FaceLayerType.HOUR_TENS -> if (layer.hourZero || hour >= 10) hours.substring(0, 1) else ""
                FaceLayerType.HOUR_ONES -> hours.substring(1, 2)
                FaceLayerType.MINUTE_TENS -> minutes.substring(0, 1)
                FaceLayerType.MINUTE_ONES -> minutes.substring(1, 2)
                FaceLayerType.HAND_HOUR, FaceLayerType.HAND_MINUTE -> ""
                FaceLayerType.DATE -> DateFormat.format(layer.format.ifEmpty { DATE_FORMAT }, calendar)
                    .toString().cased(layer.caps).let { if (layer.roman) it.withRomanNumerals() else it }

                FaceLayerType.TEXT -> TextTokens.expand(layer.format, calendar, data, phrases, dataPhrases).cased(layer.caps)
                else -> FaceValues.text(layer, data, dataPhrases).orEmpty().cased(layer.caps)
            }
            val old = texts[index]
            val text = fit(layer, rawText)
            texts[index] = text
            if (old == text) return@forEachIndexed
            textChanged = true
            if (old == null) return@forEachIndexed

            if (old.length != fitted.length || !layer.isTime) {
                metrics.keys.removeAll { it.index == index }
                invalidateFrames()
                relayout = true
            }
            marqueeStarts.remove(index)
            if (isAttachedToWindow) startChange(index, old, fitted)
        }

        if (relayout) requestLayout()
        if (textChanged || relayout) invalidate()
        if ((textChanged || relayout || contentDescription == null) &&
            isAttachedToWindow &&
            importantForAccessibility != IMPORTANT_FOR_ACCESSIBILITY_NO
        ) {
            describe(calendar)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        (parent as? ViewGroup)?.apply {
            clipChildren = false
            clipToPadding = false
        }
        val receiverContext = context.applicationContext ?: context
        runCatching {
            ContextCompat.registerReceiver(
                receiverContext,
                timeReceiver,
                IntentFilter().apply {
                    addAction(Intent.ACTION_TIME_TICK)
                    addAction(Intent.ACTION_TIME_CHANGED)
                    addAction(Intent.ACTION_TIMEZONE_CHANGED)
                },
                ContextCompat.RECEIVER_EXPORTED
            )
        }
        updateTime()
    }

    override fun onDetachedFromWindow() {
        val receiverContext = context.applicationContext ?: context
        runCatching { receiverContext.unregisterReceiver(timeReceiver) }
        super.onDetachedFromWindow()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec).toFloat()
        val hasCollapsing = idleFades.isNotEmpty() && idleFades.values.any { it.target == 0f }
        val full = measureBottom(width, emptySet())
        val bottom = if (!hasCollapsing) {
            full
        } else {
            val now = SystemClock.uptimeMillis()
            val collapsing = HashSet<String>()
            var shown = 0f
            for ((group, fadeState) in idleFades) {
                if (fadeState.target == 0f) {
                    collapsing.add(group)
                    shown = max(shown, fadeState.value(now))
                }
            }
            lerp(measureBottom(width, collapsing), full, shown)
        }
        setMeasuredDimension(width.toInt(), resolveSize(ceil(bottom).toInt(), heightMeasureSpec))
    }

    private fun measureBottom(width: Float, exclude: Set<String>): Float {
        val (small, large) = frames(width)
        val transition = resolvedTransition(width)
        var bottom = if (transition != null) {
            max(
                bottomOf(transition.awake, exclude),
                lerp(boxBottom(face.small, width), boxBottom(face.large, width), largeProgress)
            )
        } else {
            lerp(max(bottomOf(small, exclude), boxBottom(face.small, width)), max(bottomOf(large, exclude), boxBottom(face.large, width)), largeProgress)
        }
        if (aodSmallFrames != null || aodLargeFrames != null) {
            val asleepBottom = if (transition?.asleep != null) {
                bottomOf(transition.asleep, exclude)
            } else {
                lerp(bottomOf(aodSmallFrames ?: small, exclude), bottomOf(aodLargeFrames ?: large, exclude), largeProgress)
            }
            bottom = lerp(bottom, asleepBottom, aodProgress)
        }
        if (morphFrom != null) {
            face.layers.forEachIndexed { index, layer ->
                if (groupOf(layer.id) in exclude) return@forEachIndexed
                val placement = placement(index, width) ?: return@forEachIndexed
                if (placement.alpha > 0f) bottom = max(bottom, layerBottom(layer.id, placement))
            }
        }
        return max(0f, bottom)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w != oldw || h != oldh) layoutRevision++
    }

    private fun syncIdle() {
        if (idleGroups.isEmpty() && idleFades.isEmpty() && face.layers.none { it.hideIdle }) return
        val idle = HashSet<String>()
        for (i in face.layers.indices) {
            val layer = face.layers[i]
            if (layer.hideIdle && FaceValues.isIdle(layer, data)) {
                idle.add(groupOf(layer.id))
            }
        }
        if (idle == idleGroups) return
        idleGroups = idle
        layoutRevision++
        val now = SystemClock.uptimeMillis()
        val seenGroups = HashSet<String>(face.layers.size)
        for (i in face.layers.indices) {
            val group = groupOf(face.layers[i].id)
            if (!seenGroups.add(group)) continue
            val target = if (group in idle) 0f else 1f
            idleFades.getOrPut(group) { IdleFade(target) }.moveTo(target, now)
        }
        requestLayout()
        invalidate()
    }

    @SuppressLint("UseKtx")
    override fun onDraw(canvas: Canvas) {
        val width = width.toFloat()
        if (width <= 0f) return

        val now = SystemClock.uptimeMillis()
        var animating = false
        var order = 0
        var idleMoving = false
        val baseAwake = awakeOf(0)
        backdropReveal = revealOf(now)
        if (backdropReveal < 1f && revealStart > 0L) animating = true

        fun drawLayer(index: Int, layer: FaceLayer) {
            val text = texts[index] ?: return
            val placement = placement(index, width) ?: return
            val widthRatio = placement.widthRatio

            val hide = if (layer.sleepStyle.hide) baseAwake else 1f
            val sleepAwake = baseAwake
            val idle = idleFades[groupOf(layer.id)]
            val idleAlpha = idle?.value(now) ?: 1f
            if (idle != null && idleAlpha != idle.target) idleMoving = true
            val awakeAlpha = placement.alpha * layer.opacity
            val alpha = (layer.sleepOpacity?.let { lerp(min(it, placement.alpha), awakeAlpha, sleepAwake) } ?: awakeAlpha) * hide * tileAlpha(layer) * idleAlpha
            val rotation = layer.sleepRotation?.let { lerp(it, placement.rotation, sleepAwake) } ?: placement.rotation
            val sleepScale = layer.sleepScale?.let { lerp(it, 1f, sleepAwake) } ?: 1f
            if (alpha <= 0f) {
                if (layer.isTime) order += text.length
                return
            }

            val awakeColor = activeColorOf(layer) ?: placement.color
            val sleepColor = layer.sleepColor?.let(colorOf) ?: if (layer.type == FaceLayerType.CARD) awakeColor else aodColor
            val color = ColorUtils.blendARGB(awakeColor, sleepColor, aodProgress)
            drawingInk = if (activeColorOf(layer) == null) inkOf(layer.color, widthRatio, placement.capRatio, sleepColor) else null
            drawingBorderInk = inkOf(layer.stroke, widthRatio, placement.capRatio, null)
            val scale = placement.size / BASE_SIZE
            val baseline = placement.top + placement.size * placement.stretch * (placement.capRatio * (placement.lineHeight + 1f) / 2f - placement.drop)
            val pivotX = widthRatio * placement.stretchX * placement.size / 2f
            val pivotY = -placement.size * placement.capRatio * placement.stretch / 2f
            val stretch = if (layer.isShape) 1f else lerp(layer.sleepStretch ?: placement.stretch, placement.stretch, sleepAwake)
            val lift = placement.capRatio * BASE_SIZE * (placement.stretch - stretch) / 2f
            val stretchX = if (layer.isShape) 1f else lerp(layer.sleepStretchX ?: placement.stretchX, placement.stretchX, sleepAwake)
            val shiftX = widthRatio * BASE_SIZE * (placement.stretchX - stretchX) / 2f

            canvas.save()
            glassStretchX = 1f
            glassStretchY = 1f
            canvas.translate(placement.left, baseline)
            if (rotation != 0f) canvas.rotate(rotation, pivotX, pivotY)
            val tilted = placement.tiltX != 0f || placement.tiltY != 0f
            if (tilted) {
                tiltInto(tiltMatrix, placement.tiltX, placement.tiltY, pivotX, pivotY, max(pivotX, -pivotY) * 2f)
                canvas.concat(tiltMatrix)
            }
            if (sleepScale != 1f) canvas.scale(sleepScale, sleepScale, pivotX, pivotY)
            canvas.scale(scale, scale)
            if (layer.isHand) {
                drawHand(canvas, layer, color, alpha, weightOf(layer, placement.weight, awakeOf(order)))
                canvas.restore()
                return
            }
            if (layer.type == FaceLayerType.SPACER) {
                canvas.restore()
                return
            }
            if (layer.type == FaceLayerType.CARD || layer.type == FaceLayerType.GAUGE || layer.isImage) {
                drawMatrix.setScale(scale, scale)
                if (sleepScale != 1f) drawMatrix.postScale(sleepScale, sleepScale, pivotX, pivotY)
                if (tilted) drawMatrix.postConcat(tiltMatrix)
                if (rotation != 0f) drawMatrix.postRotate(rotation, pivotX, pivotY)
                drawMatrix.postTranslate(placement.left, baseline)
                drawingEffect = placement.effect
                when (layer.type) {
                    FaceLayerType.CARD -> drawCard(canvas, layer, widthRatio, placement.capRatio, color, alpha, outlineOf(layer, baseAwake), baseAwake, placement.size)
                    FaceLayerType.IMAGE -> drawImage(canvas, layer, widthRatio, placement.capRatio, alpha)
                    FaceLayerType.MEDIA_ART -> if (drawArt(canvas, layer, widthRatio, placement.capRatio, color, alpha, now)) animating = true
                    else -> drawGauge(canvas, layer, widthRatio, placement.capRatio, color, alpha, weightOf(layer, placement.weight, baseAwake))
                }
                canvas.restore()
                return
            }
            drawMatrix.setScale(scale, scale)
            if (sleepScale != 1f) drawMatrix.postScale(sleepScale, sleepScale, pivotX, pivotY)
            if (tilted) drawMatrix.postConcat(tiltMatrix)
            if (rotation != 0f) drawMatrix.postRotate(rotation, pivotX, pivotY)
            drawMatrix.postTranslate(placement.left, baseline)
            if (stretch != 1f || stretchX != 1f || lift != 0f || shiftX != 0f) {
                canvas.translate(shiftX, -lift)
                canvas.scale(stretchX, stretch)
                drawMatrix.preTranslate(shiftX, -lift)
                drawMatrix.preScale(stretchX, stretch)
            }
            glassStretchX = stretchX
            glassStretchY = stretch

            val previous = previousTexts[index]
            val starts = changeStarts[index]
            drawingEffect = placement.effect

            if (layer.isTime) {
                val glassUnion = placement.effect == FaceTextEffect.GLASS
                var anyDigitChanging = false
                if (starts != null && previous != null) {
                    for (charIndex in text.indices) {
                        val start = starts.getOrNull(charIndex) ?: 0L
                        val change = if (start == 0L) 1f else ((now - start).toFloat() / CHANGE_DURATION).coerceIn(0f, 1f)
                        val old = previous.getOrNull(charIndex)
                        if (change < 1f && old != null && old != text[charIndex]) {
                            anyDigitChanging = true
                            break
                        }
                    }
                }
                var glassAlpha = 0f
                var glassOutline = 0f
                var glassAwake = 0f
                var glassCount = 0
                var cachedGlassPath: Path? = null
                var cachedGlassKey: String? = null
                if (glassUnion && !anyDigitChanging && text.isNotEmpty()) {
                    var x = 0f
                    glassKey.setLength(0)
                    for (charIndex in text.indices) {
                        val char = text[charIndex]
                        val advance = placement.advances.getOrElse(charIndex) { 0f } * BASE_SIZE
                        val glyphAdvance = if (charIndex < text.lastIndex) advance - placement.tracking * BASE_SIZE else advance
                        val center = x + glyphAdvance / 2f
                        val awake = awakeOf(order + charIndex)
                        val weight = weightOf(layer, placement.weight, awake)
                        val outline = outlineOf(layer, awake)
                        val axes = axesOf(layer, placement, awake)
                        glassKey.append(char).append(weight.roundToInt()).append(',').append(axes.width).append(',')
                            .append(axes.height).append(',').append(center.roundToInt()).append(';')
                        glassAlpha = max(glassAlpha, alpha)
                        glassOutline = max(glassOutline, outline)
                        glassAwake += awake
                        glassCount++
                        x += advance
                    }
                    val runKey = glassKey.toString()
                    val cacheLookupKey = "${layer.id}|${fontOf(layer)}|$runKey"
                    val hit = timeGlassPaths[cacheLookupKey]
                    if (hit != null) {
                        cachedGlassPath = hit
                        cachedGlassKey = runKey
                    } else {
                        glassRun.rewind()
                        var ux = 0f
                        for (charIndex in text.indices) {
                            val char = text[charIndex]
                            val advance = placement.advances.getOrElse(charIndex) { 0f } * BASE_SIZE
                            val glyphAdvance = if (charIndex < text.lastIndex) advance - placement.tracking * BASE_SIZE else advance
                            val center = ux + glyphAdvance / 2f
                            val awake = awakeOf(order + charIndex)
                            val weight = weightOf(layer, placement.weight, awake)
                            val axes = axesOf(layer, placement, awake)
                            val typeface = FaceFont.typeface(fontOf(layer), weight.roundToInt(), axes.width, axes.height)
                            outlinePaint.typeface = typeface
                            outlinePaint.textAlign = Paint.Align.CENTER
                            glassPath.set(outlinePathOf(char.toString(), typeface, Paint.Align.CENTER))
                            glassPath.offset(center, 0f)
                            glassRun.op(glassPath, Path.Op.UNION)
                            ux += advance
                        }
                        if (!glassRun.isEmpty) {
                            if (timeGlassPaths.size >= MAX_TIME_GLASS_PATHS) {
                                val it = timeGlassPaths.entries.iterator()
                                if (it.hasNext()) {
                                    it.next()
                                    it.remove()
                                }
                            }
                            val stored = Path(glassRun)
                            timeGlassPaths[cacheLookupKey] = stored
                            cachedGlassPath = stored
                            cachedGlassKey = runKey
                        }
                    }
                }
                if (cachedGlassPath != null && cachedGlassKey != null) {
                    val baseAlpha = Color.alpha(color) * glassAlpha
                    val reveal = (if (glassCount > 0) glassAwake / glassCount else 1f) * backdropReveal
                    if (reveal < 1f) {
                        glassFill.shader = null
                        inked(glassFill, color, (baseAlpha * (1f - glassOutline) * (1f - reveal)).roundToInt())
                        canvas.drawPath(cachedGlassPath, glassFill)
                        uninked(glassFill)
                    }
                    drawGlassPath(canvas, cachedGlassPath, cachedGlassKey, color, baseAlpha * (1f - glassOutline) * reveal, tintOf(layer, FaceTextEffect.GLASS))
                    if (glassOutline > 0f) {
                        val safeSize = placement.size.takeIf { it > 0f } ?: BASE_SIZE
                        outlinePaint.strokeWidth = layer.outlineWidth * resources.displayMetrics.density * BASE_SIZE / safeSize
                        inked(outlinePaint, color, (baseAlpha * glassOutline).roundToInt())
                        canvas.drawPath(cachedGlassPath, outlinePaint)
                        uninked(outlinePaint)
                    }
                } else {
                    var x = 0f
                    var glassTypeface: Typeface? = null
                    if (glassUnion) {
                        glassRun.rewind()
                        glassKey.setLength(0)
                    }
                    text.forEachIndexed { charIndex, char ->
                        val advance = placement.advances.getOrElse(charIndex) { 0f } * BASE_SIZE
                        val glyphAdvance = if (charIndex < text.lastIndex) {
                            advance - placement.tracking * BASE_SIZE
                        } else {
                            advance
                        }
                        val center = x + glyphAdvance / 2f
                        val awake = awakeOf(order + charIndex)
                        val weight = weightOf(layer, placement.weight, awake)
                        val outline = outlineOf(layer, awake)
                        val axes = axesOf(layer, placement, awake)
                        val start = starts?.getOrNull(charIndex) ?: 0L
                        val change = if (start == 0L) 1f else ((now - start).toFloat() / CHANGE_DURATION)
                            .coerceIn(0f, 1f)
                        val old = previous?.getOrNull(charIndex)

                        if (change < 1f && old != null && old != char) {
                            animating = true
                            drawChange(
                                canvas, old.toString(), char.toString(), center, change, layer, weight, axes,
                                alpha, outline, color, placement.size, Paint.Align.CENTER, advance,
                                placement.capRatio * BASE_SIZE, awake
                            )
                        } else if (glassUnion) {
                            val typeface = FaceFont.typeface(fontOf(layer), weight.roundToInt(), axes.width, axes.height)
                            outlinePaint.typeface = typeface
                            outlinePaint.textAlign = Paint.Align.CENTER
                            glassPath.set(outlinePathOf(char.toString(), typeface, Paint.Align.CENTER))
                            glassPath.offset(center, 0f)
                            glassRun.op(glassPath, Path.Op.UNION)
                            glassKey.append(char).append(weight.roundToInt()).append(',').append(axes.width).append(',')
                                .append(axes.height).append(',').append(center.roundToInt()).append(';')
                            glassAlpha = max(glassAlpha, alpha)
                            glassOutline = max(glassOutline, outline)
                            glassAwake += awake
                            glassCount++
                            glassTypeface = typeface
                        } else {
                            drawText(canvas, char.toString(), center, 0f, layer, weight, axes, alpha, outline, color, placement.size, Paint.Align.CENTER, awake)
                        }
                        x += advance
                    }
                    if (glassUnion && glassTypeface != null && !glassRun.isEmpty) {
                        val baseAlpha = Color.alpha(color) * glassAlpha
                        val reveal = (if (glassCount > 0) glassAwake / glassCount else 1f) * backdropReveal
                        if (reveal < 1f) {
                            glassFill.shader = null
                            inked(glassFill, color, (baseAlpha * (1f - glassOutline) * (1f - reveal)).roundToInt())
                            canvas.drawPath(glassRun, glassFill)
                            uninked(glassFill)
                        }
                        drawGlassPath(canvas, glassRun, glassKey.toString(), color, baseAlpha * (1f - glassOutline) * reveal, tintOf(layer, FaceTextEffect.GLASS))
                        if (glassOutline > 0f) {
                            val safeSize = placement.size.takeIf { it > 0f } ?: BASE_SIZE
                            outlinePaint.strokeWidth = layer.outlineWidth * resources.displayMetrics.density * BASE_SIZE / safeSize
                            inked(outlinePaint, color, (baseAlpha * glassOutline).roundToInt())
                            canvas.drawPath(glassRun, outlinePaint)
                            uninked(outlinePaint)
                        }
                    }
                }
                order += text.length
            } else {
                val awake = baseAwake
                val weight = weightOf(layer, placement.weight, awake)
                val outline = outlineOf(layer, awake)
                val axes = axesOf(layer, placement, awake)
                val start = starts?.firstOrNull { it != 0L } ?: 0L
                val change = if (start == 0L) 1f else ((now - start).toFloat() / CHANGE_DURATION)
                    .coerceIn(0f, 1f)
                val changing = change < 1f && previous != null
                if (changing) animating = true
                paint.letterSpacing = placement.tracking
                outlinePaint.letterSpacing = placement.tracking
                val textColor = badgeTextColor(layer, color, awake)
                val cap = layer.maxEms
                val mode = layer.textOverflow
                val full = widthRatio * BASE_SIZE
                val scrolls = mode == FaceOverflow.MARQUEE || mode == FaceOverflow.FOLLOW
                val clipped = cap != null && scrolls && (widthRatio > cap || (changing && index in shownClipped))
                val viewport = if (clipped) cap * BASE_SIZE else null
                val following = viewport != null && mode == FaceOverflow.FOLLOW && layer.type == FaceLayerType.LYRIC_LINE
                val gap = MARQUEE_GAP * BASE_SIZE
                val offset = when {
                    viewport == null || changing -> 0f
                    following -> lyricScroll(layer, text, full, viewport, weight, axes)
                    else -> marqueeOffset(index, full + gap, now).also { if (sleepProgress == 0f) animating = true }
                }
                if (!changing) drawBadge(canvas, layer, viewport?.let { it / BASE_SIZE } ?: widthRatio, placement.capRatio, color, alpha, awake)
                val viewportSave = if (viewport != null) canvas.saveLayer(0f, -LYRIC_TOP * BASE_SIZE, viewport, LYRIC_BOTTOM * BASE_SIZE, null) else -1
                val lines = if (placement.lines > 1) wrappedLines(layer, text, placement) else null
                val step = placement.capRatio * BASE_SIZE * (placement.lineHeight + WRAP_GAP)
                val sung = if (layer.type == FaceLayerType.LYRIC_LINE && layer.karaoke) sungChars(text) else null

                val alignFactor = when (placement.align) {
                    FaceAlign.START -> 0f
                    FaceAlign.CENTER -> 0.5f
                    FaceAlign.END -> 1f
                }
                fun lineShift(line: String): Float {
                    if (alignFactor == 0f) return 0f
                    karaokePaint.typeface = FaceFont.typeface(fontOf(layer), weight.roundToInt(), axes.width, axes.height)
                    karaokePaint.letterSpacing = paint.letterSpacing
                    return (full - karaokePaint.measureText(line)).coerceAtLeast(0f) * alignFactor
                }

                val leftShift = ((shownLefts[index] ?: placement.left) - placement.left) / (scale * placement.stretchX).coerceAtLeast(MIN_SCALE)
                val oldShift = leftShift - (shownOffsets[index] ?: 0f)

                fun paintText(dx: Float) = canvas.withTranslation(dx, 0f) {
                    if (changing) {
                        val old = previous.orEmpty()
                        if (lines == null) {
                            drawChange(
                                this, old, text, 0f, change, layer, weight, axes, alpha, outline, color, placement.size, Paint.Align.LEFT, full,
                                placement.capRatio * BASE_SIZE, awake, oldDx = oldShift, oldSung = shownSung[index], newSung = sung
                            )
                        } else {
                            val oldLines = wrappedLines(layer, old, placement)
                            repeat(maxOf(lines.size, oldLines.size)) { row ->
                                val newLine = lines.getOrElse(row) { "" }
                                withTranslation(lineShift(newLine), row * step) {
                                    drawChange(this, oldLines.getOrElse(row) { "" }, newLine, 0f, change, layer, weight, axes, alpha, outline, color, placement.size, Paint.Align.LEFT, full, placement.capRatio * BASE_SIZE, awake)
                                }
                            }
                        }
                    } else if (lines == null) {
                        if (sung == null) {
                            drawText(this, text, 0f, 0f, layer, weight, axes, alpha, outline, textColor, placement.size, Paint.Align.LEFT, awake)
                        } else {
                            drawKaraoke(this, text, sung, layer, weight, axes, alpha, outline, textColor, placement.size, awake)
                        }
                    } else {
                        var consumed = 0
                        lines.forEachIndexed { row, line ->
                            val at = text.indexOf(line, consumed).takeIf { it >= 0 } ?: consumed
                            val local = sung?.let { (it - at).coerceIn(0f, line.length.toFloat()) }
                            withTranslation(lineShift(line), row * step) {
                                if (local == null) {
                                    drawText(this, line, 0f, 0f, layer, weight, axes, alpha, outline, textColor, placement.size, Paint.Align.LEFT, awake)
                                } else {
                                    drawKaraoke(this, line, local, layer, weight, axes, alpha, outline, textColor, placement.size, awake)
                                }
                            }
                            consumed = at + line.length
                        }
                    }
                }

                paintText(-offset)
                if (viewport != null && !following && offset > 0f) paintText(full + gap - offset)
                val startFade = if (offset > EDGE_EPSILON) 1f else 0f
                val endFade = if (viewport != null && following && offset >= full - viewport - EDGE_EPSILON) 0f else 1f
                val eased = if (changing) CHANGE_EASING.getInterpolation(change) else 1f
                if (!changing) {
                    shownStartFade[index] = startFade
                    shownEndFade[index] = endFade
                    shownOffsets[index] = offset
                    shownLefts[index] = placement.left
                    if (sung != null) shownSung[index] = sung else shownSung.remove(index)
                    if (viewport != null) shownClipped += index else shownClipped -= index
                }
                if (viewport != null) {
                    drawLyricFades(
                        canvas,
                        viewport,
                        lerp(shownStartFade[index] ?: startFade, startFade, eased),
                        lerp(shownEndFade[index] ?: endFade, endFade, eased)
                    )
                    canvas.restoreToCount(viewportSave)
                }
                paint.letterSpacing = 0f
                outlinePaint.letterSpacing = 0f
            }
            canvas.restore()
        }

        if (widgetsAboveDepth) {
            face.layers.forEachIndexed { index, layer -> if (FaceComposer.isClockLayer(layer.id)) drawLayer(index, layer) }
            drawingInk = null
            drawingBorderInk = null
            depthDrawer?.invoke(canvas) ?: drawDepth(canvas)
            face.layers.forEachIndexed { index, layer -> if (!FaceComposer.isClockLayer(layer.id)) drawLayer(index, layer) }
        } else {
            face.layers.forEachIndexed { index, layer -> drawLayer(index, layer) }
        }

        if (morphFrom != null) {
            if (SystemClock.uptimeMillis() - morphStart >= MORPH_DURATION) {
                morphFrom = null
                layoutRevision++
            }
            requestLayout()
            animating = true
        }
        drawingInk = null
        drawingBorderInk = null
        if (!widgetsAboveDepth) drawDepth(canvas)
        if (idleMoving) postOnAnimation { requestLayout() }
        if (animating || idleMoving) postInvalidateOnAnimation()
    }

    private fun snapshot(): Map<String, Placement> {
        val width = width.toFloat()
        val out = HashMap<String, Placement>(face.layers.size)
        for (i in face.layers.indices) {
            val layer = face.layers[i]
            val p = placement(i, width) ?: continue
            out[layer.id] = p
        }
        return out
    }

    private fun morph(id: String, target: Placement): Placement {
        val from = morphFrom ?: return target
        val raw = ((SystemClock.uptimeMillis() - morphStart).toFloat() / MORPH_DURATION).coerceIn(0f, 1f)
        if (raw >= 1f) return target
        val t = MORPH_EASING.getInterpolation(raw)
        val source = from[id] ?: return blend(target.hidden(), target, t)
        return blend(source, target, t)
    }

    private fun blend(from: Placement, to: Placement, t: Float): Placement {
        if (t <= 0f && from.hidden == to.hidden) return from
        if (t >= 1f) return to
        val advances = FloatArray(to.advances.size) { i -> lerp(from.advances.getOrElse(i) { 0f }, to.advances[i], t) }
        return Placement(
            left = lerp(from.left, to.left, t),
            top = lerp(from.top, to.top, t),
            size = lerp(from.size, to.size, t),
            alpha = lerp(from.alpha, to.alpha, t),
            rotation = lerp(from.rotation, to.rotation, t),
            capRatio = lerp(from.capRatio, to.capRatio, t),
            advances = advances,
            widthAxis = lerp(from.widthAxis, to.widthAxis, t),
            heightAxis = lerp(from.heightAxis, to.heightAxis, t),
            tracking = lerp(from.tracking, to.tracking, t),
            weight = lerp(from.weight, to.weight, t),
            color = ColorUtils.blendARGB(from.color, to.color, t),
            lineHeight = lerp(from.lineHeight, to.lineHeight, t),
            stretch = lerp(from.stretch, to.stretch, t),
            stretchX = lerp(from.stretchX, to.stretchX, t),
            effect = if (t < EFFECT_SWITCH) from.effect else to.effect,
            hidden = to.hidden,
            tiltX = lerp(from.tiltX, to.tiltX, t),
            tiltY = lerp(from.tiltY, to.tiltY, t),
            drop = lerp(from.drop, to.drop, t),
            widthRatio = sumFloats(advances)
        )
    }

    private fun sungChars(text: String): Float? {
        val now = SystemClock.elapsedRealtime()
        val line = LyricText.line(FaceLayerType.LYRIC_LINE, data, now) ?: return null
        val cut = text.endsWith(ELLIPSIS) && line.text.startsWith(text.removeSuffix(ELLIPSIS), ignoreCase = true)
        if (!cut && !line.text.equals(text, ignoreCase = true)) return null
        return LyricText.sung(line, LyricText.position(data, now)).coerceAtMost(text.length.toFloat())
    }

    private fun sungEdge(text: String, sung: Float, layer: FaceLayer, weight: Float, axes: Axes): Float {
        karaokePaint.typeface = FaceFont.typeface(fontOf(layer), weight.roundToInt(), axes.width, axes.height)
        karaokePaint.letterSpacing = paint.letterSpacing
        val whole = sung.toInt().coerceIn(0, text.length)
        var edge = karaokePaint.measureText(text, 0, whole)
        if (whole < text.length) edge += karaokePaint.measureText(text, whole, whole + 1) * (sung - whole)
        return edge
    }

    private fun lyricScroll(layer: FaceLayer, text: String, full: Float, viewport: Float, weight: Float, axes: Axes): Float {
        if (layer.type != FaceLayerType.LYRIC_LINE) return 0f
        val now = SystemClock.elapsedRealtime()
        val line = LyricText.line(layer.type, data, now)?.takeIf { it.text.equals(text, ignoreCase = true) } ?: return 0f
        val edge = sungEdge(text, LyricText.sung(line, LyricText.position(data, now)), layer, weight, axes)
        return (edge - viewport * LYRIC_LEAD).coerceIn(0f, (full - viewport).coerceAtLeast(0f))
    }

    private fun drawLyricFades(canvas: Canvas, viewport: Float, start: Float, end: Float) {
        val edge = minOf(LYRIC_FADE * BASE_SIZE, viewport / 4f)
        val top = -LYRIC_TOP * BASE_SIZE
        val bottom = LYRIC_BOTTOM * BASE_SIZE
        if (start > 0f) {
            fadePaint.shader = LinearGradient(0f, 0f, edge, 0f, fadeColor(start), Color.BLACK, Shader.TileMode.CLAMP)
            canvas.drawRect(-FADE_BLEED * BASE_SIZE, top, edge, bottom, fadePaint)
        }
        if (end > 0f) {
            fadePaint.shader = LinearGradient(viewport - edge, 0f, viewport, 0f, Color.BLACK, fadeColor(end), Shader.TileMode.CLAMP)
            canvas.drawRect(viewport - edge, top, viewport + FADE_BLEED * BASE_SIZE, bottom, fadePaint)
        }
        fadePaint.shader = null
    }

    private fun fadeColor(strength: Float): Int = Color.argb(((1f - strength.coerceIn(0f, 1f)) * OPAQUE).roundToInt(), 0, 0, 0)

    private fun drawKaraoke(
        canvas: Canvas,
        text: String,
        sung: Float,
        layer: FaceLayer,
        weight: Float,
        axes: Axes,
        alpha: Float,
        outline: Float,
        color: Int,
        size: Float,
        awake: Float
    ) {
        val edge = sungEdge(text, sung, layer, weight, axes)
        drawText(canvas, text, 0f, 0f, layer, weight, axes, alpha * UNSUNG_ALPHA, outline, color, size, Paint.Align.LEFT, awake)
        if (edge <= 0f) return
        canvas.withClip(-CLIP_EXTENT, -CLIP_EXTENT, edge, CLIP_EXTENT) {
            drawText(this, text, 0f, 0f, layer, weight, axes, alpha, outline, color, size, Paint.Align.LEFT, awake)
        }
    }

    private fun drawChange(
        canvas: Canvas,
        old: String,
        new: String,
        x: Float,
        change: Float,
        layer: FaceLayer,
        weight: Float,
        axes: Axes,
        alpha: Float,
        outline: Float,
        color: Int,
        size: Float,
        align: Paint.Align,
        cellWidth: Float,
        capHeight: Float,
        awake: Float,
        oldDx: Float = 0f,
        oldSung: Float? = null,
        newSung: Float? = null
    ) {
        val eased = CHANGE_EASING.getInterpolation(change)
        val thin = if (layer.sleepStyle.thin) layer.sleepWeight.toFloat() else weight
        val outWeight = lerp(weight, thin, eased)
        val inWeight = lerp(thin, weight, eased)
        val shift = CHANGE_SHIFT * BASE_SIZE
        val centerX = if (align == Paint.Align.CENTER) x else x + cellWidth / 2f
        val centerY = -capHeight / 2f

        fun draw(text: String, dy: Float, textWeight: Float, textAlpha: Float) {
            if (newSung == null) {
                drawText(canvas, text, x, dy, layer, textWeight, axes, textAlpha, outline, color, size, align, awake)
            } else {
                canvas.withTranslation(x, dy) { drawKaraoke(this, text, newSung, layer, textWeight, axes, textAlpha, outline, color, size, awake) }
            }
        }

        fun drawOld(dy: Float, textWeight: Float, textAlpha: Float) {
            if (oldSung == null) {
                drawText(canvas, old, x + oldDx, dy, layer, textWeight, axes, textAlpha, outline, color, size, align, awake)
            } else {
                canvas.withTranslation(x + oldDx, dy) { drawKaraoke(this, old, oldSung, layer, textWeight, axes, textAlpha, outline, color, size, awake) }
            }
        }

        when (layer.change) {
            FaceChangeStyle.NONE -> draw(new, 0f, weight, alpha)

            FaceChangeStyle.FADE -> {
                drawOld(0f, weight, alpha * (1f - eased))
                draw(new, 0f, weight, alpha * eased)
            }

            FaceChangeStyle.WEIGHT -> {
                drawOld(0f, outWeight, alpha * (1f - eased))
                draw(new, 0f, inWeight, alpha * eased)
            }

            FaceChangeStyle.SLIDE_UP, FaceChangeStyle.SLIDE_DOWN -> {
                val direction = if (layer.change == FaceChangeStyle.SLIDE_UP) 1f else -1f
                drawOld(-direction * shift * eased, outWeight, alpha * (1f - eased))
                draw(new, direction * shift * (1f - eased), inWeight, alpha * eased)
            }

            FaceChangeStyle.ROLL -> {
                val travel = capHeight * ROLL_TRAVEL
                canvas.withClip(
                    centerX - cellWidth / 2f,
                    -capHeight * ROLL_CLIP,
                    centerX + cellWidth / 2f,
                    capHeight * (ROLL_CLIP - 1f)
                ) {
                    drawOld(-travel * eased, weight, alpha)
                    draw(new, travel * (1f - eased), weight, alpha)
                }
            }

            FaceChangeStyle.FLIP -> {
                val first = change < 0.5f
                val half = if (first) 1f - eased * 2f else eased * 2f - 1f
                canvas.withScale(1f, half.coerceIn(0f, 1f), centerX, centerY) {
                    if (first) drawOld(0f, weight, alpha) else draw(new, 0f, weight, alpha)
                }
            }

            FaceChangeStyle.SCALE -> {
                val shrink = 1f - eased * SCALE_DELTA
                canvas.withScale(shrink, shrink, centerX, centerY) { drawOld(0f, outWeight, alpha * (1f - eased)) }
                val grow = 1f - (1f - eased) * SCALE_DELTA
                canvas.withScale(grow, grow, centerX, centerY) { draw(new, 0f, inWeight, alpha * eased) }
            }
        }
    }

    private fun outlinePathOf(text: String, typeface: Typeface, align: Paint.Align): Path {
        val key = OutlineKey(text, typeface, align, outlinePaint.letterSpacing)
        outlinePaths[key]?.let { return it }
        if (outlinePaths.size >= MAX_OUTLINE_PATHS) {
            val it = outlinePaths.entries.iterator()
            if (it.hasNext()) {
                it.next()
                it.remove()
            }
        }
        return Path().also { path ->
            outlinePaint.getTextPath(text, 0, text.length, 0f, 0f, path)
            path.op(emptyPath, Path.Op.UNION)
            outlinePaths[key] = path
        }
    }

    private fun ringPathOf(text: String, typeface: Typeface, align: Paint.Align, width: Float): Path {
        val key = RingKey(OutlineKey(text, typeface, align, outlinePaint.letterSpacing), width)
        ringPaths[key]?.let { return it }
        if (ringPaths.size >= MAX_OUTLINE_PATHS) {
            val it = ringPaths.entries.iterator()
            if (it.hasNext()) {
                it.next()
                it.remove()
            }
        }
        val glyph = outlinePathOf(text, typeface, align)
        ringStroker.strokeWidth = width
        return Path().also { ring ->
            ringStroker.getFillPath(glyph, ring)
            ring.op(glyph, Path.Op.DIFFERENCE)
            ringPaths[key] = ring
        }
    }

    private fun drawText(
        canvas: Canvas,
        text: String,
        x: Float,
        y: Float,
        layer: FaceLayer,
        weight: Float,
        axes: Axes,
        alpha: Float,
        outline: Float,
        color: Int,
        size: Float,
        align: Paint.Align,
        awake: Float = 1f
    ) {
        if (alpha <= 0f) return

        val typeface = FaceFont.typeface(fontOf(layer), weight.roundToInt(), axes.width, axes.height)
        val baseAlpha = Color.alpha(color) * alpha
        val fill = 1f - outline
        val density = resources.displayMetrics.density

        if (layer.shadow > 0f && awake > 0f) drawShadow(canvas, text, x, y, typeface, align, layer.shadow, baseAlpha * awake)
        if (fill > 0f && layer.stroke != null && awake > 0f && !layer.badge.filled) {
            outlinePaint.typeface = typeface
            outlinePaint.textAlign = align
            val sticker = colorOf(layer.stroke)
            val borderInk = drawingBorderInk
            if (borderInk == null) {
                stickerPaint.color = safeColorAlpha(sticker, Color.alpha(sticker) * alpha * fill * awake)
            } else {
                inkMatrix.setTranslate(-x, -y)
                borderInk.setLocalMatrix(inkMatrix)
                stickerPaint.shader = borderInk
                stickerPaint.color = safeColorAlpha(Color.WHITE, OPAQUE * alpha * fill * awake)
            }
            val path = ringPathOf(text, typeface, align, layer.strokeWidth * BASE_SIZE * 2f)
            canvas.withTranslation(x, y) { drawPath(path, stickerPaint) }
            stickerPaint.shader = null
        }
        if (fill > 0f) {
            paint.typeface = typeface
            paint.textAlign = align
            when (drawingEffect) {
                FaceTextEffect.SOLID -> {
                    inked(paint, color, (baseAlpha * fill).roundToInt())
                    canvas.drawText(text, x, y, paint)
                    uninked(paint)
                }

                FaceTextEffect.OVERLAP -> {
                    inked(paint, color, (baseAlpha * fill * OVERLAP_ALPHA).roundToInt())
                    canvas.drawText(text, x, y, paint)
                    uninked(paint)
                }

                FaceTextEffect.BLEND -> {
                    val clear = awake * backdropReveal
                    if (clear < 1f) {
                        inked(paint, color, (baseAlpha * fill * (1f - clear)).roundToInt())
                        canvas.drawText(text, x, y, paint)
                        uninked(paint)
                    }
                    val shader = if (clear > 0f) backdropShader(false) else null
                    if (shader != null) {
                        paint.shader = shader
                        paint.colorFilter = blendFilter
                        paint.color = safeColorAlpha(Color.WHITE, baseAlpha * fill * clear)
                        canvas.drawText(text, x, y, paint)
                        paint.colorFilter = null
                        paint.shader = null
                    }
                    val tint = if (shader == null) NO_BACKDROP_TINT else tintOf(layer, FaceTextEffect.BLEND)
                    inked(paint, color, (baseAlpha * fill * tint * clear).roundToInt())
                    canvas.drawText(text, x, y, paint)
                    uninked(paint)
                }

                FaceTextEffect.GLASS -> {
                    val clear = awake * backdropReveal
                    if (clear < 1f) {
                        inked(paint, color, (baseAlpha * fill * (1f - clear)).roundToInt())
                        canvas.drawText(text, x, y, paint)
                        uninked(paint)
                    }
                    drawGlass(canvas, text, x, y, typeface, align, color, baseAlpha * fill * clear, tintOf(layer, FaceTextEffect.GLASS))
                }
            }
        }
        if (outline > 0f) {
            outlinePaint.typeface = typeface
            outlinePaint.textAlign = align
            val safeSize = size.takeIf { it > 0f } ?: BASE_SIZE
            outlinePaint.strokeWidth = layer.outlineWidth * density * BASE_SIZE / safeSize
            inked(outlinePaint, color, (baseAlpha * outline).roundToInt(), x, y)
            val path = outlinePathOf(text, typeface, align)
            canvas.withTranslation(x, y) { drawPath(path, outlinePaint) }
            uninked(outlinePaint)
        }
    }

    private fun drawShadow(canvas: Canvas, text: String, x: Float, y: Float, typeface: Typeface, align: Paint.Align, strength: Float, alpha: Float) {
        val level = strength.coerceIn(0f, 1f)
        val radius = (BASE_SIZE * (SHADOW_MIN_RADIUS + SHADOW_RADIUS_RANGE * level)).roundToInt().coerceAtLeast(1)
        shadowPaint.maskFilter = shadowBlurs.getOrPut(radius) { BlurMaskFilter(radius.toFloat(), BlurMaskFilter.Blur.NORMAL) }
        shadowPaint.typeface = typeface
        shadowPaint.textAlign = align
        shadowPaint.color = ColorUtils.setAlphaComponent(Color.BLACK, (alpha * SHADOW_MAX_ALPHA * level).roundToInt().coerceIn(0, OPAQUE.toInt()))
        canvas.drawText(text, x, y + BASE_SIZE * SHADOW_DROP * level, shadowPaint)
    }

    private fun drawGlass(
        canvas: Canvas,
        text: String,
        x: Float,
        y: Float,
        typeface: Typeface,
        align: Paint.Align,
        color: Int,
        alpha: Float,
        tint: Float
    ) {
        outlinePaint.typeface = typeface
        outlinePaint.textAlign = align
        glassPath.set(outlinePathOf(text, typeface, align))
        glassPath.offset(x, y)
        val key = "$text|${System.identityHashCode(typeface)}|$align|${x.roundToInt()}|${y.roundToInt()}"
        drawGlassPath(canvas, glassPath, key, color, alpha, tint)
    }

    private fun drawGlassPath(canvas: Canvas, path: Path, key: String, color: Int, alpha: Float, tint: Float, text: Boolean = true) {
        if (alpha <= 0f || path.isEmpty) return
        val sx = glassStretchX
        val sy = glassStretchY
        if ((sx == 1f && sy == 1f) || sx <= 0f || sy <= 0f) {
            drawGlassShape(canvas, path, key, color, alpha, tint, text)
            return
        }
        glassStretchMatrix.setScale(sx, sy)
        glassStretched.set(path)
        glassStretched.transform(glassStretchMatrix)
        canvas.withScale(1f / sx, 1f / sy) {
            drawMatrix.preScale(1f / sx, 1f / sy)
            drawGlassShape(this, glassStretched, "$key|$sx|$sy", color, alpha, tint, text)
            drawMatrix.preScale(sx, sy)
        }
    }

    private fun drawGlassShape(canvas: Canvas, path: Path, key: String, color: Int, alpha: Float, tint: Float, text: Boolean) {
        val shader = backdropShader(true)
        if (text && shader != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val renderer = textGlassRenderer ?: TextGlassRenderer().also { textGlassRenderer = it }
            val ink = drawingInk
            val pixels = drawMatrix.mapRadius(1f).takeIf { it > 0f } ?: 1f
            val unit = resources.displayMetrics.density / pixels
            renderer.draw(canvas, path, key, shader, alpha.roundToInt(), color, if (ink == null) tint * TEXT_GLASS_TINT else 0f, TEXT_GLASS_RIM * unit, TEXT_GLASS_REFRACTION * unit, TEXT_GLASS_BLUR * unit, 1f - backdropDim)
            if (ink != null) {
                inked(glassFill, color, (alpha * tint).roundToInt())
                canvas.drawPath(path, glassFill)
                uninked(glassFill)
            }
            return
        }
        if (shader != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val renderer = glassRenderer ?: GlassRenderer().also { glassRenderer = it }
            val ink = drawingInk
            val pixels = drawMatrix.mapRadius(1f).takeIf { it > 0f } ?: 1f
            val bevel = min(BASE_SIZE * GLASS_BEVEL, GLASS_MAX_EDGE * resources.displayMetrics.density / pixels)
            renderer.draw(canvas, path, key, shader, alpha.roundToInt(), color, if (ink == null) tint else 0f, bevel)
            if (ink != null) {
                inked(glassFill, color, (alpha * tint).roundToInt())
                canvas.drawPath(path, glassFill)
                uninked(glassFill)
            }
            return
        }
        if (shader != null) {
            glassFill.shader = shader
            glassFill.colorFilter = glassFilter
            glassFill.alpha = alpha.roundToInt()
            canvas.drawPath(path, glassFill)
            glassFill.colorFilter = null
            glassFill.shader = null
        }
        inked(glassFill, color, (alpha * if (shader == null) NO_BACKDROP_TINT else tint).roundToInt())
        canvas.drawPath(path, glassFill)
        uninked(glassFill)
    }

    private fun inkOf(value: String?, widthRatio: Float, capRatio: Float, sleepColor: Int?): Shader? {
        if (aodProgress >= 1f) return null
        val gradient = FaceGradient.parse(value) ?: return null
        val dimStep = (aodProgress * DIM_STEPS).roundToInt()
        val key = InkKey(value.orEmpty(), widthRatio, capRatio, sleepColor, dimStep, FaceColors.paletteVersion)
        inkCache[key]?.let { return it }
        val width = widthRatio * BASE_SIZE
        val height = capRatio * BASE_SIZE
        val radians = Math.toRadians(gradient.angle.toDouble())
        val dx = cos(radians).toFloat()
        val dy = sin(radians).toFloat()
        val half = (abs(width * dx) + abs(height * dy)) / 2f
        val centerX = width / 2f
        val centerY = -height / 2f
        val colors = IntArray(gradient.stops.size) { stop ->
            val base = colorOf(gradient.stops[stop])
            if (sleepColor == null) base else ColorUtils.blendARGB(base, sleepColor, aodProgress)
        }
        val shader = LinearGradient(centerX - dx * half, centerY - dy * half, centerX + dx * half, centerY + dy * half, colors, null, Shader.TileMode.CLAMP)
        if (inkCache.size >= MAX_INK_CACHE) inkCache.remove(inkCache.keys.first())
        inkCache[key] = shader
        return shader
    }

    private fun safeAlpha(value: Float): Int =
        if (value.isFinite()) value.roundToInt().coerceIn(0, 255) else 0

    private fun safeAlpha(value: Int): Int = value.coerceIn(0, 255)

    private fun safeColorAlpha(color: Int, alpha: Int): Int =
        ColorUtils.setAlphaComponent(color, safeAlpha(alpha))

    private fun safeColorAlpha(color: Int, alpha: Float): Int =
        ColorUtils.setAlphaComponent(color, safeAlpha(alpha))

    private fun inked(target: Paint, color: Int, alpha: Int, dx: Float = 0f, dy: Float = 0f) {
        val ink = drawingInk
        val safeA = safeAlpha(alpha)
        if (ink == null) {
            target.color = safeColorAlpha(color, safeA)
            return
        }
        inkMatrix.setTranslate(-dx, -dy)
        ink.setLocalMatrix(inkMatrix)
        target.shader = ink
        target.color = safeColorAlpha(Color.WHITE, safeA)
    }

    private fun uninked(target: Paint) {
        if (drawingInk != null) target.shader = null
    }

    private fun monoFilter(amount: Float): ColorMatrixColorFilter {
        val key = (amount * MONO_STEPS).roundToInt()
        monoFilters[key]?.let { return it }
        return ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(1f - key / MONO_STEPS) }).also { monoFilters[key] = it }
    }

    private fun drawImage(canvas: Canvas, layer: FaceLayer, widthRatio: Float, capRatio: Float, alpha: Float) {
        val bitmap = FaceImages.get(layer.format) ?: return
        val shader = imageShaders.getOrPut(bitmap) {
            BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).linear()
        }
        drawBitmap(canvas, layer, bitmap, shader, widthRatio, capRatio, alpha)
    }

    private fun drawArt(canvas: Canvas, layer: FaceLayer, widthRatio: Float, capRatio: Float, color: Int, alpha: Float, now: Long): Boolean {
        val current = FaceImages.mediaArt
        if (current !== artShown) {
            artPrevious = artShown
            artShown = current
            artStart = now
            artShaders.keys.retainAll(setOfNotNull(artShown, artPrevious))
        }
        val progress = if (artStart == 0L) 1f else ((now - artStart) / ART_FADE_MS).coerceIn(0f, 1f)
        if (progress < 1f) drawArtLayer(canvas, layer, artPrevious, widthRatio, capRatio, color, alpha * (1f - progress))
        drawArtLayer(canvas, layer, current, widthRatio, capRatio, color, alpha * progress)
        return progress < 1f
    }

    private fun drawArtLayer(canvas: Canvas, layer: FaceLayer, bitmap: Bitmap?, widthRatio: Float, capRatio: Float, color: Int, alpha: Float) {
        if (alpha <= 0f) return
        if (bitmap != null) {
            if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) return
            val shader = artShaders.getOrPut(bitmap) {
                BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).linear()
            }
            drawBitmap(canvas, layer, bitmap, shader, widthRatio, capRatio, alpha)
            return
        }
        val width = widthRatio * BASE_SIZE
        val height = capRatio * BASE_SIZE
        if (width <= 0f || height <= 0f) return
        val corner = min(width, height) * layer.radius.coerceIn(0f, 0.5f)
        cardRect.set(0f, -height, width, 0f)
        artPaint.typeface = null
        artPaint.color = color
        artPaint.alpha = safeAlpha(alpha * ART_FILL_ALPHA * OPAQUE)
        canvas.drawRoundRect(cardRect, corner, corner, artPaint)
        artPaint.typeface = FaceFont.typeface(ART_GLYPH_FONT, ART_GLYPH_WEIGHT, ART_GLYPH_WIDTH, ART_GLYPH_HEIGHT)
        artPaint.textAlign = Paint.Align.CENTER
        artPaint.textSize = min(width, height) * ART_GLYPH_SIZE
        artPaint.alpha = safeAlpha(alpha * ART_GLYPH_ALPHA * OPAQUE)
        val metrics = artPaint.fontMetrics
        canvas.drawText(FaceGlyphs.MUSIC, width / 2f, -height / 2f - (metrics.ascent + metrics.descent) / 2f, artPaint)
    }

    private fun drawBitmap(
        canvas: Canvas,
        layer: FaceLayer,
        bitmap: Bitmap,
        shader: BitmapShader,
        widthRatio: Float,
        capRatio: Float,
        alpha: Float
    ) {
        if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) return
        val width = widthRatio * BASE_SIZE
        val height = capRatio * BASE_SIZE
        if (width <= 0f || height <= 0f) return
        val corner = min(width, height) * layer.radius.coerceIn(0f, 0.5f)
        cardRect.set(0f, -height, width, 0f)
        cardPath.rewind()
        cardPath.addRoundRect(cardRect, corner, corner, Path.Direction.CW)
        val bitmapWidth = bitmap.width.toFloat()
        val bitmapHeight = bitmap.height.toFloat()
        val target = width / height
        if (bitmapWidth / bitmapHeight > target) {
            val crop = bitmapHeight * target
            imageBounds.set((bitmapWidth - crop) / 2f, 0f, (bitmapWidth + crop) / 2f, bitmapHeight)
        } else {
            val crop = bitmapWidth / target
            imageBounds.set(0f, (bitmapHeight - crop) / 2f, bitmapWidth, (bitmapHeight + crop) / 2f)
        }
        imageMatrix.setRectToRect(imageBounds, cardRect, Matrix.ScaleToFit.FILL)
        imagePaint.colorFilter = if (layer.sleepMono && aodProgress > 0f) monoFilter(aodProgress) else null
        shader.setLocalMatrix(imageMatrix)
        imagePaint.shader = shader
        imagePaint.alpha = safeAlpha(alpha * OPAQUE)
        canvas.drawPath(cardPath, imagePaint)
        imagePaint.shader = null
        imagePaint.colorFilter = null
    }

    private fun drawCard(
        canvas: Canvas,
        layer: FaceLayer,
        widthRatio: Float,
        capRatio: Float,
        color: Int,
        alpha: Float,
        outline: Float,
        awake: Float,
        size: Float
    ) {
        val width = widthRatio * BASE_SIZE
        val height = capRatio * BASE_SIZE
        if (width <= 0f || height <= 0f) return
        val corner = min(width, height) * layer.radius.coerceIn(0f, 0.5f)
        cardRect.set(0f, -height, width, 0f)
        cardPath.rewind()
        cardPath.addRoundRect(cardRect, corner, corner, Path.Direction.CW)
        val baseAlpha = Color.alpha(color) * alpha
        val fill = (1f - outline) * awake
        if (fill > 0f) {
            when (drawingEffect) {
                FaceTextEffect.SOLID -> {
                    inked(glassFill, color, (baseAlpha * fill).roundToInt())
                    canvas.drawPath(cardPath, glassFill)
                    uninked(glassFill)
                }

                FaceTextEffect.OVERLAP -> {
                    inked(glassFill, color, (baseAlpha * fill * OVERLAP_ALPHA).roundToInt())
                    canvas.drawPath(cardPath, glassFill)
                    uninked(glassFill)
                }

                FaceTextEffect.BLEND -> {
                    val shader = backdropShader(false)
                    if (shader != null) {
                        glassFill.shader = shader
                        glassFill.colorFilter = blendFilter
                        glassFill.color = safeColorAlpha(Color.WHITE, baseAlpha * fill * backdropReveal)
                        canvas.drawPath(cardPath, glassFill)
                        glassFill.colorFilter = null
                        glassFill.shader = null
                    }
                    val tint = tintOf(layer, FaceTextEffect.BLEND)
                    if (shader == null) glassFill.color = cardFallback(color, tint, baseAlpha * fill) else inked(glassFill, color, (baseAlpha * fill * tint * backdropReveal).roundToInt())
                    canvas.drawPath(cardPath, glassFill)
                    uninked(glassFill)
                }

                FaceTextEffect.GLASS -> if (backdropShader(true) == null) {
                    drawCardFallback(canvas, color, tintOf(layer, FaceTextEffect.GLASS), baseAlpha * fill, height)
                } else {
                    val key = "card|${width.roundToInt()}|${height.roundToInt()}|${corner.roundToInt()}"
                    drawGlassPath(canvas, cardPath, key, color, baseAlpha * fill * backdropReveal, tintOf(layer, FaceTextEffect.GLASS), false)
                }
            }
        }
        if (outline > 0f) {
            val safeSize = size.takeIf { it > 0f } ?: BASE_SIZE
            outlinePaint.strokeWidth = layer.outlineWidth * resources.displayMetrics.density * BASE_SIZE / safeSize
            outlinePaint.color = safeColorAlpha(color, baseAlpha * outline)
            val inset = (outlinePaint.strokeWidth / 2f).coerceAtMost(min(width, height) / 2f)
            cardRect.set(inset, -height + inset, max(inset, width - inset), -inset)
            val inner = (corner - inset).coerceAtLeast(0f)
            cardPath.rewind()
            cardPath.addRoundRect(cardRect, inner, inner, Path.Direction.CW)
            canvas.drawPath(cardPath, outlinePaint)
        }
    }

    private fun cardFallback(color: Int, tint: Float, alpha: Float): Int =
        safeColorAlpha(ColorUtils.blendARGB(Color.WHITE, color, tint), alpha * max(CARD_FALLBACK, tint * FALLBACK_TINT))

    private fun drawCardFallback(canvas: Canvas, color: Int, tint: Float, alpha: Float, height: Float) {
        glassFill.color = cardFallback(color, tint, alpha)
        canvas.drawPath(cardPath, glassFill)
        val strength = if (OPAQUE > 0f) (alpha / OPAQUE).coerceIn(0f, 1f) else 0f
        val topAlpha = safeAlpha(OPAQUE * RIM_TOP * strength)
        val bottomAlpha = safeAlpha(OPAQUE * RIM_BOTTOM * strength)
        val safeHeight = height.coerceAtLeast(0.01f)
        val heightBits = (safeHeight * 4f).roundToInt().toLong()
        val shaderKey = (heightBits shl 16) or (topAlpha.toLong() shl 8) or bottomAlpha.toLong()
        val shader = cardRimShaders[shaderKey] ?: LinearGradient(
            0f, -safeHeight, 0f, 0f,
            safeColorAlpha(Color.WHITE, topAlpha),
            safeColorAlpha(Color.WHITE, bottomAlpha),
            Shader.TileMode.CLAMP
        ).also { created ->
            if (cardRimShaders.size >= MAX_RIM_SHADERS) {
                val it = cardRimShaders.entries.iterator()
                if (it.hasNext()) {
                    it.next()
                    it.remove()
                }
            }
            cardRimShaders[shaderKey] = created
        }
        rimPaint.strokeWidth = BASE_SIZE * RIM_WIDTH
        rimPaint.shader = shader
        canvas.drawPath(cardPath, rimPaint)
        rimPaint.shader = null
    }

    private fun drawGauge(canvas: Canvas, layer: FaceLayer, widthRatio: Float, capRatio: Float, color: Int, alpha: Float, weight: Float) {
        val progress = (FaceValues.progress(layer, data) ?: 0f).coerceIn(0f, 1f)
        val width = widthRatio * BASE_SIZE
        val height = capRatio * BASE_SIZE
        if (width <= 0f || height <= 0f) return
        val baseAlpha = Color.alpha(color) * alpha
        val track = safeColorAlpha(color, baseAlpha * GAUGE_TRACK)
        if (layer.aspect > BAR_ASPECT) {
            gaugePaint.strokeWidth = height * weight / layer.weight.coerceAtLeast(1)
            val y = -height / 2f
            val inset = (gaugePaint.strokeWidth / 2f).coerceAtMost(width / 2f)
            gaugePaint.color = track
            canvas.drawLine(inset, y, max(inset, width - inset), y, gaugePaint)
            if (progress > 0f) {
                inked(gaugePaint, color, baseAlpha.roundToInt())
                canvas.drawLine(inset, y, inset + (max(0f, width - inset * 2f)) * progress, y, gaugePaint)
                uninked(gaugePaint)
            }
            return
        }
        val stroke = width * layer.strokeWidth * weight / layer.weight.coerceAtLeast(1)
        val inset = (stroke / 2f).coerceAtMost(min(width, height) / 2f)
        cardRect.set(inset, -height + inset, max(inset, width - inset), -inset)
        gaugePaint.strokeWidth = stroke
        gaugePaint.color = track
        canvas.drawArc(cardRect, GAUGE_START, GAUGE_SWEEP, false, gaugePaint)
        if (progress > 0f) {
            inked(gaugePaint, color, baseAlpha.roundToInt())
            canvas.drawArc(cardRect, GAUGE_START, GAUGE_SWEEP * progress, false, gaugePaint)
            uninked(gaugePaint)
        }
    }

    private fun drawBadge(canvas: Canvas, layer: FaceLayer, widthRatio: Float, capRatio: Float, color: Int, alpha: Float, awake: Float) {
        if (layer.badge == FaceBadge.NONE) return
        val badgeColor = layer.badgeColor?.let { ColorUtils.blendARGB(colorOf(it), color, aodProgress) } ?: color
        val pad = layer.badgePadding * BASE_SIZE
        val width = widthRatio * BASE_SIZE
        val height = capRatio * BASE_SIZE
        if (width <= 0f || height <= 0f) return
        val filled = layer.badge.filled
        val circle = layer.badge == FaceBadge.CIRCLE || layer.badge == FaceBadge.CIRCLE_FILLED
        badgePaint.strokeWidth = BADGE_STROKE * BASE_SIZE
        if (circle) {
            val radius = max(width, height) / 2f + pad
            if (filled && awake > 0f) {
                badgePaint.style = Paint.Style.FILL
                badgePaint.color = safeColorAlpha(badgeColor, Color.alpha(badgeColor) * alpha * awake)
                canvas.drawCircle(width / 2f, -height / 2f, radius, badgePaint)
            }
            badgePaint.style = Paint.Style.STROKE
            badgePaint.color = safeColorAlpha(badgeColor, Color.alpha(badgeColor) * alpha)
            canvas.drawCircle(width / 2f, -height / 2f, radius, badgePaint)
        } else {
            badgeRect.set(-pad * BADGE_PILL_SIDE, -height - pad, width + pad * BADGE_PILL_SIDE, pad)
            val corner = badgeRect.height() / 2f
            if (filled && awake > 0f) {
                badgePaint.style = Paint.Style.FILL
                badgePaint.color = safeColorAlpha(badgeColor, Color.alpha(badgeColor) * alpha * awake)
                canvas.drawRoundRect(badgeRect, corner, corner, badgePaint)
            }
            badgePaint.style = Paint.Style.STROKE
            badgePaint.color = safeColorAlpha(badgeColor, Color.alpha(badgeColor) * alpha)
            canvas.drawRoundRect(badgeRect, corner, corner, badgePaint)
        }
    }

    private fun badgeTextColor(layer: FaceLayer, color: Int, awake: Float): Int {
        if (!layer.badge.filled) return color
        val ink = layer.stroke?.let(colorOf) ?: Color.BLACK
        return ColorUtils.blendARGB(color, ink, awake)
    }

    private fun drawHand(canvas: Canvas, layer: FaceLayer, color: Int, alpha: Float, weight: Float) {
        val minute = handMinute
        val angle = if (layer.type == FaceLayerType.HAND_HOUR) {
            ((handHour % HOURS_ON_DIAL) + minute / MINUTES_PER_HOUR) * DEGREES_PER_HOUR
        } else {
            minute * DEGREES_PER_MINUTE
        }
        val centerX = BASE_SIZE / 2f
        val centerY = -BASE_SIZE / 2f
        inked(handPaint, color, (Color.alpha(color) * alpha).roundToInt())
        handPaint.strokeWidth = BASE_SIZE * HAND_THICKNESS * weight / MAX_WEIGHT
        canvas.withRotation(angle, centerX, centerY) {
            drawLine(centerX, centerY, centerX, centerY - BASE_SIZE * layer.handLength, handPaint)
        }
        uninked(handPaint)
    }

    fun playChange() {
        face.layers.forEachIndexed { index, layer ->
            val text = texts[index] ?: return@forEachIndexed
            if (!layer.isTime) return@forEachIndexed
            val old = text.map { char ->
                if (char.isDigit()) '0' + (char - '0' + 9) % 10 else char
            }.joinToString("")
            startChange(index, old, text)
        }
        invalidate()
    }

    fun setBackdrop(bitmap: Bitmap?) {
        val blurred = bitmap?.let(BackdropCache::of)
        blendBitmap = blurred?.blend
        glassBitmap = blurred?.glass
        blendShader = blendBitmap?.let { BitmapShader(it, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }
        dimmedGlass = null
        dimmedBlend = null
        glassShader = glassBitmap?.let { bitmap ->
            BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).linear()
        }
        invalidate()
    }

    var widgetsAboveDepth = false
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    var depthDrawer: ((Canvas) -> Unit)? = null

    fun setDepth(bitmap: Bitmap?, opacity: Float, widgetsFront: Boolean = false) {
        widgetsAboveDepth = widgetsFront
        if (depthBitmap === bitmap && depthOpacity == opacity) return
        depthBitmap = bitmap
        depthOpacity = opacity.coerceIn(0f, 1f)
        invalidate()
    }

    private fun drawDepth(canvas: Canvas) {
        val bitmap = depthBitmap ?: return
        if (backdropFrame.isEmpty) return
        val asleep = max(aodProgress, sleepProgress)
        val alpha = depthOpacity * (1f - asleep / DEPTH_FADE).coerceIn(0f, 1f)
        if (alpha <= 0f) return
        depthPaint.alpha = (alpha * OPAQUE).roundToInt()
        canvas.drawBitmap(bitmap, null, backdropFrame, depthPaint)
    }

    fun setBackdropFrame(frame: RectF) {
        if (backdropFrame == frame) return
        backdropFrame.set(frame)
        invalidate()
    }

    private fun fontOf(layer: FaceLayer): String {
        if (!layer.isIcon) return layer.font
        val tile = layer.tile
        val fill = if (tile != null && tile.media == null && data.tileState(tile) == FaceData.TILE_OFF) 0 else 1
        val rawFont = layer.font
        if (rawFont.isEmpty()) return if (fill == 1) ICON_FONT_FILLED else ICON_FONT_UNFILLED
        val separator = if (rawFont.contains('?')) '&' else '?'
        return "$rawFont${separator}FILL=$fill"
    }

    private fun isTileOn(layer: FaceLayer): Boolean = layer.tile?.let { tile ->
        if (tile.media != null) tile == FaceTile.MEDIA && data.tileState(tile) == FaceData.TILE_ON else data.tileState(tile) != FaceData.TILE_OFF
    } == true

    private fun tintOf(layer: FaceLayer, effect: FaceTextEffect): Float =
        (layer.activeTint?.takeIf { isTileOn(layer) } ?: layer.effectTint) ?: effect.defaultTint

    private fun activeColorOf(layer: FaceLayer): Int? = layer.activeColor?.takeIf { isTileOn(layer) }?.let(colorOf)

    private fun groupOf(id: String): String = FaceComposer.itemOf(id)?.toString() ?: CLOCK_GROUP

    private fun tileAlpha(layer: FaceLayer): Float {
        val tile = layer.tile ?: return 1f
        if (layer.type != FaceLayerType.TILE) return 1f
        return if (data.tileState(tile) == FaceData.TILE_OFF) TILE_OFF_ALPHA else 1f
    }

    override fun performClick(): Boolean = super.performClick()

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (onTileTap == null && onMediaAction == null) return super.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                pressedLayer = touchTargetAt(event.x, event.y)
                swiping = false
                downX = event.x
                downY = event.y
                return pressedLayer != null
            }

            MotionEvent.ACTION_MOVE -> {
                val layer = pressedLayer ?: return false
                if (!swiping && isMedia(layer)) {
                    val dx = event.x - downX
                    val slop = ViewConfiguration.get(context).scaledTouchSlop
                    if (abs(dx) > slop && abs(dx) > abs(event.y - downY)) {
                        swiping = true
                        parent?.requestDisallowInterceptTouchEvent(true)
                    }
                }
                return true
            }

            MotionEvent.ACTION_UP -> {
                val layer = pressedLayer ?: return false
                pressedLayer = null
                val dx = event.x - downX
                if (swiping) {
                    swiping = false
                    if (abs(dx) >= SWIPE_DISTANCE * resources.displayMetrics.density) {
                        performHapticFeedback(HapticFeedbackConstants.GESTURE_END)
                        val forward = (dx < 0f) != (layoutDirection == LAYOUT_DIRECTION_RTL)
                        onMediaAction?.invoke(if (forward) MediaAction.NEXT else MediaAction.PREVIOUS)
                    }
                    return true
                }
                val slop = ViewConfiguration.get(context).scaledTouchSlop
                if (abs(dx) < slop && abs(event.y - downY) < slop && touchTargetAt(event.x, event.y) == layer) {
                    performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                    performClick()
                    activate(layer)
                }
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                pressedLayer = null
                swiping = false
            }
        }
        return pressedLayer != null
    }

    private fun activate(layer: FaceLayer) {
        val tile = layer.tile
        val action = tile?.media ?: MediaAction.TOGGLE.takeIf { layer.type in MEDIA_LAYERS }
        when {
            action != null -> onMediaAction?.invoke(action)
            tile != null -> onTileTap?.invoke(tile)
        }
    }

    private fun isMedia(layer: FaceLayer): Boolean = layer.tile?.media != null || layer.type in MEDIA_LAYERS

    private fun touchTargetAt(x: Float, y: Float): FaceLayer? {
        val rects = layerRects()
        return face.layers.lastOrNull { layer ->
            val reachable = if (isMedia(layer)) onMediaAction != null else layer.tile != null && onTileTap != null
            reachable && groupOf(layer.id) !in idleGroups && rects[layer.id]?.let { rect ->
                val pad = rect.height() * TILE_TOUCH_PAD
                x >= rect.left - pad && x <= rect.right + pad && y >= rect.top - pad && y <= rect.bottom + pad
            } == true
        }
    }

    private fun isSymbol(layer: FaceLayer): Boolean =
        if (layer.isIcon) (layer.font.isEmpty() || layer.font.startsWith(ICON_FONT)) else layer.font.startsWith(ICON_FONT)

    fun layerExtents(): Map<String, RectF> {
        val width = width.toFloat()
        if (width <= 0f) return emptyMap()
        val out = HashMap<String, RectF>(face.layers.size)
        for (index in face.layers.indices) {
            val layer = face.layers[index]
            val placement = placement(index, width) ?: continue
            if (placement.alpha <= 0f) continue
            out[layer.id] = RectF().also { extentOf(layer.id, placement, it) }
        }
        return out
    }

    fun layerRects(includeHidden: Boolean = false): Map<String, RectF> {
        val width = width.toFloat()
        if (width <= 0f) return emptyMap()
        val shown = if (includeHidden) editedStates(width).first else emptyMap()
        val out = HashMap<String, RectF>(face.layers.size)
        for (index in face.layers.indices) {
            val layer = face.layers[index]
            val placement = placement(index, width) ?: continue
            if (placement.alpha <= 0f && (!includeHidden || layer.id !in shown)) continue
            out[layer.id] = boundsOf(placement)
        }
        return out
    }

    fun missingLayerRects(): Map<String, RectF> {
        val width = width.toFloat()
        if (width <= 0f) return emptyMap()
        val (shown, other) = editedStates(width)
        val rects = layerRects(includeHidden = true)
        val missing = face.layers.filter { it.id !in shown && it.id in other }
        if (missing.isEmpty()) return emptyMap()
        return missing.groupBy { groupOf(it.id) }.flatMap { (group, layers) ->
            val common = rects.keys.filter { groupOf(it) == group && it in other }
            val target = unionOf(common.mapNotNull { rects[it] }) ?: return@flatMap emptyList()
            val source = unionOf(common.mapNotNull { other[it]?.let(::boundsOf) }) ?: return@flatMap emptyList()
            val scale = if (source.width() > 0f) target.width() / source.width() else 1f
            layers.mapNotNull { layer ->
                val placement = other[layer.id] ?: return@mapNotNull null
                val rect = boundsOf(placement)
                layer.id to RectF(
                    target.left + (rect.left - source.left) * scale,
                    target.top + (rect.top - source.top) * scale,
                    target.left + (rect.right - source.left) * scale,
                    target.top + (rect.bottom - source.top) * scale
                )
            }
        }.toMap()
    }

    private fun editedStates(width: Float): Pair<Map<String, Placement>, Map<String, Placement>> {
        val (small, large) = frames(width)
        val showsLarge = largeProgress >= HALF_PROGRESS
        val shownLarge = if (aodProgress < HALF_PROGRESS) large else aodLargeFrames ?: large
        val shownSmall = if (aodProgress < HALF_PROGRESS) small else aodSmallFrames ?: small
        return if (showsLarge) shownLarge to shownSmall else shownSmall to shownLarge
    }

    private fun boundsOf(placement: Placement): RectF = RectF(
        placement.left,
        placement.top,
        placement.left + placement.widthRatio * placement.stretchX * placement.size,
        placement.top + placement.size * placement.capRatio * placement.stretch * placement.lineHeight
    )

    private fun unionOf(boxes: List<RectF>): RectF? {
        if (boxes.isEmpty()) return null
        return RectF(boxes.minOf { it.left }, boxes.minOf { it.top }, boxes.maxOf { it.right }, boxes.maxOf { it.bottom })
    }

    private fun backdropShader(glass: Boolean): Shader? {
        val bitmap = (if (glass) glassBitmap else blendBitmap) ?: return null
        if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) return null
        val shader = (if (glass) glassShader else blendShader) ?: return null
        if (backdropFrame.isEmpty) return null
        backdropSrcRect.set(0f, 0f, bitmap.width.toFloat(), bitmap.height.toFloat())
        shaderMatrix.setRectToRect(
            backdropSrcRect,
            backdropFrame,
            Matrix.ScaleToFit.FILL
        )
        if (!drawMatrix.invert(inverseMatrix)) return null
        shaderMatrix.postConcat(inverseMatrix)
        shader.setLocalMatrix(shaderMatrix)
        if (backdropDim <= 0f) return shader
        val cached = if (glass) dimmedGlass else dimmedBlend
        if (cached != null) return cached
        val overlay = safeColorAlpha(backdropDimColor, backdropDim * OPAQUE)
        return ComposeShader(shader, LinearGradient(0f, 0f, 0f, 1f, overlay, overlay, Shader.TileMode.CLAMP), PorterDuff.Mode.SRC_OVER).also {
            if (glass) dimmedGlass = it else dimmedBlend = it
        }
    }

    private fun revealOf(now: Long): Float {
        if (aodProgress > 0f && ambient) {
            revealStart = REVEAL_PENDING
            return 0f
        }
        if (revealStart == REVEAL_PENDING) revealStart = now
        if (revealStart == 0L) return 1f
        val raw = ((now - revealStart).toFloat() / BACKDROP_REVEAL_MS).coerceIn(0f, 1f)
        if (raw >= 1f) revealStart = 0L
        return REVEAL_EASING.getInterpolation(raw)
    }

    fun setBackdropDim(amount: Float, color: Int) {
        val value = (amount * DIM_STEPS).roundToInt() / DIM_STEPS
        if (value == backdropDim && color == backdropDimColor) return
        backdropDim = value
        backdropDimColor = color
        dimmedGlass = null
        dimmedBlend = null
        invalidate()
    }

    private fun awakeOf(order: Int): Float {
        val delay = order * WAKE_STAGGER
        val awake = ((1f - sleepProgress - delay) / (1f - WAKE_STAGGER * MAX_STAGGER_STEPS))
            .coerceIn(0f, 1f)
        return WAKE_EASING.getInterpolation(awake)
    }

    private fun weightOf(layer: FaceLayer, base: Float, awake: Float): Float {
        if (!layer.sleepStyle.thin) return base
        return lerp(layer.sleepWeight.toFloat(), base, awake)
    }

    private fun axesOf(layer: FaceLayer, placement: Placement, awake: Float): Axes {
        val width = layer.sleepWidth?.let { lerp(it.toFloat(), placement.widthAxis, awake) }
            ?: placement.widthAxis
        val height = layer.sleepHeight?.let { lerp(it.toFloat(), placement.heightAxis, awake) }
            ?: placement.heightAxis
        return Axes(width.roundToInt(), height.roundToInt())
    }

    private fun outlineOf(layer: FaceLayer, awake: Float): Float {
        val awakeOutline = if (layer.outline) 1f else 0f
        val sleepOutline = if (layer.sleepStyle.outline) 1f else awakeOutline
        return lerp(sleepOutline, awakeOutline, awake)
    }

    fun aodStrokePx(): Float {
        val width = width.toFloat()
        if (width <= 0f) return 0f
        val density = resources.displayMetrics.density
        var thickest = 0f
        face.layers.forEachIndexed { index, layer ->
            if (layer.sleepStyle.hide) return@forEachIndexed
            val placement = placement(index, width) ?: return@forEachIndexed
            if (placement.alpha <= 0f) return@forEachIndexed
            val size = placement.size
            val stroke = when {
                layer.isHand -> size * HAND_THICKNESS * layer.sleepWeight / MAX_WEIGHT
                outlineOf(layer, 0f) >= 1f -> layer.outlineWidth * density
                layer.sleepStyle.thin && FaceFont.hasWeightAxis(fontOf(layer)) -> size * layer.sleepWeight * STEM_PER_WEIGHT
                FaceFont.hasWeightAxis(fontOf(layer)) -> size * layer.weight * STEM_PER_WEIGHT
                else -> size * STATIC_STEM
            }
            val badge = if (layer.badge != FaceBadge.NONE) size * BADGE_STROKE else 0f
            thickest = max(thickest, max(stroke, badge))
        }
        return thickest
    }

    private fun startChange(index: Int, old: String, new: String) {
        previousTexts[index] = old
        val now = SystemClock.uptimeMillis()
        changeStarts[index] = LongArray(new.length) { charIndex ->
            if (old.getOrNull(charIndex) == new[charIndex]) 0L else now + charIndex * CHANGE_STAGGER
        }
    }

    private fun placement(index: Int, width: Float): Placement? {
        val layer = face.layers.getOrNull(index) ?: return null
        val (small, large) = frames(width)
        val transition = resolvedTransition(width)
        val awake = if (transition != null) {
            transition.awake[layer.id] ?: return null
        } else {
            stateOf(layer.id, small, large) ?: return null
        }
        val aodSmall = aodSmallFrames
        val aodLarge = aodLargeFrames
        if ((aodSmall == null && aodLarge == null) || aodProgress <= 0f) return morph(layer.id, awake)
        val asleep = if (transition?.asleep != null) {
            transition.asleep[layer.id] ?: awake.hidden()
        } else {
            stateOf(layer.id, aodSmall ?: small, aodLarge ?: large) ?: awake.hidden()
        }
        return morph(layer.id, blend(awake, asleep, aodProgress))
    }

    private fun stateOf(id: String, small: Map<String, Placement>, large: Map<String, Placement>): Placement? {
        val inSmall = small[id]
        val inLarge = large[id]
        if (largeProgress >= 1f && inLarge != null) return inLarge
        if (largeProgress <= 0f && inSmall != null) return inSmall
        val from = inSmall ?: inLarge?.hidden() ?: return null
        val to = inLarge ?: from.hidden()
        val blended = blend(from, to, largeProgress)
        val alpha = when {
            inLarge == null || inLarge.hidden -> from.alpha * (1f - fade(largeProgress / ONE_SIDED_FADE))
            inSmall == null || inSmall.hidden -> to.alpha * fade((largeProgress - (1f - ONE_SIDED_FADE)) / ONE_SIDED_FADE)
            else -> blended.alpha
        }
        return if (alpha == blended.alpha) blended else blended.withAlpha(alpha)
    }

    private fun resolvedTransition(width: Float): TransitionFrames? {
        if (width <= 0f || largeProgress <= TRANSITION_EPS || largeProgress >= 1f - TRANSITION_EPS) {
            return null
        }
        val cached = cachedTransition
        if (cached != null &&
            transitionWidth == width &&
            transitionProgress == largeProgress &&
            transitionPalette == FaceColors.paletteVersion
        ) {
            return cached
        }
        val (small, large) = frames(width)
        val awake = resolveTransitionMap(width, small, large, largeProgress)
        val asleep = if (aodSmallFrames != null || aodLargeFrames != null) {
            resolveTransitionMap(width, aodSmallFrames ?: small, aodLargeFrames ?: large, largeProgress)
        } else {
            null
        }
        return TransitionFrames(awake, asleep).also {
            cachedTransition = it
            transitionWidth = width
            transitionProgress = largeProgress
            transitionPalette = FaceColors.paletteVersion
        }
    }

    private enum class TransitionRel {
        ABOVE,
        BELOW,
        SIDE,
        OVERLAP
    }

    private class WidgetTransitionGroup(
        val group: String,
        val ids: List<String>,
        val smallRect: RectF?,
        val largeRect: RectF?,
        var nowRect: RectF
    )

    private class WidgetTransitionRow(
        val groups: MutableList<WidgetTransitionGroup>,
        var smallRect: RectF?,
        var largeRect: RectF?,
        var nowRect: RectF,
        var smallRel: TransitionRel?,
        var largeRel: TransitionRel?
    )

    private fun resolveTransitionMap(
        width: Float,
        small: Map<String, Placement>,
        large: Map<String, Placement>,
        t: Float
    ): Map<String, Placement> {
        val out = HashMap<String, Placement>(face.layers.size)
        val clockIds = ArrayList<String>()
        val widgetGroupOrder = LinkedHashMap<String, MutableList<String>>()
        face.layers.forEach { layer ->
            val p = stateOf(layer.id, small, large) ?: return@forEach
            out[layer.id] = p
            val group = groupOf(layer.id)
            if (group == CLOCK_GROUP) {
                clockIds.add(layer.id)
            } else {
                widgetGroupOrder.getOrPut(group) { ArrayList() }.add(layer.id)
            }
        }
        if (clockIds.isEmpty() || widgetGroupOrder.isEmpty()) return out

        val tmp = RectF()
        fun groupExtent(ids: List<String>, map: Map<String, Placement>): RectF? {
            var union: RectF? = null
            ids.forEach { id ->
                val p = map[id] ?: return@forEach
                if (p.hidden || p.alpha <= 0f) return@forEach
                extentOf(id, p, tmp)
                val current = union
                if (current == null) union = RectF(tmp) else current.union(tmp)
            }
            return union
        }

        val clockNow = groupExtent(clockIds, out) ?: return out
        val clockSmall = groupExtent(clockIds, small)
        val clockLarge = groupExtent(clockIds, large)
        val relTol = width * TRANSITION_REL_TOL

        fun relation(widget: RectF, clock: RectF): TransitionRel {
            val hOverlap = widget.right > clock.left + relTol && widget.left < clock.right - relTol
            val vOverlap = widget.bottom > clock.top + relTol && widget.top < clock.bottom - relTol
            return when {
                !vOverlap && widget.bottom <= clock.top + relTol -> TransitionRel.ABOVE
                !vOverlap && widget.top >= clock.bottom - relTol -> TransitionRel.BELOW
                !hOverlap -> TransitionRel.SIDE
                else -> TransitionRel.OVERLAP
            }
        }

        val widgetGroups = ArrayList<WidgetTransitionGroup>(widgetGroupOrder.size)
        widgetGroupOrder.forEach { (group, ids) ->
            val nowRect = groupExtent(ids, out) ?: return@forEach
            val smallRect = groupExtent(ids, small)
            val largeRect = groupExtent(ids, large)

            if (smallRect != null && largeRect != null && clockSmall != null && clockLarge != null) {
                val sRel = relation(smallRect, clockSmall)
                val lRel = relation(largeRect, clockLarge)
                val (tx, ty) = when {
                    sRel == TransitionRel.SIDE && (lRel == TransitionRel.ABOVE || lRel == TransitionRel.BELOW) ->
                        fade((t - STAGGER_DELAY) / STAGGER_SPAN) to fade(t / STAGGER_SPAN)
                    (sRel == TransitionRel.ABOVE || sRel == TransitionRel.BELOW) && lRel == TransitionRel.SIDE ->
                        fade(t / STAGGER_SPAN) to fade((t - STAGGER_DELAY) / STAGGER_SPAN)
                    else -> t to t
                }
                if (tx != t || ty != t) {
                    ids.forEach { id ->
                        val from = small[id]
                        val to = large[id]
                        val blended = out[id] ?: return@forEach
                        if (from != null && to != null && !from.hidden && !to.hidden) {
                            val nextLeft = lerp(from.left, to.left, tx)
                            val nextTop = lerp(from.top, to.top, ty)
                            out[id] = blended.withOffset(nextLeft - blended.left, nextTop - blended.top)
                        }
                    }
                }
            }

            val updatedNow = groupExtent(ids, out) ?: nowRect
            widgetGroups.add(WidgetTransitionGroup(group, ids, smallRect, largeRect, updatedNow))
        }

        if (widgetGroups.isEmpty()) return out

        val rowTol = width * TRANSITION_ROW_TOL
        fun sameRow(a: WidgetTransitionGroup, b: WidgetTransitionGroup): Boolean {
            val sMatch = when {
                a.smallRect != null && b.smallRect != null -> abs(a.smallRect.top - b.smallRect.top) <= rowTol
                a.smallRect == null && b.smallRect == null -> true
                else -> false
            }
            val lMatch = when {
                a.largeRect != null && b.largeRect != null -> abs(a.largeRect.top - b.largeRect.top) <= rowTol
                a.largeRect == null && b.largeRect == null -> true
                else -> false
            }
            return sMatch && lMatch
        }

        val rows = ArrayList<WidgetTransitionRow>()
        widgetGroups.forEach { group ->
            val target = rows.firstOrNull { existing -> sameRow(existing.groups.first(), group) }
            if (target == null) {
                rows.add(
                    WidgetTransitionRow(
                        groups = arrayListOf(group),
                        smallRect = group.smallRect?.let(::RectF),
                        largeRect = group.largeRect?.let(::RectF),
                        nowRect = RectF(group.nowRect),
                        smallRel = null,
                        largeRel = null
                    )
                )
            } else {
                target.groups.add(group)
                group.smallRect?.let { r ->
                    target.smallRect?.union(r) ?: run { target.smallRect = RectF(r) }
                }
                group.largeRect?.let { r ->
                    target.largeRect?.union(r) ?: run { target.largeRect = RectF(r) }
                }
                target.nowRect.union(group.nowRect)
            }
        }

        rows.forEach { row ->
            row.smallRel = row.smallRect?.let { r -> clockSmall?.let { relation(r, it) } }
            row.largeRel = row.largeRect?.let { r -> clockLarge?.let { relation(r, it) } }
        }

        val minGap = width * TRANSITION_MIN_GAP
        fun shiftRowY(row: WidgetTransitionRow, dy: Float) {
            if (dy == 0f) return
            row.nowRect.offset(0f, dy)
            row.groups.forEach { g ->
                g.nowRect.offset(0f, dy)
                g.ids.forEach { id ->
                    out[id]?.let { out[id] = it.withOffset(0f, dy) }
                }
            }
        }

        // Preserve clearance for rows staying below the clock
        val belowRows = rows
            .filter { it.smallRel == TransitionRel.BELOW && it.largeRel == TransitionRel.BELOW }
            .sortedBy { it.nowRect.top }
        var prevBelow: WidgetTransitionRow? = null
        belowRows.forEach { row ->
            val sRect = row.smallRect ?: return@forEach
            val lRect = row.largeRect ?: return@forEach
            val cs = clockSmall ?: return@forEach
            val cl = clockLarge ?: return@forEach
            val smallClockClear = (sRect.top - cs.bottom).coerceAtLeast(0f)
            val largeClockClear = (lRect.top - cl.bottom).coerceAtLeast(0f)
            val reqClockGap = lerp(min(minGap, smallClockClear), min(minGap, largeClockClear), t)

            val hOverlapClock = row.nowRect.right > clockNow.left - minGap * 0.5f &&
                row.nowRect.left < clockNow.right + minGap * 0.5f
            val minTopFromClock = if (hOverlapClock) clockNow.bottom + reqClockGap else Float.NEGATIVE_INFINITY

            val minTopFromPrev = prevBelow?.let { prev ->
                val pSmall = prev.smallRect
                val pLarge = prev.largeRect
                if (pSmall != null && pLarge != null && sRect.top >= pSmall.bottom - relTol && lRect.top >= pLarge.bottom - relTol) {
                    val hOverlapPrev = row.nowRect.right > prev.nowRect.left - minGap * 0.5f &&
                        row.nowRect.left < prev.nowRect.right + minGap * 0.5f
                    if (hOverlapPrev) {
                        val sRowGap = (sRect.top - pSmall.bottom).coerceAtLeast(0f)
                        val lRowGap = (lRect.top - pLarge.bottom).coerceAtLeast(0f)
                        prev.nowRect.bottom + lerp(min(minGap, sRowGap), min(minGap, lRowGap), t)
                    } else {
                        Float.NEGATIVE_INFINITY
                    }
                } else {
                    Float.NEGATIVE_INFINITY
                }
            } ?: Float.NEGATIVE_INFINITY

            val dy = (max(minTopFromClock, minTopFromPrev) - row.nowRect.top).coerceAtLeast(0f)
            shiftRowY(row, dy)
            prevBelow = row
        }

        // Preserve clearance for rows staying above the clock
        val aboveRows = rows
            .filter { it.smallRel == TransitionRel.ABOVE && it.largeRel == TransitionRel.ABOVE }
            .sortedByDescending { it.nowRect.bottom }
        var prevAbove: WidgetTransitionRow? = null
        aboveRows.forEach { row ->
            val sRect = row.smallRect ?: return@forEach
            val lRect = row.largeRect ?: return@forEach
            val cs = clockSmall ?: return@forEach
            val cl = clockLarge ?: return@forEach
            val smallClockClear = (cs.top - sRect.bottom).coerceAtLeast(0f)
            val largeClockClear = (cl.top - lRect.bottom).coerceAtLeast(0f)
            val reqClockGap = lerp(min(minGap, smallClockClear), min(minGap, largeClockClear), t)

            val hOverlapClock = row.nowRect.right > clockNow.left - minGap * 0.5f &&
                row.nowRect.left < clockNow.right + minGap * 0.5f
            val maxBottomFromClock = if (hOverlapClock) clockNow.top - reqClockGap else Float.POSITIVE_INFINITY

            val maxBottomFromPrev = prevAbove?.let { prev ->
                val pSmall = prev.smallRect
                val pLarge = prev.largeRect
                if (pSmall != null && pLarge != null && sRect.bottom <= pSmall.top + relTol && lRect.bottom <= pLarge.top + relTol) {
                    val hOverlapPrev = row.nowRect.right > prev.nowRect.left - minGap * 0.5f &&
                        row.nowRect.left < prev.nowRect.right + minGap * 0.5f
                    if (hOverlapPrev) {
                        val sRowGap = (pSmall.top - sRect.bottom).coerceAtLeast(0f)
                        val lRowGap = (pLarge.top - lRect.bottom).coerceAtLeast(0f)
                        prev.nowRect.top - lerp(min(minGap, sRowGap), min(minGap, lRowGap), t)
                    } else {
                        Float.POSITIVE_INFINITY
                    }
                } else {
                    Float.POSITIVE_INFINITY
                }
            } ?: Float.POSITIVE_INFINITY

            val rawDy = (min(maxBottomFromClock, maxBottomFromPrev) - row.nowRect.bottom).coerceAtMost(0f)
            val maxUpDy = (-width * TRANSITION_TOP_OVERSHOOT - row.nowRect.top).coerceAtMost(0f)
            shiftRowY(row, max(rawDy, maxUpDy))
            prevAbove = row
        }

        // Fade out any widget row that would still intersect or graze the clock mid-transition
        val pad = width * TRANSITION_CLOCK_PAD
        val fadeBand = width * TRANSITION_FADE_BAND
        val expandedNow = RectF(clockNow.left - pad, clockNow.top - pad, clockNow.right + pad, clockNow.bottom + pad)
        val expandedSmall = clockSmall?.let { RectF(it.left - pad, it.top - pad, it.right + pad, it.bottom + pad) }
        val expandedLarge = clockLarge?.let { RectF(it.left - pad, it.top - pad, it.right + pad, it.bottom + pad) }

        rows.forEach { row ->
            val smallDist = row.smallRect?.let { r -> expandedSmall?.let { boxDistance(r, it) } } ?: fadeBand
            val largeDist = row.largeRect?.let { r -> expandedLarge?.let { boxDistance(r, it) } } ?: fadeBand
            val distNow = boxDistance(row.nowRect, expandedNow)
            val endpointClear = smallDist > 0f && largeDist > 0f
            val alphaScale = if (endpointClear) {
                val band = lerp(min(fadeBand, smallDist), min(fadeBand, largeDist), t)
                if (distNow <= 0f) 0f else if (band <= 0f) 1f else fade((distNow / band).coerceIn(0f, 1f))
            } else if (row.smallRel != null && row.largeRel != null && row.smallRel != row.largeRel) {
                // Crossing sides where an endpoint was already close/touching: keep smooth at endpoints
                val endGuard = when {
                    smallDist <= 0f && largeDist <= 0f -> 1f
                    smallDist <= 0f -> fade(((1f - t) / TRANSITION_GUARD_END).coerceIn(0f, 1f))
                    else -> fade((t / TRANSITION_GUARD_END).coerceIn(0f, 1f))
                }
                val crossFade = if (distNow <= 0f) 0f else fade((distNow / fadeBand).coerceIn(0f, 1f))
                max(crossFade, endGuard)
            } else {
                1f
            }
            if (alphaScale < 1f) {
                row.groups.forEach { g ->
                    g.ids.forEach { id ->
                        out[id]?.let { p -> out[id] = p.withAlpha(p.alpha * alphaScale) }
                    }
                }
            }
        }

        return out
    }

    private fun boxDistance(a: RectF, b: RectF): Float {
        val dx = max(0f, max(b.left - a.right, a.left - b.right))
        val dy = max(0f, max(b.top - a.bottom, a.top - b.bottom))
        return hypot(dx, dy)
    }

    private fun Placement.bottom(layer: FaceLayer?): Float {
        val descent = if (layer == null || layer.isTime || layer.isShape) DESCENT else TEXT_DESCENT
        return top + size * (capRatio * stretch * (lineHeight * lines + WRAP_GAP * (lines - 1)) + descent)
    }

    private fun boxBottom(root: FaceNode, width: Float): Float =
        if (root is StackNode && root.width != null) root.placement.y * width + measure(root, width).height else 0f

    private fun bottomOf(placements: Map<String, Placement>, exclude: Set<String> = emptySet()): Float {
        var maxBottom = 0f
        for ((id, placement) in placements) {
            if (!placement.hidden && placement.alpha > 0f && (exclude.isEmpty() || groupOf(id) !in exclude)) {
                val b = layerBottom(id, placement)
                if (b > maxBottom) maxBottom = b
            }
        }
        return maxBottom
    }

    private fun Placement.withAlpha(value: Float): Placement = Placement(
        left, top, size, value, rotation, capRatio, advances, widthAxis, heightAxis, tracking, weight, color, lineHeight, stretch, stretchX, effect, hidden, tiltX, tiltY, drop, widthRatio
    )

    private fun Placement.withOffset(dx: Float, dy: Float): Placement = if (dx == 0f && dy == 0f) this else Placement(
        left + dx, top + dy, size, alpha, rotation, capRatio, advances, widthAxis, heightAxis, tracking, weight, color, lineHeight, stretch, stretchX, effect, hidden, tiltX, tiltY, drop, widthRatio
    )

    private fun Placement.fitted(scale: Float, dx: Float, dy: Float): Placement =
        if (scale == 1f && dx == 0f && dy == 0f) {
            this
        } else {
            Placement(
                left = left * scale + dx,
                top = top * scale + dy,
                size = size * scale,
                alpha = alpha,
                rotation = rotation,
                capRatio = capRatio,
                advances = advances,
                widthAxis = widthAxis,
                heightAxis = heightAxis,
                tracking = tracking,
                weight = weight,
                color = color,
                lineHeight = lineHeight,
                stretch = stretch,
                stretchX = stretchX,
                effect = effect,
                hidden = hidden,
                tiltX = tiltX,
                tiltY = tiltY,
                drop = drop,
                widthRatio = widthRatio
            )
        }

    private fun fade(value: Float): Float {
        val t = value.coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    private fun Placement.hidden(): Placement = Placement(
        left, top, size, 0f, rotation, capRatio, advances, widthAxis, heightAxis, tracking, weight, color, lineHeight, stretch, stretchX, effect,
        tiltX = tiltX, tiltY = tiltY, drop = drop, widthRatio = widthRatio
    )

    private fun frames(width: Float): Pair<Map<String, Placement>, Map<String, Placement>> {
        if (width != framesWidth || smallFrames == null || largeFrames == null || framesPalette != FaceColors.paletteVersion || framesFitToBounds != fitToBounds) {
            framesWidth = width
            framesPalette = FaceColors.paletteVersion
            framesFitToBounds = fitToBounds
            if (measureCacheWidth != width) {
                measureCache.clear()
                measureCacheWidth = width
            }
            smallFrames = resolve(face.small, width)
            largeFrames = resolve(face.large, width)
            aodSmallFrames = face.aodSmall?.let { resolve(it, width) }
            aodLargeFrames = face.aodLarge?.let { resolve(it, width) }
            cachedTransition = null
        }
        return (smallFrames ?: resolve(face.small, width)) to (largeFrames ?: resolve(face.large, width))
    }

    private fun invalidateFrames() {
        layoutRevision++
        smallFrames = null
        largeFrames = null
        aodSmallFrames = null
        aodLargeFrames = null
        cachedTransition = null
        measureCache.clear()
        measureCacheWidth = -1f
        timeGlassPaths.clear()
        transitionWidth = -1f
        transitionProgress = -1f
    }

    private fun resolve(root: FaceNode, width: Float): Map<String, Placement> {
        val out = HashMap<String, Placement>()
        val box = measure(root, width)
        val anchor = root.placement.x * width
        val left = when (root.placement.anchor) {
            FaceAlign.START -> anchor
            FaceAlign.CENTER -> anchor - box.width / 2f
            FaceAlign.END -> anchor - box.width
        }
        place(root, left, root.placement.y * width, width, out)
        return if (fitToBounds) fitPlacements(out, width) else out
    }

    private fun renderPad(layer: FaceLayer?, placement: Placement): Float {
        layer ?: return 0f
        val density = resources.displayMetrics.density
        val outlinePad = if (layer.outline || layer.sleepStyle.outline) layer.outlineWidth * density * 0.5f else 0f
        val shadowBlur = if (layer.shadow > 0f) {
            val level = layer.shadow.coerceIn(0f, 1f)
            placement.size * (SHADOW_MIN_RADIUS + SHADOW_RADIUS_RANGE * level)
        } else {
            0f
        }
        return outlinePad + shadowBlur
    }

    private fun shadowDropPad(layer: FaceLayer?): Float {
        val level = layer?.shadow?.takeIf { it > 0f }?.coerceIn(0f, 1f) ?: return 0f
        return SHADOW_DROP * level
    }

    private fun visualExtentOf(id: String, placement: Placement, out: RectF) {
        extentOf(id, placement, out)
        val layer = layerById(id)
        val pad = renderPad(layer, placement)
        val dropPad = placement.size * shadowDropPad(layer)
        if (pad > 0f) {
            out.left -= pad
            out.top -= pad
            out.right += pad
            out.bottom += pad
        }
        if (dropPad > 0f) {
            out.bottom += dropPad
        }
    }

    private fun layerBottom(id: String, placement: Placement): Float {
        val layer = layerById(id)
        val pad = renderPad(layer, placement)
        val dropPad = placement.size * shadowDropPad(layer)
        visualExtentOf(id, placement, extent)
        return max(placement.bottom(layer) + pad + dropPad, extent.bottom)
    }

    private fun fitPlacements(out: MutableMap<String, Placement>, width: Float): Map<String, Placement> {
        if (out.isEmpty() || width <= 0f) return out
        var minLeft = Float.POSITIVE_INFINITY
        var minTop = Float.POSITIVE_INFINITY
        var maxRight = Float.NEGATIVE_INFINITY
        var found = false
        out.forEach { (id, placement) ->
            if (placement.hidden || placement.alpha <= 0f) return@forEach
            visualExtentOf(id, placement, extent)
            minLeft = min(minLeft, extent.left)
            minTop = min(minTop, extent.top)
            maxRight = max(maxRight, extent.right)
            found = true
        }
        if (!found) {
            out.forEach { (id, placement) ->
                if (placement.hidden) return@forEach
                visualExtentOf(id, placement, extent)
                minLeft = min(minLeft, extent.left)
                minTop = min(minTop, extent.top)
                maxRight = max(maxRight, extent.right)
                found = true
            }
        }
        if (!found) return out

        val contentWidth = maxRight - minLeft
        if (contentWidth > width && contentWidth > 0f) {
            val scale = (width / contentWidth).coerceIn(MIN_FIT_SCALE, 1f)
            val targetTop = if (minTop < 0f) 0f else minTop
            val dx = -minLeft * scale
            val dy = targetTop - minTop * scale
            out.entries.forEach { entry ->
                entry.setValue(entry.value.fitted(scale, dx, dy))
            }
            var postMinLeft = Float.POSITIVE_INFINITY
            var postMinTop = Float.POSITIVE_INFINITY
            var postMaxRight = Float.NEGATIVE_INFINITY
            out.forEach { (id, placement) ->
                if (placement.hidden || placement.alpha <= 0f) return@forEach
                visualExtentOf(id, placement, extent)
                postMinLeft = min(postMinLeft, extent.left)
                postMinTop = min(postMinTop, extent.top)
                postMaxRight = max(postMaxRight, extent.right)
            }
            if (postMinLeft.isFinite()) {
                val shiftX = when {
                    postMinLeft < 0f && postMaxRight - postMinLeft <= width -> -postMinLeft
                    postMaxRight > width && postMaxRight - postMinLeft <= width -> width - postMaxRight
                    else -> 0f
                }
                val shiftY = if (postMinTop < 0f) -postMinTop else 0f
                if (shiftX != 0f || shiftY != 0f) {
                    out.entries.forEach { entry ->
                        entry.setValue(entry.value.withOffset(shiftX, shiftY))
                    }
                }
            }
            return out
        }

        val dx = when {
            minLeft < 0f -> -minLeft
            maxRight > width -> width - maxRight
            else -> 0f
        }
        val dy = if (minTop < 0f) -minTop else 0f
        if (dx != 0f || dy != 0f) {
            out.entries.forEach { entry ->
                entry.setValue(entry.value.withOffset(dx, dy))
            }
        }
        return out
    }

    private fun extentOf(id: String, placement: Placement, out: RectF, tight: Boolean = false) {
        val layer = layerById(id)
        val stroke = layer?.let { if (it.stroke != null) it.strokeWidth else 0f } ?: 0f
        val badge = layer?.takeIf { it.badge != FaceBadge.NONE }
        val pad = placement.size * (stroke + EDGE_SLACK + (badge?.let { (it.badgePadding * BADGE_PILL_SIDE) + BADGE_STROKE } ?: 0f))
        val boxWidth = placement.widthRatio * placement.stretchX * placement.size
        val boxHeight = placement.capRatio * placement.stretch * placement.size * placement.lineHeight
        val radians = Math.toRadians(placement.rotation.toDouble())
        val cosine = abs(cos(radians)).toFloat()
        val sine = abs(sin(radians)).toFloat()
        val halfWidth = (boxWidth * cosine + boxHeight * sine) / 2f + pad
        val halfHeight = (boxWidth * sine + boxHeight * cosine) / 2f + pad
        val centerX = placement.left + boxWidth / 2f
        val centerY = placement.top + boxHeight / 2f
        if (placement.tiltX == 0f && placement.tiltY == 0f) {
            out.set(centerX - halfWidth, centerY - halfHeight, centerX + halfWidth, centerY + halfHeight)
            return
        }
        tiltInto(tiltMatrix, placement.tiltX, placement.tiltY, centerX, centerY, max(boxWidth, boxHeight))
        if (placement.rotation != 0f) tiltMatrix.postRotate(placement.rotation, centerX, centerY)
        val left = placement.left - pad
        val top = placement.top - pad
        val right = placement.left + boxWidth + pad
        val bottom = placement.top + boxHeight + pad
        tiltCorners[0] = left
        tiltCorners[1] = top
        tiltCorners[2] = right
        tiltCorners[3] = top
        tiltCorners[4] = right
        tiltCorners[5] = bottom
        tiltCorners[6] = left
        tiltCorners[7] = bottom
        tiltMatrix.mapPoints(tiltCorners)
        out.set(
            minOf(tiltCorners[0], tiltCorners[2], tiltCorners[4], tiltCorners[6]),
            minOf(tiltCorners[1], tiltCorners[3], tiltCorners[5], tiltCorners[7]),
            maxOf(tiltCorners[0], tiltCorners[2], tiltCorners[4], tiltCorners[6]),
            maxOf(tiltCorners[1], tiltCorners[3], tiltCorners[5], tiltCorners[7])
        )
    }

    private fun tiltInto(matrix: Matrix, tiltX: Float, tiltY: Float, pivotX: Float, pivotY: Float, extent: Float) {
        tiltCamera.save()
        tiltCamera.setLocation(0f, 0f, -max(extent * TILT_DEPTH / CAMERA_DPI, MIN_TILT_DEPTH))
        tiltCamera.rotateX(tiltX)
        tiltCamera.rotateY(tiltY)
        tiltCamera.getMatrix(matrix)
        tiltCamera.restore()
        matrix.preTranslate(-pivotX, -pivotY)
        matrix.postTranslate(pivotX, pivotY)
    }

    fun contentBounds(out: RectF, tight: Boolean = false): Boolean {
        val width = width.toFloat()
        if (width <= 0f) return false
        var found = false
        face.layers.forEachIndexed { index, layer ->
            val placement = placement(index, width) ?: return@forEachIndexed
            if (placement.alpha <= 0f) return@forEachIndexed
            extentOf(layer.id, placement, extent, tight)
            if (found) out.union(extent) else out.set(extent)
            found = true
        }
        return found
    }

    private fun measure(node: FaceNode, width: Float): Box {
        if (width != measureCacheWidth) {
            measureCache.clear()
            measureCacheWidth = width
        }
        measureCache[node]?.let { return it }
        val result = when (node) {
            is LayerNode -> leaf(node, width)?.let { Box(it.width, it.height, it.descent) } ?: Box(0f, 0f)

            is RowNode -> {
                val boxes = node.children.map { measure(it, width) }
                if (boxes.isEmpty()) {
                    Box(0f, 0f)
                } else {
                    val base = boxes.maxOf { it.height }
                    var x = 0f
                    var minLeft = Float.MAX_VALUE
                    var maxRight = -Float.MAX_VALUE
                    var minTop = Float.MAX_VALUE
                    var maxBottom = -Float.MAX_VALUE
                    node.children.forEachIndexed { index, child ->
                        val box = boxes[index]
                        val left = x + child.placement.x * width
                        val top = crossOffset((child as? LayerNode)?.align ?: node.align, base, box.height) + child.placement.y * width
                        minLeft = min(minLeft, left)
                        maxRight = max(maxRight, left + box.width)
                        minTop = min(minTop, top)
                        maxBottom = max(maxBottom, top + box.height)
                        x += box.width + node.gap * width
                    }
                    Box(maxRight - minLeft, maxBottom - minTop, boxes.maxOf { it.descent }, -minLeft, -minTop)
                }
            }

            is ColumnNode -> {
                val boxes = node.children.map { measure(it, width) }
                if (boxes.isEmpty()) {
                    Box(0f, 0f)
                } else {
                    val base = boxes.maxOf { it.width }
                    var y = 0f
                    var minLeft = Float.MAX_VALUE
                    var maxRight = -Float.MAX_VALUE
                    var minTop = Float.MAX_VALUE
                    var maxBottom = -Float.MAX_VALUE
                    node.children.forEachIndexed { index, child ->
                        val box = boxes[index]
                        val left = crossOffset((child as? LayerNode)?.align ?: node.align, base, box.width) + child.placement.x * width
                        val top = y + child.placement.y * width
                        minLeft = min(minLeft, left)
                        maxRight = max(maxRight, left + box.width)
                        minTop = min(minTop, top)
                        maxBottom = max(maxBottom, top + box.height)
                        y += box.height + node.gap * width
                    }
                    Box(maxRight - minLeft, maxBottom - minTop, boxes.last().descent, -minLeft, -minTop)
                }
            }

            is StackNode -> if (node.width != null) {
                Box(node.width * width, node.height?.let { it * width } ?: (node.children.maxOfOrNull { measure(it, width).height } ?: 0f))
            } else {
                var right = 0f
                var bottom = 0f
                node.children.forEach { child ->
                    val box = measure(child, width)
                    right = max(right, stackLeft(child, box, width) + box.width)
                    bottom = max(bottom, child.placement.y * width + box.height)
                }
                Box(right, bottom)
            }
        }
        measureCache[node] = result
        return result
    }

    private fun place(
        node: FaceNode,
        left: Float,
        top: Float,
        width: Float,
        out: MutableMap<String, Placement>,
        hidden: Boolean = false,
        align: FaceAlign = FaceAlign.START
    ) {
        val off = hidden || node.placement.hidden
        when (node) {
            is LayerNode -> {
                val (metrics, _, _, size) = leaf(node, width) ?: return
                val layer = layerById(node.id) ?: return
                out[node.id] = Placement(
                    left = left,
                    top = top,
                    size = size,
                    alpha = if (off) 0f else node.alpha,
                    rotation = node.rotation,
                    capRatio = metrics.capRatio,
                    advances = metrics.advances,
                    widthAxis = (node.width ?: layer.width).toFloat(),
                    heightAxis = (node.height ?: layer.height).toFloat(),
                    tracking = node.tracking ?: layer.tracking,
                    weight = (node.weight ?: layer.weight).toFloat(),
                    color = colorOf(node.color ?: layer.color),
                    lineHeight = node.lineHeight ?: layer.lineHeight,
                    stretch = if (layer.isShape) 1f else node.stretch ?: 1f,
                    stretchX = if (layer.isShape) 1f else node.stretchX ?: 1f,
                    effect = node.effect ?: layer.effect,
                    hidden = off,
                    tiltX = node.tiltX,
                    tiltY = node.tiltY,
                    drop = metrics.drop,
                    widthRatio = metrics.widthRatio
                )
            }

            is RowNode -> {
                val box = measure(node, width)
                val base = node.children.maxOfOrNull { measure(it, width).height } ?: 0f
                var x = left + box.offsetX
                node.children.forEach { child ->
                    val childBox = measure(child, width)
                    val y = top + box.offsetY + crossOffset((child as? LayerNode)?.align ?: node.align, base, childBox.height)
                    place(child, x + child.placement.x * width, y + child.placement.y * width, width, out, off)
                    x += childBox.width + node.gap * width
                }
            }

            is ColumnNode -> {
                val box = measure(node, width)
                val base = node.children.maxOfOrNull { measure(it, width).width } ?: 0f
                var y = top + box.offsetY
                node.children.forEach { child ->
                    val childBox = measure(child, width)
                    val childAlign = (child as? LayerNode)?.align ?: node.align
                    val x = left + box.offsetX + crossOffset(childAlign, base, childBox.width)
                    place(child, x + child.placement.x * width, y + child.placement.y * width, width, out, off, childAlign)
                    y += childBox.height + node.gap * width
                }
            }

            is StackNode -> if (node.width != null) {
                val boxWidth = node.width * width
                val boxHeight = node.height?.let { it * width }
                node.children.forEach { child ->
                    val box = measure(child, width)
                    val childAlign = (child as? LayerNode)?.align ?: child.placement.anchor
                    val x = when (childAlign) {
                        FaceAlign.START -> 0f
                        FaceAlign.CENTER -> (boxWidth - box.width) / 2f
                        FaceAlign.END -> boxWidth - box.width
                    }
                    val y = boxHeight?.let { (it - (box.height - box.descent)) / 2f } ?: 0f
                    place(child, left + x + child.placement.x * width, top + y + child.placement.y * width, width, out, off, childAlign)
                }
            } else {
                node.children.forEach { child ->
                    val box = measure(child, width)
                    place(child, left + stackLeft(child, box, width), top + child.placement.y * width, width, out, off, child.placement.anchor)
                }
            }
        }
    }

    private fun leaf(node: LayerNode, width: Float): Leaf? {
        val index = layerIndex(node.id) ?: return null
        val layer = face.layers[index]
        val metrics = metricsOf(
            index,
            node.width ?: layer.width,
            node.height ?: layer.height,
            node.tracking ?: layer.tracking,
            node.weight ?: layer.weight
        )
        val cap = layer.maxEms?.takeIf { !layer.isTime && !layer.isShape }
        val mode = layer.textOverflow
        val overflowing = cap != null && metrics.widthRatio > cap
        val shrink = if (cap != null && overflowing && mode == FaceOverflow.SHRINK) cap / metrics.widthRatio else 1f
        val size = node.size * width * shrink
        val lineHeight = node.lineHeight ?: layer.lineHeight
        val descent = if (layer.isTime || layer.isShape) 0f else size * TEXT_DESCENT
        val stretch = if (layer.isShape) 1f else node.stretch ?: 1f
        val stretchX = if (layer.isShape) 1f else node.stretchX ?: 1f
        val boxRatio = if (cap != null && overflowing && (mode == FaceOverflow.MARQUEE || mode == FaceOverflow.FOLLOW)) cap else metrics.widthRatio
        val lines = metrics.lines
        return Leaf(metrics, boxRatio * stretchX * size, metrics.capRatio * stretch * size * (lineHeight * lines + WRAP_GAP * (lines - 1)) + descent, size, descent)
    }

    private fun stackLeft(child: FaceNode, box: Box, width: Float): Float {
        val anchor = child.placement.x * width
        return when (child.placement.anchor) {
            FaceAlign.START -> anchor
            FaceAlign.CENTER -> anchor - box.width / 2f
            FaceAlign.END -> anchor - box.width
        }
    }

    private fun crossOffset(align: FaceAlign, container: Float, child: Float): Float = when (align) {
        FaceAlign.START -> 0f
        FaceAlign.CENTER -> (container - child) / 2f
        FaceAlign.END -> container - child
    }

    private fun layerIndex(id: String): Int? = layerIndexById[id]

    private fun layerById(id: String): FaceLayer? = layerIndexById[id]?.let { face.layers.getOrNull(it) }

    private fun buildLayerIndex(target: ClockFace): Map<String, Int> =
        HashMap<String, Int>(target.layers.size).apply {
            target.layers.forEachIndexed { index, layer -> putIfAbsent(layer.id, index) }
        }

    private fun fit(layer: FaceLayer, text: String): String {
        val limit = layer.maxEms ?: return text
        if (layer.isTime || layer.isIcon || layer.isShape || layer.textOverflow != FaceOverflow.ELLIPSIS || text.isEmpty()) return text
        fitPaint.typeface = FaceFont.typeface(fontOf(layer), layer.weight, layer.width, layer.height)
        fitPaint.letterSpacing = layer.tracking
        if (fitPaint.measureText(text) / BASE_SIZE <= limit) return text
        var low = 0
        var high = text.length
        while (low < high) {
            val middle = (low + high + 1) / 2
            if (fitPaint.measureText(text.substring(0, middle).trimEnd() + ELLIPSIS) / BASE_SIZE <= limit) low = middle else high = middle - 1
        }
        return text.substring(0, low).trimEnd() + ELLIPSIS
    }

    private fun metricsOf(index: Int, widthAxis: Int, heightAxis: Int, tracking: Float, weight: Int): LayerMetrics {
        val key = MetricsKey(index, widthAxis, heightAxis, tracking, weight)
        metrics[key]?.let { return it }
        if (metrics.size >= MAX_METRICS_CACHE) {
            val it = metrics.entries.iterator()
            if (it.hasNext()) {
                it.next()
                it.remove()
            }
        }
        val layer = face.layers[index]
        val created = when {
            layer.isHand -> LayerMetrics(1f, floatArrayOf(1f), 1f)
            layer.isShape && !layer.isHand -> LayerMetrics(1f / layer.aspect.coerceAtLeast(MIN_ASPECT), floatArrayOf(1f), 1f)
            else -> {
                val text = texts[index].orEmpty()
                measurePaint.typeface = FaceFont.typeface(fontOf(layer), weight, widthAxis, heightAxis)
                measurePaint.letterSpacing = 0f
                measurePaint.getTextBounds("0", 0, 1, bounds)
                val symbol = isSymbol(layer)
                val capRatio = if (symbol || bounds.isEmpty) ICON_CAP else bounds.height() / BASE_SIZE
                val drop = if (symbol || bounds.isEmpty || abs(bounds.bottom) <= bounds.height() * DROP_TOLERANCE) 0f else bounds.bottom / BASE_SIZE

                val advances = if (layer.isTime) {
                    var maxDigitWidth = 0f
                    for (d in DIGITS.indices) {
                        val w = measurePaint.measureText(DIGITS, d, d + 1)
                        if (w > maxDigitWidth) maxDigitWidth = w
                    }
                    val digit = maxDigitWidth / BASE_SIZE
                    FloatArray(text.length) { charIndex ->
                        val glyph = if (text[charIndex].isDigit()) {
                            digit
                        } else {
                            measurePaint.measureText(text, charIndex, charIndex + 1) / BASE_SIZE
                        }
                        if (charIndex < text.lastIndex) glyph + tracking else glyph
                    }
                } else {
                    measurePaint.letterSpacing = tracking
                    floatArrayOf(measurePaint.measureText(text) / BASE_SIZE)
                }
                LayerMetrics(capRatio, advances, sumFloats(advances), drop)
            }
        }
        metrics[key] = created
        return created
    }

    private fun wrapText(layer: FaceLayer, text: String, weight: Int, widthAxis: Int, heightAxis: Int, tracking: Float): List<String> {
        val cap = layer.maxEms ?: return listOf(text)
        val font = fontOf(layer)
        val key = "$font|$weight|$widthAxis|$heightAxis|$tracking|$cap|$text"
        wraps[key]?.let { return it }
        wrapPaint.typeface = FaceFont.typeface(font, weight, widthAxis, heightAxis)
        wrapPaint.letterSpacing = tracking
        val limit = cap * BASE_SIZE
        val lines = mutableListOf<String>()
        var current = ""
        text.split(' ').forEach { word ->
            val candidate = if (current.isEmpty()) word else "$current $word"
            if (current.isNotEmpty() && wrapPaint.measureText(candidate) > limit) {
                lines += current
                current = word
            } else {
                current = candidate
            }
        }
        if (current.isNotEmpty() || lines.isEmpty()) lines += current
        if (wraps.size > WRAP_CACHE) wraps.clear()
        wraps[key] = lines
        return lines
    }

    private fun wrappedLines(layer: FaceLayer, text: String, placement: Placement): List<String> =
        wrapText(layer, text, placement.weight.roundToInt(), placement.widthAxis.roundToInt(), placement.heightAxis.roundToInt(), placement.tracking)

    private fun marqueeOffset(index: Int, distance: Float, now: Long): Float {
        if (sleepProgress > 0f) return 0f
        val start = marqueeStarts.getOrPut(index) { now }
        val speed = MARQUEE_SPEED * BASE_SIZE / MILLIS_PER_SECOND
        val period = MARQUEE_PAUSE_MS + (distance / speed).toLong()
        val elapsed = (now - start) % period
        return if (elapsed < MARQUEE_PAUSE_MS) 0f else (elapsed - MARQUEE_PAUSE_MS) * speed
    }

    private fun lerp(from: Float, to: Float, fraction: Float): Float = from + (to - from) * fraction

    companion object {
        private const val SHADOW_MIN_RADIUS = 0.03f
        private const val SHADOW_RADIUS_RANGE = 0.07f
        private const val SHADOW_MAX_ALPHA = 0.85f
        private const val SHADOW_DROP = 0.025f
        private const val BASE_SIZE = 200f
        private const val TEXT_FLAGS = Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or Paint.LINEAR_TEXT_FLAG
        private const val MIN_ASPECT = 0.05f
        private const val ICON_CAP = 1f
        private const val GAUGE_TRACK = 0.28f
        private const val GAUGE_START = 135f
        private const val GAUGE_SWEEP = 270f
        private const val BAR_ASPECT = 1.5f
        private const val CARD_FALLBACK = 0.14f
        private const val FALLBACK_TINT = 0.7f
        private const val OPAQUE = 255f
        private const val DIM_STEPS = 64f
        private const val REVEAL_PENDING = -1L
        private const val BACKDROP_REVEAL_MS = 450f
        private val REVEAL_EASING = PathInterpolator(0.2f, 0f, 0f, 1f)
        private const val MONO_STEPS = 32f
        private const val DEPTH_FADE = 0.25f
        private const val RIM_WIDTH = 0.012f
        private const val RIM_TOP = 0.45f
        private const val RIM_BOTTOM = 0.06f
        private const val MAX_OUTLINE_PATHS = 64
        private const val DESCENT = 0.08f
        private const val TEXT_DESCENT = 0.24f
        private const val MORPH_DURATION = 650L
        private const val ONE_SIDED_FADE = 0.3f
        private const val EFFECT_SWITCH = 0.5f
        private const val EDGE_SLACK = 0.04f
        private const val ICON_FONT = "res:symbols"
        private const val ICON_FONT_FILLED = "res:symbols?FILL=1"
        private const val ICON_FONT_UNFILLED = "res:symbols?FILL=0"
        private const val TILE_OFF_ALPHA = 0.45f
        private const val TILE_TOUCH_PAD = 0.35f
        private const val HALF_PROGRESS = 0.5f
        private const val SWIPE_DISTANCE = 36f
        private val MEDIA_LAYERS = setOf(FaceLayerType.MEDIA_TITLE, FaceLayerType.MEDIA_ARTIST, FaceLayerType.MEDIA_ICON, FaceLayerType.MEDIA_ART)
        private const val ART_FADE_MS = 360f
        private const val ART_FILL_ALPHA = 0.16f
        private const val ART_GLYPH_ALPHA = 0.7f
        private const val ART_GLYPH_SIZE = 0.42f
        private const val ART_GLYPH_WEIGHT = 400
        private const val ART_GLYPH_WIDTH = 100
        private const val ART_GLYPH_HEIGHT = 700
        private const val ART_GLYPH_FONT = "res:symbols?FILL=1"
        private const val STEM_PER_WEIGHT = 0.0002f
        private const val STATIC_STEM = 0.2f
        private const val BADGE_STROKE = 0.06f
        private const val BADGE_PILL_SIDE = 1.6f
        private const val HOURS_ON_DIAL = 12
        private const val MINUTES_PER_HOUR = 60f
        private const val DEGREES_PER_HOUR = 30f
        private const val DEGREES_PER_MINUTE = 6f
        private const val HAND_THICKNESS = 0.14f
        private const val MAX_WEIGHT = 1000f
        private val MORPH_EASING = PathInterpolator(0.2f, 0f, 0f, 1f)
        private const val OVERLAP_ALPHA = 0.55f
        private const val BLEND_SATURATION = 1.8f
        private const val BLEND_BRIGHTNESS = 1.12f
        private const val GLASS_BEVEL = 0.05f
        private const val GLASS_MAX_EDGE = 3f
        private const val TEXT_GLASS_TINT = 0.2f
        private const val TEXT_GLASS_RIM = 1.2f
        private const val TEXT_GLASS_REFRACTION = 10f
        private const val TEXT_GLASS_BLUR = 1.5f
        private const val GLASS_BRIGHTNESS = 1.15f
        private const val NO_BACKDROP_TINT = 0.4f
        private const val WAKE_STAGGER = 0.06f
        private const val MAX_STAGGER_STEPS = 5f
        private const val CHANGE_DURATION = 650L
        private const val MIN_SCALE = 0.0001f
        private const val CHANGE_STAGGER = 60L
        private const val CHANGE_SHIFT = 0.18f
        private const val ROLL_TRAVEL = 1.15f
        private const val ROLL_CLIP = 1.08f
        private const val SCALE_DELTA = 0.35f
        private const val DIGITS = "0123456789"
        private val TWO_DIGITS = Array(60) { i -> if (i < 10) "0$i" else i.toString() }
        private val SINGLE_DIGITS = Array(10) { i -> i.toString() }
        private const val DATE_FORMAT = "EEE d MMM"
        private val WAKE_EASING = PathInterpolator(0.3f, 0f, 0f, 1f)
        private val CHANGE_EASING = PathInterpolator(0.4f, 0f, 0.1f, 1f)
        private const val TRANSITION_EPS = 0.001f
        private const val TRANSITION_REL_TOL = 0.005f
        private const val TRANSITION_ROW_TOL = 0.025f
        private const val TRANSITION_MIN_GAP = 0.032f
        private const val TRANSITION_CLOCK_PAD = 0.006f
        private const val TRANSITION_FADE_BAND = 0.024f
        private const val TRANSITION_TOP_OVERSHOOT = 0.01f
        private const val TRANSITION_GUARD_END = 0.18f
        private const val MAX_INK_CACHE = 32
        private const val MAX_METRICS_CACHE = 128
        private const val MAX_TIME_GLASS_PATHS = 8
        private const val MAX_RIM_SHADERS = 16
        private const val STAGGER_SPAN = 0.58f
        private const val STAGGER_DELAY = 0.42f
        private const val MIN_FIT_SCALE = 0.05f
    }

    private data class InkKey(
        val value: String,
        val widthRatio: Float,
        val capRatio: Float,
        val sleepColor: Int?,
        val dimStep: Int,
        val paletteVersion: Int
    )

    private data class TransitionFrames(
        val awake: Map<String, Placement>,
        val asleep: Map<String, Placement>?
    )
}

private const val CLOCK_GROUP = "clock"
private const val ELLIPSIS = "…"
private const val DAY_PATTERN = "EEEEdMMMM"
private const val DESCRIPTION_SEPARATOR = ", "

private const val TILT_POINTS = 8
private const val TILT_DEPTH = 2.5f
private const val CAMERA_DPI = 72f
private const val MIN_TILT_DEPTH = 8f
private const val DROP_TOLERANCE = 0.15f
