package ru.kirill.battleship

import android.content.Context
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

internal data class ShipType(val length: Int, val count: Int, val name: String)

internal val shipTypes = listOf(
    ShipType(4, 1, "Линкор"),
    ShipType(3, 2, "Крейсер"),
    ShipType(2, 3, "Эсминец"),
    ShipType(1, 4, "Катер")
)

internal class DeploymentView(
    context: Context,
    private val fleetTitle: String,
    private val continueLabel: String,
    onMenu: () -> Unit,
    onSelect: (Int) -> Unit,
    onRotate: () -> Unit,
    onUndo: () -> Unit,
    onBattle: () -> Unit,
    onCellTap: (Int) -> Unit,
    editPlacement: (Placement, Int, Boolean) -> PlacementResult
) : LinearLayout(context) {
    private var currentPlacements = emptyList<Placement>()
    private var nextShipHorizontal = true
    private var rendered = false
    private val board = BattleBoard(context, false, isDeployment = true, onCellTap = onCellTap)
    private val progress = context.gameLabel("", 15f, MINT, bold = true)
    private val hint = context.gameLabel("", 14f, MUTED).apply {
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        minLines = 2
    }
    private val rotate = context.gameButton("", action = onRotate)
    private val undo = context.gameButton("Отменить", action = onUndo)
    private val battle = context.gameButton(continueLabel, primary = true, action = onBattle)
    private val choices = shipTypes.associateWith { type ->
        context.gameButton("", action = { onSelect(type.length) }).apply {
            textSize = 13f
            setPadding(0, context.dp(2), 0, context.dp(2))
            enableShipDrag {
                if (isEnabled) ShipDrag(Placement(-1, type.length, nextShipHorizontal), 0) else null
            }
        }
    }

    init {
        orientation = VERTICAL
        board.enableDeploymentDrag(::dragFromBoard, editPlacement)
        val content = ScrollView(context).apply {
            isFillViewport = true
            addView(LinearLayout(context).apply {
                orientation = VERTICAL
                setPadding(context.dp(16), context.dp(12), context.dp(16), context.dp(10))
                val heading = LinearLayout(context).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    addView(context.gameLabel("Расстановка", 26f, TEXT, bold = true), LayoutParams(0, -2, 1f))
                    addView(context.gameButton("Меню", action = onMenu), LayoutParams(-2, context.dp(44)))
                }
                addView(heading)
                val map = LinearLayout(context).apply {
                    orientation = VERTICAL
                    background = context.surface(PANEL, 14)
                    setPadding(context.dp(10), context.dp(9), context.dp(10), context.dp(8))
                    addView(progress, LayoutParams(-1, -2).apply {
                        marginStart = context.dp(4)
                    })
                    addView(board, LayoutParams(-1, -2))
                }
                addView(map, rowParams(8))
                addView(hint, rowParams(8))
            })
        }
        addView(content, LayoutParams(-1, 0, 1f))

        val footer = LinearLayout(context).apply {
            orientation = VERTICAL
            background = context.surface(PANEL, 16)
            setPadding(context.dp(12), context.dp(8), context.dp(12), context.dp(10))
            addView(context.gameLabel("Перетащите корабль", 14f, TEXT, bold = true))
            addView(LinearLayout(context).apply {
                choices.values.forEachIndexed { index, button ->
                    addView(button, itemParams(60, index > 0))
                }
            }, rowParams(6))
            addView(LinearLayout(context).apply {
                addView(rotate, itemParams(46, false))
                addView(undo, itemParams(46, true))
                addView(battle, itemParams(46, true))
            }, rowParams(8))
        }
        addView(footer, LayoutParams(-1, -2).apply {
            marginStart = context.dp(10)
            marginEnd = context.dp(10)
            bottomMargin = context.dp(6)
        })
    }

    fun render(fleet: Fleet, placements: List<Placement>, selected: Int, horizontal: Boolean,
               message: String?) {
        currentPlacements = placements
        nextShipHorizontal = horizontal
        val complete = fleet.remaining == FLEET_SIZE
        progress.updateText("$fleetTitle · ${fleet.remaining} / $FLEET_SIZE")
        val direction = if (horizontal) "вправо" else "вниз"
        hint.updateText(message ?: if (complete) {
            "Флот готов. Можно переставить корабли или нажать «$continueLabel»."
        } else {
            "Перетащите корабль на поле. Нажмите на поставленный корабль, чтобы повернуть."
        })
        hint.setTextColor(if (message != null) CORAL else MUTED)
        board.render(fleet, !complete, placements.lastOrNull()?.index)
        choices.forEach { (type, button) ->
            val remaining = type.count - placements.count { it.length == type.length }
            val active = !complete && type.length == selected
            val label = "■".repeat(type.length) + "\n" + "${type.name} ×$remaining"
            val styleChanged = !rendered || button.isSelected != active
            if (button.text.toString() != label) button.text = label
            button.contentDescription = "${type.name}, палуб: ${type.length}, осталось: $remaining"
            setAvailable(button, remaining > 0)
            if (styleChanged) {
                button.isSelected = active
                button.background = context.ripple(
                    if (active) 0xFF23534F.toInt() else SEA_BACKGROUND, 8,
                    if (active) MINT else Color.TRANSPARENT
                )
                val lift = if (active && motionEnabled()) -context.dp(2).toFloat() else 0f
                if (rendered && motionEnabled()) {
                    button.animate().translationY(lift).setDuration(175).setInterpolator(easeOut).start()
                } else button.translationY = lift
            }
        }
        val rotateText = if (horizontal) "Повернуть →" else "Повернуть ↓"
        if (rotate.text != rotateText) {
            rotate.text = rotateText
            if (rendered && motionEnabled()) {
                rotate.rotation = if (horizontal) 5f else -5f
                rotate.animate().rotation(0f).setDuration(200).setInterpolator(easeOut).start()
            }
        }
        rotate.contentDescription = "Повернуть корабль. Текущее направление — $direction"
        setAvailable(rotate, !complete && selected > 1)
        setAvailable(undo, placements.isNotEmpty())
        setAvailable(battle, complete)
        rendered = true
    }

    fun animateShip(ship: Placement, origin: Placement?) = board.animateShip(ship, origin)

    fun animateRemoval(ship: Placement) = board.animateRemoval(ship)

    private fun dragFromBoard(index: Int): ShipDrag? {
        for (ship in currentPlacements) {
            for (offset in 0 until ship.length) {
                if (ship.deck(offset) == index) return ShipDrag(ship, offset)
            }
        }
        return null
    }

    private fun setAvailable(view: View, available: Boolean) {
        if (rendered && view.isEnabled == available) return
        view.isEnabled = available
        val opacity = if (available) 1f else 0.45f
        if (rendered && motionEnabled()) {
            view.animate().alpha(opacity).setDuration(170).setInterpolator(easeOut).start()
        } else view.alpha = opacity
    }

    private fun rowParams(top: Int) = LayoutParams(-1, -2).apply { topMargin = context.dp(top) }

    private fun itemParams(height: Int, separated: Boolean) =
        LayoutParams(0, context.dp(height), 1f).apply {
            if (separated) marginStart = context.dp(5)
        }
}

internal fun Context.gameButton(value: String, primary: Boolean = false, action: () -> Unit) =
    android.widget.Button(this).apply {
        text = value
        isAllCaps = false
        textSize = 14f
        setTextColor(if (primary) SEA_BACKGROUND else MINT)
        minWidth = 0
        minimumWidth = 0
        elevation = 0f
        stateListAnimator = pressMotion()
        backgroundTintList = null
        background = ripple(if (primary) MINT else SEA_BACKGROUND, 10,
            if (primary) Color.TRANSPARENT else 0xFF335361.toInt())
        setPadding(dp(8), 0, dp(8), 0)
        setOnClickListener { action() }
    }

internal fun Context.gameLabel(value: String, size: Float, color: Int, bold: Boolean = false) =
    TextView(this).apply {
        text = value
        textSize = size
        setTextColor(color)
        typeface = android.graphics.Typeface.create(
            if (bold) "sans-serif-medium" else "sans-serif", android.graphics.Typeface.NORMAL
        )
    }
