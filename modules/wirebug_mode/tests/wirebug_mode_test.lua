local path = arg[1] or 'runtime/src/loader/rise_wirebug_mode.lua.h'
local file = assert(io.open(path, 'rb'))
local source = assert(file:read('*a'):match('R"lua%((.*)%)lua"'), 'expected embedded Lua')
file:close()
local env = {pcall=pcall, type=type}
local read_mode = assert(load(source, '@' .. path, 't', env))()

local current, calls
local function input_call(self, method)
    calls.input_id = self.id
    if method == 'IsActiveOperationTypeChange()' then
        calls.mode = calls.mode + 1
        if current.mode_error then error('mode unavailable') end
        return current.portable
    end
    if method == 'getCommandButtonZL()' then
        calls.left = calls.left + 1
        if current.left_error then error('left key unavailable') end
        return current.left
    end
    assert(method == 'getPadButtonR1()', 'only the verified final zero-argument shoulder getters are used')
    calls.right = calls.right + 1
    if current.right_error then error('right key unavailable') end
    return current.right
end
local input = {id=1, call=input_call}
local other_input = {id=2, call=input_call}
local function hunter_call(self, method)
    calls.hunter_id = self.id
    if method == 'isWeaponOn()' then
        calls.drawn = calls.drawn + 1
        if current.drawn_error then error('draw state unavailable') end
        return current.drawn
    end
    assert(method == 'get_RefPlayerInput()', 'gets the current local player input')
    calls.input = calls.input + 1
    if current.input_error then error('input unavailable') end
    if current.no_input then return nil end
    return current.other_input and other_input or input
end
local function field(_, name)
    assert(name == '_playerWeaponType', 'uses PlayerWeaponType rather than the unrelated weapon-data enum')
    calls.field = calls.field + 1
    if current.field_error then error('weapon unavailable') end
    return current.weapon
end
local hunter = {id=1, get_field=field, call=hunter_call}
local other_hunter = {id=2, get_field=field, call=hunter_call}
local manager = {call=function(_, method)
    assert(method == 'findMasterPlayer()', 'gets the current local player')
    calls.player = calls.player + 1
    if current.player_error then error('player unavailable') end
    if current.no_player then return nil end
    return current.other_hunter and other_hunter or hunter
end}
local function singleton(name)
    assert(name == 'snow.player.PlayerManager', 'mode probe has no dependency on another optional module')
    calls.manager = calls.manager + 1
    if current.sdk_error then error('SDK unavailable') end
    if current.no_manager then return nil end
    return manager
end
env.sdk = {get_managed_singleton=singleton}

local tested = 0
local function counters()
    return {manager=0, player=0, field=0, drawn=0, input=0, mode=0, left=0, right=0}
end
local function expect(value, scenario, label)
    current, calls = scenario, counters()
    local actual = read_mode()
    assert(actual == value, label .. ': expected ' .. value .. ', got ' .. tostring(actual))
    assert(actual == 0 or actual == 8192 or actual == 16384 or actual == 32768 or actual == 65536,
            'returns exactly one verified modifier state or zero')
    tested = tested + 1
end
local function ranged()
    return {weapon=13, drawn=true, portable=false, left=0x200, right=0x400}
end
local function melee()
    return {weapon=0, drawn=true, portable=false, left=0x200, right=0x400}
end

for weapon = 0, 13 do
    for _, drawn in ipairs({false, true}) do
        for _, portable in ipairs({false, true}) do
            for _, left in ipairs({0x100, 0x200}) do
                for _, right in ipairs({0x400, 0x800}) do
                    local remote_world = drawn and not portable and (weapon == 3 or weapon == 4 or weapon == 13)
                    local expected = remote_world and (right == 0x400 and 32768 or 65536)
                            or (left == 0x100 and 8192 or 16384)
                    expect(expected, {weapon=weapon, drawn=drawn, portable=portable, left=left, right=right},
                            'weapon/draw/mode/swap matrix ' .. weapon .. '/' .. tostring(drawn) .. '/' .. tostring(portable))
                    assert(calls.mode == ((drawn and (weapon == 3 or weapon == 4 or weapon == 13)) and 1 or 0),
                            'operation mode queried only when it affects the selected key')
                    assert(calls.left == (remote_world and 0 or 1) and calls.right == (remote_world and 1 or 0),
                            'only the selected final getter is queried')
                end
            end
        end
    end
end
expect(16384, {weapon=13.0, drawn=false, mode_error=true, left=0x200, right_error=true},
        'sheathed remote uses left shoulder without mode or right getter')
