#include "game.hpp"

#include <algorithm>
#include <cstdlib>
#include <iostream>

namespace {

void check(bool condition, const char* message) {
    if (!condition) {
        std::cerr << message << '\n';
        std::exit(EXIT_FAILURE);
    }
}

void checkFleet(std::mt19937& random) {
    sea::Board board;
    board.deploy(random);
    std::array<std::array<int, sea::size>, sea::size> ids{};
    std::vector<std::vector<sea::Position>> ships;
    for (int row = 0; row < sea::size; ++row) {
        for (int col = 0; col < sea::size; ++col) {
            check(board.draw({row, col}, false) == sea::Mark::water, "Untouched ships must be hidden");
            if (ids[row][col] || board.draw({row, col}, true) != sea::Mark::ship) continue;
            ships.push_back({{row, col}});
            const int id = static_cast<int>(ships.size());
            ids[row][col] = id;
            const bool horizontal = board.draw({row, col + 1}, true) == sea::Mark::ship;
            for (int offset = 1; offset < sea::size; ++offset) {
                const sea::Position next{row + (horizontal ? 0 : offset),
                                         col + (horizontal ? offset : 0)};
                if (board.draw(next, true) != sea::Mark::ship) break;
                ids[next.row][next.col] = id;
                ships.back().push_back(next);
            }
        }
    }
    std::array<int, 5> lengths{};
    for (const auto& ship : ships) {
        check(ship.size() <= 4, "Ship longer than four decks");
        ++lengths[ship.size()];
        for (auto position : ship) {
            for (int dr = -1; dr <= 1; ++dr) {
                for (int dc = -1; dc <= 1; ++dc) {
                    const sea::Position next{position.row + dr, position.col + dc};
                    if (!next.valid()) continue;
                    const int nearby = ids[next.row][next.col];
                    check(!nearby || nearby == ids[position.row][position.col], "Ships touch");
                }
            }
        }
    }
    check(lengths == std::array{0, 4, 3, 2, 1}, "Wrong fleet composition");

    int remaining = 10;
    for (const auto& ship : ships) {
        for (std::size_t i = 0; i < ship.size(); ++i) {
            const bool last = i + 1 == ship.size();
            check(board.fire(ship[i]) == (last ? sea::Result::sunk : sea::Result::hit),
                  "A ship must sink exactly when its last deck is hit");
            check(board.fire(ship[i]) == sea::Result::invalid, "Repeat shots must fail");
            if (!last) {
                check(board.draw(ship[i + 1], true) == sea::Mark::damaged,
                      "Damage must change ship color before it sinks");
                check(board.draw(ship[i + 1], false) == sea::Mark::water,
                      "Damage must leave unhit enemy decks hidden");
            }
        }
        check(board.remaining() == --remaining, "The remaining ship count must drop on sinking");
        for (auto position : ship) {
            for (int dr = -1; dr <= 1; ++dr) {
                for (int dc = -1; dc <= 1; ++dc) {
                    const sea::Position next{position.row + dr, position.col + dc};
                    if (next.valid() && !ids[next.row][next.col]) {
                        check(board.draw(next, false) == sea::Mark::excluded &&
                              !board.canFire(next), "Water around a sunk ship must be excluded");
                    }
                }
            }
        }
    }
}

void checkMatch(std::uint32_t seed) {
    sea::Game game(seed);
    int moves = 0;
    for (int i = 0; i < sea::size * sea::size && game.turn() == sea::Turn::player; ++i) {
        const sea::Position position{i / sea::size, i % sea::size};
        if (!game.opponent().canFire(position)) continue;
        const auto shot = game.fire(position);
        ++moves;
        if (shot.result == sea::Result::miss) {
            check(game.turn() == sea::Turn::computer, "A miss must change sides");
            check(game.fire(position).result == sea::Result::invalid, "Wrong side may not fire");
        } else {
            check(game.turn() == sea::Turn::player || game.turn() == sea::Turn::victory,
                  "A hit must keep the turn or end the match");
        }
        while (game.turn() == sea::Turn::computer) {
            check(++moves <= 200, "The match must finish within two boards worth of shots");
            const auto response = game.computerFire();
            check(response.result != sea::Result::invalid, "Computer must choose a legal shot");
            check(!game.player().canFire(response.position), "Computer shot must be consumed");
        }
    }
    const bool victory = game.turn() == sea::Turn::victory && game.opponent().remaining() == 0;
    const bool defeat = game.turn() == sea::Turn::defeat && game.player().remaining() == 0;
    check(victory || defeat, "The match must end when a fleet is sunk");
    check(game.playerStats().shots + game.computerStats().shots == moves,
          "Only legal shots count toward statistics");
    check(game.fire({0, 0}).result == sea::Result::invalid &&
          game.computerFire().result == sea::Result::invalid, "Completed matches must reject shots");
}

constexpr std::array manualFleet{
    sea::Placement{{0, 0}, 4, true}, sea::Placement{{0, 5}, 3, false},
    sea::Placement{{0, 7}, 3, false}, sea::Placement{{0, 9}, 2, false},
    sea::Placement{{2, 0}, 2, true}, sea::Placement{{2, 3}, 2, false},
    sea::Placement{{4, 1}, 1, true}, sea::Placement{{4, 6}, 1, true},
    sea::Placement{{4, 9}, 1, true}, sea::Placement{{6, 8}, 1, true}
};

void checkManualDeployment() {
    using sea::PlacementResult;
    sea::Game game(17, sea::Mode::manual);
    check(game.turn() == sea::Turn::setup && game.player().remaining() == 0,
          "Manual deployment must start with an empty board");
    check(!game.finishDeployment() && !game.undoPlacement() &&
          game.fire({0, 0}).result == sea::Result::invalid &&
          game.computerFire().result == sea::Result::invalid,
          "An empty fleet must not enter battle");
    check(game.placeShip({{-1, 0}, 4, true}) == PlacementResult::outside &&
          game.placeShip({{8, 0}, 4, false}) == PlacementResult::outside &&
          game.placeShip({{0, 0}, 5, true}) == PlacementResult::unavailable,
          "Out-of-bounds placements and unknown hull sizes must be rejected");

    const auto& fleet = manualFleet;
    check(game.placeShip(fleet.front()) == PlacementResult::placed, "Legal ship must be placed");
    check(game.moveShip({0, 1}, {0, 1}, true, false) == PlacementResult::placed &&
          game.player().draw({0, 4}, true) == sea::Mark::water,
          "A drag preview must not move any decks");
    check(game.moveShip({0, 1}, {0, 1}, true) == PlacementResult::placed &&
          game.player().draw({0, 0}, true) == sea::Mark::water &&
          game.player().draw({0, 4}, true) == sea::Mark::ship &&
          game.player().remaining() == 1, "Moving must allow overlap with the ship's old position");
    check(game.moveShip({0, 1}, {0, 1}, false) == PlacementResult::placed &&
          game.player().draw({3, 1}, true) == sea::Mark::ship &&
          game.player().draw({0, 4}, true) == sea::Mark::water,
          "Rotation must move the decks around the chosen anchor");
    check(game.moveShip({1, 1}, {9, 1}, false) == PlacementResult::outside &&
          game.player().draw({3, 1}, true) == sea::Mark::ship,
          "A rejected move must preserve the previous hull");
    check(game.moveShip({3, 1}, {0, 0}, true) == PlacementResult::placed,
          "Dragging a non-anchor deck must identify its entire ship");
    check(game.placeShip({{1, 4}, 1, true}) == PlacementResult::touching &&
          game.placeShip({{0, 3}, 1, true}) == PlacementResult::touching,
          "Diagonal contact and overlapping decks must be rejected");
    check(game.placeShip({{6, 0}, 4, true}) == PlacementResult::unavailable,
          "A player must not exceed the fleet quota");
    for (std::size_t i = 1; i < fleet.size(); ++i) {
        check(game.placeShip(fleet[i]) == PlacementResult::placed,
              "Legal horizontal and vertical ships must both be placed");
    }
    check(game.player().draw({2, 5}, true) == sea::Mark::ship &&
          game.player().draw({0, 3}, true) == sea::Mark::ship,
          "The board must show all decks in the chosen orientation");
    check(game.moveShip({0, 5}, {0, 5}, true) == PlacementResult::touching &&
          game.player().draw({2, 5}, true) == sea::Mark::ship,
          "Rotation into a neighboring ship must preserve the original direction");
    check(game.moveShip(fleet.back().start, {7, 8}, true) == PlacementResult::placed &&
          game.player().remaining() == sea::fleetSize, "A full fleet must still permit editing");
    check(game.undoPlacement() && game.player().draw({7, 8}, true) == sea::Mark::water &&
          !game.finishDeployment(), "Undo must clear the ship and prevent early battle");
    check(game.placeShip(fleet.back()) == PlacementResult::placed && game.finishDeployment() &&
          game.turn() == sea::Turn::player, "A complete replacement fleet must enter battle");
    check(!game.undoPlacement() && game.placeShip(fleet.back()) == PlacementResult::locked &&
          game.moveShip({0, 0}, {0, 0}, false) == PlacementResult::locked &&
          game.fire({0, 0}).result != sea::Result::invalid,
          "Battle must enable shots and lock placements");
}

void checkLocalMatch() {
    using sea::Mark;
    using sea::PlacementResult;
    using sea::Result;
    using sea::Turn;
    sea::Game game(17, sea::Mode::local);
    check(game.player().remaining() == 0 && game.opponent().remaining() == 0,
          "Neither local player starts with an automatic fleet");
    for (const auto& ship : manualFleet) {
        check(game.placeShip(ship) == PlacementResult::placed, "First fleet placement");
    }
    check(game.finishDeployment() && game.turn() == Turn::setupSecond &&
          !game.finishDeployment() && game.fire({0, 0}).result == Result::invalid,
          "Player two must finish their own deployment before combat");
    check(game.moveShip({0, 0}, {0, 0}, false) == PlacementResult::unavailable &&
          game.player().draw({0, 3}, true) == Mark::ship,
          "Player two must not edit the first fleet during deployment");
    for (auto ship : manualFleet) {
        ship.start.row += 2;
        check(game.placeShip(ship) == PlacementResult::placed, "Second fleet placement");
    }
    check(game.finishDeployment() && game.turn() == Turn::player &&
          game.opponent().draw({2, 0}, false) == Mark::water &&
          game.player().draw({0, 0}, false) == Mark::water,
          "Player one starts combat and both opposing views hide intact ships");
    check(game.fire({2, 0}).result == Result::hit && game.turn() == Turn::secondPlayer &&
          game.computerFire().result == Result::invalid,
          "A first-player hit must pass the phone to the second human");
    check(game.fire({5, 0}).result == Result::miss && game.turn() == Turn::player,
          "A second-player miss must pass the phone back");
    check(game.fire({2, 0}).result == Result::invalid && game.turn() == Turn::player,
          "A duplicate shot must not change seats");
    check(game.moveShip({0, 0}, {0, 0}, false) == PlacementResult::locked,
          "Neither fleet may move during local combat");

    for (int i = 0; i < sea::size * sea::size && game.turn() == Turn::player; ++i) {
        const sea::Position target{i / sea::size, i % sea::size};
        if (game.opponent().draw(target, true) != Mark::ship &&
            game.opponent().draw(target, true) != Mark::damaged) continue;
        check(game.fire(target).result != Result::invalid, "First player must be able to finish the fleet");
        if (game.turn() == Turn::victory) break;
        for (int j = 0; j < sea::size * sea::size; ++j) {
            const sea::Position water{j / sea::size, j % sea::size};
            if (game.player().draw(water, true) != Mark::water) continue;
            check(game.fire(water).result == Result::miss, "Second player fires a legal reply");
            break;
        }
    }
    check(game.turn() == Turn::victory && game.playerStats().hits == 20 &&
          game.opponent().remaining() == 0 && game.fire({9, 9}).result == Result::invalid,
          "The last sinking ends the local match without another shot");
}

} // namespace

int main() {
    checkManualDeployment();
    checkLocalMatch();
    std::mt19937 random(7);
    for (int i = 0; i < 100; ++i) {
        checkFleet(random);
        checkMatch(random());
    }
    std::cout << "100 fleets and 100 matches passed\n";
}
