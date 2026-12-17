#pragma once

#include "widescreen_fov/camera_state.h"
#include "loader/application_entries.h"
#ifdef MHRISE_LUA_DEBUG
#include "loader/application_lua.h"
#include "loader/live_read.h"
#else
#include "loader/tls.h"
#endif
#include <memory>
#include <utility>

namespace widescreen_fov {
namespace native {
// Only the two window profiles verified by game_window::configure may reach the VM.
inline const game_profile::Profile* checked_profile(const Module& m) {
    const auto* p = game_profile::for_build_id(m.build_id);
    if ((p != &game_profile::kUs1601 && p != &game_profile::kJp1602) || !p->managed_mod_features_verified ||
        !m.base || m.seg_off[0] || m.seg_size[0] > m.size) return nullptr;
    auto code = [&](game_profile::CodeAddress a) {
        return a.rva && !(a.rva % 4) && uint64_t(a.rva) + 4 <= m.seg_size[0] &&
               a.first_instruction && rise::read<uint32_t>({m.base, m.seg_size[0]}, a.rva) == a.first_instruction;
    };
    auto slot = [&](uint32_t rva) {
        return rva && !(rva % alignof(uintptr_t)) && uint64_t(rva) + sizeof(uintptr_t) <= m.size;
    };
    const auto& player = p->player_probe;
    const auto& vm = p->managed_runtime;
    auto alloc = vm.allocate_object;
    // US 16.0.1 main (55d50ca1...), at the existing profile's allocate_object RVA.
    if (p == &game_profile::kUs1601 && !alloc.first_instruction) alloc.first_instruction = 0xf81c0ff7;
    if (!code(player.update) || !code(player.get_instance) || !code(player.find_master_player) ||
        !code(vm.invoke) || !code(alloc) || !slot(vm.vm_context_pointer) ||
        !slot(p->live.scene_manager_pointer) || !slot(p->application_entries.app_pointer)) return nullptr;
    return p;
}

struct Camera {
    const Module& main;
    const game_profile::Profile& profile;
    rise::Tdb db;
    uint32_t update, instance, master, main_view, primary, single, get_fov, set_fov, set_aspect;
    using Get = uintptr_t (*)(uintptr_t, uintptr_t);
    using Invoke = uintptr_t (*)(uintptr_t, const uint8_t*, uintptr_t, const uintptr_t*, uint32_t);
    using Allocate = uintptr_t (*)(uintptr_t, const uint8_t*, int);
    Get view = nullptr, camera = nullptr;
    Invoke invoke = nullptr;
    Allocate allocate = nullptr;

    Camera(const Module& m, const game_profile::Profile& p) : main(m), profile(p), db(m) {
        const auto player = db.find("snow.player.PlayerManager");
        const auto scene = db.find("via.SceneManager"), scene_view = db.find("via.SceneView");
        const auto cam = db.find("via.Camera"), none = db.find("System.Void");
        single = db.find("System.Single");
        if (!player || !db.parent(player) || !scene || !scene_view || !cam || !none || !single)
            throw std::runtime_error("Missing camera or player type");
        update = db.lookup_method(player, "update", 0);
        instance = db.lookup_method(db.parent(player), "get_Instance", 0);
        master = db.lookup_method(player, "findMasterPlayer", 0);
        if (!update || !instance || !master) throw std::runtime_error("Missing player anchors");
        auto method = [&](uint32_t owner, const char* name, uint32_t result, bool setter = false) {
            const auto id = db.lookup_method(owner, name, setter ? 1 : 0);
            if (!id) throw std::runtime_error(name);
            const auto sig = db.signature_offset(id);
            if (!db.plain_parameter(sig, 0) || db.parameter_type(sig, 0) != result ||
                bool(rise::read<uint16_t>(db.method_impl(id), 4) & 0x10) != (owner == scene) ||
                (setter && (!db.plain_parameter(sig, 1) || db.parameter_type(sig, 1) != single)))
                throw std::runtime_error(std::string("Unexpected camera signature: ") + name);
            return id;
        };
        main_view = method(scene, "get_MainView", scene_view);
        primary = method(scene_view, "get_PrimaryCamera", cam);
        get_fov = method(cam, "get_FOV", single);
        set_fov = method(cam, "set_FOV", none, true);
        set_aspect = method(cam, "set_AspectRatio", none, true);
    }

    // TDB71 fills method offsets at startup. Cross-check two independent
    // player methods before resolving either getter from this build's rows.
    void resolve_live() {
        auto offset = [&](uint32_t id) {
            auto value = rise::read<int32_t>(db.methods, 12ull * id + 8);
            if (!value) throw std::runtime_error("Missing live method offset");
            return int64_t(value);
        };
        const auto& player = profile.player_probe;
        const int64_t base = player.update.rva - offset(update);
        if (base + offset(instance) != player.get_instance.rva || base + offset(master) != player.find_master_player.rva)
            throw std::runtime_error("Mismatched live player anchors");
        auto getter = [&](uint32_t id) {
            const auto rva = base + offset(id);
            if (rva <= 0 || rva % 4 || rva + 4 > main.seg_size[0]) throw std::runtime_error("Invalid camera getter");
            return reinterpret_cast<Get>(main.addr(rva));
        };
        view = getter(main_view);
        camera = getter(primary);
        invoke = reinterpret_cast<Invoke>(main.addr(profile.managed_runtime.invoke.rva));
        allocate = reinterpret_cast<Allocate>(main.addr(profile.managed_runtime.allocate_object.rva));
    }

