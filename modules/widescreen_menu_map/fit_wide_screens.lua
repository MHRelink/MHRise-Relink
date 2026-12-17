-- SPDX-License-Identifier: GPL-3.0-or-later
-- Adapted from mhrise-recomp v1.0.139, runtime/src/loader/wide_screens.cpp, which credits yun-wulian's adaptive_gui.lua. Relink adds canvas and scene checks.

local canvas_w, canvas_h = ...
if not canvas_w or not canvas_h or canvas_h <= 0 or math.abs(canvas_w / canvas_h - 16 / 9) < 0.005 then
    return -- 16:9 is the game's authored layout; register no hooks there.
end
local STRETCH, CONTAIN, COVER = 1, 2, 3
local CENTER, LEFT_BOTTOM, RIGHT_BOTTOM = 4, 2, 8
-- How much wider (or taller) the canvas is than the authored 1920x1080
local scale_x, scale_y = canvas_w / 1920, canvas_h / 1080

local transform = sdk.find_type_definition("via.gui.TransformObject")
local set_adjust = transform and transform:get_method("set_ResolutionAdjust(System.Boolean)")
local set_scale = transform and transform:get_method("set_ResAdjustScale(via.gui.ResolutionAdjustScale)")
local set_anchor = transform and transform:get_method("set_ResAdjustAnchor(via.gui.ResolutionAdjustAnchor)")
if not (set_adjust and set_scale and set_anchor) then
    log.info("[screens] no resolution adjustment in this game: full-screen pieces stay 16:9")
    return
end

local function adjust(node, scale, anchor)
    set_scale:call(node, scale)
    set_anchor:call(node, anchor)
    set_adjust:call(node, true)
end

local function children(node)
    local child = node:call("get_Child")
    return function()
        local current = child
        if current then child = current:call("get_Next") end
        return current
    end
end

local LOADING = {
    pnl_ScrollAnim = {COVER, CENTER}, pnl_ScrollAnim_MR = {COVER, CENTER},
    pnl_Curtain = {STRETCH, CENTER}, pnl_Sentence = {CONTAIN, LEFT_BOTTOM},
    pnl_LoadingText = {CONTAIN, RIGHT_BOTTOM}, pnl_LoadingMark = {CONTAIN, RIGHT_BOTTOM},
    pnl_LoadingMark_MR = {CONTAIN, RIGHT_BOTTOM},
}
local function loading(root)
    for node in children(root) do
        local rule = LOADING[node:call("get_Name")]
        if rule then adjust(node, rule[1], rule[2]) end
    end
end

-- The dimmed backdrop (rect_back) is the interactive dialog's parent's other child: the parent fills, the dialog fits
local function yes_no(buttons)
    adjust(buttons:call("get_Parent"), STRETCH, CENTER)
    adjust(buttons, CONTAIN, CENTER)
end

-- The warp cursor is part of the artwork; the destination list is apart from it
local function lobby_map(artwork)
    adjust(artwork, STRETCH, CENTER)
end

-- The map's paper and the results' save backdrop start at the top left of a 1920x1080 box the view centers: sized to
-- the canvas and moved to its corner (the same place every time, so opening again changes nothing)
local size_type = sdk.find_type_definition("via.Size")
local function fill_backdrop(rect)
    local size = ValueType.new(size_type)
    size:set_field("w", 1920 * scale_x)
    size:set_field("h", 1080 * scale_y)
    rect:call("set_Size", size)
    local pos = rect:call("get_Position")
    rect:call("set_Position", Vector3f.new((1920 - 1920 * scale_x) / 2, scale_y > 1 and (1080 - 1080 * scale_y) / 2 or pos.y,
        pos.z))
end

local function quest_map(title)
    for node in children(title:call("get_Parent")) do
        local name = node:call("get_Name")
        if name == "tex_Bg0" or name == "tex_Bg" then
            fill_backdrop(node)
        elseif name == "pnl_Map" then
            -- The edge mask fills; the terrain and its markers stay on the canvas (map_fix.cpp lines the markers up)
            for mask in children(node) do
                if mask:call("get_Name") == "pnl_mask" then adjust(mask, STRETCH, CENTER) break end
            end
        end
    end
end

-- On the controller's start and each time it opens (a reused controller can have its layout made again)
local function controller(class, field, layout)
    local t = sdk.find_type_definition(class)
    local f = t and t:get_field(field)
    local open, start = t and t:get_method("doOpen()"), t and t:get_method("start()")
    if not (f and open and start) then
        log.info("[screens] no " .. class .. "." .. field .. " in this game: it stays 16:9")
        return function() end
    end
    local function apply(instance)
        local panel = instance and f:get_data(instance)
        if panel then pcall(layout, panel) end
    end
    sdk.hook(open, function(args)
        apply(sdk.to_managed_object(args[2]))
    end, function(r) return r end)
    sdk.hook(start, function(args)
        thread.get_hook_storage().instance = sdk.to_managed_object(args[2])
    end, function(r)
        apply(thread.get_hook_storage().instance)
        return r
    end)
    return apply
