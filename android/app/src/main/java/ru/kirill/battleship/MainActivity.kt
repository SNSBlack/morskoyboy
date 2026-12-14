package ru.kirill.battleship

import android.app.Activity
import android.app.AlertDialog
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.random.Random

class MainActivity : Activity() {
    private enum class Screen { MENU, DEPLOYMENT, BATTLE, PASS, RESULT }

    private var screen = Screen.MENU
    private var local = false
    private lateinit var game: NativeGame
    private lateinit var deploymentView: DeploymentView
    private lateinit var playerBoard: BattleBoard
    private lateinit var opponentBoard: BattleBoard
    private lateinit var playerCount: TextView
    private lateinit var opponentCount: TextView
    private lateinit var status: TextView
    private lateinit var detail: TextView
    private lateinit var statistics: TextView

    private val handler = Handler(Looper.getMainLooper())
    private val computerShot = Runnable { playComputerShot() }
    // Shot coordinates and -1 for each computer shot replay the match from its seed.
    private val moves = ArrayList<Int>()
    private val fleets = listOf(ArrayList<Placement>(), ArrayList<Placement>())
    private val placements get() = fleets[if (game.turn == Turn.SETUP_SECOND) 1 else 0]
    private var completedDeployments = 0
    private var seed = 0
    private var selected = 4
    private var horizontal = true
    private var lastFirst: Shot? = null
    private var lastSecond: Shot? = null
    private var lastMoveFromSecond = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        screen = savedInstanceState?.getString("screen")?.let(Screen::valueOf) ?: Screen.MENU
        if (screen != Screen.MENU && savedInstanceState != null) {
            local = savedInstanceState.getBoolean("local")
            seed = savedInstanceState.getInt("seed")
            selected = savedInstanceState.getInt("selected", 4)
            horizontal = savedInstanceState.getBoolean("horizontal", true)
            game = NativeGame(seed, local)
            completedDeployments = savedInstanceState.getInt(
                "completedDeployments", if (screen == Screen.BATTLE) 1 else 0
            )
            restoreFleet(0, savedInstanceState.getIntArray("placements"))
            if (local && completedDeployments >= 1) {
                restoreFleet(1, savedInstanceState.getIntArray("placementsSecond"))
            }
            savedInstanceState.getIntArray("moves")?.forEach { index ->
                moves.add(index)
                applyMove(index)
            }
        }
        showScreen()
    }

    override fun onStart() {
        super.onStart()
        scheduleComputer()
    }

    override fun onStop() {
        handler.removeCallbacks(computerShot)
        super.onStop()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("screen", screen.name)
        outState.putBoolean("local", local)
        outState.putInt("seed", seed)
        outState.putInt("selected", selected)
        outState.putBoolean("horizontal", horizontal)
        outState.putInt("completedDeployments", completedDeployments)
        outState.putIntArray("placements", encodeFleet(fleets[0]))
        outState.putIntArray("placementsSecond", encodeFleet(fleets[1]))
        outState.putIntArray("moves", moves.toIntArray())
        super.onSaveInstanceState(outState)
    }

    private fun encodeFleet(fleet: List<Placement>) = fleet.flatMap { ship ->
        listOf(ship.index, ship.length, if (ship.horizontal) 1 else 0)
    }.toIntArray()

    private fun restoreFleet(seat: Int, data: IntArray?) {
        data?.asList()?.chunked(3)?.forEach {
            val ship = Placement(it[0], it[1], it[2] == 1)
            check(game.placeShip(ship) == PlacementResult.PLACED)
            fleets[seat].add(ship)
        }
        if (completedDeployments > seat) check(game.finishDeployment())
    }

    override fun onDestroy() {
        if (screen != Screen.MENU) game.close()
        super.onDestroy()
    }

    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    override fun onBackPressed() {
        if (screen == Screen.MENU) super.onBackPressed() else requestMenu()
    }

    private fun showScreen() {
        val view = when (screen) {
            Screen.MENU -> buildMenu()
            Screen.DEPLOYMENT -> DeploymentView(
                this, if (local) playerName(game.turn.second) else "Ваш флот",
                if (local && game.turn == Turn.SETUP) "Готово" else "В бой",
                ::requestMenu, ::selectShip, ::rotateShip, ::undoShip, ::finishDeployment,
                ::tapDeploymentCell, ::editPlacement
            ).also { deploymentView = it }
            Screen.BATTLE -> buildBattle()
            Screen.PASS -> buildPass()
            Screen.RESULT -> buildResult()
        }
        val frame = FrameLayout(this).apply { setBackgroundColor(SEA_BACKGROUND) }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (Build.VERSION.SDK_INT < 35) {
                @Suppress("DEPRECATION")
                window.setDecorFitsSystemWindows(false)
            }
            frame.setOnApplyWindowInsetsListener { view, insets ->
                val safe = insets.getInsets(
                    WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
                )
                view.setPadding(safe.left, safe.top, safe.right, safe.bottom)
                insets
            }
        }
        frame.addView(view)
        setContentView(frame)
        when (screen) {
            Screen.MENU, Screen.PASS, Screen.RESULT -> Unit
            Screen.DEPLOYMENT -> redrawDeployment()
            Screen.BATTLE -> redraw()
        }
        // The covered board is already detached before the new screen starts animating.
        view.reveal(shift = if (screen == Screen.PASS) 5 else 10)
    }

    private fun centeredScreen(content: LinearLayout.() -> Unit): View =
        ScrollView(this).apply {
            isFillViewport = true
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(dp(20), dp(24), dp(20), dp(24))
                content()
            })
        }

    private fun buildMenu(): View = centeredScreen {
        val emblem = ImageView(this@MainActivity).apply {
            setImageResource(R.drawable.ic_launcher)
            background = surface(PANEL, 22)
            clipToOutline = true
        }
        addView(emblem, LinearLayout.LayoutParams(dp(96), dp(96)))
        addView(centeredLabel("Морской бой", 36f, TEXT, true), centeredParams(18))
        addView(gameButton("Против компьютера", primary = true) { newDeployment(false) }, actionParams(26))
        addView(gameButton("Игра с другом") { newDeployment(true) }, actionParams(10))
    }

    private fun buildPass(): View = centeredScreen {
        val turn = game.turn
        val next = playerName(turn.second)
        val instruction = if (turn.deploying) {
            "Передайте телефон. Нажмите «Готов», чтобы расставить свой флот."
        } else {
            "Передайте телефон. Нажмите «Готов», чтобы открыть своё поле и сделать выстрел."
        }
        addView(centeredLabel(next, 32f, TEXT, true), centeredParams(0))
        lastShotText()?.let {
            addView(centeredLabel(it, 15f, shotAccent(lastShot()?.result)).apply {
                reveal(shift = 8, duration = 280, delay = 85)
            }, centeredParams(10))
        }
        addView(centeredLabel(instruction, 16f, MUTED), centeredParams(12))
        addView(gameButton("Готов", primary = true) {
            screen = if (game.turn.deploying) Screen.DEPLOYMENT else Screen.BATTLE
            showScreen()
            if (screen == Screen.BATTLE) lastShot()?.let { playerBoard.animateShot(it, delay = 95) }
        }, actionParams(24))
        addView(gameButton("Меню", action = ::requestMenu), actionParams(8))
    }

    private fun buildResult(): View = centeredScreen {
        val state = game.state()
        val winner = playerName(state.turn == Turn.DEFEAT)
        addView(centeredLabel("Победил $winner", 30f, TEXT, true), centeredParams(0))
        lastShotText()?.let {
            addView(centeredLabel(it, 15f, shotAccent(lastShot()?.result)).apply {
                reveal(shift = 8, duration = 280, delay = 85)
            }, centeredParams(8))
        }
        addView(centeredLabel(statsLine("Игрок 1", state.player), 15f, MUTED), centeredParams(16))
        addView(centeredLabel(statsLine("Игрок 2", state.opponent), 15f, MUTED), centeredParams(4))
        addView(gameButton("Новая партия", primary = true) { newDeployment(true) }, actionParams(24))
        addView(gameButton("Меню", action = ::requestMenu), actionParams(8))
    }

    private fun centeredLabel(text: String, size: Float, color: Int, bold: Boolean = false) =
        gameLabel(text, size, color, bold).apply { gravity = Gravity.CENTER }

    private fun centeredParams(top: Int) = LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(top) }

    private fun actionParams(top: Int) =
        LinearLayout.LayoutParams(dp(232), dp(50)).apply { topMargin = dp(top) }

    private fun playerName(second: Boolean) = if (second) "Игрок 2" else "Игрок 1"

    private fun buildBattle(): View {
        val scroll = ScrollView(this).apply {
            id = 1001
            isFillViewport = true
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(20))
            gravity = Gravity.CENTER_HORIZONTAL
        }
        val landscape = resources.configuration.screenWidthDp >= 650
        val screenWidth = if (landscape) 744 else 410
        val column = object : LinearLayout(this) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val width = MeasureSpec.getSize(widthMeasureSpec).coerceAtMost(dp(screenWidth))
                super.onMeasure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), heightMeasureSpec)
            }
        }.apply { orientation = LinearLayout.VERTICAL }
        content.addView(column, fullWidth(0))
        scroll.addView(content)

        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        val title = gameLabel("Морской бой", 24f, TEXT, bold = true)
        header.addView(title, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(gameButton("Меню", action = ::requestMenu), LinearLayout.LayoutParams(-2, dp(44)))
        header.addView(gameButton("Заново", action = ::requestNewGame),
            LinearLayout.LayoutParams(-2, dp(44)).apply { marginStart = dp(6) })
        column.addView(header)

        val message = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = surface(PANEL, 14)
            setPadding(dp(14), dp(8), dp(14), dp(8))
            minimumHeight = dp(57)
        }
        status = gameLabel("", 17f, MINT, bold = true).apply {
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        detail = gameLabel("", 13f, MUTED)
        message.addView(status)
        message.addView(detail)
        column.addView(message, fullWidth(8))

        opponentBoard = BattleBoard(this, true, onCellTap = ::playPlayerShot)
        playerBoard = BattleBoard(this, false) {}
        opponentCount = gameLabel("", 14f, CORAL, bold = true)
        playerCount = gameLabel("", 14f, MINT, bold = true)
        val opponent = fleetPanel(if (local) "Поле соперника" else "Поле компьютера", opponentCount, opponentBoard)
        val player = fleetPanel("Ваше поле", playerCount, playerBoard)
        if (landscape) {
            val pair = LinearLayout(this)
            pair.addView(opponent, LinearLayout.LayoutParams(0, -2, 1f).apply {
                marginEnd = dp(12)
            })
            pair.addView(player, LinearLayout.LayoutParams(0, -2, 1f))
            column.addView(pair, fullWidth(12))
        } else {
            column.addView(opponent, fullWidth(8))
            column.addView(player, fullWidth(8))
        }
        val legend = gameLabel("• промах    × попадание    · контур", 12f, MUTED).apply {
            gravity = Gravity.CENTER
        }
        column.addView(legend, fullWidth(7))
        statistics = gameLabel("", 14f, TEXT).apply {
            background = surface(PANEL, 14)
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        column.addView(statistics, fullWidth(12))
        return scroll
    }

    private fun fleetPanel(name: String, count: TextView, board: BattleBoard) =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = surface(PANEL, 14)
            setPadding(dp(10), dp(8), dp(10), dp(9))
            val heading = LinearLayout(this@MainActivity).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(gameLabel(name, 16f, TEXT, bold = true), LinearLayout.LayoutParams(0, -2, 1f))
                addView(count, LinearLayout.LayoutParams(-2, -2))
            }
            addView(heading)
            addView(board, fullWidth(1))
        }

    private fun fullWidth(top: Int) = LinearLayout.LayoutParams(-1, -2).apply {
        topMargin = dp(top)
    }

    private fun playPlayerShot(index: Int) {
        if (screen != Screen.BATTLE) return
        val shot = applyMove(index)
        if (shot.result == HitResult.INVALID) return
        moves.add(index)
        if (local) {
            screen = if (game.turn.finished) Screen.RESULT else Screen.PASS
            showScreen()
            return
        }
        redraw()
        opponentBoard.animateShot(shot)
        scheduleComputer()
    }

    private fun playComputerShot() {
        val shot = applyMove(-1)
        if (shot.result == HitResult.INVALID) return
        moves.add(-1)
        redraw()
        playerBoard.animateShot(shot)
        scheduleComputer()
    }

    private fun applyMove(index: Int): Shot {
        val byComputer = index == -1
        val bySecond = byComputer || (local && game.turn == Turn.SECOND_PLAYER)
        val shot = if (byComputer) game.computerTurn() else game.fire(index)
        if (shot.result != HitResult.INVALID) {
            if (bySecond) lastSecond = shot else lastFirst = shot
            lastMoveFromSecond = bySecond
        }
        return shot
    }

    private fun scheduleComputer() {
        handler.removeCallbacks(computerShot)
        if (!local && screen == Screen.BATTLE && game.turn == Turn.COMPUTER) {
            handler.postDelayed(computerShot, 450)
        }
    }

    private fun requestNewGame() {
        if ((!local && moves.isEmpty()) || game.turn.finished) {
            newDeployment(local)
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Начать новую партию?")
            .setMessage("Текущая партия завершится.")
            .setNegativeButton("Продолжить", null)
            .setPositiveButton("Новая партия") { _, _ -> newDeployment(local) }
            .show()
    }

    private fun requestMenu() {
        val hasProgress = when (screen) {
            Screen.MENU, Screen.RESULT -> false
            Screen.DEPLOYMENT -> completedDeployments > 0 || placements.isNotEmpty()
            Screen.BATTLE, Screen.PASS -> !game.turn.finished
        }
        if (!hasProgress) {
            returnToMenu()
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Вернуться в меню?")
            .setMessage(if (screen == Screen.DEPLOYMENT) "Расстановка будет сброшена."
                else "Текущая партия завершится.")
            .setNegativeButton("Остаться", null)
            .setPositiveButton("В меню") { _, _ -> returnToMenu() }
            .show()
    }

    private fun returnToMenu() {
        handler.removeCallbacks(computerShot)
        game.close()
        screen = Screen.MENU
        showScreen()
    }

    private fun newDeployment(withFriend: Boolean) {
        handler.removeCallbacks(computerShot)
        if (screen != Screen.MENU) game.close()
        local = withFriend
        seed = Random.nextInt()
        game = NativeGame(seed, local)
        moves.clear()
        fleets.forEach { it.clear() }
        completedDeployments = 0
        selected = 4
        horizontal = true
        lastFirst = null
        lastSecond = null
        lastMoveFromSecond = false
        screen = Screen.DEPLOYMENT
        showScreen()
    }

    private fun selectShip(length: Int) {
        selected = length
        redrawDeployment()
    }

    private fun rotateShip() {
        horizontal = !horizontal
        redrawDeployment()
    }

    private fun tapDeploymentCell(index: Int) {
        val ship = placements.firstOrNull { ship ->
            (0 until ship.length).any { ship.deck(it) == index }
        }
        if (ship != null) {
            if (ship.length > 1) editPlacement(ship.copy(horizontal = !ship.horizontal), ship.index, true)
        } else if (placements.size < FLEET_SIZE) {
            editPlacement(Placement(index, selected, horizontal), -1, true)
        }
    }

    private fun editPlacement(ship: Placement, source: Int, commit: Boolean): PlacementResult {
        if (screen != Screen.DEPLOYMENT) return PlacementResult.LOCKED
        val result = game.placeShip(ship, source, commit)
        if (!commit) return result
        var origin: Placement? = null
        val message = when (result) {
            PlacementResult.PLACED -> {
                if (source < 0) {
                    placements.add(ship)
                    val available = shipTypes.filter { type ->
                        placements.count { it.length == type.length } < type.count
                    }
                    selected = available.firstOrNull { it.length == ship.length }?.length
                        ?: available.firstOrNull()?.length ?: selected
                } else {
                    val index = placements.indexOfFirst { it.index == source }
                    origin = placements.set(index, ship)
                }
                null
            }
            PlacementResult.UNAVAILABLE -> "Все корабли этого размера расставлены. Выберите другой."
            PlacementResult.OUTSIDE -> "Корабль выходит за край поля. Выберите другую клетку или поверните его."
            PlacementResult.TOUCHING -> "Между кораблями нужен зазор в одну клетку, включая углы."
            PlacementResult.LOCKED -> return result
        }
        redrawDeployment(message)
        if (result == PlacementResult.PLACED && origin != ship) {
            deploymentView.animateShip(ship, origin)
        }
        return result
    }

    private fun undoShip() {
        if (!game.undoPlacement()) return
        val ship = placements.removeAt(placements.lastIndex)
        selected = ship.length
        horizontal = ship.horizontal
        redrawDeployment()
        deploymentView.animateRemoval(ship)
    }

    private fun finishDeployment() {
        if (!game.finishDeployment()) return
        ++completedDeployments
        selected = 4
        horizontal = true
        screen = if (local) Screen.PASS else Screen.BATTLE
        showScreen()
    }

    private fun redrawDeployment(message: String? = null) {
        deploymentView.render(game.state(game.turn.second).player, placements, selected, horizontal, message)
    }

    private fun redraw() {
        val second = game.turn == Turn.SECOND_PLAYER
        val state = game.state(second)
        playerCount.updateText("${state.player.remaining} / 10")
        opponentCount.updateText("${state.opponent.remaining} / 10")
        playerCount.contentDescription = "Осталось кораблей: ${state.player.remaining} из 10"
        opponentCount.contentDescription = "Осталось кораблей: ${state.opponent.remaining} из 10"
        playerBoard.render(state.player, false, if (second) lastFirst?.index else lastSecond?.index)
        opponentBoard.render(state.opponent, state.turn == Turn.PLAYER || state.turn == Turn.SECOND_PLAYER,
            if (second) lastSecond?.index else lastFirst?.index)
        status.updateText(when (state.turn) {
            Turn.PLAYER -> if (local) "Ходит Игрок 1" else "Ваш ход"
            Turn.SECOND_PLAYER -> "Ходит Игрок 2"
            Turn.COMPUTER -> "Ход компьютера"
            Turn.VICTORY -> "Вы победили!"
            Turn.DEFEAT -> "Компьютер победил"
            Turn.SETUP, Turn.SETUP_SECOND -> error("Battle requires a deployed fleet")
        })
        status.setTextColor(if (state.turn == Turn.DEFEAT || state.turn == Turn.COMPUTER) CORAL else MINT)
        detail.updateText(lastShotText() ?: if (local) "Выберите клетку на поле соперника."
            else "Выберите клетку на поле компьютера.")
        val finished = state.turn.finished
        val showStatistics = finished && statistics.visibility != View.VISIBLE
        statistics.visibility = if (finished) View.VISIBLE else View.GONE
        if (finished) {
            statistics.text = "Итоги партии\n" + statsLine("Вы", state.player) +
                "\n" + statsLine("Компьютер", state.opponent)
            if (showStatistics) statistics.reveal(shift = 12, duration = 300)
        }
    }

    private fun lastShot() = if (lastMoveFromSecond) lastSecond else lastFirst

    private fun shotAccent(result: HitResult?) = when (result) {
        HitResult.HIT, HitResult.SUNK -> CORAL
        HitResult.MISS -> MUTED
        else -> MINT
    }

    private fun lastShotText(): String? {
        val last = lastShot() ?: return null
        val side = if (local) playerName(lastMoveFromSecond) else if (lastMoveFromSecond) "Компьютер" else "Вы"
        val result = when (last.result) {
            HitResult.MISS -> "мимо"
            HitResult.HIT -> if (local) "попадание" else "попадание, ещё ход"
            HitResult.SUNK -> "корабль потоплен"
            HitResult.INVALID -> return null
        }
        return "$side · ${last.coordinate} · $result"
    }

    private fun statsLine(name: String, fleet: Fleet): String {
        val percent = if (fleet.shots == 0) 0 else (fleet.hits * 100 + fleet.shots / 2) / fleet.shots
        return "$name · ${fleet.hits} из ${fleet.shots} · $percent%"
    }
}