expect(16384, {weapon=2, drawn=true, mode_error=true, left=0x200, right_error=true},
        'melee uses left shoulder without mode or right getter')
expect(32768, {weapon=4, drawn=true, portable=false, left_error=true, right=0x400},
        'remote World works when the unused left getter is unavailable')
expect(8192, {weapon=3, drawn=true, portable=true, left=0x100, right_error=true},
        'remote Portable works when the unused right getter is unavailable')

for _, weapon in ipairs({-1, 14, 56, 1000, .5, '13', false, true, {}, math.huge, -math.huge, 0/0}) do
    local scenario = ranged()
    scenario.weapon = weapon
    expect(0, scenario, 'invalid weapon ' .. tostring(weapon))
    assert(calls.drawn == 0 and calls.input == 0, 'invalid weapon fails before state or input reads')
end
expect(0, {drawn=true}, 'missing weapon')
for _, drawn in ipairs({0, 1, -1, 'true', 'false', {}, math.huge, -math.huge, 0/0}) do
    local scenario = ranged()
    scenario.drawn = drawn
    expect(0, scenario, 'drawn state must be a strict bool: ' .. tostring(drawn))
    assert(calls.input == 0, 'unknown draw state never queries a key')
end
expect(0, {weapon=13, portable=false, right=0x400}, 'missing draw state')
for _, portable in ipairs({0, 1, -1, 'true', 'false', {}, math.huge, -math.huge, 0/0}) do
    local scenario = ranged()
    scenario.portable = portable
    expect(0, scenario, 'remote operation mode must be strict bool: ' .. tostring(portable))
    assert(calls.left == 0 and calls.right == 0, 'unknown operation mode never guesses a shoulder')
end
expect(0, {weapon=13, drawn=true, right=0x400}, 'missing operation mode')
for _, button in ipairs({0, -1, 0x300, 0xc00, 0x1000, .5, '256', true, false, {}, math.huge, -math.huge, 0/0}) do
    local scenario = melee()
    scenario.left = button
    expect(0, scenario, 'invalid left shoulder ' .. tostring(button))
    scenario = ranged()
    scenario.right = button
    expect(0, scenario, 'invalid right shoulder ' .. tostring(button))
end
expect(0, {weapon=0, drawn=true}, 'missing left shoulder')
expect(0, {weapon=13, drawn=true, portable=false}, 'missing right shoulder')
for _, wrong in ipairs({0x400, 0x800}) do
    expect(0, {weapon=0, drawn=true, left=wrong}, 'left getter rejects right shoulder domain')
end
for _, wrong in ipairs({0x100, 0x200}) do
    expect(0, {weapon=13, drawn=true, portable=false, right=wrong}, 'right getter rejects left shoulder domain')
end
for _, missing in ipairs({'no_manager', 'no_player', 'no_input', 'sdk_error', 'player_error', 'field_error',
                         'drawn_error', 'input_error', 'mode_error', 'right_error'}) do
    local scenario = ranged()
    scenario[missing] = true
    expect(0, scenario, missing)
end
local broken_left = melee()
broken_left.left_error = true
expect(0, broken_left, 'left getter error')

env.sdk = nil
expect(0, ranged(), 'missing SDK is contained')
env.sdk = {}
expect(0, ranged(), 'missing SDK entry point is contained')
env.sdk = {get_managed_singleton=singleton}

current, calls = ranged(), counters()
local function live(expected, message)
    assert(read_mode() == expected, message)
    tested = tested + 1
end
live(32768, 'World drawn bow starts with current R')
current.right = 0x800
live(65536, 'right shoulder swap releases previous R selection')
current.portable = true
live(16384, 'Portable switches to current ZL')
current.left = 0x100
live(8192, 'left shoulder swap releases previous ZL selection')
current.portable, current.drawn = false, false
live(8192, 'sheathed remote uses left shoulder even in World')
current.drawn = true
live(65536, 'drawing remote returns to the current right shoulder')
current.weapon = 12
live(8192, 'switching to melee returns to the current left shoulder')
current.weapon, current.other_hunter, current.other_input = 3, true, true
live(65536, 'replacement player and input are sampled without reloading')
assert(calls.hunter_id == 2 and calls.input_id == 2, 'no stale player or input object survives')
current.no_player = true
live(0, 'player removal clears prior modifier')
current.no_player, current.right = nil, 0
live(0, 'invalid new shoulder clears prior modifier')
current.right = 0x400
live(32768, 'valid current state recovers without reloading')
print('Wirebug operation-mode Lua tests passed (' .. tested .. ' cases; only pcall, type and SDK exposed).')
