local mappings = ...
if #mappings == 0 then return end

local by_enemy, by_frame = {}, {}
for _, mapping in ipairs(mappings) do
    local entry = {
        frame = mapping.Frame,
        reference = mapping.ReferenceFrame,
    }
    by_enemy[mapping.EnemyType] = entry
    by_frame[mapping.Frame] = entry
end

local icon = sdk.find_type_definition("snow.gui.SnowGuiCommonUtility.Icon")
if not icon then
    log.info("[Quest icon mappings] Icon type is unavailable in this game build")
    return
end

local order
for _, method in ipairs(icon:get_methods()) do
    if method:get_name() == "getEnemyIconFrameForQuestOrder" then
        local ok, return_type = pcall(function()
            return method:get_return_type():get_full_name()
        end)
        if ok and return_type == "System.Single" then
            if order then
                order = false
                break
            end
            order = method
        end
    end
end

local boss = icon:get_method(
    "getBossEnemyIconFrame(snow.enemy.EnemyDef.EmTypes, System.Boolean)")
if not boss or not order then
    log.info(order == false
        and "[Quest icon mappings] Quest icon method is ambiguous"
        or "[Quest icon mappings] Required icon methods are unavailable")
    return
end

local function int32(argument)
    local value = sdk.to_int64(argument) & 0xffffffff
    return value >= 0x80000000 and value - 0x100000000 or value
end

local ok, err = pcall(function()
    sdk.hook(boss, function(args)
        local mapping = by_enemy[int32(args[2])]
        if mapping then
            thread.get_hook_storage().quest_icon_boss = mapping.frame
            return sdk.PreHookResult.SKIP_ORIGINAL
        end
        thread.get_hook_storage().quest_icon_boss = nil
    end, function(retval)
        local storage = thread.get_hook_storage()
        local frame = storage.quest_icon_boss
        storage.quest_icon_boss = nil
        return frame and sdk.to_ptr(frame) or retval
    end)

    sdk.hook(order, function(args)
        local mapping = by_frame[int32(args[2])]
        thread.get_hook_storage().quest_icon_order = mapping and mapping.frame or nil
        if mapping then args[2] = sdk.to_ptr(mapping.reference) end
    end, function(retval)
        local storage = thread.get_hook_storage()
        local frame = storage.quest_icon_order
        storage.quest_icon_order = nil
        return frame and sdk.float_to_ptr(frame) or retval
    end)
end)
if not ok then error(err) end
log.info(string.format("[Quest icon mappings] Active: %d", #mappings))
