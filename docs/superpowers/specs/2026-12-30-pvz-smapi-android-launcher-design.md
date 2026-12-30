# PvZ-SMAPI (LawnLoader) — PvZ-Portable Android Mod Launcher & Modding API Tasarım Spesifikasyonu

**Tarih:** 2026-12-30  
**Temel Proje:** `wszqkzqk/PvZ-Portable` (C++20, SDL3, OpenGL ES 2.0, Android ARM64)  
**Hedef Cihaz:** Redmi Note 13 4G (Snapdragon 685, Adreno 610, `arm64-v8a`, Android 14/15 HyperOS; genel uyumluluk Android 7.0+ / API 24+)  
**İlham & Referans Model:** Stardew Valley SMAPI + Content Patcher + Generic Mod Config Menu (GMCM) + Prism Launcher Profil İzolasyonu

---

## 1. Vizyon ve Amaç

`PvZ-Portable` halihazırda modern C++20, SDL3, OpenGL ES 2.0 ve çapraz-platform TLV `.v4` kayıt yapısına sahip temiz bir *Plants vs. Zombies: GOTY* yeniden gerçekleştirimidir. Ancak mevcut Android sürümü yalnızca `main.pak` + `properties/` içe aktaran basit bir `ResourceImportActivity` ve oyunu tam ekran açan `PvZPortableActivity` içerir; hiçbir modlama altyapısı yoktur.

Bu projenin amacı, `PvZ-Portable` üzerine **Stardew Valley SMAPI seviyesinde**, **Android'de root gerektirmeyen**, **her şeyi modlayabilen** (görsel, ses, müzik, metin, istatistik, yeni bitkiler, yeni zombiler, yeni mermiler, yeni seviyeler, hibrit/füzyon mekanikleri, özel durum efektleri, özel HUD/UI çizimleri ve tam programlanabilir oyun mantığı) uçtan uca bir **Mod Motoru (LawnAPI / PvZ-SMAPI)** ve **Android Mod Launcher** inşa etmektir.

---

## 2. Mevcut Kod Tabanı Analizi ve Kritik Bulgular

`PvZ-Portable` kaynak kodu incelenerek modlama mimarisini doğrudan belirleyen 6 kritik teknik gerçek tespit edilmiştir:

