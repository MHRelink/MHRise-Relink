R"lua(
local function sample()
    local manager = sdk.get_managed_singleton('snow.player.PlayerManager')
    local hunter = manager and manager:call('findMasterPlayer()')
    if not hunter then return 0 end
    -- PlayerWeaponType.Bow is 13; data.weapon.WeaponTypes.Bow is a different enum.
    if hunter:get_field('_playerWeaponType') ~= 13 then return 0 end
    if hunter:call('isWeaponOn()') ~= true then return 0 end
    local input = hunter:call('get_RefPlayerInput()')
    if not input then return 0 end
    local portable = input:call('IsActiveOperationTypeChange()')
    if portable == true then return 512 | 2048 end
    if portable ~= false then return 0 end
    -- Follow the same final shoulder selection as the game's BowReadyShot command.
    local button = input:call('getZRButton()')
    if button == 0x400 then return 512 | 1024 end
    if button == 0x800 then return 512 | 4096 end
    return 0
end
return function()
    local ok, state = pcall(sample)
    return ok and state or 0
end
)lua"
