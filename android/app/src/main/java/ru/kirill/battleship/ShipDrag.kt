package ru.kirill.battleship

import android.content.ClipData
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Point
import android.os.Build
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import kotlin.math.hypot

internal data class ShipDrag(val ship: Placement, val grabbedDeck: Int) {
    fun at(cell: Int): Placement =
        ship.copy(index = ship.copy(index = cell).deck(-grabbedDeck))
}

internal fun View.enableShipDrag(shipAtTouch: () -> ShipDrag?) {
    val slop = ViewConfiguration.get(context).scaledTouchSlop
    var pending: ShipDrag? = null
    var downX = 0f
    var downY = 0f
    setOnTouchListener { view, event ->
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                pending = shipAtTouch()
                downX = event.x
                downY = event.y
                if (pending != null) view.parent.requestDisallowInterceptTouchEvent(true)
                false
            }
            MotionEvent.ACTION_MOVE -> {
                val drag = pending
                if (drag == null || hypot(event.x - downX, event.y - downY) <= slop) {
                    false
                } else {
                    pending = null
                    val started = view.startShipDrag(drag)
                    if (started) view.isPressed = false
                    started
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                pending = null
                view.parent.requestDisallowInterceptTouchEvent(false)
                false
            }
            else -> false
        }
    }
}

@Suppress("DEPRECATION")
private fun View.startShipDrag(drag: ShipDrag): Boolean {
    val shadow = ShipShadow(drag, context.dp(24), context.dp(2))
    val data = ClipData.newPlainText("Корабль", "")
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
        startDragAndDrop(data, shadow, drag, 0)
    } else {
        startDrag(data, shadow, drag, 0)
    }
}

private class ShipShadow(
    private val drag: ShipDrag,
    private val deckSize: Int,
    gap: Int
) : View.DragShadowBuilder() {
    private val stride = deckSize + gap
    private val length = (drag.ship.length - 1) * stride + deckSize
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = MINT; alpha = 150 }

    override fun onProvideShadowMetrics(size: Point, touch: Point) {
        val offset = drag.grabbedDeck * stride + deckSize / 2
        if (drag.ship.horizontal) {
            size.set(length, deckSize)
            touch.set(offset, deckSize / 2)
        } else {
            size.set(deckSize, length)
            touch.set(deckSize / 2, offset)
        }
    }

    override fun onDrawShadow(canvas: Canvas) {
        val radius = deckSize / 6f
        for (i in 0 until drag.ship.length) {
            val x = if (drag.ship.horizontal) (i * stride).toFloat() else 0f
            val y = if (drag.ship.horizontal) 0f else (i * stride).toFloat()
            canvas.drawRoundRect(x, y, x + deckSize, y + deckSize, radius, radius, paint)
        }
    }
}