| # | Dosya / Alt Sistem | Tespit Edilen Mevcut Davranış | Modlama İçin Anlamı & Tasarım Kararı |
|---|---|---|---|
| 1 | `src/SexyAppFramework/paklib/PakInterface.cpp` (`FOpen`, `AddPakFile`) | `FOpen` önce `mPakRecordMap` (`main.pak`) içinde arar, bulamazsa `Sexy::OpenResourceFile` ile diske bakar. `AddPakFile` ise `emplace()` kullandığı için yeni `.pak` eski kaydı ezmez. | Gevşek dosyalar veya ek `.pak` dosyaları `main.pak` içeriğini ezemiyor. **`ModVfsOverlay` katmanı** `PakInterface::FOpen` ve `Contains` önüne yerleştirilerek tüm oyun asset'leri tek noktadan öncelikli yamalanabilir. |
| 2 | `src/PvzpLib/Definition.cpp` (`DefinitionCompileAndLoad`, satır 1353) | Release derlemelerinde (`#ifndef PVZP_DEBUG`) `aRequireCompiledUpToDate = false` ayarlıdır; `cache64/` veya `compiled/` içindeki eski derlenmiş `.reanim`/`.xml` dosyası kaynak kontrol edilmeden doğrudan yüklenir. | Modlar bir `.reanim` veya partikül `.xml`'ini değiştirse bile Release APK bunu yok sayar. Çözüm: **Profil + Mod karması tabanlı önbellek dizini** (`cache64/<mod_hash>/`) ve VFS'de `IsModded(path)` ise `compiled/` atlanıp taze derleme. |
| 3 | `Plant.cpp` (`gPlantDefs`), `Zombie.cpp` (`gZombieDefs`), `Projectile.cpp` (`gProjectileDefinition`), `Reanimator.cpp` (`gLawnReanimationArray`), `PvzpParticle.cpp` (`gLawnParticleArray`), `ChallengeScreen.h` (`gChallengeDefs`) | Tümü sabit boyutlu `constinit const` dizilerdir. Ancak erişim çoğunlukla `GetPlantDefinition()`, `GetZombieDefinition()`, `GetProjectileDef()`, `GetChallengeDefinition()` fonksiyonları üzerinden yapılır; `gReanimatorDefArray` ve `gParticleDefArray` zaten dinamik `unique_ptr<T[]>` dizileridir. | Başlangıçta sabit tablolar **mutable `DynamicRegistry` yapılarına** kopyalanır; vanilya ID'leri (0..N) doğrudan düzenlenebilirken yeni içerikler `1000+` dinamik ID havuzuna (`namespace:id` → runtime ID) kaydedilir. |
| 4 | `src/Lawn/System/SaveGame.cpp` (`ReadChunkV4`, satır 2015) | `.v4` kayıt formatı TLV (Type-Length-Value) chunk'larından oluşur ve **`GetChunkSyncFn(theChunkType)` null dönerse `return true` ile bilinmeyen chunk'ları güvenle atlar.** | Mod verileri için `SAVE4_CHUNK_MOD_METADATA = 100` ve `SAVE4_CHUNK_MOD_DATA = 101` eklenebilir; format vanilya PvZ-Portable ile çökmeden uyumlu kalır. Ayrıca profiller arası tam `userdata/` izolasyonu uygulanır. |
| 5 | `src/SexyAppFramework/SexyAppBase.cpp` (satır 2804) & `android/.../PvZPortableActivity.java` | Android'de kaynak dizini `SDL_GetAndroidExternalStoragePath()` üzerinden alınır (`Android/data/<pkg>/files/`). `PvZPortableActivity` `SDLActivity` alt sınıfıdır ve `getLibraries()` ile `libmain.so` yükler. | `SDLActivity::getArguments()` override edilerek Launcher'dan C++ `main(argc, argv)` fonksiyonuna `-savedir`, `-modprofile`, `-modsdir`, `-safemode`, `-console` argümanları geçirilebilir. Oyun **`android:process=":game"`** izole sürecinde çalışır; mod/native çökmesinde Launcher ayakta kalır ve hatayı raporlar. |
| 6 | Android 10+ (API 29+) SELinux **W^X** Politikası | `targetSdk >= 29` (mevcut projede `targetSdk 37`) uygulamalarda yazılabilir kullanıcı klasöründen harici `.so` dosyasına `dlopen()` yapılması SELinux tarafından engellenir. | Android'de harici C++ `.so` modları çalıştırılamaz. SMAPI'nin C# IL kullanması gibi, biz **C++ motoruna gömülü 4 katmanlı güvenli çalıştırma modeli** (VFS Asset Pack + JSON Content Patcher + **Lua 5.4 / Sol2 Sandbox VM** + İleri Faz **WAMR WebAssembly**) kullanırız. |

---

## 3. Neler Ekleyebiliriz? — Kapsamlı Modlama Yetenek Matrisi

### 3.1. Dört Katmanlı Mod Çalıştırma Mimarisi

