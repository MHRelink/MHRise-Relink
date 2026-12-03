R"lua(
local function call(obj, method, ...)
    if not obj then return nil, false end
    local ok, value = pcall(obj.call, obj, method, ...)
    if ok then return value, true end
    return nil, false
end
return function()
    local game = sdk.get_managed_singleton('snow.SnowGameManager')
    if call(game, 'getStatus()') ~= 1 then return 1 end
    local manager = sdk.get_managed_singleton('snow.player.PlayerManager')
    local hunter = call(manager, 'findMasterPlayer()')
    local gui = sdk.get_managed_singleton('snow.gui.GuiManager')
    if not gui or call(hunter, 'isInput()') ~= true or call(hunter, 'isWeaponOn()') ~= false
            or call(gui, 'IsPlayerAllInputDisable()') ~= false or call(gui, 'isMenuFullOpen()') ~= false then
        return 2
    end
    local pouch = call(gui, 'get_refGuiItemPouchWindow()')
    if pouch and call(pouch, 'isOpen()') ~= false then return 3 end
    local system = sdk.get_managed_singleton('snow.data.SystemDataManager')
    local slider = call(system, 'getActionSliderSystem()')
    if not slider then return 4 end
    local cycles = sdk.find_type_definition('snow.data.ActionSlider.SycleTypes')
    local lobby = cycles and cycles:get_field('Lobby')
    local cycle = lobby and lobby:get_data(nil)
    if type(cycle) ~= 'number' then return 4 end
    local list = call(slider, 'getActionList(snow.data.ActionSlider.SycleTypes)', cycle)
    local count = call(list, 'get_Count()')
    if type(count) ~= 'number' or count < 0 or count > 256 or count % 1 ~= 0 then return 5 end
    if count == 0 then return 6 end
    local selected
    for i = 0, count - 1 do
        local action = call(list, 'get_Item(System.Int32)', i)
        if action then
            local isRideDog, rideCheckOk = call(action, 'isRideDog(snow.player.PlayerBase)', hunter)
            if not rideCheckOk then return 8 end
            if isRideDog == true then
                local canInvoke, canInvokeOk = call(action, 'canInvokeShortcut()')
                if not canInvokeOk then return 8 end
                if canInvoke == true then
                    if selected then return 7 end
                    selected = action
                end
            end
        end
    end
    if not selected then return 6 end
    local ok = pcall(selected.call, selected, 'invokeShortcut()')
    return ok and 0 or 9
end
)lua"
