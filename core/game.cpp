#include "game.hpp"

#include <algorithm>
#include <cassert>
#include <utility>

namespace sea {
namespace {

constexpr std::array fleetLengths{4, 3, 3, 2, 2, 2, 1, 1, 1, 1};
static_assert(fleetLengths.size() == fleetSize);

Position deck(Position start, int index, bool horizontal) {
    return horizontal ? Position{start.row, start.col + index}
                      : Position{start.row + index, start.col};
}

template <typename T>
const T& choose(const std::vector<T>& choices, std::mt19937& random) {
    assert(!choices.empty());
    std::uniform_int_distribution<std::size_t> index(0, choices.size() - 1);
    return choices[index(random)];
}

void record(Stats& stats, Result result) {
    ++stats.shots;
    if (result != Result::miss) ++stats.hits;
}

} // namespace

bool Position::valid() const {
    return row >= 0 && row < size && col >= 0 && col < size;
}

Mark Cell::draw() const {
    if (fired) return Mark::miss;
    return excluded ? Mark::excluded : Mark::water;
}

void Ship::place(Position position, bool horizontal) {
    position_ = position;
    horizontal_ = horizontal;
    hits_ = 0;
}

void Ship::hit() { ++hits_; }

Mark Ship::color() const {
    if (sunk()) return Mark::sunk;
    return hits_ > 0 ? Mark::hit : Mark::ship;
}

Mark Ship::draw(bool visible, bool fired) const {
    if (fired) return color();
    if (!visible) return Mark::water;
    return hits_ > 0 ? Mark::damaged : Mark::ship;
}

Board::Board() { clear(); }

void Board::clear() {
    fleet_.clear();
    remaining_ = 0;
    for (int row = 0; row < size; ++row) {
        for (int col = 0; col < size; ++col) cells_[row][col] = Cell{{row, col}};
    }
}

PlacementResult Board::validatePlacement(Placement placement, int ignoredShip) const {
    const auto [start, length, horizontal] = placement;
    if (!start.valid() || !deck(start, length - 1, horizontal).valid()) {
        return PlacementResult::outside;
    }
    for (int i = 0; i < length; ++i) {
        const auto position = deck(start, i, horizontal);
        for (int row = position.row - 1; row <= position.row + 1; ++row) {
            for (int col = position.col - 1; col <= position.col + 1; ++col) {
                if (!Position{row, col}.valid()) continue;
                const int id = cells_[row][col].ship;
                if (id != -1 && id != ignoredShip) return PlacementResult::touching;
            }
        }
    }
    return PlacementResult::placed;
}

void Board::addShip(Placement placement) {
    const auto [start, length, horizontal] = placement;
    const int id = static_cast<int>(fleet_.size());
    switch (length) {
        case 4: fleet_.push_back(std::make_unique<Battleship>()); break;
        case 3: fleet_.push_back(std::make_unique<Cruiser>()); break;
        case 2: fleet_.push_back(std::make_unique<Destroyer>()); break;
        case 1: fleet_.push_back(std::make_unique<PatrolBoat>()); break;
        default: assert(false); return;
    }
    fleet_.back()->place(start, horizontal);
    setShipCells(*fleet_.back(), id);
    ++remaining_;
}

void Board::setShipCells(const Ship& ship, int id) {
    for (int i = 0; i < ship.length(); ++i) {
        const auto [row, col] = deck(ship.position(), i, ship.horizontal());
        cells_[row][col].ship = id;
    }
}

PlacementResult Board::placeShip(Placement placement, bool commit) {
    const int available = std::count(fleetLengths.begin(), fleetLengths.end(), placement.length);
    const int used = std::count_if(fleet_.begin(), fleet_.end(), [&](const auto& ship) {
        return ship->length() == placement.length;
    });
    if (used >= available) return PlacementResult::unavailable;
    const auto result = validatePlacement(placement);
    if (commit && result == PlacementResult::placed) addShip(placement);
    return result;
}

PlacementResult Board::moveShip(Position origin, Position destination, bool horizontal, bool commit) {
    if (!origin.valid()) return PlacementResult::outside;
    const int id = cells_[origin.row][origin.col].ship;
    if (id < 0) return PlacementResult::unavailable;
    Ship& ship = *fleet_[id];
    const auto result = validatePlacement({destination, ship.length(), horizontal}, id);
    if (commit && result == PlacementResult::placed) {
        setShipCells(ship, -1);
        ship.place(destination, horizontal);
        setShipCells(ship, id);
    }
    return result;
}

bool Board::undoPlacement() {
    if (fleet_.empty()) return false;
    setShipCells(*fleet_.back(), -1);
    fleet_.pop_back();
    --remaining_;
    return true;
}

void Board::deploy(std::mt19937& random) {
    // Restart from an empty board if a partial deployment leaves no legal placement.
    bool complete;
    do {
        clear();
        complete = true;
        for (int length : fleetLengths) {
            std::vector<Placement> placements;
            for (const auto& row : cells_) {
                for (const Cell& cell : row) {
                    if (validatePlacement({cell.position, length, true}) == PlacementResult::placed) {
                        placements.push_back({cell.position, length, true});
                    }
                    if (length > 1 &&
                        validatePlacement({cell.position, length, false}) == PlacementResult::placed) {
                        placements.push_back({cell.position, length, false});
                    }
                }
            }
            if (placements.empty()) {
                complete = false;
                break;
            }
            addShip(choose(placements, random));
        }
    } while (!complete);
}

Mark Board::draw(Position position, bool visible) const {
    if (!position.valid()) return Mark::water;
    const Cell& cell = cells_[position.row][position.col];
    if (cell.ship < 0) return cell.draw();
    return fleet_[cell.ship]->draw(visible, cell.fired);
}

bool Board::canFire(Position position) const {
    if (!position.valid()) return false;
    const Cell& cell = cells_[position.row][position.col];
    return !cell.fired && !cell.excluded;
}

void Board::excludeAround(const Ship& ship) {
    for (int i = 0; i < ship.length(); ++i) {
        const auto position = deck(ship.position(), i, ship.horizontal());
        for (int row = position.row - 1; row <= position.row + 1; ++row) {
            for (int col = position.col - 1; col <= position.col + 1; ++col) {
                if (!Position{row, col}.valid()) continue;
                Cell& cell = cells_[row][col];
                if (cell.ship < 0 && !cell.fired) cell.excluded = true;
            }
        }
    }
}

Result Board::fire(Position position) {
    if (!canFire(position)) return Result::invalid;
    Cell& cell = cells_[position.row][position.col];
    cell.fired = true;
    if (cell.ship < 0) return Result::miss;
    Ship& ship = *fleet_[cell.ship];
    ship.hit();
    if (!ship.sunk()) return Result::hit;
    --remaining_;
    excludeAround(ship);
    return Result::sunk;
}

Game::Game(std::uint32_t seed, Mode mode)
    : random_(seed), mode_(mode), turn_(mode == Mode::automatic ? Turn::player : Turn::setup) {
    if (mode == Mode::automatic) player_.deploy(random_);
    if (mode != Mode::local) opponent_.deploy(random_);
}

Board* Game::deployingBoard() {
    if (turn_ == Turn::setup) return &player_;
    if (turn_ == Turn::setupSecond) return &opponent_;
    return nullptr;
}

PlacementResult Game::placeShip(Placement placement, bool commit) {
    auto* board = deployingBoard();
    return board ? board->placeShip(placement, commit) : PlacementResult::locked;
}

PlacementResult Game::moveShip(Position origin, Position destination, bool horizontal, bool commit) {
    auto* board = deployingBoard();
    return board ? board->moveShip(origin, destination, horizontal, commit) : PlacementResult::locked;
}

bool Game::undoPlacement() {
    auto* board = deployingBoard();
    return board && board->undoPlacement();
}

bool Game::finishDeployment() {
    auto* board = deployingBoard();
    if (!board || board->remaining() != fleetSize) return false;
    turn_ = mode_ == Mode::local && turn_ == Turn::setup ? Turn::setupSecond : Turn::player;
    return true;
}

Shot Game::fire(Position position) {
    if (mode_ == Mode::local) return localFire(position);
    if (turn_ != Turn::player) return {position, Result::invalid};
    const auto result = opponent_.fire(position);
    if (result != Result::invalid) record(playerStats_, result);
    if (result == Result::miss) turn_ = Turn::computer;
    if (!opponent_.remaining()) turn_ = Turn::victory;
    return {position, result};
}

Shot Game::localFire(Position position) {
    if (turn_ != Turn::player && turn_ != Turn::secondPlayer) return {position, Result::invalid};
    const bool first = turn_ == Turn::player;
    Board& target = first ? opponent_ : player_;
    const auto result = target.fire(position);
    if (result == Result::invalid) return {position, result};
    record(first ? playerStats_ : computerStats_, result);
    if (target.remaining() == 0) turn_ = first ? Turn::victory : Turn::defeat;
    else turn_ = first ? Turn::secondPlayer : Turn::player;
    return {position, result};
}

Position Game::computerTarget() {
    std::vector<Position> candidates;
    if (targetHits_.size() == 1) {
        const auto [row, col] = targetHits_.front();
        for (Position position : {Position{row - 1, col}, {row + 1, col},
                                  {row, col - 1}, {row, col + 1}}) {
            if (player_.canFire(position)) candidates.push_back(position);
        }
    } else if (targetHits_.size() > 1) {
        const bool horizontal = targetHits_[0].row == targetHits_[1].row;
        const auto coordinate = [horizontal](Position position) {
            return horizontal ? position.col : position.row;
        };
        const auto [first, last] = std::minmax_element(
            targetHits_.begin(), targetHits_.end(),
            [&](Position left, Position right) { return coordinate(left) < coordinate(right); });
        const Position before = deck(*first, -1, horizontal);
        const Position after = deck(*last, 1, horizontal);
        if (player_.canFire(before)) candidates.push_back(before);
        if (player_.canFire(after)) candidates.push_back(after);
    }
    if (!candidates.empty()) return choose(candidates, random_);

    for (int row = 0; row < size; ++row) {
        for (int col = 0; col < size; ++col) {
            if (player_.canFire({row, col})) candidates.push_back({row, col});
        }
    }
    return choose(candidates, random_);
}

Shot Game::computerFire() {
    if (turn_ != Turn::computer) return {};
    const Position position = computerTarget();
    const auto result = player_.fire(position);
    record(computerStats_, result);
    if (result == Result::hit) targetHits_.push_back(position);
    if (result == Result::sunk) targetHits_.clear();
    if (result == Result::miss) turn_ = Turn::player;
    if (!player_.remaining()) turn_ = Turn::defeat;
    return {position, result};
}

} // namespace sea