```mermaid
flowchart TB
    subgraph AndroidLauncher["Android Mod Launcher (Ana Süreç — Kotlin + Jetpack Compose)"]
        UI["Dashboard / Mod Yöneticisi / GMCM / Profil / Stüdyo"]
        CORE[":modcore (Saf JVM)\nManifest, SemVer, Bağımlılık, Çakışma, ZIP/SAF"]
        UI --> CORE
    end

    CORE -- "active_profile.json + SDL getArguments()" --> GAME

    subgraph GAME["PvZ-Portable :game Süreci (C++20 libmain.so — SDL3 + GLES2)"]
        VFS["Katman 1: ModVfsOverlay (PakInterface)\nPNG, OGG, WAV, MO3, REANIM, XML, TXT"]
        PATCH["Katman 2: Content Patcher (JSON)\nKoşullu yamalar, i18n, İstatistik & Füzyon tarifleri"]
        LUA["Katman 3: Lua 5.4 + Sol2 Sandbox VM\nEventBus, Custom Behavior, Mod-to-Mod API, Hot-Reload"]
        WASM["Katman 4 (İleri Faz): WAMR .wasm Runtime\nC/C++/Rust yüksek performanslı sandbox modlar"]
        REG["Dinamik Kayıt Defterleri (Registries)\nPlants, Zombies, Projectiles, StatusEffects, Levels, Reanims, Particles, Audio, Fusion"]
        HOOK["Minimal Upstream Kancaları\nLawnApp, Board, Plant, Zombie, Projectile, SeedChooser, Almanac, Store, SaveGame"]
        OVL["Oyun İçi Dokunmatik Mod Konsolu & HUD Overlay\nKomutlar, Canlı Loglar, GMCM, Performans"]

        VFS --> HOOK
        PATCH --> REG
        LUA --> REG
        WASM --> REG
        REG --> HOOK
        LUA <--> HOOK
        OVL <--> LUA
    end
```

### 3.2. Her Şeyi Modlayabilen Sistemler ("Profesyonel Modder İcatları")

1. **Sanal Dosya Sistemi (VFS Overlay) & Akıllı Asset Yamalama**
   - **Desteklenen kaynaklar:** Görseller (`.png`, `.jpg`, alfa maskesi dahil), ses efektleri (`.ogg`, `.wav`), müzikler (`.mo3`, `.ogg`, `.mp3`), reanimasyon iskeletleri (`.reanim`), partiküller (`particles/*.xml`), izler (`trail`), fontlar, `properties/LawnStrings.txt`, `properties/resources.xml`, `properties/default.xml`.
   - **Sıfır-bozulma:** Orijinal `main.pak` asla değiştirilmez; tüm değişiklikler çalışma zamanında katmanlı olarak bindirilir.
   - **Çoklu paket formatı:** Gevşek mod klasörü, sıkıştırılmış `.pvzmod` / `.zip` veya klasik `.pak` dosyaları doğrudan bağlanabilir.
   - **Görsel Bölge Yamalama (Texture Atlas Patching — Content Patcher Tarzı):** İki farklı mod aynı spritesheet veya arka plan üzerinde farklı koordinatları boyuyorsa (ör. biri evi, diğeri çimi değiştiriyorsa), bellek içi `Overlay`/`ReplaceRect` moduyla çakışmadan birleşebilir!

2. **Content Patcher (Deklaratif JSON Modları — Sıfır Kod)**
   - SMAPI Content Patcher'dan esinlenen `content.json` formatı:
     - **Dinamik Token & Koşullar (`When`):** `Stage` (`Day`, `Night`, `Pool`, `Fog`, `Roof`, `Boss`), `GameMode`, `Level`, `Wave`, `IsHugeWave`, `HasMod:<id>`, `Config.<key>`, `Language`.
     - **Hedefler:** `Data/Plants`, `Data/Zombies`, `Data/Projectiles`, `Data/Waves`, `Data/Store`, `Data/Fusions`, `Data/Strings`, `Assets/<path>`.
     - **Eylemler:** `Load` (dosya değiştir), `EditImage` (bölge yama / renk tonu), `EditData` (alan değiştir / yeni kayıt ekle), `EditStrings` (çok dilli `i18n/tr.json`, `i18n/en.json` çeviri paketleri!).

