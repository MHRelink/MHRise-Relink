local root = assert(arg[1], "pass the repository root")
local file = assert(io.open(root .. "/runtime/src/loader/quest_loader.cpp", "rb"))
local source = file:read("a"); file:close()
local script = assert(source:match('R"lua%((.-)%)lua";'))
local next_address, hooks, errors, storage = 100, {}, {}, {}
local force_object_fallback, fallback_used, reload_requested, draw_ui = false, false, false, nil
local checkbox_toggles_remaining = 2
local function object(name)
    next_address = next_address + 1
    local o = {name = name, fields = {}, address = next_address}
    function o:set_field(k, v) self.fields[k] = v end
    function o:get_field(k) return self.fields[k] end
    function o:get_address() return self.address end
    function o:call(method, ...)
        local a = {...}
        if method:sub(1, 4) == "set_" then self.fields[method:sub(5)] = a[1]; return end
        if method == "getQuestNo" then return self.fields.RawNormal.fields._QuestNo end
        error(self.name .. ": unmocked method " .. method)
    end
    return o
end
local dict = object("dictionary")
local original_1000 = object("original quest")
dict.entries = {[1000] = original_1000}
function dict:call(method, id, value)
    if method == "ContainsKey" then return self.entries[id] ~= nil end
    if method == "get_Item" then return self.entries[id] end
    if method == "set_Item" then self.entries[id] = value; return end
    if method == "Remove" then self.entries[id] = nil; return end
    error(method)
