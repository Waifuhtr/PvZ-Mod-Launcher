# PvZ-SMAPI (LawnLoader) Mod Geliştirme Rehberi

`PvZ-Mod-Launcher`, *Plants vs. Zombies: Portable* üzerinde **Stardew Valley SMAPI** tarzında 4 katmanlı modlama desteği sunar. Android'de root veya harici `.so` yüklemesi gerekmez.

## 1. Mod Klasör Yapısı (`.pvzmod` / `.zip` veya klasör)

```
my_mod/
├── manifest.json          # Zorunlu mod kimliği, sürüm, bağımlılıklar
├── config_schema.json     # İsteğe bağlı GMCM otomatik ayar arayüzü
├── content.json           # İsteğe bağlı sıfır-kod Content Patcher yamaları
├── main.lua               # İsteğe bağlı Lua 5.4/5.5 oyun mantığı
├── i18n/
│   ├── en.json
│   └── tr.json
└── assets/                # main.pak üzerine binen VFS dosyaları
    ├── images/
    ├── sounds/
    ├── reanim/
    └── particles/
```

## 2. `manifest.json`
```json
{
  "SchemaVersion": 1,
  "UniqueID": "author.mymod",
  "Name": "My Awesome Mod",
  "Author": "Author",
  "Version": "1.0.0",
  "MinimumApiVersion": "1.0.0",
  "EntryLua": "main.lua",
  "ContentFile": "content.json",
  "ConfigSchema": "config_schema.json",
  "Dependencies": [
    { "UniqueID": "builtin.starter_fusion", "MinimumVersion": "1.0.0", "IsRequired": false }
  ],
  "Conflicts": []
}
```

## 3. Content Patcher (`content.json`)
Desteklenen `Action` türleri: `Load`, `EditImage` (`Overlay` / `Replace` / `Tint`), `EditData` (`Data/Plants`, `Data/Zombies`, `Data/Projectiles`, `Data/Fusions`, `Data/StatusEffects`), `EditStrings`.
Desteklenen `When` koşulları: `Stage` (`Day`, `Night`, `Pool`, `Fog`, `Roof`, `Boss`), `GameMode`, `Level`, `Wave`, `IsHugeWave`, `Language`, `HasMod:<id>`, `Config.<key>`.

## 4. Lua `LawnAPI` Özeti (`local mod = ...`)
- `mod.manifest`, `mod.log` (`trace/debug/info/warn/error`), `mod.config`, `mod.saveConfig()`, `mod.i18n.get(key, fallback)`, `mod.storage.load()/save(tbl)`
- `mod.events.on(eventName, fn, { priority = "Highest"|"High"|"Normal"|"Low"|"Lowest" })`
  - Olaylar: `GameLaunched`, `UpdateTicked`, `SecondTicked`, `LevelStarted`, `CanPlantAt`, `PlantPlanted`, `PlantFiring`, `PlantDied`, `ZombieSpawned`, `ZombieDamaged`, `ZombieDied`, `ZombiesWon`, `ProjectileHit`, `BoardPostDraw`, `HudDraw`, `ConfigChanged`, `ModsReloaded`.
- `mod.registry`: `registerPlant`, `registerZombie`, `registerFusion`, `resolveSeed`, `resolveZombie`, `exposeApi`, `getApi`, `isModLoaded`.
- `mod.board`: `getState`, `addSun`, `setSun`, `setSpeed`, `setViewportMode`, `displayAdvice`, `shake`, `collectAll`, `spawnPlant`, `spawnZombie`, `damageZombie`, `getPlants`, `getZombies`, `getZombiesInRow`.
- `mod.status`: `apply(entityKind, id, effectId, durationTicks, stacks)`, `remove`, `has` (`poison`, `burn`, `stun`, `bleed`, `armor_break`, `haste`, `frostbite` veya özel efektler).
- `mod.data`: `set(kind, id, field, value)`, `get(kind, id, field)` (`.v4` kayıtlarda otomatik saklanır!).
- `mod.draw`: `fillRect`, `rect`, `line`, `text`, `healthBar`.
- `mod.console`: `registerCommand(name, help, fn)`, `exec(cmd)`.

## 5. Faz 2 (WAMR WebAssembly & Masaüstü Native Eklentiler)
Kararlı C ABI başlığı `src/Modding/HostAbiV1.h` üzerinden hazırlanmıştır.