3. **Lua 5.4 + Sol2 Tam Programlanabilir Mod API'si (`LawnAPI`)**
   - **Neden Lua 5.4?** Pure C, ~250 KB, Android 14/15 W^X kurallarına %100 uyumlu (JIT gerektirmez), mikro-saniye çağrı maliyeti, tam sandbox (dosya erişimi yalnızca modun kendi veri klasörüyle sınırlı, `os.execute`/`io.popen` kapalı), hot-reload edilebilir.
   - **SMAPI Eşdeğeri Olay Sistemi (`Mod.Events`):**
     - **Öncelik & İptal:** Her olay `Priority` (`Highest` → `Lowest`) ile sıralanır; ön-olaylar (`*ing`, ör. `PlantFiring`, `ZombieDamaged`, `CanPlantAt`, `ZombiesWon`) değiştirilebilir veya `e:cancel()` ile iptal edilebilir.
     - **Tam Olay Kataloğu:**
       - `GameLoop`: `GameLaunched`, `UpdateTicked` (100Hz), `SecondTicked`, `SceneChanged`, `LevelInit`, `LevelStarted`, `LevelEnded`, `SaveLoading`, `SaveLoaded`, `SaveWriting`
       - `Board`: `SunSpawning`, `SunChanged`, `CoinSpawned`, `CoinCollected`, `WaveSpawning`, `WaveSpawned`, `LawnMowerTriggered`, `ZombiesWon`, `FogUpdated`
       - `Plant`: `CanPlantAt`, `PlantPlanted`, `PlantUpdated`, `PlantFiring`, `PlantDamaged`, `PlantDied`, `PlantShoveled`, `PlantClicked` (dokunmatik aktif yetenek!)
       - `Zombie`: `ZombieSpawning`, `ZombieSpawned`, `ZombieUpdated`, `ZombieDamaged`, `ZombieEating`, `ZombieStatusApplied`, `ZombieDied`
       - `Projectile`: `ProjectileSpawned`, `ProjectileUpdated`, `ProjectileHit`, `TorchwoodPass`
       - `UI & Input`: `SeedChooserOpened`, `SeedChosen`, `StoreOpened`, `StorePurchased`, `AlmanacOpened`, `TouchDown`, `TouchMove`, `TouchUp`, `KeyDown`, `BoardPostDraw`, `HudDraw`
   - **Modlar Arası API Köprüsü (`Mod.Registry.GetApi(modId)`):** Kütüphane modları kendi Lua API tablolarını paylaşabilir (ör. `FusionCore`, `WeatherLib`, `BossBarLib`).
   - **Hata İzolasyonu (Circuit Breaker):** Bir modun Lua callback'i hata fırlatırsa `pcall`/protected handler hatayı yakalar, oyun çökmez; kırmızı SMAPI loguna stack trace yazar ve ardışık 10 hata üreten sorunlu dinleyiciyi otomatik devre dışı bırakır.
   - **Canlı Hot-Reload:** Oyun içi konsoldan veya tek tuşla `reload_mods` çalıştırıldığında Lua script'leri ve `config.json` oyunu kapatmadan yenilenir.

