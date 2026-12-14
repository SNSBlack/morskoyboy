#pragma once

#include <array>
#include <cstdint>
#include <memory>
#include <random>
#include <vector>

namespace sea {

inline constexpr int size = 10;
inline constexpr int fleetSize = 10;

struct Position {
    int row;
    int col;
    bool valid() const;
};

enum class Mark { water, ship, miss, hit, sunk, excluded, damaged };
enum class Result { invalid, miss, hit, sunk };
enum class Turn { player, computer, victory, defeat, setup, setupSecond, secondPlayer };
enum class Mode { automatic, manual, local };
enum class PlacementResult { placed, unavailable, outside, touching, locked };

struct Placement {
    Position start;
    int length;
    bool horizontal;
};

struct Cell {
    Position position{};
    int ship = -1;
    bool fired = false;
    bool excluded = false;
    Mark draw() const;
};

class Ship {
public:
    virtual ~Ship() = default;
    int length() const { return length_; }
    Position position() const { return position_; }
    bool horizontal() const { return horizontal_; }
    void place(Position position, bool horizontal);
    void hit();
    bool sunk() const { return hits_ == length_; }
    Mark color() const;
    Mark draw(bool visible, bool fired) const;

protected:
    explicit Ship(int length) : length_(length) {}

private:
    int length_;
    Position position_{};
    bool horizontal_ = true;
    int hits_ = 0;
};

class Battleship final : public Ship { public: Battleship() : Ship(4) {} };
class Cruiser final : public Ship { public: Cruiser() : Ship(3) {} };
class Destroyer final : public Ship { public: Destroyer() : Ship(2) {} };
class PatrolBoat final : public Ship { public: PatrolBoat() : Ship(1) {} };

class Board {
public:
    Board();
    void deploy(std::mt19937& random);
    Mark draw(Position position, bool visible) const;
    bool canFire(Position position) const;
    Result fire(Position position);
    int remaining() const { return remaining_; }

private:
    friend class Game;
    std::array<std::array<Cell, size>, size> cells_{};
    std::vector<std::unique_ptr<Ship>> fleet_;
    int remaining_ = 0;

    void clear();
    void addShip(Placement placement);
    PlacementResult validatePlacement(Placement placement, int ignoredShip = -1) const;
    PlacementResult placeShip(Placement placement, bool commit);
    PlacementResult moveShip(Position origin, Position destination, bool horizontal, bool commit);
    void setShipCells(const Ship& ship, int id);
    bool undoPlacement();
    void excludeAround(const Ship& ship);
};

struct Shot {
    Position position{-1, -1};
    Result result = Result::invalid;
};

struct Stats {
    int shots = 0;
    int hits = 0;
};

class Game {
public:
    explicit Game(std::uint32_t seed, Mode mode = Mode::automatic);
    const Board& player() const { return player_; }
    const Board& opponent() const { return opponent_; }
    Turn turn() const { return turn_; }
    Stats playerStats() const { return playerStats_; }
    Stats computerStats() const { return computerStats_; }
    PlacementResult placeShip(Placement placement, bool commit = true);
    PlacementResult moveShip(Position origin, Position destination, bool horizontal, bool commit = true);
    bool undoPlacement();
    bool finishDeployment();
    Shot fire(Position position);
    Shot computerFire();

private:
    std::mt19937 random_;
    Mode mode_;
    Board player_;
    Board opponent_;
    Turn turn_ = Turn::player;
    Stats playerStats_;
    Stats computerStats_;
    std::vector<Position> targetHits_;

    Board* deployingBoard();
    Shot localFire(Position position);
    Position computerTarget();
};

} // namespace sea
