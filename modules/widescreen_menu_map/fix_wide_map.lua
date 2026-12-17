-- SPDX-License-Identifier: GPL-3.0-or-later
-- Adapted from mhrise-recomp v1.0.139, runtime/src/loader/map_fix.cpp. Relink adds canvas checks and per-invocation hook state.

local canvas_w, canvas_h = ...
if not canvas_w or not canvas_h or canvas_h <= 0 or math.abs(canvas_w / canvas_h - 16 / 9) < 0.005 then
    return -- 16:9 is the game's authored layout; register no hooks there.
end
local scale_x, scale_y = canvas_w / 1920, canvas_h / 1080
local margin_x, margin_y = (canvas_w - 1920) / 2, (canvas_h - 1080) / 2

local function read(this, field)
    local ok, p = pcall(function() return this:get_field(field) end)
    if ok and p then return {x = p.x, y = p.y, z = p.z} end
    return nil
end

-- Only a corner the call just wrote: one it left alone was put right already
local function hook(method, fields)
    local t = sdk.find_type_definition("snow.gui.GuiQuestMapDetailWindow")
    local m = t and t:get_method(method)
    if not m then
        log.info("[map] no " .. method .. " in this game: the detailed map's icons stay as they are")
        return
    end
    sdk.hook(m, function(args)
        local storage = thread.get_hook_storage()
        storage.window = sdk.to_managed_object(args[2])
        storage.before = {}
        for _, f in ipairs(fields) do storage.before[f] = storage.window and read(storage.window, f) end
    end, function(r)
        local storage = thread.get_hook_storage()
        local window, before = storage.window, storage.before or {}
        if window then
            for _, f in ipairs(fields) do
                local p, old = read(window, f), before[f]
                if p and not (old and math.abs(p.x - old.x) < 0.001 and math.abs(p.y - old.y) < 0.001) then
                    local x, y = p.x * scale_x - margin_x, p.y * scale_y - margin_y
                    pcall(function() window:set_field(f, Vector3f.new(x, y, p.z)) end)
                end
            end
        end
        return r
    end)
end

hook("updateMapPos", {"MapLeftTopPos"})
hook("updateMapPosForHyakuryu", {"MapLeftTopPos", "MapHyakuryuCampLeftTopPos"})

log.info(string.format("[map] detailed map corner corrected for a %.0fx%.0f canvas", canvas_w, canvas_h))