4. **Dinamik İçerik Kayıt Defterleri (Yepyeni İçerik İcat Etme Motoru)**
   - **Özel Bitkiler (`SeedType >= 1000`):** Yeni tohum kartı, özel maliyet/soğuma/can/atış hızı, gece/su/çatı/yükseltme kuralları, **iki görsel modu:**
     1. Tam `.reanim` iskelet animasyonu, **VEYA**
     2. **Sprite-Sheet Animasyon Motoru (Yeni İcat!):** Modder karmaşık PopCap `.reanim` oluşturmak zorunda kalmadan tek bir PNG sprite-sheet (`idle`, `shoot`, `special` kareleri) vererek saniyeler içinde animasyonlu özel bitki/zombi ekleyebilir!
   - **Özel Zombiler (`ZombieType >= 1000`):** Özel can/kask/kalkan, hız, yürüyüş/yeme/ölüm sprite-sheet veya `.reanim`, özel AI (`onUpdate`, `onDamaged`, `onDie`), özel boss fazları ve dalga ağırlığı.
   - **Özel Mermiler (`ProjectileType >= 1000`):** Özel yörünge (düz, parabol, güdümlü/homing, bumerang, dalga, anlık lazer ışını), delme (`pierce`), sekme (`ricochet`), zincirleme (`chain`), alan patlaması (`splash`), özel durum efekti uygulama.
   - **Genel Durum Efektleri Motoru (`StatusEffectEngine`):** Zombi ve bitkilere uygulanabilen süreli, yığınlanabilir (stackable), renk tonlu ve partiküllü özel durumlar: Zehir (`poison`), Yanma (`burn`), Şok/Sersemletme (`stun`), Kanama (`bleed`), Küçülme (`shrink`), Zırh Kırma (`armor_break`), Hızlandırma (`haste`), Kalkan (`shield`) + modların kendi özel durumlarını tanımlayabilmesi.
   - **Bitki Füzyon / Hibrit Motoru (`FusionRegistry` — PvZ Fusion Tarzı):**
     - `CanPlantAt` ve `PlantPlanted` kancaları üzerine kurulu deklaratif tarif sistemi: `{ base: "PEASHOOTER", catalyst: "TORCHWOOD", result: "mymod:flame_peashooter", fx: "PARTICLE_FIREBALL" }`.
     - Sadece JSON dosyasıyla onlarca hibrit bitki tarifi ve çok aşamalı evrim ağacı yapılabilir!
   - **Özel Seviyeler & Mini-Oyunlar (`CustomLevelRegistry`):**
     - JSON/Lua ile özel arka plan, çim/havuz/çatı satır dizilimi, başlangıç güneşi, konveyör bant veya serbest seçim, dalga-dalga zombi senaryosu ve özel kazanma koşulu.
     - `ChallengeScreen` içine **"Mod Seviyeleri" (Custom Page)** sekmesi eklenir.
   - **Sayfalamalı UI Genişletmeleri:**
     - `SeedChooserScreen`: 49 vanilya bitkiden sonra `◀ / ▶` sayfalama ile sınırsız mod bitkisi seçimi.
     - `AlmanacDialog`: Mod bitkileri ve mod zombileri için ek sayfalar + otomatik istatistik/açıklama kartları.
     - `StoreScreen`: Modların eklediği ürünleri satan ek Crazy Dave mağaza sayfaları.
   - **Varlık Yan-Tablosu (`EntityModData`):** Her `PlantID`/`ZombieID`/`ProjectileID` için anahtar-değer mod verisi (`plant:setData("charge", 3)`); nesne silinince temizlenir ve `.v4` save chunk'ında otomatik serileştirilir.

5. **Generic Mod Config Menu (GMCM) — Çift Ortamlı Otomatik Ayar Arayüzü**
   - Modlar klasörlerinde `config_schema.json` (türler: `bool`, `int`, `float`, `enum`, `string`, `color`, `section`, min/max/step, yerelleştirilmiş başlık & açıklama) bulundurur.
   - **Android Launcher'da:** Jetpack Compose ile otomatik Material 3 ayar ekranı üretilir.
   - **Oyun İçinde:** Kayan Mod Overlay menüsünde anlık düzenleme + `OnConfigChanged` olayıyla anında uygulanma!

6. **Android'e Özel Oyun Kalitesi (QoL) — Yerleşik Opsiyonel Modlar Olarak**
   - Çekirdek motoru kirletmeden, tümü açılıp kapatılabilen **yerleşik (bundled) örnek modlar** olarak sunulur (aynı zamanda mod geliştiricilerine canlı referans olur!):
     1. **`builtin.widescreen` (Geniş Ekran / Kamera Ölçekleme):** Redmi Note 13 4G'nin 20:9 (2400×1080) ekranı için 4:3 (Letterbox), Tam Genişletilmiş Çim (16:9+ görünür alan genişletme) veya Akıllı Dolgu seçenekleri.
     2. **`builtin.speedcontrol` (Oyun Hızı & Dokunmatik Kısayollar):** `0.5x / 1x / 1.5x / 2x / 3x` tek dokunuşla hız değiştirme (`LawnApp::UpdateFrames` içine esnek hız çarpanı) + hızlı kürek/duraklatma.
     3. **`builtin.autocollect` (Akıllı Toplama):** Güneş ve altınları isteğe bağlı gecikmeyle otomatik toplama.
     4. **`builtin.hpbars` (Can Barları & DPS Sayacı):** `BoardPostDraw` + `HudDraw` kullanan canlı zombi/zırh/bitki HP barları ve dalga özeti.
     5. **`builtin.starter_fusion` (Örnek Hibrit/Özel Bitki Paketi):** Sprite-sheet + Füzyon + Lua API'yi sergileyen açık kaynaklı örnek mod (ör. *Laser Pea* + *Frost Wallnut*).

