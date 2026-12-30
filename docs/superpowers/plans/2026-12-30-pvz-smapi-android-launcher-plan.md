# PvZ-SMAPI (LawnLoader) Android Mod Launcher — Uygulama Planı

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** `wszqkzqk/PvZ-Portable` üzerine Stardew Valley SMAPI seviyesinde 4 katmanlı bir C++20/Lua mod motoru (**LawnAPI**) ve Android'de root gerektirmeyen, izole oyun süreçli, profil/bağımlılık/çakışma/GMCM/canlı-konsol/Mod Stüdyo destekli modern bir **Android Mod Launcher** geliştirmek.

**Architecture:** İki ana katman:
1. **Native C++20 Mod Motoru (`PvZ-Portable/src/Modding/`):** `PakInterface` üzerine `ModVfsOverlay`, `Definition.cpp` önbellek izolasyonu, dinamik varlık kayıt defterleri (özel bitki/zombi/mermi/durum/füzyon/seviye + sprite-sheet motoru), öncelikli `EventBus`, sandbox'lı **Lua 5.4 + Sol2** VM, deklaratif **Content Patcher (JSON)**, `.v4` TLV mod kayıt chunk'ları ve Android JNI köprüsü (`AndroidModBridge`). Upstream dosyalara yalnızca `PVZP_MODDING` korumalı tek satırlık kancalar eklenir.
2. **Android Mod Launcher (`PvZ-Portable/android/`):** İki Gradle modülü — saf JVM test edilebilir `:modcore` (manifest, SemVer, Kahn bağımlılık çözümleyici, asset çakışma dedektörü, ZIP-Slip korumalı kurulum, GMCM şema ayrıştırıcı, `.v4`/`user*.dat` okuyucu) + `:app` (Jetpack Compose Material 3 Launcher UI + izole `android:process=":game"` sürecinde `PvZPortableActivity` + oyun içi kayan dokunmatik SMAPI konsolu/GMCM overlay).

**Tech Stack:**
- **Native:** C++20, CMake (>= 3.22), Ninja, SDL3, SDL3_mixer, OpenGL ES 2.0, `lua` (5.4.7), `sol2` (3.3.x), `nlohmann-json` (3.11+), `miniz` (veya mevcut `zlib` + `minizip-ng` ile `.pvzmod`/`.zip` VFS), GoogleTest (Linux headless C++ birim testleri).
- **Android:** JDK 21, Gradle 9.9.1, AGP 9.5.1, Kotlin 2.1+, Jetpack Compose (Material 3), Coroutines, `kotlinx-serialization-json`, `androidx.documentfile` (SAF), JUnit 5 / MockK (`:modcore` JVM testleri).
- **Hedef Cihaz:** Redmi Note 13 4G (`arm64-v8a`, Snapdragon 685, Adreno 610, Android 14/15 HyperOS; `minSdk 24`, `targetSdk 37`).

**Spec:** `docs/superpowers/specs/2026-12-30-pvz-smapi-android-launcher-design.md`

---

## Global Constraints

