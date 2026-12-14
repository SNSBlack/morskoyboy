#include "game.hpp"

#include <jni.h>

namespace {

sea::Game& game(jlong handle) {
    return *reinterpret_cast<sea::Game*>(handle);
}

} // namespace

extern "C" JNIEXPORT jlong JNICALL
Java_ru_kirill_battleship_NativeGame_create(JNIEnv*, jobject, jint seed, jboolean local) {
    const auto mode = local == JNI_TRUE ? sea::Mode::local : sea::Mode::manual;
    return reinterpret_cast<jlong>(new sea::Game(static_cast<std::uint32_t>(seed), mode));
}

extern "C" JNIEXPORT void JNICALL
Java_ru_kirill_battleship_NativeGame_destroy(JNIEnv*, jobject, jlong handle) {
    delete &game(handle);
}

extern "C" JNIEXPORT jint JNICALL
Java_ru_kirill_battleship_NativeGame_place(JNIEnv*, jobject, jlong handle, jint source, jint target,
                                          jint length, jboolean horizontal, jboolean commit) {
    constexpr int area = sea::size * sea::size;
    if (target < 0 || target >= area || source < -1 || source >= area) {
        return static_cast<jint>(sea::PlacementResult::outside);
    }
    const sea::Position destination{target / sea::size, target % sea::size};
    const bool across = horizontal == JNI_TRUE;
    const bool apply = commit == JNI_TRUE;
    const auto result = source == -1
        ? game(handle).placeShip({destination, length, across}, apply)
        : game(handle).moveShip({source / sea::size, source % sea::size}, destination, across, apply);
    return static_cast<jint>(result);
}

extern "C" JNIEXPORT jboolean JNICALL
Java_ru_kirill_battleship_NativeGame_undo(JNIEnv*, jobject, jlong handle) {
    return game(handle).undoPlacement();
}

extern "C" JNIEXPORT jboolean JNICALL
Java_ru_kirill_battleship_NativeGame_begin(JNIEnv*, jobject, jlong handle) {
    return game(handle).finishDeployment();
}

extern "C" JNIEXPORT jint JNICALL
Java_ru_kirill_battleship_NativeGame_readTurn(JNIEnv*, jobject, jlong handle) {
    return static_cast<jint>(game(handle).turn());
}

extern "C" JNIEXPORT jint JNICALL
Java_ru_kirill_battleship_NativeGame_playerFire(JNIEnv*, jobject, jlong handle, jint index) {
    if (index < 0 || index >= sea::size * sea::size) return 0;
    return static_cast<jint>(game(handle).fire({index / sea::size, index % sea::size}).result);
}

extern "C" JNIEXPORT jint JNICALL
Java_ru_kirill_battleship_NativeGame_computerFire(JNIEnv*, jobject, jlong handle) {
    const sea::Shot shot = game(handle).computerFire();
    if (shot.result == sea::Result::invalid) return 0;
    const int index = shot.position.row * sea::size + shot.position.col;
    return index * 4 + static_cast<int>(shot.result);
}

extern "C" JNIEXPORT jintArray JNICALL
Java_ru_kirill_battleship_NativeGame_snapshot(JNIEnv* env, jobject, jlong handle, jboolean second) {
    constexpr int area = sea::size * sea::size;
    std::array<jint, 7 + 2 * area> data{};
    const auto& current = game(handle);
    const bool swapped = second == JNI_TRUE;
    const auto& own = swapped ? current.opponent() : current.player();
    const auto& opponent = swapped ? current.player() : current.opponent();
    const auto ownStats = swapped ? current.computerStats() : current.playerStats();
    const auto opponentStats = swapped ? current.playerStats() : current.computerStats();
    data[0] = static_cast<jint>(current.turn());
    data[1] = own.remaining();
    data[2] = opponent.remaining();
    data[3] = ownStats.shots;
    data[4] = ownStats.hits;
    data[5] = opponentStats.shots;
    data[6] = opponentStats.hits;
    for (int i = 0; i < area; ++i) {
        const sea::Position position{i / sea::size, i % sea::size};
        data[7 + i] = static_cast<jint>(own.draw(position, true));
        data[7 + area + i] = static_cast<jint>(opponent.draw(position, false));
    }
    jintArray result = env->NewIntArray(static_cast<jsize>(data.size()));
    if (result) env->SetIntArrayRegion(result, 0, static_cast<jsize>(data.size()), data.data());
    return result;
}