7. **İleri Faz (Faz 2): WAMR (WebAssembly) Mod Runtime + Masaüstü Native C ABI**
   - Aynı `PvzHostApiV1` C ABI arayüzü üzerinden, ağır hesaplama gerektiren C++/Rust modlarının `.wasm` olarak derlenip Android'de WAMR Fast Interpreter ile W^X uyumlu çalışabilmesi.

---

## 4. Android Mod Launcher Mimarisi

### 4.1. İki Süreçli (Dual-Process) Güvenlik ve Kararlılık Modeli

```
┌──────────────────────────────────────────────┐
│  Ana Süreç: io.github.wszqkzqk.pvzmodlauncher │
│  - LauncherActivity (Jetpack Compose M3)     │
│  - :modcore (Manifest, Resolver, Installer)  │
│  - CrashAnalyzer (son oturum çökme raporu)   │
└──────────────────────┬───────────────────────┘
                       │ Intent + ProfileId + Flags
                       ▼
┌──────────────────────────────────────────────┐
│  Oyun Süreci: android:process=":game"        │
│  - PvZPortableActivity (SDLActivity)         │
│  - getArguments() → -resdir -savedir         │
│    -modprofile -modsdir -safemode            │
│  - libmain.so (C++20 + LawnAPI + Lua 5.4)    │
│  - NativeOverlayView (kayan "MOD" butonu +   │
│    Android Compose/View Konsol & GMCM paneli)│
└──────────────────────────────────────────────┘
```

**Neden iki ayrı süreç?**
1. **Çökme Koruması (SMAPI Kurtarma):** Bir mod sonsuz döngüye girer, OOM tetikler veya native çökme yaşarsa `:game` süreci sonlanır, Launcher çökmez; `crash_last.json` + `smapi-latest.log` okunarak *"Son oturum `mymod.chaos` yüklenirken çöktü — Devre dışı bırakıp tekrar başlat?"* ekranı gösterilir.
2. **Temiz Yeniden Başlatma:** Profil değiştirdiğinde veya mod açıp kapattığında `libmain.so` içindeki tüm C++ global nesneleri ve GLES2 bağlamı sıfırdan tertemiz başlar; sızıntı riski sıfırdır.
3. **Oyun İçi Kayan Mod Menüsü (Android Native Overlay):** `PvZPortableActivity` içindeki SDL `mLayout` (`RelativeLayout`) üstüne şeffaf, sürüklenebilir küçük bir "MOD" butonu ve açılır yarı-saydam panel eklenir. JNI köprüsü (`PvzModBridge.java` ↔ `AndroidModBridge.cpp`) ile C++ `LawnAPI`'ye doğrudan bağlanır:
   - Renkli canlı SMAPI konsolu + dokunmatik komut girişi (`sun 9999`, `spawn ...`, `reload`, `speed 2`)
   - Anlık GMCM mod ayarları
   - Aktif mod listesi + per-mod tick süresi (ms) performans göstergesi!

### 4.2. Dizin Düzeni (SAF Uyumlu, Geniş Depolama İzni Gerektirmez)

Tüm veriler `Android/data/<applicationId>/files/` altında düzenli biçimde yaşar (kullanıcı ayrıca SAF ile her şeyi ZIP olarak dışa/içe aktarabilir):

