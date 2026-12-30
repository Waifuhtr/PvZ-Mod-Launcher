local mod = ...

mod.events.on("LevelStarted", function()
    if mod.config.welcomeBanner ~= false then
        mod.board.displayAdvice(mod.i18n.get("hybrid.welcome"))
    end
end)

mod.events.on("ZombieDamaged", function(e)
    local bonus = tonumber(mod.config.bonusDamagePercent) or 0
    if bonus > 0 then
        e.damage = math.floor(e.damage * (100 + bonus) / 100)
    end
end)

-- One-tap showcase command: plants all 4 custom Hybrid plants and spawns both custom zombies!
mod.console.registerCommand("hybrid_demo", "4 yeni Hybrid bitkisini dik ve 2 yeni zombiyi çağır", function()
    local st = mod.board.getState()
    if not st.active then
        return "Aktif bir bölümde olmalısın!"
    end
    mod.board.addSun(500)
    if st.level == 1 then
        -- Level 1-1 only has grass on row 2
        mod.board.spawnPlant("builtin.pvz_hybrid_pack:laser_pea", 0, 2)
        mod.board.spawnPlant("builtin.pvz_hybrid_pack:venom_shroom", 1, 2)
        mod.board.spawnPlant("builtin.pvz_hybrid_pack:frost_cannon", 2, 2)
        mod.board.spawnPlant("builtin.pvz_hybrid_pack:inferno_nut", 4, 2)
        mod.board.spawnZombie("builtin.pvz_hybrid_pack:toxic_zombie", 2)
        mod.board.spawnZombie("builtin.pvz_hybrid_pack:dark_knight", 2)
    else
        mod.board.spawnPlant("builtin.pvz_hybrid_pack:laser_pea", 1, 1)
        mod.board.spawnPlant("builtin.pvz_hybrid_pack:venom_shroom", 1, 2)
        mod.board.spawnPlant("builtin.pvz_hybrid_pack:frost_cannon", 1, 3)
        mod.board.spawnPlant("builtin.pvz_hybrid_pack:inferno_nut", 4, 2)
        mod.board.spawnZombie("builtin.pvz_hybrid_pack:toxic_zombie", 1)
        mod.board.spawnZombie("builtin.pvz_hybrid_pack:dark_knight", 2)
    end
    mod.audio.playSound("builtin.pvz_hybrid_pack:laser_zap")
    return "Hybrid Demo sahaya yerleştirildi: Lazer Bezelye, Zehir Mantarı, Kırağı Topu, Alevli Ceviz vs Zehirli Zombi & Karanlık Şövalye!"
end)

mod.console.registerCommand("spawn_knight", "Karanlık Şövalye zombi çağır: spawn_knight [satir 0-4]", function(args)
    local row = tonumber(args[1]) or 2
    local id = mod.board.spawnZombie("builtin.pvz_hybrid_pack:dark_knight", row)
    return id > 0 and ("Karanlık Şövalye çağrıldı (satır " .. row .. ")") or "Aktif bölüm yok."
end)

mod.console.registerCommand("spawn_toxic", "Zehirli Zombi çağır: spawn_toxic [satir 0-4]", function(args)
    local row = tonumber(args[1]) or 1
    local id = mod.board.spawnZombie("builtin.pvz_hybrid_pack:toxic_zombie", row)
    return id > 0 and ("Zehirli Zombi çağrıldı (satır " .. row .. ")") or "Aktif bölüm yok."
end)
