local mod = ...

mod.events.on("BoardPostDraw", function()
    local st = mod.board.getState()
    if not st.active then return end

    if mod.config.showZombieBars ~= false then
        for _, z in ipairs(mod.board.getZombies()) do
            if z.maxHealth > 0 and z.health > 0 then
                local ratio = z.health / z.maxHealth
                local bx = math.floor(z.x + 36)
                local by = math.floor(z.y + 8)
                mod.draw.healthBar(bx, by, 44, 5, ratio, 0xFFEF5350, 0xB0181818)
                if z.helmHealth > 0 or z.shieldHealth > 0 then
                    local armorRatio = math.min(1.0, (z.helmHealth + z.shieldHealth) / 1100.0)
                    mod.draw.healthBar(bx, by - 5, 44, 4, armorRatio, 0xFF42A5F5, 0xA0101820)
                end
            end
        end
    end

    if mod.config.showPlantBars ~= false then
        for _, p in ipairs(mod.board.getPlants()) do
            if p.maxHealth > 0 and p.health > 0 and p.health < p.maxHealth then
                local ratio = p.health / p.maxHealth
                mod.draw.healthBar(p.x + 14, p.y + 68, 48, 5, ratio, 0xFF66BB6A, 0xB0121812)
            end
        end
    end
end)

mod.events.on("HudDraw", function()
    if mod.config.showHudBadge == false then return end
    local st = mod.board.getState()
    if not st.active then return end
    local zCount = #mod.board.getZombies()
    local label = string.format("SMAPI | Dalga %d/%d | Zombi: %d | %.2fx", st.wave, st.totalWaves, zCount, st.speed)
    mod.draw.fillRect(545, 4, 250, 18, 0xA0101614)
    mod.draw.text(label, 552, 17, 0xFFC8F7BE)
end)
