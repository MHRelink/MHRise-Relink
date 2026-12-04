#include "gyro_motion/motion.h"
#include "game_rumble/game_rumble.h"
#include <cassert>
#include <cmath>
#include <limits>
#include <cstdio>

static void near(float expected, float actual, float tolerance = 1e-4f) {
    assert(std::isfinite(actual) && std::abs(expected - actual) < tolerance);
}
int main() {
    rise_motion::Packet packet{1'000'000'000, {0, 0, 9.80665f}, {0, 0, 0}, 0, 100, 0, 0, false, false, false};
    rise_motion::Filter filter;
    auto state = filter.sample(packet);
    near(-1, state.acceleration[2]);
    near(1, state.direction[0]); near(1, state.direction[4]); near(1, state.direction[8]);
    packet.gyro[0] = 6.283185307f;
    packet.timestamp += 10'000'000;
    state = filter.sample(packet);
    near(1, state.angular_velocity[0]); near(.01f, state.angle[0]);
    packet.rotation = 1;
    filter.reset();
    state = filter.sample(packet);
    near(0, state.angular_velocity[0]); near(-1, state.angular_velocity[1]);
    packet.invert_yaw = true;
    filter.reset(); state = filter.sample(packet);
    near(1, state.angular_velocity[1]);
    packet.rotation = 0; packet.invert_yaw = false; packet.invert_pitch = true;
    filter.reset(); state = filter.sample(packet);
    near(-1, state.angular_velocity[0]);
    packet.invert_pitch = false; packet.gyro[0] = .01f; packet.deadzone = 13;
    filter.reset(); state = filter.sample(packet);
    near(0, state.angular_velocity[0]);
    packet.gyro[0] = 1; packet.ignore_shock = true; packet.acceleration[2] = 20;
    filter.reset(); state = filter.sample(packet);
    near(0, state.angular_velocity[0]);
    packet.acceleration[2] = 9.80665f; packet.timestamp += 50'000'000;
    state = filter.sample(packet); near(0, state.angular_velocity[0]);
    packet.timestamp += 130'000'000;
    state = filter.sample(packet); assert(state.angular_velocity[0] > 0);
    packet.ignore_shock = false; packet.deadzone = 0; packet.smoothing = 60;
    filter.reset();
    for (int i = 0; i < 2000; ++i) {
        packet.timestamp += 10'000'000;
        state = filter.sample(packet);
    }
    for (int row = 0; row < 3; ++row) {
        float norm = 0;
        for (int col = 0; col < 3; ++col) norm += state.direction[row*3+col] * state.direction[row*3+col];
        near(1, norm);
    }
    float dot = 0;
    for (int col = 0; col < 3; ++col) dot += state.direction[col] * state.direction[3+col];
    near(0, dot);
    const auto previous = state;
    packet.gyro[0] = std::numeric_limits<float>::quiet_NaN();
    state = filter.sample(packet);
    near(previous.angle[0], state.angle[0]);
    packet.gyro[0] = 1; packet.smoothing = 0; packet.timestamp += 1'000'000'000;
    state = filter.sample(packet);
    assert(state.angle[0] < .01f);
    rise_motion_publish(&packet);
    assert(rise_motion_read(&state));
    rise_motion_publish(nullptr);
    assert(!rise_motion_read(&state));

    rise_rumble::Levels levels;
    levels.target(4, .25f, .5f);
    levels.target(4 | (1u << 16), .7f, .2f);
    levels.target(4, .4f, .3f);
    near(.5f, levels.left); near(.7f, levels.right);
    levels.target(4 | (2u << 16), 1, 1);
    near(.5f, levels.left); near(.7f, levels.right);
    levels.target(4, std::numeric_limits<float>::quiet_NaN(), 5);
    near(1, levels.left);
    levels.target(0, 1, 1); near(.7f, levels.right);
    float left, right;
    assert(!rise_rumble_read(&left, &right)); near(0, left); near(0, right);
    rise_rumble::begin(); rise_rumble::target(4, .4f, .6f); rise_rumble::commit();
    assert(rise_rumble_read(&left, &right)); near(.6f, left); near(0, right);
    rise_rumble::begin(); rise_rumble::commit();
    assert(rise_rumble_read(&left, &right)); near(0, left); near(0, right);
    puts("Optional motion and game rumble tests passed.");
}
