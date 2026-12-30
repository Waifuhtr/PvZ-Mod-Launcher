local mod = ...

mod.events.on("LevelStarted", function()
    mod.board.displayAdvice(mod.i18n.get("fusion.welcome"))
end)

mod.events.on("ZombieDamaged", function(e)
    local crit = tonumber(mod.config.critChancePercent) or 15
    if crit > 0 and math.random(1, 100) <= crit then
        e.damage = e.damage * 2
    end
end)

mod.events.on("ProjectileHit", function(e)
    -- Fireball projectile type = 6
    if mod.config.burnOnFireball ~= false and e.intC == 6 then
        local zombies = mod.board.getZombiesInRow(e.row)
        for _, z in ipairs(zombies) do
            if math.abs(z.x - e.x) < 60 then
                mod.status.apply(2, z.id, "burn", 150, 1)
            end
        end
    end
end)

mod.console.registerCommand("fusion_help", "Füzyon tariflerini listele", function()
    return "Tarifler: Peashooter+Torchwood=Gatling | Sunflower+Sunflower=Twin | Wallnut+Cherry=Explode-o-Nut | Melon+SnowPea=WinterMelon"
end)
