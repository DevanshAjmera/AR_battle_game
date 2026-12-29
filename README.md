# AR BATTLE: LAN SURVIVAL

An immersive Android Augmented-Reality Battle Royale game built in **Kotlin** and inspired by **Free Fire** and **BGMI**. Supports **up to 4 players** fighting over the **same Wi-Fi network or mobile hotspot** with **zero internet required** — plus **Solo vs 3 Tactical AI Bots** practice mode.

Engineered specifically to run smoothly on budget Android Go phones like the **Redmi A2** (MediaTek Helio G36, IMG PowerVR GE8320, 2GB–3GB RAM, **no hardware gyroscope**, **no ARCore**) as well as newer ARCore-capable devices.

---

## Features

- **Always-On Live Camera AR Battle (Redmi A2 Ready)**
  - Rear camera stays **open continuously during gameplay** via CameraX (`640×480` preview + `320×240` keep-latest frame analyzer) with zero ARCore or gyroscope required.
  - **Real-Time On-Device Player Detection (`CameraTargetDetector.kt`)** running in ~2–3 ms/frame on Helio G36:
    - **Color Vest Match**: Each player picks a team color (`Ranger Green`, `Desert Tan / Yellow`, `Urban Cyan / Blue`, `Crimson Red`). Wear/hold that color — when that player steps into your camera, an **AR Lock Box** snaps onto them with their name, distance estimate, and **live HP bar**!
    - **Smart AR Fallback (Default)**: Even without matching shirts, detects moving human silhouettes / skin-tone targets inside your crosshair so you can shoot a friend who walks into your camera view!
  - **Instant Real-Player Damage Sync**: Pulling **FIRE** while locked onto a real player sends a validated `cam_shot` hit over LAN (`M4A1` / `MP5-K` / `AWM` / `G18`), deducting their **HP & Armor** in real time (with **headshot bonus** if you aim at the upper 32% of their lock box!), triggering floating damage numbers (`-22`, `HEADSHOT -40!`), red damage flash + vibration on the victim's phone, kill feed, and last-player-standing victory.
  - In **Live Camera PvP**, opaque arena walls/ground are hidden so your real friends standing in front of the camera are 100% unobstructed, while keeping your 3D weapon viewmodel, muzzle flash, tracers, and explosions visible.
- **4-Player LAN Multiplayer (Wi-Fi or Mobile Hotspot)**
  - Host-authoritative **20 Hz** UDP simulation (`port 47779`) + reliable TCP lobby/events (`port 47778`) + UDP auto-discovery beacon (`port 47777`).
  - Works on **Android Mobile Hotspot** (auto-broadcasts to `192.168.43.255` + subnet broadcast + direct IP fallback).
  - Up to 4 players per match, optional **Fill empty slots with AI Bots**, lobby arena selector, operator skin colors, ready badges, and quick tactical chat.
- **Articulated 3D Characters & 3 Tactical Arenas**
  - Procedural multi-part 3D operators with ballistic helmet, reflective visor, plate-carrier vest, chest pouches, backpack, shoulder pads, arms, legs, boots, and animated walk/crouch/aim/fall cycles.
  - **3 Arenas**: `URBAN COURTYARD`, `DESERT OUTPOST`, `CARGO DOCK` with deterministic AABB cover collision.
  - **Shrinking Safe Zone**: Electric cyan barrier wall with 4 escalating damage phases.
- **Weapons, Grenades & Loot**
  - **M4A1 Tactical** (30-rd AR, balanced mid-range)
  - **MP5-K SMG** (35-rd SMG, rapid close-quarters fire)
  - **AWM Sniper** (5-rd bolt-action, 84 dmg, 2.2× zoom full tactical scope)
  - **G18 Sidearm** (15-rd pistol, fast reload & movement)
  - **Frag Grenades** (parabolic bounce physics, fuse warning markers, radial blast & screen shake)
  - **Auto-Pickup Loot**: Medkits (`+40 HP`), Armor (`+50 SHD`), Extra Frags, Ammo packs.
