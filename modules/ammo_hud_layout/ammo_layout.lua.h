R"lua(
local apply, owner, active = create_hud_transform(true)
return function(dx, dy)
    local gui = sdk.get_managed_singleton('snow.gui.GuiManager')
    local hud = gui and gui:call('get_refGuiQuestHudBulletSlider()')
    local view = hud and hud:get_field('_BulletSliderView')
    if not view then return active or false end
    local address = view:get_address()
    if owner ~= address then
        -- A rebuilt HUD starts at its own origin, including after a resolution change.
        apply, owner = create_hud_transform(true), address
    end
    -- The dedicated parent View owns both the frame and all bullet/coating content.
    active = apply(view, dx, dy)
    return active
end
)lua"