    uintptr_t context() const {
#ifdef MHRISE_LUA_DEBUG
        return rise::current_vm_context(main);
#else
        const auto& a = profile.managed_runtime;
        size_t words = 0;
        const auto* layout = tls::observed_layout(words);
        if (!layout || words <= 4) return 0;
        int32_t index;
        std::memcpy(&index, reinterpret_cast<const char*>(layout) + 0x20, sizeof index);
        const auto vm = *reinterpret_cast<const uintptr_t*>(main.addr(a.vm_context_pointer));
        if (!vm || index < 0 || uint32_t(index) >= *reinterpret_cast<const uint32_t*>(vm + a.vm_context_count_offset))
            return 0;
        auto table = *reinterpret_cast<const uintptr_t* const*>(vm + a.vm_context_table_offset);
        return table ? table[index] : 0;
#endif
    }

    uint8_t* payload(uintptr_t box) const {
        auto info = box ? *reinterpret_cast<const uintptr_t*>(box) : 0;
        if (!info || *reinterpret_cast<const uint8_t* const*>(info) != db.types.data() + 72ull * single) return nullptr;
        const int32_t offset = *reinterpret_cast<const int32_t*>(info - 8);
        const uint32_t size = rise::read<uint32_t>(db.types, 72ull * single + 20);
        if (offset < 16 || uint64_t(offset) + sizeof(float) > size) return nullptr;
        return reinterpret_cast<uint8_t*>(box + offset);
    }

    void tick() const {
        const auto ctx = context();
        if (!ctx) return;
        auto frame = *reinterpret_cast<uint8_t**>(ctx + 0x50);
        if (!frame) return;
        auto& exception = *reinterpret_cast<uintptr_t*>(frame + 0x18);
        if (exception) return; // Never consume a pending exception from the game.
        auto failed = [&] { return std::exchange(exception, uintptr_t{}) != 0; };
        const auto slot = *reinterpret_cast<const uintptr_t*>(main.addr(profile.live.scene_manager_pointer));
        const auto scene = slot ? *reinterpret_cast<const uintptr_t*>(slot) : 0;
        const auto v = scene ? view(ctx, scene) : 0;
        if (failed() || !v) return;
        const auto cam = camera(ctx, v);
        if (failed() || !cam) return;

        lenses.update(cam, camera_aspect(), [&] {
            auto box = invoke(ctx, db.methods.data() + 12ull * get_fov, cam, nullptr, 0);
            float value = 0;
            if (auto* data = failed() ? nullptr : payload(box)) std::memcpy(&value, data, sizeof value);
            return value;
        }, [&](bool fov, float value) {
            const auto box = allocate(ctx, db.types.data() + 72ull * single, 0);
            auto* data = failed() ? nullptr : payload(box);
            if (!data) return false;
            std::memcpy(data, &value, sizeof value);
            invoke(ctx, db.methods.data() + 12ull * (fov ? set_fov : set_aspect), cam, &box, 1);
            return !failed();
        });
    }
};

inline std::unique_ptr<Camera> state;
inline std::atomic<bool> pending{false};
inline constexpr std::string_view events[] = {"LateUpdateBehavior", "UpdateCamera", "PrepareRendering", "BeginRendering"};
inline void tick() {
    static std::atomic_flag busy = ATOMIC_FLAG_INIT;
    if (driver.load() != Driver::Native || busy.test_and_set()) return;
    state->tick();
    busy.clear();
}

#ifndef MHRISE_LUA_DEBUG
inline application_entries::Fn originals[std::size(events)]{};
template<size_t I> void after(void* self) {
    originals[I](self);
    tick();
}
#endif

inline bool attach(Camera& c) {
#ifdef MHRISE_LUA_DEBUG
    // These dispatchers can run without a lua_State. Reuse them if already installed.
    std::lock_guard lock(mod_lua::lua_mutex());
    if (!mod_lua::install_app_entries(c.main, c.db)) return false;
    for (auto name : events) mod_lua::observe_native_after(name, tick);
#else
    application_entries::Table table;
    if (!application_entries::resolve(c.main, c.db, table)) return false;
    constexpr application_entries::Fn wrappers[] = {after<0>, after<1>, after<2>, after<3>};
    static_assert(std::size(wrappers) == std::size(events));
    for (size_t i = 0; i < std::size(events); ++i) {
        for (auto& row : table.rows) {
            if (row.name != events[i]) continue;
            originals[i] = row.original;
            __atomic_store_n(row.slot, wrappers[i], __ATOMIC_RELEASE);
            break;
        }
    }
#endif
    driver.store(Driver::Native);
    return true;
}
} // namespace native

inline size_t prepare(const Module& main) {
    if (!valid(float(game_window::shape()))) return 0;
    try {
        auto* p = native::checked_profile(main);
        if (!p) throw std::runtime_error("Unsupported window or code profile");
        native::state = std::make_unique<native::Camera>(main, *p);
        native::pending.store(true);
        return p->player_probe.update.rva;
    } catch (const std::exception& e) {
        driver.store(Driver::Disabled);
        std::printf("[wide] camera unavailable: %s\n", e.what());
        return 0;
    }
}

inline void on_update(uintptr_t context, uintptr_t manager) {
    if (!native::pending.load() || !context || !manager || !native::pending.exchange(false)) return;
    try {
        auto& c = *native::state;
        if (c.context() != context) throw std::runtime_error("Unexpected VM thread");
        c.resolve_live();
        if (!native::attach(c)) native::pending.store(true); // application singleton not ready
        else std::printf("[wide] native camera active for %s\n", c.profile.id);
    } catch (const std::exception& e) {
        driver.store(Driver::Disabled);
        std::printf("[wide] camera attachment skipped: %s\n", e.what());
    }
}
} // namespace widescreen_fov
