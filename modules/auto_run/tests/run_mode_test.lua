local path = arg[1] or 'modules/auto_run/run_mode.lua.h'
local file = assert(io.open(path, 'rb'))
local source = file:read('*a')
file:close()
source = assert(source:match('R"lua%((.*)%)lua"'), 'expected embedded Lua')
local env = {type=type, pcall=pcall}
local read_mode = assert(load(source, '@' .. path, 't', env))()

local current, calls
local function object(methods)
    return {call=function(_, method)
        calls[method] = (calls[method] or 0) + 1
        if current.fail == method then error('unavailable: ' .. method) end
        return assert(methods[method], 'unexpected getter: ' .. method)()
    end}
end
local input = object{['getCommandButtonDash()']=function() return current.mask end}
local hunter = object{['get_RefPlayerInput()']=function()
    return not current.no_input and input or nil
end}
local manager = object{['findMasterPlayer()']=function()
    return not current.no_hunter and hunter or nil
end}
local option = object{['getDashOperationState()']=function() return current.dash end}
env.sdk = {get_managed_singleton=function(name)
    if current.no_sdk then error('SDK unavailable') end
    if name == 'snow.player.PlayerManager' then return not current.no_manager and manager or nil end
    if name == 'snow.gui.OptionManager' then return not current.no_option and option or nil end
    error('unexpected singleton: ' .. name)
end}

local tested = 0
local function expect(value, scenario, message)
    current, calls = scenario, {}
    local actual = read_mode()
    assert(actual == value, (message or 'mode') .. ': expected ' .. value .. ', got ' .. tostring(actual))
    tested = tested + 1
end

expect(128, {dash=1, mask=0x400}, 'physical R')
expect(256, {dash=1, mask=0x800}, 'physical ZR')
expect(128, {dash=2, mask=0x400}, 'R plus optional L3 selection')
expect(256, {dash=2, mask=0x800}, 'ZR plus optional L3 selection')
expect(128, {dash=2, mask=0x1400}, 'extract unique R from R/L3 mask')
expect(256, {dash=2, mask=0x1800}, 'extract unique ZR from ZR/L3 mask')
for _, mask in ipairs({0, 0x1000, 0xc00, 0x1c00, 1, 0x401, 0x80000000,
        -1, 0x100000000, 0x400 + 0.5, math.huge, -math.huge, 0/0, '1024', false}) do
    expect(0, {dash=1, mask=mask}, 'invalid or ambiguous mask ' .. tostring(mask))
end
expect(0, {dash=1}, 'missing mask')
for _, dash in ipairs({0, -1, 3, 4, 1.5, '1', false}) do
    expect(0, {dash=dash, mask=0x400}, 'unsupported dash setting ' .. tostring(dash))
    assert(not calls['getCommandButtonDash()'], 'unsupported setting does not sample a shoulder')
end
expect(0, {mask=0x400}, 'missing dash setting')
for _, missing in ipairs({'no_manager', 'no_hunter', 'no_option', 'no_input', 'no_sdk'}) do
    local scenario = {dash=1, mask=0x400}
    scenario[missing] = true
    expect(0, scenario, missing)
end
for _, method in ipairs({'findMasterPlayer()', 'getDashOperationState()',
        'get_RefPlayerInput()', 'getCommandButtonDash()'}) do
    expect(0, {dash=1, mask=0x400, fail=method}, 'getter failure ' .. method)
end
env.sdk = nil
expect(0, {dash=1, mask=0x400}, 'missing SDK is contained')
env.sdk = {get_managed_singleton=function(name)
    return name == 'snow.player.PlayerManager' and manager or option
end}
current, calls = {dash=1, mask=0x400}, {}
assert(read_mode() == 128)
current.mask = 0x800
assert(read_mode() == 256, 'game mode changes are read immediately')
current.dash = 0
assert(read_mode() == 0, 'L3-only selection releases the shoulder immediately')
current.dash, current.mask = 2, 0x400
assert(read_mode() == 128, 'valid game state recovers without reloading')
tested = tested + 4
print('Auto-run game mode Lua tests passed (' .. tested .. ' cases).')