```
files/
├── base/                         # Orijinal yasal oyun dosyaları (değiştirilmez!)
│   ├── main.pak
│   └── properties/
│       └── pvz-portable.xml      # Non-1.2.0.1073 sürümler için otomatik uyumluluk yaması
├── mods/                         # Kurulu mod havuzu (tüm profiller paylaşır)
│   ├── builtin.hpbars/
│   │   ├── manifest.json
│   │   ├── config_schema.json
│   │   └── main.lua
│   └── author.laserpea/
│       ├── manifest.json
│       ├── content.json
│       ├── main.lua
│       ├── i18n/tr.json
│       └── assets/images/laser_pea.png
├── profiles/
│   ├── default/                  # Varsayılan modlu profil
│   │   ├── profile.json          # Aktif modlar, yükleme sırası, oyun seçenekleri
│   │   ├── configs/<modId>.json  # Profile özel mod ayarları (GMCM)
│   │   ├── moddata/<modId>.json  # Modların kalıcı veri deposu
│   │   ├── userdata/             # Profile izole PvZ kayıtları (user*.dat, *.v4)
│   │   └── cache64/<mod_hash>/   # Mod karmasına göre derlenmiş reanim/particle önbelleği
│   └── vanilla/                  # Saf vanilya profili (sıfır mod, güvenli yedek)
└── logs/
    ├── smapi-latest.log
    ├── smapi-prev.log
    └── crash-last.json
```

### 4.3. Launcher Ekranları (Jetpack Compose Material 3)

1. **Ana Sayfa (Dashboard):** Aktif profil seçici, büyük **Oyna (Modlu)** butonu + hızlı **Vanilya** / **Güvenli Mod** seçenekleri, temel asset durumu (`main.pak` + sürüm algılama + tek tıkla uyumluluk yaması), aktif mod özeti, varsa son çökme uyarısı.
2. **Modlar:** SAF ile `.zip` / `.pvzmod` / klasör kurma (tekli veya toplu), arama/filtreleme, aç/kapa, sürükle-bırak yükleme sırası, bağımlılık & çakışma rozetleri, tek tıkla **Ayarlar (GMCM)** butonu, mod detay sayfası.
3. **Profiller & Kayıtlar:** Profil ekle/klonla/sil, kayıtları ZIP dışa/içe aktar, yerleşik **Kayıt Düzenleyici** (`user*.dat` altın/seviye/kilitler + `.v4` güneş/dalga inceleme).
4. **Konsol & Loglar:** Renkli SMAPI log görüntüleyici (`TRACE/DEBUG/INFO/WARN/ERROR` filtresi, mod filtresi, paylaş/kopyala).
5. **Keşfet & Mod Stüdyosu:**
   - Yerleşik başlangıç modları + opsiyonel GitHub JSON katalog beslemesinden SHA-256 doğrulamalı tek tıkla mod kurulumu ve güncelleme kontrolü.
   - **Hızlı Mod Oluşturucu (Studio Lite):** Kod yazmadan form ile bitki/zombi istatistik modu veya füzyon tarifi oluşturma + dahili Lua düzenleyici + `.pvzmod` dışa aktarma.

---

## 5. Mod Paket Formatı ve Sözleşmeleri

### 5.1. `manifest.json` Şeması
```json
{
  "SchemaVersion": 1,
  "UniqueID": "author.laserpea",
  "Name": "Laser Peashooter",
  "Author": "ModderName",
  "Version": "1.2.0",
  "MinimumApiVersion": "1.0.0",
  "Description": "Adds a piercing Laser Peashooter and Torchwood fusion recipe.",
  "EntryLua": "main.lua",
  "ContentFile": "content.json",
  "ConfigSchema": "config_schema.json",
  "Dependencies": [
    { "UniqueID": "builtin.fusioncore", "MinimumVersion": "1.0.0", "IsRequired": true }
  ],
  "Conflicts": [
    { "UniqueID": "other.oldlaserpea", "Reason": "Aynı bitki ID alanını kullanır" }
  ],
  "UpdateKeys": ["GitHub:author/pvz-laserpea"]
}
```

