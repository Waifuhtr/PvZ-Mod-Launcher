local mod = ...
local appliedOnMainThread = false

local function applyViewport()
    local m = mod.config.mode or "16:9"
    if m == "Tam Dolgu" then
        mod.board.setViewportMode(1)
    elseif m == "16:9" then
        mod.board.setViewportMode(2)
    else
        mod.board.setViewportMode(0)
    end
    appliedOnMainThread = true
    mod.log.info("Ekran modu uygulandı: " .. tostring(m))
end

-- Apply on main GL thread on first frame tick (safe on OpenGL ES 2.0)
mod.events.on("UpdateTicked", function()
    if not appliedOnMainThread then
        applyViewport()
    end
end)

mod.events.on("ConfigChanged", function(e)
    if e.text == mod.manifest.uniqueId then applyViewport() end
end)
