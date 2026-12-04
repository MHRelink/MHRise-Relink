local path = arg[1] or 'modules/bow_stick_x/bow_state.lua.h'
local file = assert(io.open(path, 'rb'))
local source = file:read('*a')
file:close()
source = assert(source:match('R"lua%((.*)%)lua"'), 'expected embedded Lua')
local env = {pcall=pcall}
local read_bow = assert(load(source, '@' .. path, 't', env))()

local current, calls
local function input_call(self, method)
    calls.input_id = self.id
    if method == 'IsActiveOperationTypeChange()' then
        calls.mode = calls.mode + 1
        if current.mode_error then error('mode unavailable') end
        return current.portable
    end
    assert(method == 'getZRButton()', 'uses the final game-selected shooting key')
    calls.shoulder = calls.shoulder + 1
    if current.shoulder_error then error('shooting key unavailable') end
    return current.shoulder
end
local input = {id=1, call=input_call}
local other_input = {id=2, call=input_call}
local function hunter_call(self, method)
    if method == 'isWeaponOn()' then
        calls.drawn = calls.drawn + 1
        if current.drawn_error then error('draw state unavailable') end
        if current.no_drawn then return nil end
        if current.drawn ~= nil then return current.drawn end
        return true
    end
    assert(method == 'get_RefPlayerInput()', 'gets the current player input')
    calls.input = calls.input + 1
    calls.hunter_id = self.id
    if current.input_error then error('input unavailable') end
    if current.no_input then return nil end
    return current.other_input and other_input or input
end
local function field(_, name)
    assert(name == '_playerWeaponType', 'reads the verified player enum field')
    calls.field = calls.field + 1
    if current.field_error then error('field unavailable') end
    return current.weapon
end
local hunter = {id=1, get_field=field, call=hunter_call}
local other_hunter = {id=2, get_field=field, call=hunter_call}
local manager = {call=function(_, method)
    assert(method == 'findMasterPlayer()', 'finds the current local player')
    calls.player = calls.player + 1
    if current.player_error then error('player unavailable') end
    if current.no_player then return nil end
    return current.other_hunter and other_hunter or hunter
end}
local function singleton(name)
    assert(name == 'snow.player.PlayerManager', 'uses PlayerInput getters without copying options or run-module state')
    calls.manager = calls.manager + 1
    if current.sdk_error then error('SDK unavailable') end
    return not current.no_manager and manager or nil
end
env.sdk = {get_managed_singleton=singleton}

local tested = 0
local function counters()
    return {manager=0, player=0, field=0, drawn=0, input=0, mode=0, shoulder=0}
end
local function expect(value, scenario, label)
    current, calls = scenario, counters()
    local actual = read_bow()
    assert(actual == value, label .. ': expected ' .. value .. ', got ' .. tostring(actual))
    assert(actual == 0 or actual == (512 | 1024) or actual == (512 | 2048) or actual == (512 | 4096),
            'returns exactly one verified charge key with Bow state, or zero')
    tested = tested + 1
end
local function bow()
    return {weapon=13, portable=false, shoulder=0x400}
end

for weapon = 0, 55 do
    expect(weapon == 13 and (512 | 1024) or 0, {weapon=weapon, portable=false, shoulder=0x400}, 'player weapon ' .. weapon)
    if weapon ~= 13 then
        assert(calls.drawn == 0 and calls.input == 0, 'other weapons never sample draw state or press a charge key')
    end
end
expect(512 | 1024, {weapon=13.0, portable=false, shoulder=0x400}, 'numeric Bow value and R')
expect(512 | 4096, {weapon=13, portable=false, shoulder=0x800}, 'World mode uses game-selected ZR')
expect(512 | 2048, {weapon=13, portable=true}, 'Portable mode uses X without a shoulder getter')
assert(calls.shoulder == 0, 'X selection does not invoke shoulder getter')
expect(512 | 2048, {weapon=13, portable=true, shoulder_error=true}, 'unneeded shoulder getter can be unavailable')
expect(0, {weapon=10, portable=true}, 'data.weapon.WeaponTypes.Bow=10 is not PlayerWeaponType.Bow')
for _, weapon in ipairs({-1, 56, 1000, 13.5, '13', false, {}, math.huge, -math.huge, 0/0}) do
    expect(0, {weapon=weapon, portable=true}, 'invalid or unknown weapon ' .. tostring(weapon))
end
expect(0, {}, 'missing weapon field')

for _, mode in ipairs({0, 1, 2, -1, 'true', 'false', {}, math.huge, 0/0}) do
    expect(0, {weapon=13, portable=mode, shoulder=0x400}, 'mode must be an actual bool: ' .. tostring(mode))
    assert(calls.shoulder == 0, 'unknown modes never guess a shoulder')
