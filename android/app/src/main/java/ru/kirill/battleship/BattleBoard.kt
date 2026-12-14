package ru.kirill.battleship

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.DragEvent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import kotlin.math.min
import kotlin.math.floor
import kotlin.math.roundToInt

internal val SEA_BACKGROUND = Color.rgb(11, 23, 32)
internal val PANEL = Color.rgb(18, 38, 49)
internal val TEXT = Color.rgb(238, 247, 248)
internal val MUTED = Color.rgb(160, 185, 195)
internal val MINT = Color.rgb(165, 241, 210)
internal val CORAL = Color.rgb(255, 164, 146)

internal fun Context.dp(value: Int): Int = (value * resources.displayMetrics.density).roundToInt()

internal fun Context.surface(fill: Int, radius: Int, stroke: Int = Color.TRANSPARENT) =
    GradientDrawable().apply {
        setColor(fill)
        cornerRadius = dp(radius).toFloat()
        if (stroke != Color.TRANSPARENT) setStroke(dp(1), stroke)
    }

internal fun Context.ripple(fill: Int, radius: Int, stroke: Int = Color.TRANSPARENT) =
    RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), surface(fill, radius, stroke), null)

private data class CellAppearance(
    val symbol: String,
    val description: String,
    val fill: Int,
    val ink: Int = TEXT
)

private val appearances = listOf(
    CellAppearance("", "вода", Color.rgb(24, 55, 69)),
    CellAppearance("", "корабль", Color.rgb(103, 191, 176)),
    CellAppearance("•", "промах", Color.rgb(24, 55, 69), Color.rgb(157, 189, 201)),
    CellAppearance("×", "попадание", Color.rgb(247, 166, 145), SEA_BACKGROUND),
    CellAppearance("×", "потоплен", Color.rgb(156, 63, 66)),
    CellAppearance("·", "контур потопленного корабля", Color.rgb(16, 43, 55), MUTED),
    CellAppearance("", "повреждённый корабль", Color.rgb(180, 118, 100))
)