- **Paket / Kimlik:** Orijinal paket adı korunur (`io.github.wszqkzqk.pvzportable`, tek uygulama); ABI: `arm64-v8a`, `minSdk 24`, `targetSdk 37`. GitHub reposu: `Waifuhtr/PvZ-Mod-Launcher` (Public).
- **Dil Politikası:** Android Launcher UI, hata mesajları ve yerleşik mod açıklamaları Türkçe + İngilizce (`strings.xml` + `i18n/tr.json`, `i18n/en.json`); kod, tanımlayıcılar, API isimleri ve commit mesajları İngilizce.
- **Telif & Yasal Güvenlik:** `main.pak` ve `properties/` hiçbir zaman repoya veya APK'ya gömülmez; kullanıcı SAF ile kendi yasal GOTY kopyasını `files/base/` altına içe aktarır.
- **Android W^X Uyumluluğu:** Yazılabilir depolamadan `dlopen()` yapılmaz. Android'de tüm programlanabilir modlar sandbox'lı **Lua 5.4** (ve Faz 2'de **WAMR WebAssembly interpreter**) ile çalışır.
- **Upstream İzolasyonu:** Tüm yeni C++ mod kodu `src/Modding/` altında bulunur; `src/Lawn/*` ve `src/SexyAppFramework/*` değişiklikleri `#ifdef PVZP_MODDING` korumasında minimal kancalarla sınırlı kalır (`-DPVZ_MODDING=OFF` ile saf vanilya derlenebilir olmalıdır).
- **Performans Bütçesi (Snapdragon 685):** Dinleyicisi olmayan olaylar bitmask kontrolüyle `O(1)` atlanır; 100Hz `UpdateTicked` toplam Lua bütçesi < 1.5 ms; tek Lua callback watchdog limiti 500.000 VM komutu.
- **Kayıt Güvenliği:** Vanilya kayıtlar asla üzerine yazılmaz; her profil kendi `profiles/<id>/userdata/` ve `profiles/<id>/cache64/<mod_hash>/` klasörünü kullanır.
- **Güvenlik:** ZIP/SAF çıkarmada sıkı path-traversal (`../`) ve symlink doğrulaması; Lua sandbox'ta `os.execute`, `io.popen`, `package.loadlib` tamamen kapalıdır.

---

## Review Focus

1. **`Definition.cpp` Release Önbellek Gölgelemesi:** Release APK'da `aRequireCompiledUpToDate = false` olduğu için modlu `.reanim` veya `.xml` partikülleri `cache64/` veya `compiled/` yüzünden yok sayılabilir → VFS `IsModded(path)` ise `compiled/` atlanır ve önbellek `cache64/<mod_hash>/` altında izole edilir. **Test:** Task 2 `ModdedReanimBypassesCompiledCache`.
2. **`PakInterface` Öncelik Tersliği:** Mevcut `FOpen` önce `main.pak` sonra disk okur, `AddPakFile` ise `emplace` ile eski kaydı korur → `ModVfsOverlay` her zaman `main.pak`'tan önce ve mod yükleme sırasına göre en yüksek öncelikten sorgulanır. **Test:** Task 2 `OverlayOverridesMainPakByLoadOrder`.
3. **Hatalı / Sonsuz Döngülü Modun Oyunu Kilitlemesi:** Bir Lua modu `while true do end` veya `nil` dereference yaparsa oyun donmamalı/çökmemeli → Lua instruction-count watchdog + `sol::protected_function` + 10 ardışık hatada Circuit Breaker devre dışı bırakır ve konsolda kırmızı raporlar. **Test:** Task 6 `InfiniteLoopModIsAbortedByWatchdog` ve `FaultyModTripsCircuitBreaker`.
4. **Native Çökmede Launcher Kurtarma:** `:game` süreci SIGSEGV/OOM ile ölürse ana Launcher süreci ayakta kalmalı ve `crash-last.json` üzerinden sorunlu modu kapatma seçeneği sunmalı. **Test:** Task 11 `CrashAnalyzerIdentifiesCulpritMod`.
5. **`.v4` Save İleri/Geri Uyumluluğu:** Modlu `.v4` kayıtları `SAVE4_CHUNK_MOD_METADATA (100)` ve `SAVE4_CHUNK_MOD_DATA (101)` yazar; modsuz yüklemede `ReadChunkV4` bilinmeyen chunk'ları güvenle atlar; eksik özel bitki/zombi ID'si varsa crash yerine güvenli temizleme + uyarı yapılır. **Test:** Task 8 `ModSaveChunkRoundTripAndVanillaFallback`.
6. **ZIP-Slip ve Bozuk Mod Paketi Koruması:** Kötü niyetli `../../evil` içeren `.pvzmod` ZIP veya eksik/bozuk `manifest.json` kurulumu reddedilir, mevcut modlara zarar vermez. **Test:** Task 9 `ZipInstallerRejectsPathTraversal`.
7. **Dinamik Kayıt Defteri Sınır Taşmaları:** `SeedChooserScreen::mChosenSeeds[NUM_SEED_TYPES]` ve `Board::mZombieAllowed[100]` gibi sabit diziler özel ID (`1000+`) geldiğinde taşma yapmamalı → tüm erişimler `ModRegistry` yardımcıları ve sayfalamalı konteynerler üzerinden güvenli sınır kontrolüyle geçer. **Test:** Task 4 & Task 5 `CustomPlantAndZombieIdsDoNotOverflowBoardArrays`.

---

## Dosya Yapısı

```
PvZ-Portable/
├── CMakeLists.txt                       # PVZ_MODDING opsiyonu, src/Modding/*.cpp, lua/sol2/nlohmann-json/miniz
├── vcpkg.json                           # + lua, sol2, nlohmann-json, gtest (test için)
├── .github/workflows/ci.yml             # + test-mod-engine (Linux), test-modcore (JVM), build-android-launcher
├── src/
│   ├── Modding/
│   │   ├── ModTypes.h                   # SemVer, ModManifest, ModPriority, ModLoadState, ModError
│   │   ├── ModLogger.h / .cpp           # Renkli ring-buffer + dosya + Android logcat + JNI callback
│   │   ├── ModVfs.h / .cpp              # Çok katmanlı VFS Overlay (MemoryPatch > ModDir/Zip/Pak > Base)
│   │   ├── ImagePatcher.h / .cpp        # Texture overlay / ReplaceRect / Tint bellek içi PNG/RGBA yama
│   │   ├── ModResolver.h / .cpp         # Kahn topological sort, SemVer & çakışma çözümleyici
│   │   ├── ModEngine.h / .cpp           # Ana orkestratör, profil yükleme, komut satırı & yaşam döngüsü
│   │   ├── EventBus.h / .cpp            # Bitmask hızlı yol + öncelikli/iptal edilebilir olay veriyolu
│   │   ├── ModRegistry.h / .cpp         # Dinamik Plant/Zombie/Projectile/Reanim/Particle/Audio/Level/Fusion
│   │   ├── SpriteSheetAnim.h / .cpp     # PNG sprite-sheet tabanlı kolay özel bitki/zombi animasyon motoru
│   │   ├── StatusEffectEngine.h / .cpp  # Genel durum efektleri (poison, burn, stun, bleed, custom...)
│   │   ├── EntityModData.h / .cpp       # PlantID/ZombieID/ProjectileID → JSON/Variant yan-tablo
│   │   ├── ContentPatcher.h / .cpp      # Deklaratif content.json (When/Tokens/EditData/EditImage/i18n)
│   │   ├── LuaRuntime.h / .cpp          # Lua 5.4 + Sol2 sandbox, watchdog, circuit breaker, hot-reload
│   │   ├── LuaBindings_*.cpp            # Board, Plant, Zombie, Projectile, Audio, Draw, Config, Storage, API
│   │   ├── ModConsole.h / .cpp          # Komut kaydedici (sun, spawn, plant, speed, reload, list_mods...)
│   │   ├── ModSaveSerializer.h / .cpp   # SaveGame v4 chunk 100/101 serileştirici
│   │   ├── ModHooks.h                   # Upstream dosyalar için tek satırlık PVZP_MODDING makroları
│   │   └── AndroidModBridge.cpp         # JNI: Launcher/Overlay ↔ ModConsole / ModLogger / GMCM / Crash
│   └── tests/modding/                   # Linux headless GoogleTest paketi (UI/GL olmadan hızlı CI testi)
│       ├── test_vfs.cpp
│       ├── test_resolver.cpp
│       ├── test_registry.cpp
│       ├── test_lua_sandbox.cpp
│       ├── test_content_patcher.cpp
│       └── test_save_v4_mod.cpp
├── android/
│   ├── settings.gradle                  # include ':modcore', ':app'
│   ├── gradle/libs.versions.toml        # Merkezi Kotlin/Compose/JUnit sürüm kataloğu
│   ├── modcore/                         # Saf Kotlin/JVM modülü (Android bağımlılığı yok, milisaniyede test)
│   │   └── src/main/kotlin/io/github/wszqkzqk/pvzmodlauncher/core/
│   │       ├── model/                   # ModManifest, SemVer, Profile, ConfigSchema, ConflictReport, CrashReport
│   │       ├── resolver/                # DependencyResolver, ConflictDetector, ModProfileHash
│   │       ├── io/                      # SafeZipExtractor, ModInstaller, BaseAssetValidator, CompatXmlGenerator
│   │       ├── save/                    # V4SaveInspector, UserDatEditor, SaveBackupManager
│   │       ├── studio/                  # QuickModBuilder, ModPackager (.pvzmod oluşturma)
│   │       └── catalog/                 # ModCatalogClient (opsiyonel GitHub JSON feed + SHA-256 doğrulama)
│   └── app/
│       └── src/main/
│           ├── AndroidManifest.xml      # LauncherActivity (ana süreç) + PvZPortableActivity (process=":game")
│           ├── assets/builtin_mods/     # 5 yerleşik opsiyonel QoL & örnek mod (ZIP/klasör)
│           └── kotlin/io/github/wszqkzqk/pvzmodlauncher/
│               ├── LauncherApp.kt
│               ├── ui/
│               │   ├── LauncherActivity.kt
│               │   ├── theme/Theme.kt
│               │   ├── dashboard/DashboardScreen.kt
│               │   ├── mods/ModsScreen.kt, ModDetailScreen.kt
│               │   ├── config/GmcmConfigScreen.kt
│               │   ├── profiles/ProfilesScreen.kt, SaveEditorScreen.kt
│               │   ├── console/LogViewerScreen.kt
│               │   └── studio/CatalogAndStudioScreen.kt
│               └── game/
│                   ├── PvZPortableActivity.kt   # SDLActivity (:game süreci), getArguments(), Overlay host
│                   ├── PvzModBridge.kt          # JNI köprüsü (log akışı, komut gönder, GMCM, hız/FPS)
│                   └── InGameModOverlay.kt      # Kayan "MOD" butonu + yarı-saydam konsol & GMCM paneli
└── .agentweb/setup.sh                   # Yerel JDK 21 + Android SDK/NDK + CMake + Ninja + vcpkg kurulumu
```

---

## Uygulama Görevleri

### Task 1: Derleme İskeleti, CMake `PVZ_MODDING` ve CI Hattı

**Files:**
- Modify: `PvZ-Portable/CMakeLists.txt`, `PvZ-Portable/vcpkg.json`, `PvZ-Portable/.github/workflows/ci.yml`
- Create: `/data/workspace/Pvz/.agentweb/setup.sh`, `PvZ-Portable/src/Modding/ModHooks.h`, `PvZ-Portable/src/tests/modding/CMakeLists.txt`, `PvZ-Portable/src/tests/modding/test_smoke.cpp`
- Modify: `PvZ-Portable/android/settings.gradle`, `PvZ-Portable/android/build.gradle`
- Create: `PvZ-Portable/android/gradle/libs.versions.toml`, `PvZ-Portable/android/modcore/build.gradle.kts`, `PvZ-Portable/android/modcore/src/test/kotlin/io/github/wszqkzqk/pvzmodlauncher/core/SmokeTest.kt`

**Interfaces:**
- Produces: `-DPVZ_MODDING=ON/OFF` CMake seçeneği, `ctest` (C++ mod testleri), `./gradlew :modcore:test` ve CI `build-android-launcher` APK artefaktı.

- [ ] **Step 1:** `vcpkg.json` içine `lua`, `sol2`, `nlohmann-json` (ve test seçeneği için `gtest`) ekle; `CMakeLists.txt` içine `option(PVZ_MODDING "Enable PvZ-SMAPI modding engine" ON)` ve `option(PVZ_MODDING_TESTS "Build headless modding unit tests" OFF)` tanımla.
- [ ] **Step 2:** `src/Modding/ModHooks.h` içinde `PVZP_MODDING` açık/kapalı iken derlenen sıfır-maliyetli kanca makroları iskeletini oluştur.
- [ ] **Step 3:** `android/` projesine Kotlin + Compose eklentilerini, `libs.versions.toml` dosyasını ve saf JVM `:modcore` modülünü ekle (`SmokeTest` ile).
- [ ] **Step 4:** `.agentweb/setup.sh` idempotent kurulum betiğini yaz (JDK 21, Android commandline-tools, NDK, CMake, Ninja, vcpkg — yerel geliştirme için `$AGENTWEB_LOCAL` altına).
- [ ] **Step 5:** `.github/workflows/ci.yml` içine 3 doğrulama işi ekle: `test-mod-engine-linux`, `test-android-modcore`, `build-android-launcher` (ARM64 APK + debug/release).
- [ ] **Step 6:** Doğrula:
  - `cmake -G Ninja -B build-test -DPVZ_MODDING=ON -DPVZ_MODDING_TESTS=ON && cmake --build build-test --target pvz_mod_tests && ctest --test-dir build-test --output-on-failure`
  - `cmake -G Ninja -B build-vanilla -DPVZ_MODDING=OFF` (saf vanilya derlemenin kırılmadığını doğrula)
  - `cd android && ./gradlew :modcore:test`
- [ ] **Step 7:** Commit: `build: add PVZ_MODDING CMake option, :modcore module and CI jobs`.

---

### Task 2: Çok Katmanlı Mod VFS Overlay (`PakInterface`) ve Önbellek İzolasyonu (`Definition.cpp`)

**Files:**
- Create: `PvZ-Portable/src/Modding/ModVfs.h`, `PvZ-Portable/src/Modding/ModVfs.cpp`, `PvZ-Portable/src/Modding/ImagePatcher.h`, `PvZ-Portable/src/Modding/ImagePatcher.cpp`
- Modify: `PvZ-Portable/src/SexyAppFramework/paklib/PakInterface.h`, `PakInterface.cpp`, `PvZ-Portable/src/PvzpLib/Definition.cpp`
- Test: `PvZ-Portable/src/tests/modding/test_vfs.cpp`

**Interfaces:**
- Produces: `ModVfs::MountLayer(ModVfsLayer)`, `ModVfs::RegisterMemoryPatch(path, bytes)`, `ModVfs::Open(path)`, `ModVfs::IsModded(path)`, `ModVfs::ComputeProfileCacheHash()`, `ImagePatcher::ApplyOverlay(...)`.
- Consumes: `PakInterface::FOpen`, `PakInterface::Contains`, `DefinitionCompileAndLoad`.

- [ ] **Step 1:** `ModVfs` sınıfını yaz: 4 kaynak türünü destekleyen katman yığını (`MemoryBuffer`, `Directory`, `ZipArchive` [zlib/miniz ile `.pvzmod`/`.zip` doğrudan okuma, path-traversal korumalı], `PakArchive`). Büyük/küçük harf duyarsız (`CaseInsensitiveHash`) normalize yol indeksi.
- [ ] **Step 2:** `PakInterface::FOpen` ve `PakInterface::Contains` başına (yalnızca okuma modlarında) `ModVfs::TryOpen` kancasını ekle; böylece öncelik `MemoryPatch > Aktif Modlar (yükleme sırası) > Kullanıcı Overrides > main.pak > Gevşek Disk` olur. Ayrıca `AddPakFile` içinde `insert_or_assign` desteği opsiyonunu ekle.
- [ ] **Step 3:** `Definition.cpp` içindeki `DefinitionGetCompiledCacheFullPath` ve `DefinitionCompileAndLoad` fonksiyonlarını güncelle:
  - Profil önbellek dizinini `cache64/<mod_profile_hash>/` altına yönlendir.
  - `ModVfs::IsModded(theXMLFilePath)` true ise `main.pak` içindeki `compiled/` dosyasını atla ve modun `.reanim`/`.xml` kaynağından taze derleyip profil önbelleğine yaz.
- [ ] **Step 4:** `ImagePatcher` yaz: PNG/RGBA bellek tamponu üzerinde `ReplaceRect`, `Overlay` (alpha blend) ve `Tint` işlemlerini `libpng` ile gerçekleştirip sonucu `ModVfs::RegisterMemoryPatch` olarak bağlasın.
- [ ] **Step 5:** `test_vfs.cpp` birim testlerini yaz ve çalıştır:
  - `OverlayOverridesMainPakByLoadOrder` (yüksek öncelikli mod düşük öncelikli modu ve `main.pak`'ı ezer)
  - `ZipLayerReadsCaseInsensitiveAndBlocksTraversal`
  - `ModdedReanimBypassesCompiledCache`
  - `ImagePatcherBlendsTwoModsWithoutConflict`
- [ ] **Step 6:** Commit: `feat(modding): add layered ModVfs overlay, ImagePatcher and mod-isolated definition cache`.

---

### Task 3: Mod Çekirdeği (`ModEngine`), Manifest, Bağımlılık Çözümleyici ve SMAPI Loglayıcı

**Files:**
- Create: `PvZ-Portable/src/Modding/ModTypes.h`, `ModLogger.h/.cpp`, `ModResolver.h/.cpp`, `ModEngine.h/.cpp`
- Modify: `PvZ-Portable/src/LawnApp.cpp` (`HandleCmdLineParam`, `Init`, `LoadingThreadProc`, `Shutdown`)
- Test: `PvZ-Portable/src/tests/modding/test_resolver.cpp`

**Interfaces:**
- Produces: `ModEngine::Instance()`, `-modsdir`, `-modprofile`, `-safemode`, `-modconsole` argümanları, `ModLogger` ring-buffer + dosya (`logs/smapi-latest.log`), `ModResolver::Resolve(manifests)`.

- [ ] **Step 1:** `ModTypes.h`: `SemVer` ayrıştırıcı/karşılaştırıcı, `ModManifest` (`nlohmann::json` serileştirme), `DependencySpec`, `ConflictSpec`, `ModEntry`, `ModState` (`Loaded`, `Disabled`, `FailedDependency`, `Conflict`, `Crashed`).
- [ ] **Step 2:** `ModLogger`: thread-safe ring buffer (son 2000 satır), renkli seviyeler (`Trace`, `Debug`, `Info`, `Warn`, `Error`, `Alert`), `logs/smapi-latest.log` + `smapi-prev.log` rotasyonu, Android `__android_log_print` ve canlı UI dinleyici callback'i.
- [ ] **Step 3:** `ModResolver`: Kahn algoritmasıyla topolojik yükleme sıralaması, döngüsel bağımlılık tespiti, eksik zorunlu bağımlılık / düşük `MinimumVersion` / açık `Conflicts` raporlaması, kullanıcı özel yükleme sırası (`profile.json` `loadOrder`) koruması.
- [ ] **Step 4:** `ModEngine` yaşam döngüsü:
  - `LawnApp::HandleCmdLineParam` içinde `-modsdir`, `-modprofile`, `-safemode`, `-modconsole` yakalanır.
  - `SexyAppBase::Init` → `main.pak` yüklendikten hemen sonra `ModEngine::Bootstrap()` profili okur, bağımlılıkları çözer, VFS katmanlarını bağlar (`-safemode` ise tüm modlar atlanır).
  - `LawnApp::LoadingThreadProc` → `LawnStrings.txt` ve `pvz-portable.xml` sonrası mod `i18n` çevirileri ve Content Patcher uygulanır; tüm kaynak grupları yüklendikten sonra `GameLaunched` tetiklenir.
  - Çökme işaretçisi (`crash-guard.lock`): açılışta yazılır, düzgün `Shutdown`'da silinir; yüklenen son mod adı kaydedilerek çökme tespiti sağlanır.
- [ ] **Step 5:** `test_resolver.cpp` testleri: `TopologicalOrderRespectsDependencies`, `DetectsCircularDependency`, `RejectsIncompatibleSemVer`, `DetectsExplicitConflict`.
- [ ] **Step 6:** Commit: `feat(modding): implement ModEngine lifecycle, SemVer resolver and SMAPI logger`.

---

### Task 4: Dinamik İçerik Kayıt Defterleri, Sprite-Sheet Motoru, Durum Efektleri ve Füzyon Motoru

**Files:**
- Create: `PvZ-Portable/src/Modding/ModRegistry.h/.cpp`, `SpriteSheetAnim.h/.cpp`, `StatusEffectEngine.h/.cpp`, `EntityModData.h/.cpp`
- Modify: `PvZ-Portable/src/Lawn/Plant.h/.cpp`, `Zombie.h/.cpp`, `Projectile.h/.cpp`, `src/PvzpLib/Reanimator.h/.cpp`, `PvzpParticle.h/.cpp`, `src/Lawn/Widget/ChallengeScreen.h/.cpp`
- Test: `PvZ-Portable/src/tests/modding/test_registry.cpp`

**Interfaces:**
- Produces: `ModRegistry` (mutable vanilya tanımları + `1000+` dinamik `CustomPlantDef`, `CustomZombieDef`, `CustomProjectileDef`, `CustomLevelDef`, `FusionRecipe`, `CustomReanim`, `CustomParticle`, `CustomSound`), `SpriteSheetPlayer`, `StatusEffectEngine`, `EntityModDataStore`.

- [ ] **Step 1:** Vanilya sabit dizilerinin (`gPlantDefs`, `gZombieDefs`, `gProjectileDefinition`, `gZombieWaves`, `gZombieAllowedLevels`) `ModRegistry` içinde başlatmada kopyalanan mutable kopyalarını oluştur; `GetPlantDefinition()`, `GetZombieDefinition()`, `GetProjectileDef()` fonksiyonlarını önce `ModRegistry`'ye yönlendir (`1000+` özel ID'ler dahil).
- [ ] **Step 2:** `Reanimator.cpp` (`gReanimatorDefArray`) ve `PvzpParticle.cpp` (`gParticleDefArray`) dizilerini `std::vector` tabanlı genişletilebilir yapıya taşıyarak modların çalışma zamanında yeni `.reanim` ve partikül `.xml` kaydetmesini sağla; `SDLSoundManager` + `Music` içine `RegisterCustomSound(id, path)` ve `RegisterCustomMusic(id, path)` ekle.
- [ ] **Step 3:** `SpriteSheetAnim`: PNG tabanlı frame-grid animasyon oynatıcısı (`idle`, `shoot`, `eat`, `walk`, `special`, `die` klipleri, fps, loop, renk tonlama, ters çevirme). Özel bitki veya zombi `ReanimationType == REANIM_NONE` ve `spriteSheet` tanımlıysa otomatik olarak `Plant::Draw` / `Zombie::Draw` içinde bu oynatıcıyı çizer!
- [ ] **Step 4:** `StatusEffectEngine`: `ZombieID` ve `PlantID` başına süreli, yığınlanabilir (`stacks`, `duration`, `tickInterval`, `dps`, `speedMultiplier`, `damageTakenMultiplier`, `tintColor`, `particleId`) genel durum efekti sistemi.
- [ ] **Step 5:** `FusionRegistry`: `{ baseSeed, catalystSeed, resultSeed, costModifier, fxParticle, soundId }` tarifleri; `CanPlantAt` ve `AddPlant` içinde hedef karedeki bitkiyle eşleşen füzyon tarifini otomatik tespit edip hibrit bitkiye dönüştürür!
- [ ] **Step 6:** `EntityModData`: `PlantID` / `ZombieID` / `ProjectileID` → `nlohmann::json` yan-tablo; `Plant::Die()`, `Zombie::Die*()`, `Projectile::Die()` ve `Board::DisposeBoard()` içinde otomatik temizlenir.
- [ ] **Step 7:** `test_registry.cpp`: `VanillaPlantStatsCanBeOverridden`, `CustomIdsAllocateDeterministicallyFrom1000`, `FusionRecipeMatchesBaseAndCatalyst`, `StatusEffectStacksAndExpires`, `CustomPlantAndZombieIdsDoNotOverflowBoardArrays`.
- [ ] **Step 8:** Commit: `feat(modding): add dynamic registries, sprite-sheet engine, status effects and fusion system`.

---

### Task 5: Olay Veriyolu (`EventBus`) ve Upstream Oyun Motoru Kancaları + Sayfalamalı UI

**Files:**
- Create: `PvZ-Portable/src/Modding/EventBus.h`, `PvZ-Portable/src/Modding/EventBus.cpp`
- Modify: `PvZ-Portable/src/LawnApp.cpp`, `src/Lawn/Board.cpp`, `Plant.cpp`, `Zombie.cpp`, `Projectile.cpp`, `Coin.cpp`, `LawnMower.cpp`, `SeedPacket.cpp`, `Widget/SeedChooserScreen.h/.cpp`, `Widget/AlmanacDialog.h/.cpp`, `Widget/StoreScreen.h/.cpp`, `Widget/ChallengeScreen.h/.cpp`
- Test: `PvZ-Portable/src/tests/modding/test_eventbus.cpp`

**Interfaces:**
- Produces: Tüm SMAPI-benzeri olaylar (`EventType` enum + 64-bit `mSubscribedMask` hızlı kontrolü), esnek oyun hız çarpanı (`mGameSpeedMultiplier`), sayfalamalı SeedChooser / Almanac / Store / Custom Challenge sayfası.

- [ ] **Step 1:** `EventBus`: 64-bit abonelik bitmask'i (abone yoksa 0 allocate, 1 CPU branch), 5 öncelik seviyesi (`Highest..Lowest`), `cancelled` bayrağı ve değiştirilebilir event struct'ları (`PlantFiringEvent`, `ZombieDamagedEvent`, `CanPlantAtEvent`, `ProjectileHitEvent`, `HudDrawEvent` vb.).
- [ ] **Step 2:** Çekirdek kancaları yerleştir (tümü `#ifdef PVZP_MODDING` korumalı):
  - `LawnApp::UpdateFrames`: esnek `mGameSpeedMultiplier` (`0.25x..5.0x`) + `UpdateTicked` / `SecondTicked`.
  - `Board`: `InitLevel`, `StartLevel`, `UpdateGame`, `AddPlant`, `CanPlantAt`, `AddZombieInRow`, `SpawnZombieWave`, `AddSunMoney`, `ZombiesWon`, `MouseDown`, `Draw` (`BoardPostDraw`), `DrawUITop` (`HudDraw`).
  - `Plant`: `PlantInitialize`, `Update`, `Fire`, `Die`, `GetCost`, `GetRefreshTime`, `Draw` (özel sprite-sheet desteği).
  - `Zombie`: `ZombieInitialize`, `UpdatePlaying`, `TakeDamage`, `EatPlant`, `DieWithLoot`, `DieNoLoot`, `Draw` (özel sprite-sheet + status tint).
  - `Projectile`: `ProjectileInitialize`, `UpdateMotion`, `DoImpact`, `PeaAboutToHitTorchwood`, `Draw`.
  - `Coin`: `AddCoin`, `Collect`.
- [ ] **Step 3:** Sayfalamalı UI genişletmeleri:
  - `SeedChooserScreen`: `mChosenSeeds` vektörleştirilerek `49` vanilya + sınırsız özel bitki için `◀ / ▶` sayfa butonları ekle.
  - `AlmanacDialog`: Modlu bitkiler & zombiler için ek sayfa desteği.
  - `ChallengeScreen`: Özel mod seviyeleri/mini-oyunları için `CHALLENGE_PAGE_MODS` sekmesi.
  - `StoreScreen`: Mod mağaza ürünleri için dinamik ek sayfa.
- [ ] **Step 4:** `test_eventbus.cpp`: `PriorityOrderIsRespected`, `CancelStopsDefaultBehavior`, `UnsubscribedEventIsZeroCost`.
- [ ] **Step 5:** Commit: `feat(modding): wire EventBus hooks and paginated UI extensions for custom content`.

---

### Task 6: Lua 5.4 + Sol2 Sandbox VM, `LawnAPI`, Watchdog ve Hot-Reload

**Files:**
- Create: `PvZ-Portable/src/Modding/LuaRuntime.h/.cpp`, `LuaBindings_Board.cpp`, `LuaBindings_Entities.cpp`, `LuaBindings_Registry.cpp`, `LuaBindings_DrawAudio.cpp`, `ModConsole.h/.cpp`
- Test: `PvZ-Portable/src/tests/modding/test_lua_sandbox.cpp`

**Interfaces:**
- Produces: Her mod için izole `sol::environment`, `mod` nesnesi (`manifest`, `log`, `config`, `i18n`, `storage`, `events`, `board`, `plants`, `zombies`, `projectiles`, `effects`, `audio`, `draw`, `registry`, `console`), `ModConsole::Execute(cmd)`, `LuaRuntime::ReloadAll()`.

- [ ] **Step 1:** `LuaRuntime`: Lua 5.4 state kurulumu; güvenli standart kütüphaneler (`base`, `math`, `string`, `table`, `utf8`, `coroutine`); tehlikeli fonksiyonların (`dofile`, `loadfile`, `io`, `os.execute`, `os.remove`, `package.loadlib`, `debug`) kaldırılması.
- [ ] **Step 2:** Her mod için izole `sol::environment`, güvenli `require` (yalnızca modun kendi klasöründeki `.lua` dosyaları) ve **Instruction-Count Watchdog** (`lua_sethook(..., LUA_MASKCOUNT, 500000)` — sonsuz döngüde `luaL_error` ile temiz kesme) + **Circuit Breaker** (ardışık 10 hata → dinleyiciyi otomatik askıya al + kırmızı uyarı).
- [ ] **Step 3:** Tüm `LawnAPI` bağlamalarını yaz:
  - `Board`: `sun`, `wave`, `level`, `stage`, `getPlants()`, `getZombies()`, `getZombiesInRow(r)`, `addPlant()`, `addZombie()`, `spawnProjectile()`, `spawnCoin()`, `shake()`, `displayAdvice()`, `setSpeed()`
  - `Plant`/`Zombie`/`Projectile`: tüm güvenli özellik okuma/yazma + `getData`/`setData` + `applyStatus` + `takeDamage` + `kill`
  - `Registry`: `plants:register()`, `zombies:register()`, `projectiles:register()`, `fusions:register()`, `levels:register()`, `getApi(modId)` / `exposeApi(tbl)`
  - `Draw` (yalnızca `BoardPostDraw`/`HudDraw` içinde): `fillRect`, `drawRect`, `drawLine`, `drawText`, `drawImage`, `drawHealthBar`
  - `Audio`, `i18n`, `Config` (otomatik `config.json` okuma/kaydetme), `Storage` (mod başına `profiles/<p>/moddata/<id>.json`).
- [ ] **Step 4:** `ModConsole`: yerleşik komutlar (`help`, `list_mods`, `reload`, `sun <n>`, `spawn <zombie> <row>`, `plant <seed> <col> <row>`, `speed <x>`, `killall`, `win`, `godmode`, `perf`, `clear`) + modların `mod.console:registerCommand(name, help, fn)` ile kendi komutlarını eklemesi.
- [ ] **Step 5:** `ReloadAll()` canlı yenileme: eski mod aboneliklerini temizle, `config.json` + Lua script'lerini yeniden yükle, `GameLaunched` benzeri `ModReloaded` tetikle.
- [ ] **Step 6:** `test_lua_sandbox.cpp`: `SandboxBlocksOsExecuteAndFileEscape`, `InfiniteLoopModIsAbortedByWatchdog`, `FaultyModTripsCircuitBreaker`, `ModToModGetApiBridgeWorks`, `HotReloadUpdatesBehaviorCleanly`.
- [ ] **Step 7:** Commit: `feat(modding): add sandboxed Lua 5.4 runtime, LawnAPI bindings, watchdog and console`.

---

### Task 7: Content Patcher (Deklaratif JSON Yama & Çeviri Motoru)

**Files:**
- Create: `PvZ-Portable/src/Modding/ContentPatcher.h`, `PvZ-Portable/src/Modding/ContentPatcher.cpp`
- Test: `PvZ-Portable/src/tests/modding/test_content_patcher.cpp`

**Interfaces:**
- Produces: `ContentPatcher::LoadPack(mod)`, `ContentPatcher::EvaluateDynamicPatches(context)` (`When` koşulları değiştiğinde sahne/bölüm bazlı yeniden değerlendirme).

- [ ] **Step 1:** `content.json` ayrıştırıcısı ve şema doğrulayıcısı (`Format: "1.0"`, `Changes: [...]`).
- [ ] **Step 2:** Dinamik token ve `When` koşul motoru (`Stage`, `GameMode`, `Level`, `Wave`, `HasMod`, `Config.*`, `Language`, `{{Token}}` string enterpolasyonu).
- [ ] **Step 3:** 5 yama eylemini uygula:
  - `Load`: VFS hedef dosyasını değiştir.
  - `EditImage`: `ImagePatcher` ile bölge yaması / tint uygula.
  - `EditData`: `Data/Plants`, `Data/Zombies`, `Data/Projectiles`, `Data/Waves`, `Data/Fusions`, `Data/Levels`, `Data/Store` kayıtlarını güncelle veya yenisini ekle.
  - `EditStrings`: `LawnStrings` anahtarlarını ve `i18n/<lang>.json` çevirilerini uygula.
- [ ] **Step 4:** `test_content_patcher.cpp`: `ConditionalStagePatchAppliesOnlyAtNight`, `EditDataUpdatesPlantCostAndAddsFusion`, `I18nOverridesLawnStrings`.
- [ ] **Step 5:** Commit: `feat(modding): add declarative JSON Content Patcher with conditional tokens and i18n`.

---

### Task 8: `.v4` Kayıt Sistemi Genişletmesi ve Profil İzolasyonu

**Files:**
- Create: `PvZ-Portable/src/Modding/ModSaveSerializer.h`, `PvZ-Portable/src/Modding/ModSaveSerializer.cpp`
- Modify: `PvZ-Portable/src/Lawn/System/SaveGame.cpp`
- Test: `PvZ-Portable/src/tests/modding/test_save_v4_mod.cpp`

**Interfaces:**
- Produces: `SAVE4_CHUNK_MOD_METADATA = 100` (aktif modlar + `namespace:id → runtimeId` eşleme tablosu) ve `SAVE4_CHUNK_MOD_DATA = 101` (EntityModData + StatusEffects + global mod level state).

- [ ] **Step 1:** `SaveGame.cpp` içindeki `SaveChunkTypeV4` enum'una `SAVE4_CHUNK_MOD_METADATA = 100` ve `SAVE4_CHUNK_MOD_DATA = 101` ekle; `LawnSaveGame` sonuna bu iki chunk'ı yaz, `GetChunkSyncFn` içine okuyucuları bağla.
- [ ] **Step 2:** ID Remapping güvenliği: Kayıt yüklenirken başka yükleme sırasında oluşturulmuş özel bitki/zombi ID'leri (`1000+`) `SAVE4_CHUNK_MOD_METADATA` içindeki `namespace:id` tablosundan güncel runtime ID'ye eşlenir; ilgili mod kaldırılmışsa o varlık çökme yaratmadan güvenle atlanır ve kullanıcıya SMAPI uyarısı basılır.
- [ ] **Step 3:** `test_save_v4_mod.cpp`: `ModSaveChunkRoundTripAndVanillaFallback`, `RemapsCustomIdsAcrossLoadOrderChanges`, `MissingModEntityIsSkippedSafely`.
- [ ] **Step 4:** Commit: `feat(modding): extend v4 TLV save format with backwards-compatible mod metadata and data chunks`.

---

### Task 9: Android `:modcore` (Saf JVM Mod Yönetimi, SAF Kurulum, Çakışma ve Kayıt Motoru)

**Files:**
- Create: `PvZ-Portable/android/modcore/src/main/kotlin/io/github/wszqkzqk/pvzmodlauncher/core/...`
  - `model/Models.kt` (`SemVer`, `ModManifest`, `Profile`, `ConfigSchema`, `ConflictReport`, `CrashReport`)
  - `resolver/DependencyResolver.kt`, `ConflictDetector.kt`, `ProfileHash.kt`
  - `io/SafeZipExtractor.kt`, `ModInstaller.kt`, `BaseAssetValidator.kt`, `CompatXmlGenerator.kt`
  - `save/V4SaveInspector.kt`, `UserDatCodec.kt`
  - `studio/QuickModBuilder.kt`
  - `catalog/ModCatalogClient.kt`
- Test: `android/modcore/src/test/kotlin/.../*Test.kt`

**Interfaces:**
- Produces: Tüm Android UI ve oyun başlatıcı tarafından kullanılan saf Kotlin iş mantığı; C++ `ModResolver` ve `CompatXmlGenerator` (`scripts/make-compat-overrides.py` port'u) ile birebir uyumlu kurallar.

- [ ] **Step 1:** `Models.kt` + `SemVer` + `DependencyResolver` (Kahn topolojik sıralama, eksik bağımlılık, sürüm ve çakışma tespiti).
- [ ] **Step 2:** `ConflictDetector`: aktif modların `assets/` ve `content.json` hedeflerini tarayıp çakışan dosya/bitki/zombi anahtarlarını ve kazanan modu (load order'a göre) raporlar.
- [ ] **Step 3:** `SafeZipExtractor` & `ModInstaller`: ZIP-Slip (`../`) ve aşırı boyut koruması, tek sarmalayıcı klasör soyma (`MyMod-1.0/manifest.json` → `manifest.json`), çoklu mod içeren toplu ZIP paketlerini otomatik ayırma.
- [ ] **Step 4:** `BaseAssetValidator` + `CompatXmlGenerator`: `main.pak` doğrulama, Steam 1.2.0.1096 / çok dilli GOTY algılama ve `scripts/make-compat-overrides.py` mantığının saf Kotlin uyarlamasıyla otomatik `properties/pvz-portable.xml` üretimi.
- [ ] **Step 5:** `V4SaveInspector` & `UserDatCodec`: `.v4` kayıt özetini (dalga, güneş, bitki/zombi sayısı, mod listesi) okuma ve `user*.dat` altın/seviye/kilit düzenleme.
- [ ] **Step 6:** `QuickModBuilder`: Kullanıcının Studio Lite formunda düzenlediği bitki/zombi istatistikleri, füzyon tarifleri ve Lua kodundan geçerli `manifest.json` + `content.json` + `main.lua` üretip kurulu mod veya `.pvzmod` ZIP oluşturma.
- [ ] **Step 7:** `cd android && ./gradlew :modcore:test` — tüm testler (`ZipInstallerRejectsPathTraversal`, `ResolverOrdersDependencies`, `ConflictDetectorFindsAssetOverlap`, `CompatXmlGeneratedForSteamGoty`, `QuickModBuilderProducesValidZip`) yeşil!
- [ ] **Step 8:** Commit: `feat(android-core): implement :modcore resolver, conflict detector, safe installer and save tools`.

---

### Task 10: Android Jetpack Compose (Material 3) Mod Launcher Arayüzü

**Files:**
- Modify: `PvZ-Portable/android/app/build.gradle`, `AndroidManifest.xml`, `res/values/strings.xml`, `res/values-tr/strings.xml`
- Create: `PvZ-Portable/android/app/src/main/kotlin/io/github/wszqkzqk/pvzmodlauncher/...`
  - `LauncherApp.kt`, `ui/LauncherActivity.kt`, `ui/theme/Theme.kt`
  - `ui/dashboard/DashboardScreen.kt`
  - `ui/mods/ModsScreen.kt`, `ui/mods/ModDetailScreen.kt`
  - `ui/config/GmcmConfigScreen.kt`
  - `ui/profiles/ProfilesScreen.kt`, `ui/profiles/SaveEditorScreen.kt`
  - `ui/console/LogViewerScreen.kt`
  - `ui/studio/CatalogAndStudioScreen.kt`

**Interfaces:**
- Produces: Eski `ResourceImportActivity`'nin tüm SAF işlevlerini kapsayan tam özellikli Material 3 Launcher UI (Türkçe + İngilizce), alt gezinme çubuğu (5 sekme: Ana Sayfa, Modlar, Profiller, Stüdyo, Konsol).

- [ ] **Step 1:** `LauncherActivity` (Material 3 Dynamic Color, EdgeToEdge, alt gezinme çubuğu) + `DashboardScreen`: aktif profil kartı, temel oyun dosyası (`main.pak` + `properties/`) SAF içe aktarma sihirbazı, **Modlu Başlat** / **Vanilya Başlat** / **Güvenli Mod** butonları, son çökme kurtarma banner'ı.
- [ ] **Step 2:** `ModsScreen` + `ModDetailScreen`: SAF `.zip`/`.pvzmod`/klasör ekleme, arama, aç/kapa switch, yukarı/aşağı & sürükle-bırak yükleme sırası, bağımlılık & çakışma rozetleri, mod silme/paylaşma.
- [ ] **Step 3:** `GmcmConfigScreen`: `config_schema.json` + profil `configs/<modId>.json` dosyalarından otomatik üretilen dinamik Compose formu (`Switch`, `Slider`, `Dropdown`, `OutlinedTextField`, `ColorPicker`, "Varsayılana Sıfırla").
- [ ] **Step 4:** `ProfilesScreen` + `SaveEditorScreen`: Profil oluştur/klonla/sil, SAF kayıt yedekle/içe aktar, `UserDatCodec` ile profil altın/seviye/mini-oyun kilidi hızlı düzenleyici ve `.v4` kayıt inceleyici.
- [ ] **Step 5:** `LogViewerScreen`: `smapi-latest.log` renkli akış, seviye & mod filtresi, tek dokunuşla kopyala/paylaş.
- [ ] **Step 6:** `CatalogAndStudioScreen`: Yerleşik 5 modun tek tıkla kurulumu, opsiyonel GitHub katalog beslemesi (SHA-256 doğrulamalı) ve **Studio Lite** (bitki/zombi istatistik editörü + füzyon tarifi oluşturucu + monospace Lua editörü + `.pvzmod` dışa aktarma).
- [ ] **Step 7:** `cd android && ./gradlew :app:compileDebugKotlin :app:lintDebug` (derleme ve lint temiz).
- [ ] **Step 8:** Commit: `feat(android-ui): build Material 3 Jetpack Compose PvZ-SMAPI Mod Launcher`.

---

### Task 11: İzole `:game` Süreci, JNI Köprüsü, Oyun İçi Dokunmatik Mod Overlay & Çökme Kurtarma

**Files:**
- Create: `PvZ-Portable/src/Modding/AndroidModBridge.cpp`
- Create: `PvZ-Portable/android/app/src/main/kotlin/io/github/wszqkzqk/pvzmodlauncher/game/PvZPortableActivity.kt`, `PvzModBridge.kt`, `InGameModOverlay.kt`, `CrashAnalyzer.kt`
- Modify: `PvZ-Portable/android/app/src/main/AndroidManifest.xml` (`PvZPortableActivity` → `android:process=":game"`)

**Interfaces:**
- Produces: Launcher → `:game` Intent protokolü, `SDLActivity.getArguments()` bağlaması, JNI çift yönlü köprü (`nativeExecCommand`, `nativeGetModStats`, `nativeReloadMods`, `nativeApplyConfigChange`, C++ → Java `onLogMessage`), oyun içi kayan dokunmatik SMAPI konsol/GMCM overlay ve `CrashAnalyzer`.

- [ ] **Step 1:** `AndroidManifest.xml`: `PvZPortableActivity`'yi `android:process=":game"` olarak izole et; Launcher'dan `EXTRA_PROFILE_ID`, `EXTRA_SAFE_MODE`, `EXTRA_SHOW_OVERLAY`, `EXTRA_VANILLA` intent parametrelerini al.
- [ ] **Step 2:** `PvZPortableActivity.kt`: `getArguments()` override ederek C++ `main()` fonksiyonuna `-resdir <files/base>`, `-savedir <files/profiles/<id>>`, `-modsdir <files/mods>`, `-modprofile <id>`, opsiyonel `-safemode` geçir.
- [ ] **Step 3:** `AndroidModBridge.cpp` + `PvzModBridge.kt`: JNI üzerinden thread-safe komut yürütme (`ModConsole::Execute`), canlı log akışı, anlık FPS/RAM/Mod-Tick-ms telemetrisi ve GMCM config güncelleme tetiklemesi.
- [ ] **Step 4:** `InGameModOverlay.kt`: SDL `mLayout` üzerine konumlandırılan, yarı-saydam, sürüklenebilir küçük **"MOD"** yuvarlak butonu; dokununca açılan yarı-ekran panel (Sekme 1: Canlı renkli SMAPI Konsolu + hızlı komut çipleri `Sun +1000`, `Reload`, `2x Hız`, `Kill All` + klavye komut kutusu; Sekme 2: Oyun içi GMCM ayarları; Sekme 3: Mod Performans & Hata İzleyici).
- [ ] **Step 5:** `CrashAnalyzer.kt`: Oyun açılırken `crash-guard.lock` bırakılır; `:game` süreci anormal biterse veya C++ sinyal yakalayıcısı `crash-last.json` yazarsa Launcher dönüşte sorunlu modu tespit edip "Devre Dışı Bırak ve Yeniden Başlat" diyaloğu gösterir. Test: `CrashAnalyzerIdentifiesCulpritMod`.
- [ ] **Step 6:** `cd android && ./gradlew :modcore:test :app:assembleDebug` → imzalı debug APK üretimi başarılı.
- [ ] **Step 7:** Commit: `feat(android-game): isolate :game process, add JNI bridge, in-game mod overlay and crash recovery`.

---

### Task 12: 5 Yerleşik Opsiyonel QoL & Vitrin Modu (Mod API Doğrulaması)

**Files:**
- Create: `PvZ-Portable/android/app/src/main/assets/builtin_mods/`
  - `builtin.widescreen/` (`manifest.json`, `config_schema.json`, `main.lua`)
  - `builtin.speedcontrol/` (`manifest.json`, `config_schema.json`, `main.lua`)
  - `builtin.autocollect/` (`manifest.json`, `config_schema.json`, `main.lua`)
  - `builtin.hpbars/` (`manifest.json`, `config_schema.json`, `main.lua`)
  - `builtin.starter_fusion/` (`manifest.json`, `content.json`, `config_schema.json`, `main.lua`, `i18n/tr.json`, `i18n/en.json`, `assets/images/*.png`)

**Interfaces:**
- Produces: İlk açılışta `files/mods/` içine kopyalanan, her biri bağımsız açılıp kapatılabilen ve tüm mod katmanlarını (VFS, Content Patcher, Lua Events, HUD/Board Draw, Custom Plant + Sprite-Sheet, Fusion, GMCM, i18n) uçtan uca kanıtlayan 5 örnek mod.

- [ ] **Step 1:** `builtin.widescreen`: Redmi Note 13 4G (20:9) için 4:3 / 16:9 / 20:9 viewport ölçekleme ve kamera ayarı (GMCM'den seçilebilir).
- [ ] **Step 2:** `builtin.speedcontrol`: Oyun içi hız çarpanı (`0.5x`, `1x`, `1.5x`, `2x`, `3x`) + konsol/HUD düğmesi.
- [ ] **Step 3:** `builtin.autocollect`: Güneş ve altınları yapılandırılabilir gecikmeyle (varsayılan 0.8 sn) otomatik toplama.
- [ ] **Step 4:** `builtin.hpbars`: `BoardPostDraw` ile zombi vücut/kask/kalkan can barları ve bitki can barları + `HudDraw` dalga/DPS özeti.
- [ ] **Step 5:** `builtin.starter_fusion`: Özel sprite-sheet'li **Laser Peashooter** (`author/builtin:laser_pea`) + **Torchwood + Peashooter → Flame Pea** füzyon tarifi + Türkçe/İngilizce `i18n` + GMCM hasar/maliyet ayarı.
- [ ] **Step 6:** Tüm 5 modun `manifest.json` + `content.json` + Lua sözdizimini Linux headless test koşucusu ve `:modcore` ile doğrula.
- [ ] **Step 7:** Commit: `feat(mods): bundle 5 built-in optional QoL and showcase mods`.

---

### Task 13: Redmi Note 13 4G Uçtan Uca Doğrulama, Release APK ve Faz 2 (WAMR) Hazırlığı

**Files:**
- Create: `PvZ-Portable/docs/MODDING_GUIDE.md` (Mod geliştirici el kitabı: manifest, Content Patcher, Lua API referansı, sprite-sheet rehberi, Android test akışı)
- Create: `PvZ-Portable/src/Modding/HostAbiV1.h` (Faz 2 WAMR `.wasm` ve masaüstü native C++ eklentileri için kararlı C ABI başlığı)

**Interfaces:**
- Produces: Yayınlanabilir imzalı `arm64-v8a` APK, geliştirici dokümantasyonu ve Faz 2 WAMR entegrasyon kapısı.

- [ ] **Step 1:** CI üzerinden `pvz-mod-launcher-arm64-v8a.apk` derlemesini üret (LTO etkin, Release).
- [ ] **Step 2:** Redmi Note 13 4G üzerinde tam doğrulama kontrol listesi:
  - Yasal `main.pak` + `properties/` SAF içe aktarma → Steam/non-EN uyumluluk yaması kontrolü
  - Vanilya profilde 60 FPS açılış & kayıt doğrulaması
  - 5 yerleşik modun hepsi açıkken 1-1 ve yoğun dalgada FPS, RAM (< 350 MB), mod tick (< 1.5 ms) ölçümü
  - Oyun içi kayan "MOD" butonundan konsol komutu (`sun 5000`, `spawn zombie_gargantuar 2`, `reload`) ve canlı GMCM ayarı testi
  - Kasıtlı sonsuz döngülü test moduyla watchdog & circuit breaker kurtarma doğrulaması
  - Modlu `.v4` kayıt alıp oyunu kapatıp yeniden açma (özel bitki & mod verisinin eksiksiz geri gelmesi)
  - Studio Lite ile telefonda sıfırdan yeni bir istatistik modu oluşturup etkinleştirme ve oyunda görme
- [ ] **Step 3:** `HostAbiV1.h` kararlı C ABI sözleşmesini ve `docs/MODDING_GUIDE.md` modder rehberini yaz.
- [ ] **Step 4:** Commit: `docs: add modding guide and HostAbiV1 header for Phase 2 WAMR support`.