end

local apply_loading = controller("snow.gui.GuiLoading", "guiScreenLoad_pnl", loading)
local apply_yes_no = controller("snow.gui.GuiCommonYNInfoWindow", "_YNInfoWindowPanel", yes_no)
local apply_lobby_map = controller("snow.gui.GuiLobbyHudMapWindow", "_MapAnimPanel", lobby_map)
local apply_quest_map = controller("snow.gui.GuiQuestMapDetailWindow", "MapNamePanel", quest_map)
local apply_results = controller("snow.gui.GuiResultPayOff", "Rect_Back", fill_backdrop)

-- The intro cutscenes' film grain and paper are GUI assets of their own, made asynchronously after the request: each
-- one's View gets the cover adjustment once it's ready, so the grain, masks and fade keep one transform
local event_gui = sdk.find_type_definition("snow.eventcut.EventGuiManager")
local scene_manager = sdk.find_type_definition("via.SceneManager")
local current_scene = scene_manager and scene_manager:get_method("get_CurrentScene()")
local gui_type = sdk.typeof("via.gui.GUI")
local NOISE, PAPER = "gui/10_event/common/noise_filter", "gui/10_event/common/noise_filter_mr"
local pending = {}  -- asset path -> the EventGuiManager that asked for it

local function fit_filters(owner)
    if pending[NOISE] ~= owner and pending[PAPER] ~= owner then return end
    local scene = current_scene:call(nil)
    local guis = scene and scene:call("findComponents(System.Type)", gui_type)
    if not guis then return end
    for i = 0, guis:get_size() - 1 do
        local gui = guis:get_element(i)
        local asset = gui:call("get_AssetPath")
        local path = asset and asset:lower():gsub("\\", "/"):match("(gui/10_event/common/[^/]+)$")
        if path then path = path:gsub("%.gui%.%d+$", ""):gsub("%.gui$", "") end
        if path and pending[path] == owner and gui:call("get_Ready") then
            local view = gui:call("get_View")
            if view then
                adjust(view, COVER, CENTER)
                pending[path] = nil
                if not next(pending) then return end
            end
        end
    end
end

local function watch_filter(method, path)
    local m = event_gui:get_method(method)
    if not m then return end
    sdk.hook(m, function(args)
        local owner = sdk.to_managed_object(args[2]):get_address()
        pending[path] = owner
        thread.get_hook_storage().owner = owner
    end, function(r)
        pcall(fit_filters, thread.get_hook_storage().owner)
        return r
    end)
end

if event_gui and current_scene and gui_type then
    watch_filter("requestNoiseFilter()", NOISE)
    watch_filter("requestPaperFilter()", PAPER)
    local update = event_gui:get_method("update()")
    if update then
        sdk.hook(update, function(args)
            if next(pending) then thread.get_hook_storage().owner = sdk.to_managed_object(args[2]):get_address() end
        end, function(r)
            local owner = next(pending) and thread.get_hook_storage().owner
            if owner then pcall(fit_filters, owner) end
            return r
        end)
    end
end

-- The interface can be there already when the scripts start (or are reloaded)
local manager = sdk.get_managed_singleton("snow.gui.GuiManager")
if manager then
    apply_yes_no(manager:call("get_refGuiCommonYNInfoWindow"))
    apply_lobby_map(manager:call("get_refguiLobbyHudMapWindow"))
    apply_quest_map(manager:call("get_refGuiQuestMapDetailWindow"))
    apply_results(manager:call("get_refGuiResultPayOff"))
end
local scene = current_scene and current_scene:call(nil)
if scene then
    local events = event_gui and scene:call("findComponents(System.Type)", sdk.typeof("snow.eventcut.EventGuiManager"))
    if events then
        for i = 0, events:get_size() - 1 do
            local event = events:get_element(i)
            local owner = event:get_address()
            if event:call("get_LoadFlow") then pending[NOISE] = owner end
            if event:call("get_LoadFlowPaper") then pending[PAPER] = owner end
            pcall(fit_filters, owner)
        end
    end
    local loaders = scene:call("findComponents(System.Type)", sdk.typeof("snow.gui.GuiLoading"))
    if loaders then
        for i = 0, loaders:get_size() - 1 do apply_loading(loaders:get_element(i)) end
    end
end

log.info(string.format("[screens] full-screen pieces fitted to a %.0fx%.0f canvas", canvas_w, canvas_h))