- **Polished Free Fire / BGMI-Inspired HUD**
  - Responsive multi-touch **Virtual Joystick** (with sprint ring) + **3-finger claw mirror Fire button**.
  - **ADS / Scope**, **Reload**, **Crouch**, **Jump**, **Medkit**, and **Frag Grenade** controls.
  - Circular **Tactical Radar / Minimap** showing cover, safe zone, gunfire pings, and grenades.
  - Dynamic **Crosshair**, **Hitmarker X** (white body / gold headshot), **Projected Enemy Nameplates & HP Bars**, **Kill Feed**, **Scoreboard**, and **Last-Player-Standing Victory Podium**.
- **Offline Audio**: 12 bundled low-latency WAV sound effects via `SoundPool` (gunshots, reload, hitmarker, headshot ping, explosion, loot, kill confirm, victory fanfare, UI click).

---

## Build & Download APK via GitHub Actions

This repository includes a ready-to-run workflow at [`.github/workflows/build-apk.yml`](.github/workflows/build-apk.yml).

1. Create a new GitHub repository and push this entire folder to the `main` branch.
2. Open the **Actions** tab on GitHub — the **Build Android APK** workflow runs automatically (or click **Run workflow** manually).
3. When it finishes (about 2–3 minutes), click the completed run and scroll to **Artifacts**.
4. Download **`AR-Battle-LAN-Survival-APK`**, unzip it, and transfer `AR-Battle-LAN-Survival-debug.apk` to your Redmi A2 (or any Android 7.0+ phone).
5. Tap the APK on your phone, allow **"Install from unknown sources"** if prompted, and launch **AR BATTLE: LAN SURVIVAL**.

> Tagging a release (e.g., `git tag v1.0.0 && git push --tags`) also attaches the downloadable APK directly to a **GitHub Release**.

---

## How to Play 4-Player LAN Over Mobile Hotspot

1. **Phone 1 (Host)**: Turn ON **Mobile Hotspot** (no mobile data/internet needed!). Open the game → tap **HOST LAN MATCH**. Note the displayed IP (usually `192.168.43.1`).
2. **Phones 2–4 (Clients)**: Connect to Phone 1's Hotspot Wi-Fi. Open the game → tap **JOIN WI-FI / HOTSPOT**. Tap the discovered room — or type the Host IP and tap **CONNECT**.
3. Toggle **Ready!**, choose an arena (`URBAN COURTYARD` / `DESERT OUTPOST` / `CARGO DOCK`), optionally leave **Fill empty slots with AI bots** ON, and the Host taps **DEPLOY NOW**.

---

## Controls

| Action | Control |
|---|---|
| Move / Sprint | Bottom-left virtual joystick (push to outer edge for green sprint ring) |
| Aim / Look | Drag anywhere on right side of screen (or enable **Tilt Aim Assist** in Settings) |
| Fire | Bottom-right **FIRE** button OR top-left mirror **FIRE** button |
| Scope / ADS | **ADS** button (AWM enables full telescopic sniper scope!) |
| Switch Weapon | Bottom-center dock: `M4A1` / `MP5-K` / `AWM` / `G18` |
| Throw Grenade | **FRAG** button |
| Heal | **MED** button |
| Crouch / Jump / Reload | **CRCH** / **JMP** / **RLD** buttons |
| Scoreboard | Top-right **RANK** button |

---

## Redmi A2 Performance Notes

`PerformanceProfile.kt` automatically detects Android Go / low-RAM devices (`<= 3.4 GB RAM` or `Redmi A*` model) and applies the **Smooth (Redmi A2)** profile:
- CameraX preview resolution capped at `640×480`
- Particle pool capped at `45` active particles
- Dynamic contact shadows simplified for IMG PowerVR GE8320
- Zero per-frame heap allocations inside OpenGL ES `onDrawFrame()`
- Switch to **Tactical Arena (Max FPS)** in **SETTINGS** if you want pure 3D arena gameplay with zero camera overhead.

---

## Local Development (Android Studio)

- **Android Studio**: Ladybug (2024.2+) or newer
- **JDK**: 17
- **Compile SDK**: 35 | **Target SDK**: 34 | **Min SDK**: 24 (Android 7.0+)
- **OpenGL ES**: 2.0+

Open the project folder in Android Studio, let Gradle sync, and click **Run** or **Build → Build APK(s)**.

## License

MIT — see [LICENSE](LICENSE).
