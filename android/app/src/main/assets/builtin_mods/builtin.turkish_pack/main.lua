local mod = ...

mod.events.on("GameLaunched", function()
    mod.log.info("Tam Türkçe PvZ Yaması v1.0.0 yüklendi! (Ayarlar: Menü=" ..
        tostring(mod.config.translateMenusAndTips) .. ", Almanak=" ..
        tostring(mod.config.translateAlmanac) .. ", Dükkan/Zen=" ..
        tostring(mod.config.translateStoreAndZen) .. ")")
end)

mod.console.registerCommand("tr_info", "Türkçe yama durumunu gösterir", function()
    return "Tam Türkçe PvZ Yaması aktif! Menü=" .. tostring(mod.config.translateMenusAndTips ~= false) ..
        " | Almanak=" .. tostring(mod.config.translateAlmanac ~= false) ..
        " | Dükkan/Zen=" .. tostring(mod.config.translateStoreAndZen ~= false)
end)
