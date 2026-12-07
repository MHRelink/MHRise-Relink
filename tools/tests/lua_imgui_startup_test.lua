-- Run as an autorun script in a Lua-enabled Android build, including after reload.
assert(imgui.load_font("__missing_font_test__.otf", 19, {0x0020, 0x00ff, 0}) == nil,
       "A missing MOD font must keep its nil fallback handle")
log.info("imgui startup: missing-font fallback passed")

local checked_guard = false
re.on_pre_application_entry("UpdateBehavior", function()
    if checked_guard then return end
    local ok, message = pcall(imgui.text, "outside a frame")
    assert(not ok and tostring(message):find("requires an active", 1, true),
           "Drawing outside a frame must still be rejected")
    log.info("imgui startup: drawing guard passed")
    checked_guard = true
end)

local first = true
re.on_frame(function()
    if first then
        imgui.text("ImGui startup regression passed")
        log.info("imgui startup: on_frame drawing passed")
        first = false
    end
end)
re.on_draw_ui(function()
    imgui.push_font(nil)
    imgui.text("Font initialization and frame drawing passed")
    imgui.pop_font()
end)
