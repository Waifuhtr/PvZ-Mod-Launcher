local mod = ...
local tickCounter = 0

mod.events.on("UpdateTicked", function()
    if mod.config.enabled == false then return end
    tickCounter = tickCounter + 1
    if (tickCounter % 15) ~= 0 then return end
    local st = mod.board.getState()
    if not st.active or st.paused then return end
    local minAge = tonumber(mod.config.delayTicks) or 75
    mod.board.collectAll(minAge)
end)