### 5.2. Örnek Lua Modu (`main.lua`)
```lua
local mod = ...
local cfg = mod.config -- config_schema.json + config.json'dan otomatik yüklenir

mod.events.on("GameLaunched", function()
    mod.log:info("Laser Peashooter v" .. mod.manifest.version .. " yüklendi!")
    mod.plants:register({
        id = "laser_pea",
        name = mod.i18n:get("plant.laser_pea.name"),
        description = mod.i18n:get("plant.laser_pea.desc"),
        cost = cfg.cost or 225,
        refreshTime = 750,
        health = 300,
        launchRate = 140,
        spriteSheet = {
            image = "assets/images/laser_pea_sheet.png",
            frameWidth = 80, frameHeight = 80,
            animations = {
                idle  = { frames = {0,1,2,3}, fps = 10, loop = true },
                shoot = { frames = {4,5,6},   fps = 14, loop = false }
            }
        }
    })
end)

mod.events.on("PlantFiring", function(e)
    if e.plant.customId ~= "author.laserpea:laser_pea" then return end
    e:cancel() -- standart bezelyeyi iptal et
    -- Satırdaki tüm zombileri delen lazer ışını!
    for _, z in ipairs(mod.board:getZombiesInRow(e.plant.row)) do
        if z.x >= e.plant.x then
            z:takeDamage(cfg.damage or 35, { bypassShield = true })
        end
    end
    mod.audio:playSound("author.laserpea:laser_zap")
end, { priority = "Normal" })
```

---

## 6. Performans ve Donanım Hedefleri (Redmi Note 13 4G)

- **Donanım:** Snapdragon 685 (8 çekirdek Kryo 265, ARM64), Adreno 610 GPU, 6/8 GB RAM, 2400×1080 ekran.
- **Bütçeler:**
  - `UpdateTicked` (100Hz): Toplam Lua yürütme bütçesi **< 1.5 ms/tick** (aktif dinleyici yoksa 0.00 ms; C++ tarafında abonesiz olaylar bitmask kontrolüyle tek CPU talimatında atlanır).
  - **Bellek:** `PVZP_LOW_MEMORY` açılmadan standart 40-80 MB `main.pak` + mod overlay'leri bellek dostu streaming ile okunur; 50+ mod yüklü olsa bile toplam RAM kullanımı **< 350 MB**.
  - **Çizim:** OpenGL ES 2.0 üzerinden mevcut `GLInterface` batch çizimi korunur; özel sprite-sheet'ler doku önbelleğinde (texture cache) tutulur ve oyun yeniden başladığında temizlenir.
  - **Güvenlik:** ZIP-Slip (path traversal `../`) koruması, max dosya boyutu limiti, Lua sandbox (CPU instruction hook watchdog: tek callback > 500.000 VM komutu aşarsa kesilir ve sonsuz döngü donması engellenir!).

---

## 7. Upstream Uyumluluk ve Lisans Politikası

- `PvZ-Portable` **LGPL-3.0-or-later** lisanslıdır; yeni mod motoru (`src/Modding/`) ve Android Launcher da uyumlu açık kaynak lisansı taşır.
- Upstream `src/Lawn/*` ve `src/SexyAppFramework/*` dosyalarına yalnızca ince, tek satırlık `MOD_HOOK_*` makroları/çağrıları eklenir (`PVZP_MODDING` CMake bayrağıyla tamamen kapatılabilir); böylece `wszqkzqk/PvZ-Portable` güncellemeleri minimum çakışmayla birleştirilebilir.
- Telifli PopCap/EA oyun asset'leri (`main.pak`, `properties/`) repoya veya APK içine **asla** gömülmez; kullanıcı kendi yasal kopyasını Launcher üzerinden içe aktarır.
