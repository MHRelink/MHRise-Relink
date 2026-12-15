// SPDX-FileCopyrightText: Copyright 2026 Eden Emulator Project
// SPDX-License-Identifier: GPL-3.0-or-later

#pragma once
// Frame generation runs on the presentation thread; adaptive targets may queue extra generated frames before each real one.
// Apagado por defecto: <datos>/lsfg lo enciende en vivo y quitarlo lo apaga.

#include <cstdint>

#include "nnsdk/nvn/vk.h"

namespace nvn {

struct Texture;
template<class T> class ResourceRef;
struct Window;

namespace lsfg {

struct GeneratedFrame {
    uint32_t present_id = 0;
    int64_t queued_ns = 0;
    int64_t desired_ns = 0;
};

// Reserve for generated pictures only when requested; otherwise three images for real frames.
uint32_t swapchain_images(const VkSurfaceCapabilitiesKHR& caps, bool reserve);
// Called with presentation idle, before replacing the swapchain: discard timing/history across the gap.
void swapchain_changed();

// nvn::present, tras el ritmo de 33 ms y antes de presentar el frame real: si LSFG está encendido y listo,
// copia la textura de la ventana, calcula el frame intermedio entre el real anterior y este y lo presenta.
// El real lo presenta después window.cpp como siempre. Toma executor_mutex() y vk_queue_mutex(), en ese orden, por su cuenta.
// Tiempo de GPU que hay que reservarle a LSFG en cada frame real (ns; 0 si está apagado): executor.cpp se lo suma al
// tiempo de GPU que mide la resolución dinámica del juego, para que esta deje sitio al frame generado.
int64_t reserved_ns();
// How far apart the pictures of one real frame go on screen (a refresh, or more with a target below the refresh rate):
// window.cpp presents the real frame this long after the last generated one.
int64_t spacing_ns();
// Presenta frames generados con el retardo indicado y devuelve el último que se encoló y su objetivo temporal.
GeneratedFrame present_generated(Window& w, ResourceRef<Texture> t, int64_t lead_ns);

}  // namespace lsfg
}  // namespace nvn
