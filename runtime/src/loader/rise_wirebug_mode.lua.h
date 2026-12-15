R"lua(
local WIREBUG_B_VISIBLE, WIREBUG_B_STATE_KNOWN = 131072, 262144
local PLAYER_ACTION = 'snow.player.PlayerAction'
local PL_STATUS = PLAYER_ACTION .. '.PlStatus'
local wirefall_resolved, wirefall_reader, fly_status, down_status

local function find_hunter()
    local manager = sdk.get_managed_singleton('snow.player.PlayerManager')
    return manager and manager:call('findMasterPlayer()')
end
local function sample_mode(hunter)
    local weapon = hunter:get_field('_playerWeaponType')
    if type(weapon) ~= 'number' or weapon < 0 or weapon > 13 or weapon % 1 ~= 0 then return 0 end
    local drawn = hunter:call('isWeaponOn()')
    if drawn ~= true and drawn ~= false then return 0 end
    local input = hunter:call('get_RefPlayerInput()')
    if not input then return 0 end
    if drawn and (weapon == 3 or weapon == 4 or weapon == 13) then
        local portable = input:call('IsActiveOperationTypeChange()')
        if portable == false then
            local button = input:call('getPadButtonR1()')
            if button == 0x400 then return 32768 end
            if button == 0x800 then return 65536 end
            return 0
        end
        if portable ~= true then return 0 end
    end
    -- The final game getter includes the left-shoulder swap and input-type exceptions.
    local button = input:call('getCommandButtonZL()')
    if button == 0x100 then return 8192 end
    if button == 0x200 then return 16384 end
    return 0
end
local function type_name(value)
    if not value then return nil end
    local ok, name = pcall(value.get_full_name, value)
    return ok and name or nil
end
local function member_reader(type_def, expected_type)
    local level = type_def
    for _ = 1, 16 do
        if not level then break end
        local fields_ok, fields = pcall(level.get_fields, level)
        if fields_ok and type(fields) == 'table' then
            for _, field in ipairs(fields) do
                local static_ok, is_static = pcall(field.is_static, field)
                local field_type_ok, field_type = pcall(field.get_type, field)
                if static_ok and not is_static and field_type_ok and type_name(field_type) == expected_type then
                    return function(object) return field:get_data(object) end
                end
            end
        end
        local methods_ok, methods = pcall(level.get_methods, level)
        if methods_ok and type(methods) == 'table' then
            for _, method in ipairs(methods) do
                local static_ok, is_static = pcall(method.is_static, method)
                local count_ok, count = pcall(method.get_num_params, method)
                local return_ok, result_type = pcall(method.get_return_type, method)
                local name_ok, name = pcall(method.get_name, method)
                if static_ok and not is_static and count_ok and count == 0 and return_ok
                        and type_name(result_type) == expected_type and name_ok and name:sub(1, 4) == 'get_' then
                    return function(object) return method:call(object) end
                end
            end
        end
        local parent_ok, parent = pcall(level.get_parent_type, level)
        level = parent_ok and parent or nil
    end
end
local function enum_value(type_def, wanted)
    local ok, fields = pcall(type_def.get_fields, type_def)
    if not ok or type(fields) ~= 'table' then return nil end
    for _, field in ipairs(fields) do
        local name_ok, name = pcall(field.get_name, field)
        if name_ok and name == wanted then
            local value_ok, value = pcall(field.get_data, field, nil)
            if value_ok and type(value) == 'number' then return value end
        end
    end
end
local function resolve_wirefall_reader()
    local player_type = sdk.find_type_definition('snow.player.PlayerBase')
    local action_type = sdk.find_type_definition(PLAYER_ACTION)
    local status_type = sdk.find_type_definition(PL_STATUS)
    if not player_type or not action_type or not status_type then return end
    local fly, down = enum_value(status_type, 'Fly'), enum_value(status_type, 'Down')
    if fly == nil or down == nil then return end
    local direct = member_reader(player_type, PL_STATUS)
    if direct then return direct, fly, down end
    local action = member_reader(player_type, PLAYER_ACTION)
    local status = member_reader(action_type, PL_STATUS)
    if action and status then
        return function(hunter)
            local value = action(hunter)
            return value and status(value)
        end, fly, down
    end
end
local function sample_wirefall_state(hunter)
    if not wirefall_resolved then
        local ok, reader, fly, down = pcall(resolve_wirefall_reader)
        if ok then
            wirefall_resolved = true
            wirefall_reader, fly_status, down_status = reader, fly, down
        end
    end
    if not wirefall_reader then return 0 end
    local ok, status = pcall(wirefall_reader, hunter)
    if not ok or type(status) ~= 'number' then return 0 end
    return WIREBUG_B_STATE_KNOWN | ((status == fly_status or status == down_status) and WIREBUG_B_VISIBLE or 0)
end
return function()
    local player_ok, hunter = pcall(find_hunter)
    if not player_ok or not hunter then return 0 end
    local mode_ok, mode = pcall(sample_mode, hunter)
    local state_ok, wirefall = pcall(sample_wirefall_state, hunter)
    return (mode_ok and mode or 0) | (state_ok and wirefall or 0)
end
)lua"