end
local manager = object("manager")
manager.fields._QuestDataDictionary = dict
function manager:call(method) assert(method == "getQuestNo"); return 1001 end
local language, player = object("options"), object("player manager")
function language:call(method) assert(method == "getDisplayLanguage"); return 13 end
function player:call(method) assert(method == "findMasterPlayer"); return object("hunter") end
local fixtures = {
    replacement = {QuestID = 1000,
        QuestText = {FallbackLanguage = "ENG", QuestInfo = {
            {Language = "ENG", Name = "English replacement"}, {Language = "ZHS", Name = "Chinese replacement"}}},
        QuestData = {QuestType = 1, QuestLevel = 5, EnemyLevel = 1, Carts = 3, Reward = {Zenny = 5000}},
        EnemyData = {Monsters = {{Size = 80, Id = 47}}}},
    added = {QuestID = 1001, QuestData = {QuestType = 1, QuestLevel = 5, EnemyLevel = 1}},
    rampage = {QuestID = 1002, QuestData = {QuestType = 256},
        RampageData = {Seed = 1, QuestLevel = 3, Waves = {{BossMonster = 47, Monsters = {47, 57}}}}},
    spawn = {Map = 1, QuestID = 1001, Setters = {
        {SetName = "custom-set", Spawns = {
            {Chance = 100, Area = 2, SubSpawn = 8, Coordinates = {X = 11, Y = 22, Z = 33}}
        }}
    }},
    invalid = {}, invalid_spawn = {}
}
local env = setmetatable({
    sdk = {
        create_instance = function(name, raw)
            if force_object_fallback and name == "snow.quest.QuestData" and not raw then return nil end
            if force_object_fallback and name == "snow.quest.QuestData" and raw then fallback_used = true end
            return object(name)
        end,
        create_managed_array = function(name, size) return {type_name = name, count = size} end,
        create_managed_string = function(s) return s end,
        get_managed_singleton = function(name)
            if name == "snow.QuestManager" then return manager end
            if name == "snow.gui.OptionManager" then return language end
            if name == "snow.player.PlayerManager" then return player end
        end,
        find_type_definition = function(name)
            return {get_method = function(_, method) return name .. "." .. method end}
        end,
        hook = function(method, pre, post) hooks[method] = {pre = pre, post = post} end,
        to_managed_object = function(x) return x ~= 0 and x or nil end,
        to_int64 = function(x) return type(x) == "table" and x.address or (x or 0) end
    },
    json = {load_string = function(text) return assert(fixtures[text]) end},
    log = {error = function(message) errors[#errors + 1] = message end},
    thread = {get_hook_storage = function() return storage end},
    Vector3f = {new = function(x, y, z) return {x = x, y = y, z = z} end}
}, {__index = _G})
env.imgui = {
    tree_node = function(name) return name == "Quest Loader" or name == "Custom Quests" or name == "Replacement Quests" end,
    tree_pop = function() end,
    text = function() end,
    button = function(name)
        if name == "Reload Quests" and reload_requested then reload_requested = false; return true end
        return false
    end,
    checkbox = function(label, current)
        if checkbox_toggles_remaining > 0 and (label:find("[1000]", 1, true) or label:find("[1001]", 1, true)) then
            checkbox_toggles_remaining = checkbox_toggles_remaining - 1
            return true, false
        end
        return false, current
    end,
    same_line = function() end,
    drag_int = function(_, value) return false, value end
}
env.re = {on_draw_ui = function(callback) draw_ui = callback end}
local function run(quests, spawns, show_ui)
    return assert(load(script, "=quest_loader", "t", env))(quests, spawns, "ENG", function() return quests, spawns end,
        function() return "exported_quests" end, show_ui)
end
local function hook(name, args, result)
    storage = {}
    local h = assert(hooks[name], "missing hook " .. name)
    if h.pre then h.pre(args or {}) end
    if h.post then return h.post(result) end
    return result
end
local function list()
    local l = {values = {}}
    function l:call(method, value)
        if method == "Contains" then
            for _, item in ipairs(self.values) do if item == value then return true end end
            return false
        end
        if method == "Remove" then
            for i, item in ipairs(self.values) do if item == value then table.remove(self.values, i); return true end end
            return false
        end
        assert(method == "Add"); self.values[#self.values + 1] = value
    end
    return l
end
assert(run({}, {}) == nil)
assert(next(hooks) == nil)
assert(run({{name = "invalid.json", text = "invalid"}}, {}):find("nothing added", 1, true))
force_object_fallback = true
local quests, spawns = {
    {name = "replace.json", text = "replacement"}, {name = "new.json", text = "added"},
    {name = "rampage.json", text = "rampage"}, {name = "invalid.json", text = "invalid"}}
spawns = {{name = "spawn.json", text = "spawn"}, {name = "bad-spawn.json", text = "invalid_spawn"}}
for _, f in ipairs(quests) do f.on = true end
for _, f in ipairs(spawns) do f.on = true end
local summary = run(quests, spawns, true)
force_object_fallback = false
assert(fallback_used, "QuestData creation retries without reflection constructor")
assert(summary:find("3 quests (3 on), 1 spawn files", 1, true))
assert(summary:find("2 not loaded", 1, true))
assert(#errors == 3)
local q = assert(dict.entries[1000])
assert(q.fields.RawNormal.fields._QuestNo == 1000)
assert(q.fields.RawNormal.fields._RemMoney == 5000)
assert(q.fields.RawNormal.fields._QuestLife == 3)
assert(q.fields.RawNormal.fields._BossEmType.count == 7)
assert(q.fields.RawNormal.fields._Icon[0] == 999)
assert(q.fields.RawEnemy.fields._Scale[0] == 80)
assert(q.fields.RawEnemy.fields._Scale[1] == 100)
assert(dict.entries[1002].fields.Hyakuryu.fields._WaveData.count == 1)
local text_hook = "snow.quest.QuestData.getQuestTextCore"
assert(hook(text_hook, {[2] = q, [3] = 0}, "base") == "Chinese replacement")
assert(hook(text_hook, {[2] = dict.entries[1001], [3] = 0}, "base") == "Quest 1001")
assert(hook(text_hook, {[2] = nil, [3] = 0}, "base") == "base")
dict.entries = {[1000] = original_1000}
hook("snow.QuestManager.initQuestDataDictionary", {[2] = manager}, 1)
assert(dict.entries[1000] == q and dict.entries[1001] and dict.entries[1002])
local counter = object("counter")
function counter:call(method, value)
    if method == "getQuestCounterSelectedTopMenu" then return 2 end
    if method == "getQuestCounterSelectedLevelMenu" then return 5 end
    assert(method == "convertLeveLMenuToQuestLevel"); return value
end
hook("snow.gui.fsm.questcounter.GuiQuestCounterFsmManager.awake", {[2] = counter})
local normal_list = list()
hook("snow.QuestManager.makeQuestNoList", {}, normal_list)
hook("snow.QuestManager.makeQuestNoList", {}, normal_list)
assert(#normal_list.values == 1 and normal_list.values[1] == 1001)
draw_ui()
assert(dict.entries[1001] == nil, "Quest Loader UI can disable an individual quest")
assert(dict.entries[1000] == original_1000, "disabling a replacement restores the original quest")
local off_list = list()
hook("snow.QuestManager.makeQuestNoList", {}, off_list)
assert(#off_list.values == 0, "a disabled quest is omitted from the quest counter")
reload_requested = true
draw_ui()
assert(dict.entries[1001] ~= nil, "Reload Quests rereads and installs quest files")
local rampage_list = list()
hook("snow.QuestManager.makeQuestList_Hyakuryu", {[4] = 0, [5] = 0}, rampage_list)
assert(#rampage_list.values == 1 and rampage_list.values[1] == dict.entries[1002])
local find_set, find_position = "snow.enemy.EnemyManager.findBossInitSetInfo", "snow.enemy.EnemyManager.findBossInitPosition"
assert(hook(find_set, {[4] = 1, [5] = "custom-set"}, 777) == 777)
assert(hook(find_set, {[4] = 99, [5] = "custom-set"}, 0) == 0)
local set = hook(find_set, {[4] = 1, [5] = "custom-set"}, 0)
assert(set.fields._SetName == "custom-set" and set.fields.Info[0].fields.Lot == 100)
assert(hook(find_position, {[3] = 2, [4] = 8}, 999) == 999)
local position = hook(find_position, {[3] = 2, [4] = 8}, 0)
assert(position.fields._Pos.x == 11 and position.fields._Pos.y == 22 and position.fields._Pos.z == 33)
assert(hook(find_position, {[3] = 2, [4] = 8}, 0) == 0)
print("Quest loader fixtures passed. Engine, saves and multiplayer were not exercised.")
