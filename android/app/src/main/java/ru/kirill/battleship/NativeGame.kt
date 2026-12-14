package ru.kirill.battleship

internal enum class Turn { PLAYER, COMPUTER, VICTORY, DEFEAT, SETUP, SETUP_SECOND, SECOND_PLAYER;
    val second get() = this == SETUP_SECOND || this == SECOND_PLAYER
    val deploying get() = this == SETUP || this == SETUP_SECOND
    val finished get() = this == VICTORY || this == DEFEAT
}
internal enum class Mark { WATER, SHIP, MISS, HIT, SUNK, EXCLUDED, DAMAGED }
internal enum class HitResult { INVALID, MISS, HIT, SUNK }
internal enum class PlacementResult { PLACED, UNAVAILABLE, OUTSIDE, TOUCHING, LOCKED }

internal const val BOARD_SIZE = 10
internal const val BOARD_AREA = BOARD_SIZE * BOARD_SIZE
internal const val FLEET_SIZE = 10

internal data class Placement(val index: Int, val length: Int, val horizontal: Boolean) {
    fun deck(offset: Int): Int {
        if (index < 0) return -1
        val row = index / BOARD_SIZE + if (horizontal) 0 else offset
        val col = index % BOARD_SIZE + if (horizontal) offset else 0
        return if (row in 0 until BOARD_SIZE && col in 0 until BOARD_SIZE) row * BOARD_SIZE + col else -1
    }
}

internal data class Shot(val index: Int, val result: HitResult) {
    val coordinate get() = "${'A' + index % BOARD_SIZE}${index / BOARD_SIZE + 1}"
}

internal data class Fleet(val remaining: Int, val shots: Int, val hits: Int, val cells: List<Mark>)
internal data class Snapshot(val turn: Turn, val player: Fleet, val opponent: Fleet)

internal class NativeGame(seed: Int, local: Boolean) : AutoCloseable {
    private val handle = create(seed, local)
    val turn get() = Turn.entries[readTurn(handle)]

    fun placeShip(ship: Placement, source: Int = -1, commit: Boolean = true) =
        PlacementResult.entries[place(handle, source, ship.index, ship.length, ship.horizontal, commit)]

    fun undoPlacement() = undo(handle)
    fun finishDeployment() = begin(handle)

    fun fire(index: Int) = Shot(index, HitResult.entries[playerFire(handle, index)])

    fun computerTurn(): Shot {
        val encoded = computerFire(handle)
        return Shot(encoded / 4, HitResult.entries[encoded % 4])
    }

    fun state(second: Boolean = false): Snapshot {
        val data = snapshot(handle, second)
        return Snapshot(
            Turn.entries[data[0]],
            Fleet(data[1], data[3], data[4], List(BOARD_AREA) { Mark.entries[data[7 + it]] }),
            Fleet(data[2], data[5], data[6], List(BOARD_AREA) { Mark.entries[data[7 + BOARD_AREA + it]] })
        )
    }

    override fun close() = destroy(handle)

    private external fun create(seed: Int, local: Boolean): Long
    private external fun destroy(handle: Long)
    private external fun place(handle: Long, source: Int, target: Int, length: Int,
                               horizontal: Boolean, commit: Boolean): Int
    private external fun undo(handle: Long): Boolean
    private external fun begin(handle: Long): Boolean
    private external fun readTurn(handle: Long): Int
    private external fun playerFire(handle: Long, index: Int): Int
    private external fun computerFire(handle: Long): Int
    private external fun snapshot(handle: Long, second: Boolean): IntArray

    private companion object {
        init { System.loadLibrary("sea_jni") }
    }
}
