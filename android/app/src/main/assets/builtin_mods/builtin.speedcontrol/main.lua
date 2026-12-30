local mod = ...

local function applySpeed()
    local spd = tonumber(mod.config.defaultSpeed) or 1.0
    mod.board.setSpeed(spd)
    mod.log.info("Oyun hızı: " .. tostring(spd) .. "x")
end

mod.events.on("GameLaunched", applySpeed)
mod.events.on("LevelStarted", applySpeed)
mod.events.on("ConfigChanged", function(e)
    if e.text == mod.manifest.uniqueId then applySpeed() end
end)

mod.console.registerCommand("turbo", "Oyun hızını 2.5x yap", function()
    mod.board.setSpeed(2.5)
    return "Turbo mod aktif (2.5x)"
end)
