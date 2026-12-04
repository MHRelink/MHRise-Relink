local script, transform = assert(arg[1]), assert(arg[2])
local function source(path)
    local file = assert(io.open(path, 'r'))
    local text = file:read('*a')
    file:close()
    return assert(text:match('R"lua%((.*)%)lua"'), path)
end

local checks = 0
local function check(condition, message)
    checks = checks + 1
    assert(condition, message)
end
local function close(actual, expected, message)
    check(math.abs(actual - expected) < .001, message .. ': ' .. tostring(actual))
end
local function object(value)
    function value:get_field(name) return self[name] end
    function value:get_address() return self.address end
    function value:call(method, ...)
        return assert(self[method:match('^[^(]+')], method)(self, ...)
    end
    return value
end
local function view(address, x, y, width, height)
    return object{address=address, pos={x=x, y=y, z=3}, writes=0,
        size=object{w=width, h=height},
        get_Position=function(self) return self.pos end,
        get_ScreenSize=function(self) return self.size end,
        set_Position=function(self, position) self.pos=position; self.writes=self.writes+1 end}
end
local current = view(1, 10, 20, 1000, 500)
local frame = {parent=current, x=3, y=4}
local icon = {parent=frame, x=7, y=8}
local name = {parent=frame, x=17, y=18}
local count = {parent=frame, x=27, y=28}
local coating = {parent=current, x=37, y=38}
local children = {frame, icon, name, count, coating}
local function screen(node)
    if node.pos then return node.pos.x, node.pos.y end
    local x,y = screen(node.parent)
    return x+node.x, y+node.y
end
local function capture()
    local out = {}
    for index, node in ipairs(children) do out[index] = {screen(node)} end
    return out
end
local function translated(before, dx, dy)
    for index, node in ipairs(children) do
        local x,y = screen(node)
        close(x-before[index][1], dx, 'frame/content X stays together ' .. index)
        close(y-before[index][2], dy, 'frame/content Y stays together ' .. index)
    end
end
local hud = object{_BulletSliderView=current}
local gui = object{get_refGuiQuestHudBulletSlider=function() return hud end}
local environment = {sdk={get_managed_singleton=function(type)
    check(type=='snow.gui.GuiManager', 'only the game HUD manager is requested')
    return gui
end}, Vector3f={new=function(x,y,z) return {x=x,y=y,z=z} end}}
environment.create_hud_transform = assert(load(source(transform), 'transform', 't', environment))()
local move = assert(load(source(script), 'ammo', 't', environment))()

check(not move(0,0) and current.writes==0, 'unmoved default performs no writes')
local original = capture()
check(move(.1,.2), 'first drag activates ammo layout')
translated(original,100,100)
check(current.pos.z==3, 'depth remains unchanged')
local writes = current.writes
for index=1,20 do check(move(.1,.2), 'unchanged position remains active') end
check(current.writes==writes, 'repeated updates never accumulate movement')
for index=1,20 do
    check(move(index/100, -index/200), 'continuous drag stays active')
    translated(original,index*10,-index*2.5)
end
check(not move(0,0), 'zero offset resets and deactivates')
translated(original,0,0)

move(.1,.2)
current.pos = {x=10,y=20,z=3}
move(.1,.2)
translated(original,100,100)
check(true, 'game resetting the same View never changes its locked baseline')
hud._BulletSliderView = nil
check(move(0,0), 'missing active View keeps a pending reset alive')
hud._BulletSliderView = current
check(not move(0,0), 'pending reset restores the hidden View when it returns')
translated(original,0,0)
move(.1,.2)
translated(original,100,100)
local resized = capture()
current.size.w, current.size.h = 2000,1000
move(.1,.2)
translated(resized,100,100)

current = view(2,30,40,2000,1000)
frame.parent,coating.parent = current,current
hud._BulletSliderView = current
original=capture()
move(.1,.2)
translated(original,200,200)
check(not move(0,0), 'new View restores its own default origin')
translated(original,0,0)
gui=nil
check(not move(.2,.3), 'absent manager is harmless')
gui=object{get_refGuiQuestHudBulletSlider=function() return nil end}
check(not move(.2,.3), 'absent hunt HUD is harmless')
print('Ammo HUD layout tests passed: ' .. checks .. ' checks')
