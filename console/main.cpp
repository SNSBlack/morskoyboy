#include "game.hpp"

#include <array>
#include <charconv>
#include <iomanip>
#include <iostream>
#include <optional>
#include <string>
#include <string_view>

#ifdef _WIN32
#define WIN32_LEAN_AND_MEAN
#include <windows.h>
#else
#include <unistd.h>
#endif

namespace {

bool enableColor() {
#ifdef _WIN32
    SetConsoleOutputCP(CP_UTF8);
    SetConsoleCP(CP_UTF8);
    const HANDLE output = GetStdHandle(STD_OUTPUT_HANDLE);
    DWORD mode = 0;
    return GetConsoleMode(output, &mode)
        && SetConsoleMode(output, mode | ENABLE_VIRTUAL_TERMINAL_PROCESSING);
#else
    return isatty(STDOUT_FILENO);
#endif
}

std::string coordinate(sea::Position position) {
    return static_cast<char>('A' + position.col) + std::to_string(position.row + 1);
}

std::string_view trim(std::string_view line) {
    const auto first = line.find_first_not_of(" \t\r\n");
    if (first == line.npos) return {};
    return line.substr(first, line.find_last_not_of(" \t\r\n") - first + 1);
}

template <typename Number>
std::optional<Number> number(std::string_view input) {
    if (input.empty()) return std::nullopt;
    Number value{};
    const auto end = input.data() + input.size();
    const auto [next, error] = std::from_chars(input.data(), end, value);
    if (next != end || error != std::errc{}) return std::nullopt;
    return value;
}

sea::Position readPosition(std::string_view input) {
    if (input.size() < 2) return {-1, -1};
    char letter = input.front();
    if (letter >= 'a' && letter <= 'j') letter = static_cast<char>(letter - 'a' + 'A');
    const auto row = number<int>(trim(input.substr(1)));
    if (!row || *row < 1 || *row > sea::size) return {-1, -1};
    return {*row - 1, letter - 'A'};
}

void drawCell(sea::Mark mark, bool color) {
    constexpr std::array symbols{'~', '#', '.', 'X', 'X', '+', '%'};
    constexpr std::array codes{36, 34, 37, 91, 31, 90, 33};
    const auto index = static_cast<std::size_t>(mark);
    if (color) std::cout << "\033[" << codes[index] << 'm';
    std::cout << symbols[index];
    if (color) std::cout << "\033[0m";
    std::cout << ' ';
}

void drawRow(const sea::Board& board, int row, bool visible, bool color) {
    std::cout << std::setw(2) << row + 1 << ' ';
    for (int col = 0; col < sea::size; ++col) drawCell(board.draw({row, col}, visible), color);
}

void draw(const sea::Game& game, bool color) {
    std::cout << "\nВаш флот · " << game.player().remaining()
              << "/10          Флот компьютера · " << game.opponent().remaining() << "/10\n";
    const auto gap = "    ";
    const auto heading = "   A B C D E F G H I J ";
    std::cout << heading << gap << heading << '\n';
    for (int row = 0; row < sea::size; ++row) {
        drawRow(game.player(), row, true, color);
        std::cout << gap;
        drawRow(game.opponent(), row, false, color);
        std::cout << '\n';
    }
}

void logShot(std::string_view side, sea::Shot shot) {
    constexpr std::array results{"недоступная клетка", "мимо", "попадание", "потоплен"};
    std::cout << side << ' ' << coordinate(shot.position) << " — "
              << results[static_cast<std::size_t>(shot.result)] << '\n';
}

void printStats(std::string_view side, sea::Stats stats) {
    const double accuracy = stats.shots ? 100.0 * stats.hits / stats.shots : 0.0;
    std::cout << side << " · " << stats.shots << " выстрелов, " << stats.hits
              << " попаданий, " << std::fixed << std::setprecision(1) << accuracy << "%\n";
}

void play(bool color) {
    std::random_device random;
    std::cout << "МОРСКОЙ БОЙ\n# корабль   % повреждённый корабль   X попадание   . промах   + контур\n";
    for (std::string command = "n"; command == "n";) {
        sea::Game game(random());
        std::cout << "\nФлот расставлен автоматически. n — новая партия, q — выход.\n";
        while (game.turn() == sea::Turn::player) {
            draw(game, color);
            std::cout << "Ваш выстрел (например, A1): ";
            if (!std::getline(std::cin, command)) return;
            command = trim(command);
            if (command == "n" || command == "q") break;
            const auto position = readPosition(command);
            if (!position.valid()) {
                std::cout << "Введите координату от A1 до J10.\n";
                continue;
            }
            const auto shot = game.fire(position);
            logShot("Вы", shot);
            while (game.turn() == sea::Turn::computer) {
                logShot("Компьютер", game.computerFire());
            }
        }
        if (game.turn() == sea::Turn::victory || game.turn() == sea::Turn::defeat) {
            draw(game, color);
            std::cout << (game.turn() == sea::Turn::victory ? "Вы победили!\n" : "Компьютер победил.\n");
            printStats("Вы", game.playerStats());
            printStats("Компьютер", game.computerStats());
            std::cout << "Новая партия? n — да: ";
            if (!std::getline(std::cin, command)) return;
            command = trim(command);
        }
    }
}

void simulate(int rounds, std::uint32_t seed) {
    std::mt19937 random(seed);
    int playerWins = 0;
    sea::Stats playerTotal;
    sea::Stats computerTotal;
    for (int i = 0; i < rounds; ++i) {
        sea::Game game(random());
        while (game.turn() == sea::Turn::player || game.turn() == sea::Turn::computer) {
            if (game.turn() == sea::Turn::computer) {
                game.computerFire();
                continue;
            }
            std::vector<sea::Position> options;
            for (int row = 0; row < sea::size; ++row) {
                for (int col = 0; col < sea::size; ++col) {
                    if (game.opponent().canFire({row, col})) options.push_back({row, col});
                }
            }
            std::uniform_int_distribution<std::size_t> index(0, options.size() - 1);
            game.fire(options[index(random)]);
        }
        playerWins += game.turn() == sea::Turn::victory;
        playerTotal.shots += game.playerStats().shots;
        playerTotal.hits += game.playerStats().hits;
        computerTotal.shots += game.computerStats().shots;
        computerTotal.hits += game.computerStats().hits;
    }
    std::cout << "Партий: " << rounds << ", seed: " << seed << '\n'
              << "Побед случайной стратегии: " << playerWins
              << ", побед компьютера: " << rounds - playerWins << '\n';
    printStats("Случайная стратегия", playerTotal);
    printStats("Компьютер", computerTotal);
}

} // namespace

int main(int argc, char** argv) {
    const bool color = enableColor();
    if (argc == 1) {
        play(color);
        return 0;
    }
    if ((argc == 3 || argc == 4) && std::string_view(argv[1]) == "--simulate") {
        const auto rounds = number<int>(argv[2]);
        const auto seed = number<std::uint32_t>(argc == 4 ? argv[3] : "2026");
        if (rounds && *rounds >= 1 && *rounds <= 100000 && seed) {
            simulate(*rounds, *seed);
            return 0;
        }
    }
    std::cerr << "Использование: battleship [--simulate ЧИСЛО_ПАРТИЙ [SEED]]\n";
    return 1;
}