internal class BattleBoard(
    context: Context,
    private val isTarget: Boolean,
    private val isDeployment: Boolean = false,
    onCellTap: (Int) -> Unit
) : ViewGroup(context) {
    private val axis = BOARD_SIZE + 1
    private val gap = context.dp(2)
    private val positions = arrayOfNulls<TextView>(BOARD_AREA)
    private var step = 0f
    private var leftEdge = 0
    private var preview: Placement? = null
    private val previewPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = context.dp(2).toFloat()
    }
    private val feedbackPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var feedback: ValueAnimator? = null
    private var feedbackShot: Shot? = null
    private var removedShip: Placement? = null
    private var feedbackProgress = 1f

    init {
        for (row in 0 until axis) {
            for (col in 0 until axis) {
                val label = TextView(context).apply {
                    gravity = Gravity.CENTER
                    includeFontPadding = false
                    typeface = Typeface.MONOSPACE
                    setTextColor(MUTED)
                    textSize = 11f
                }
                if (row > 0 && col > 0) {
                    val index = (row - 1) * BOARD_SIZE + col - 1
                    positions[index] = label
                    label.textSize = 17f
                    if (isTarget || isDeployment) label.setOnClickListener { onCellTap(index) }
                } else {
                    label.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    label.text = when {
                        row == 0 && col > 0 -> ('A' + col - 1).toString()
                        row > 0 -> row.toString()
                        else -> ""
                    }
                }
                addView(label)
            }
        }
    }

    fun enableDeploymentDrag(
        dragAt: (Int) -> ShipDrag?,
        edit: (Placement, Int, Boolean) -> PlacementResult
    ) {
        positions.forEachIndexed { index, view ->
            requireNotNull(view).enableShipDrag { dragAt(index) }
        }
        setOnDragListener { _, event ->
            val drag = event.localState as? ShipDrag ?: return@setOnDragListener false
            when (event.action) {
                DragEvent.ACTION_DRAG_LOCATION -> {
                    val cell = cellAt(event.x, event.y)
                    val candidate = drag.at(cell)
                    val valid = edit(candidate, drag.ship.index, false) == PlacementResult.PLACED
                    showPreview(if (candidate.index >= 0) candidate else candidate.copy(index = cell, length = 1), valid)
                }
                DragEvent.ACTION_DROP -> {
                    showPreview(null, false)
                    val candidate = drag.at(cellAt(event.x, event.y))
                    return@setOnDragListener edit(candidate, drag.ship.index, true) == PlacementResult.PLACED
                }
                DragEvent.ACTION_DRAG_EXITED, DragEvent.ACTION_DRAG_ENDED -> showPreview(null, false)
            }
            true
        }
    }

    private fun cellAt(x: Float, y: Float): Int {
        if (step <= 0f) return -1
        val col = floor((x - leftEdge) / step).toInt() - 1
        val row = floor(y / step).toInt() - 1
        return if (row in 0 until BOARD_SIZE && col in 0 until BOARD_SIZE) row * BOARD_SIZE + col else -1
    }

    private fun showPreview(ship: Placement?, valid: Boolean) {
        val color = if (valid) MINT else CORAL
        if (preview == ship && previewPaint.color == color) return
        preview = ship
        previewPaint.color = color
        invalidate()
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        preview?.let { drawPreview(canvas, it) }
        feedbackShot?.let { drawShot(canvas, it) }
        removedShip?.let { drawRemovedShip(canvas, it) }
    }

    private fun drawPreview(canvas: Canvas, ship: Placement) {
        val inset = previewPaint.strokeWidth / 2f
        val radius = context.dp(4).toFloat()
        for (offset in 0 until ship.length) {
            val index = ship.deck(offset)
            if (index < 0) break
            val cell = requireNotNull(positions[index])
            canvas.drawRoundRect(cell.left + inset, cell.top + inset, cell.right - inset,
                cell.bottom - inset, radius, radius, previewPaint)
        }
    }

    fun animateShot(shot: Shot, delay: Long = 0) {
        if (!motionEnabled()) return
        feedbackShot = shot
        removedShip = null
        startFeedback(if (shot.result == HitResult.SUNK) 520 else 410, delay)
    }

    private fun drawShot(canvas: Canvas, shot: Shot) {
        val cell = requireNotNull(positions[shot.index])
        val width = cell.width.toFloat()
        val centerX = cell.left + width / 2f
        val centerY = cell.top + cell.height / 2f
        val color = when (shot.result) {
            HitResult.MISS -> 0xFFA8D9EE.toInt()
            HitResult.HIT -> CORAL
            HitResult.SUNK -> 0xFFFF776D.toInt()
            HitResult.INVALID -> return
        }
        feedbackPaint.color = color
        feedbackPaint.style = Paint.Style.FILL
        feedbackPaint.alpha = ((1f - feedbackProgress) * 112).toInt()
        canvas.drawRoundRect(cell.left.toFloat(), cell.top.toFloat(), cell.right.toFloat(),
            cell.bottom.toFloat(), context.dp(4).toFloat(), context.dp(4).toFloat(), feedbackPaint)
        feedbackPaint.style = Paint.Style.STROKE
        feedbackPaint.strokeWidth = context.dp(2).toFloat()
        feedbackPaint.alpha = ((1f - feedbackProgress) * 240).toInt()
        canvas.drawCircle(centerX, centerY, width * (0.25f + feedbackProgress), feedbackPaint)
        if (shot.result == HitResult.SUNK) {
            feedbackPaint.alpha /= 2
            canvas.drawCircle(centerX, centerY, width * (0.16f + feedbackProgress * 0.64f), feedbackPaint)
        }
    }

    fun animateShip(ship: Placement, origin: Placement?) {
        if (!motionEnabled()) return
        for (deck in 0 until ship.length) {
            val index = ship.deck(deck)
            val cell = requireNotNull(positions[index])
            val oldIndex = origin?.deck(deck) ?: index
            val limit = context.dp(36).toFloat()
            cell.animate().cancel()
            cell.translationX = ((oldIndex % BOARD_SIZE - index % BOARD_SIZE) * step).coerceIn(-limit, limit)
            cell.translationY = ((oldIndex / BOARD_SIZE - index / BOARD_SIZE) * step).coerceIn(-limit, limit)
            cell.alpha = 0.58f
            cell.scaleX = 0.78f
            cell.scaleY = 0.78f
            cell.animate().translationX(0f).translationY(0f).alpha(1f).scaleX(1f).scaleY(1f)
                .setDuration(235).setStartDelay(deck * 18L).setInterpolator(easeOut).start()
        }
    }

    fun animateRemoval(ship: Placement) {
        if (!motionEnabled()) return
        feedbackShot = null
        removedShip = ship
        startFeedback(240, 0)
    }

    private fun drawRemovedShip(canvas: Canvas, ship: Placement) {
        feedbackPaint.style = Paint.Style.FILL
        feedbackPaint.color = appearances[Mark.SHIP.ordinal].fill
        feedbackPaint.alpha = ((1f - feedbackProgress) * 220).toInt()
        val radius = context.dp(4).toFloat()
        for (deck in 0 until ship.length) {
            val cell = requireNotNull(positions[ship.deck(deck)])
            val inset = cell.width * 0.22f * feedbackProgress
            canvas.drawRoundRect(cell.left + inset, cell.top + inset, cell.right - inset,
                cell.bottom - inset, radius, radius, feedbackPaint)
        }
    }

    private fun startFeedback(durationMs: Long, delayMs: Long) {
        feedback?.cancel()
        feedbackProgress = 1f
        feedback = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = durationMs
            startDelay = delayMs
            interpolator = easeOut
            addUpdateListener {
                feedbackProgress = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        feedback?.cancel()
        super.onDetachedFromWindow()
    }

    fun render(fleet: Fleet, active: Boolean, lastShot: Int?) {
        fleet.cells.forEachIndexed { index, mark ->
            val label = requireNotNull(positions[index])
            val style = appearances[mark.ordinal]
            val canTap = if (isDeployment) active || mark == Mark.SHIP
                else isTarget && active && mark == Mark.WATER
            if (isDeployment && mark == Mark.WATER) {
                label.animate().cancel()
                label.alpha = 1f
                label.scaleX = 1f
                label.scaleY = 1f
                label.translationX = 0f
                label.translationY = 0f
            }
            val outline = if (index == lastShot) TEXT else Color.TRANSPARENT
            label.text = style.symbol
            label.setTextColor(style.ink)
            label.background = if (canTap) context.ripple(style.fill, 4, outline)
                else context.surface(style.fill, 4, outline)
            label.isClickable = canTap
            label.isFocusable = canTap
            label.importantForAccessibility = if (isTarget || isDeployment || mark != Mark.WATER)
                View.IMPORTANT_FOR_ACCESSIBILITY_YES else View.IMPORTANT_FOR_ACCESSIBILITY_NO
            val coordinate = "${'A' + index % BOARD_SIZE}${index / BOARD_SIZE + 1}"
            val description = if (isTarget && mark == Mark.WATER) "цель" else style.description
            label.contentDescription = "$coordinate, $description"
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val boardSize = min(width, context.dp(306))
        step = boardSize.toFloat() / axis
        leftEdge = (width - boardSize) / 2
        for (index in 0 until childCount) {
            val row = index / axis
            val col = index % axis
            val cellWidth = edge(col + 1) - edge(col) - gap
            val cellHeight = edge(row + 1) - edge(row) - gap
            getChildAt(index).measure(
                MeasureSpec.makeMeasureSpec(cellWidth.coerceAtLeast(0), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(cellHeight.coerceAtLeast(0), MeasureSpec.EXACTLY)
            )
        }
        setMeasuredDimension(width, boardSize)
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        for (index in 0 until childCount) {
            val child = getChildAt(index)
            val x = leftEdge + edge(index % axis)
            val y = edge(index / axis)
            child.layout(x, y, x + child.measuredWidth, y + child.measuredHeight)
        }
    }

    private fun edge(index: Int) = (index * step).roundToInt()
}