end
expect(0, {weapon=13, shoulder=0x400}, 'missing mode')
for _, shoulder in ipairs({0, -1, 0x10, 0xc00, 0x1400, 0x1800, 0x40000000, 0x400 + .5,
                          '1024', '2048', true, false, {}, math.huge, -math.huge, 0/0}) do
    expect(0, {weapon=13, portable=false, shoulder=shoulder}, 'requires a single exact physical shooting key: ' .. tostring(shoulder))
end
expect(0, {weapon=13, portable=false}, 'missing shoulder')

for _, missing in ipairs({'no_manager', 'no_player', 'no_input', 'sdk_error', 'player_error',
                         'field_error', 'input_error', 'mode_error', 'shoulder_error'}) do
    local scenario = bow()
    scenario[missing] = true
    expect(0, scenario, missing)
    if missing == 'no_manager' or missing == 'no_player' then
        assert(calls.field == 0 and calls.input == 0, 'never reads a missing player')
    end
    if missing == 'no_input' then assert(calls.mode == 0, 'never reads a missing input object') end
end
env.sdk = nil
expect(0, bow(), 'missing SDK is contained')
env.sdk = {}
expect(0, bow(), 'missing SDK entry point is contained')
env.sdk = {get_managed_singleton=singleton}

current, calls = bow(), counters()
assert(read_bow() == (512 | 1024))
current.shoulder = 0x800
assert(read_bow() == (512 | 4096), 'R to ZR switch drops the old charge bit immediately')
current.portable = true
assert(read_bow() == (512 | 2048), 'switch to Portable drops shoulder and holds X immediately')
current.portable = false
assert(read_bow() == (512 | 4096), 'switch back reads current shoulder')
current.shoulder = 0
assert(read_bow() == 0, 'invalid key clears previous charge state')
current.portable = nil
assert(read_bow() == 0, 'invalid mode clears previous charge state')
current.portable, current.shoulder = false, 0x400
current.other_hunter, current.other_input = true, true
assert(read_bow() == (512 | 1024), 'replacement player and input need no script reload')
assert(calls.hunter_id == 2 and calls.input_id == 2, 'does not retain old player or input object')
current.weapon = 2
assert(read_bow() == 0, 'switching away from bow releases charge immediately')
current.weapon, current.no_player = 13, true
assert(read_bow() == 0, 'player removal releases charge immediately')
current.no_player = nil
assert(read_bow() == (512 | 1024), 'valid player and mode recover without reloading')
assert(calls.manager == 10 and calls.player == 10 and calls.field == 9 and calls.drawn == 8 and calls.input == 8
        and calls.mode == 8 and calls.shoulder == 6, 'samples live objects, mode and key on every applicable call')
tested = tested + 10

for _, drawn in ipairs({false, 0, 1, -1, 'true', 'false', {}, math.huge, -math.huge, 0/0}) do
    local scenario = bow()
    scenario.drawn = drawn
    expect(0, scenario, 'drawn state must be strict true: ' .. tostring(drawn))
    assert(calls.drawn == 1 and calls.input == 0 and calls.mode == 0 and calls.shoulder == 0,
            'sheathed or unknown draw state never queries input or a charge key')
end
for _, missing in ipairs({'no_drawn', 'drawn_error'}) do
    local scenario = bow()
    scenario[missing] = true
    expect(0, scenario, missing)
    assert(calls.drawn == 1 and calls.input == 0 and calls.mode == 0 and calls.shoulder == 0,
            'missing or failing draw state stops before input getter')
end

for _, mode in ipairs({{false, 0x400, 1024}, {false, 0x800, 4096}, {true, nil, 2048}}) do
    current, calls = {weapon=13, drawn=true, portable=mode[1], shoulder=mode[2]}, counters()
    assert(read_bow() == (512 | mode[3]), 'drawn bow starts its current charge key')
    local previous_input, previous_mode, previous_shoulder = calls.input, calls.mode, calls.shoulder
    current.drawn = false
    assert(read_bow() == 0, 'sheathing immediately releases R, X or ZR')
    assert(calls.input == previous_input and calls.mode == previous_mode and calls.shoulder == previous_shoulder,
            'sheathing stops before querying input, mode or key')
    current.drawn = true
    assert(read_bow() == (512 | mode[3]), 'drawing again resumes immediately without script reload')
    assert(calls.drawn == 3 and calls.input == 2 and calls.mode == 2,
            'draw state is freshly sampled after each draw or sheathe')
    tested = tested + 3
end
print('Bow stick charge mode Lua tests passed (' .. tested .. ' cases; only pcall and SDK exposed).')
