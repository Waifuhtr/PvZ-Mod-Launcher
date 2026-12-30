local mod = ...

local function applyViewport()
    local m = mod.config.mode or "16:9"
    if m == "Tam Dolgu" then
        mod.board.setViewportMode(1)
    elseif m == "16:9" then
        mod.board.setViewportMode(2)
    else
        mod.board.setViewportMode(0)
    end
    mod.log.info("Ekran modu uygulandı: " .. tostring(m))
end

mod.events.on("GameLaunched", applyViewport)
mod.events.on("ConfigChanged", function(e)
    if e.text == mod.manifest.uniqueId then applyViewport() end
end)
