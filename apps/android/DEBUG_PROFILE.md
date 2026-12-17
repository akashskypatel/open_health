# Debug profile — run the app on the emulator with sample ring data

A step-by-step runbook for the **`liteDebug`** build: the `lite` flavor (carries the
x86_64 native slice the emulator needs) compiled **debuggable**, packaged with a **seed
database** so the app renders a full sleep report **without a ring, a BLE pairing, or a
physical device**. Everything here is local-only — the seed and the debug native libs are
gitignored (`.gitignore`: `*.db`, `**/jniLibs/`), so nothing sensitive can be committed by
accident.

The general build (flavors, tests, the `full` flavor, toolchain notes) lives in
[`README.md`](README.md). This document is only the emulator + sample-data loop.

---

## How it works (read once, then skip to the steps)

Three existing mechanisms make this possible — no app code changes are required:

1. **Seed fallback.** `store/Storage.kt` → `DB.readPath()` returns the synced DB in
   `filesDir` when one exists, and otherwise falls back to a bundled **`assets/oura.db`**
   seed (copied once to cache). `core/Core.base()` reads exactly that seed-aware path, so
   the summary engine builds from the seed.
2. **BLE stays inert.** `ble/SyncEngine.kt` bails out immediately when no ring auth key is
   stored (`RingKeyStore.load(context) ?: return null`). With no key — guaranteed on a
   fresh install — sync never runs and **never creates a writable DB to shadow the seed**.
3. **Source-set overrides.** `app/src/liteDebug/` is the flavor+buildType source set. Its
   `assets/oura.db` is packaged into the debug APK, and its `jniLibs/<abi>/liboura_core.so`
   **overrides** `src/main/jniLibs/` for this variant only. Release builds are untouched.

Result: a fresh `liteDebug` install reads the seed, renders the full UI, and needs no ring.

---

## 0. Prerequisites & paths

| | |
| --- | --- |
| Android SDK | platform 36 + build-tools 36 + an NDK (29.x used here) |
| Emulator system image | an **x86_64** image (the AVD below is API 36 / Android 16) |
| JDK | **21** — Android Studio's JBR. The default `java` (25) breaks AGP. |
| Rust | `rustup target add aarch64-linux-android x86_64-linux-android` |
| adb / emulator | from the SDK `platform-tools` and `emulator` dirs |

Set these once (PowerShell) — every command below assumes them:

```powershell
$SDK = 'C:\Users\<you>\AppData\Local\Android\Sdk'          # your SDK root
$NDK = "$SDK\ndk\29.0.14206865"                            # newest installed NDK
$JBR = 'C:\Program Files\Android\Android Studio\jbr'       # JDK 21
$REPO = 'D:\Projects\oura\open_health'                     # repo root
$ADB = "$SDK\platform-tools\adb.exe"
$EMU = "$SDK\emulator\emulator.exe"
$APK = "$REPO\apps\android\app\build\outputs\apk\lite\debug\app-lite-debug.apk"
```

> **Always target the emulator explicitly** (`-s emulator-5554`). A physical device (e.g.
> a Pixel) is often attached too, and a bare `adb install` would hit whichever comes first.

---

## 1. Place the sample data (the seed)

The seed is any valid `oura.db` — the app's own SQLite schema with a few nights of ring
events. The usual source is a database export (desktop `oura` CLI, or the in-app export).

```powershell
$SEED_DIR = "$REPO\apps\android\app\src\liteDebug\assets"
New-Item -ItemType Directory -Force -Path $SEED_DIR | Out-Null
Copy-Item 'C:\path\to\your-export.db' "$SEED_DIR\oura.db" -Force
```

> ⚠️ If the export is **your real ring data**, the debug APK now contains your health data.
> It is gitignored, but keep the APK local — never publish or share it. For a shareable
> build, generate a synthetic seed instead.

---

## 2. Build the Rust core (`.so`) with LTO off → stage into `liteDebug`

The shared core is a Rust `.so` loaded over UniFFI. Build it for **both ABIs** with
**`CARGO_PROFILE_RELEASE_LTO=off`** and stage it into the `liteDebug` source set (the
override from "How it works"). LTO off is the debug-appropriate setting: fat LTO drops some
monomorphized `build_summary` string literals on x86_64 (a known quirk since 0.2.0 — see
*Caveats*).

Run this from **git-bash** (it sources the repo's `android-env.sh`). Save as e.g.
`build-so-ltooff.sh` next to `build-jni-libs.sh`, or paste as-is:

```bash
#!/usr/bin/env bash
set -euo pipefail
SDK='C:/Users/<you>/AppData/Local/Android/Sdk'          # forward slashes
NDK="$SDK/ndk/29.0.14206865"
NDKBIN="$NDK/toolchains/llvm/prebuilt/windows-x86_64/bin"   # Linux: prebuilt/linux-x86_64/bin, no .exe
export ANDROID_SDK_ROOT="$SDK"
export ANDROID_NDK_HOME="$NDK"
export HOST_CC="$NDKBIN/clang.exe"        # Linux: drop the .exe, or let android-env.sh detect
export HOST_CXX="$NDKBIN/clang++.exe"
export HOST_AR="$NDKBIN/llvm-ar.exe"
export HOST_RANLIB="$NDKBIN/llvm-ranlib.exe"
export CARGO_PROFILE_RELEASE_LTO=off      # the whole point

REPO=/d/Projects/oura/open_health         # git-bash path to the repo root
cd "$REPO/apps/android"
. ./android-env.sh
android_cargo_env aarch64-linux-android
android_cargo_env x86_64-linux-android

echo "==> building oura-core (release, LTO=off)"
cd "$REPO"
cargo build -p oura-core --lib --release \
    --target aarch64-linux-android \
    --target x86_64-linux-android

echo "==> staging into src/liteDebug/jniLibs"
for t in aarch64-linux-android x86_64-linux-android; do
    abi="$(android_abi "$t")"
    dst="$REPO/apps/android/app/src/liteDebug/jniLibs/$abi"
    mkdir -p "$dst"
    cp "$REPO/target/$t/release/liboura_core.so" "$dst/liboura_core.so"
done
```

```bash
bash build-so-ltooff.sh
```

This produces:

```
app/src/liteDebug/jniLibs/arm64-v8a/liboura_core.so
app/src/liteDebug/jniLibs/x86_64/liboura_core.so
```

> UniFFI **bindings** are not regenerated here — the debug profile uses the checked-in
> bindings in `generated/`. Only rebuild them (`build-jni-libs.sh`) if you changed the
> `#[uniffi::export]` surface in `crates/oura-core`.

---

## 3. Build the debug APK

```powershell
$env:JAVA_HOME = $JBR
Set-Location "$REPO\apps\android"
.\gradlew.bat :app:assembleLiteDebug
```

Output: `app/build/outputs/apk/lite/debug/app-lite-debug.apk` (~50 MB — the seed is inside).

Sanity-check the package carries the seed and the debug libs:

```powershell
Add-Type -AssemblyName System.IO.Compression.FileSystem
$zip = [System.IO.Compression.ZipFile]::OpenRead($APK)
$zip.Entries | Where-Object { $_.FullName -match 'liboura_core\.so|^assets/oura\.db' } |
    ForEach-Object { "{0}  ({1:N0} bytes)" -f $_.FullName, $_.Length }
$zip.Dispose()
```

You should see `assets/oura.db` and both `lib/<abi>/liboura_core.so`.

---

## 4. Launch the emulator

```powershell
Start-Process -FilePath $EMU -ArgumentList '-avd','Medium_Phone_API_36.1'
# headless instead: add '-no-window','-no-audio','-no-boot-anim'
```

Wait for it to finish booting (the first `getprop` can race the boot — poll until it's `1`):

```powershell
& $ADB wait-for-device
do { Start-Sleep -Seconds 3; $boot = & $ADB -s emulator-5554 shell getprop sys.boot_completed 2>$null }
while ($boot -notmatch '1')
& $ADB devices        # emulator-5554 should be listed as `device`
```

> No AVD yet? Create one once (x86_64, API 36.1 — the exact package this setup uses):
> `sdkmanager "system-images;android-36.1;google_apis_playstore;x86_64"` then
> `avdmanager create avd -n Medium_Phone_API_36.1 -k "system-images;android-36.1;google_apis_playstore;x86_64" -d medium_phone`.

---

## 5. Install & launch

```powershell
& $ADB -s emulator-5554 install -r $APK
& $ADB -s emulator-5554 shell am start -n md.thomas.openoura.lite/md.thomas.openoura.MainActivity
```

The package id is `md.thomas.openoura.lite` (the `lite` flavor's `applicationIdSuffix`), so
it installs **alongside** any production build rather than replacing it.

---

## 6. Verify

Confirm the process is alive and nothing crashed:

```powershell
& $ADB -s emulator-5554 shell pidof md.thomas.openoura.lite     # a pid, not empty
& $ADB -s emulator-5554 logcat -d -t 200 | Select-String 'FATAL EXCEPTION'   # expect nothing
```

Grab a screenshot and eyeball the home screen — a seeded install shows a **TODAY** card with
a sleep score, hypnogram, steps and vitals, plus the Ideal-bedtime / Sleep-debt / Sleep-health
cards:

```powershell
& $ADB -s emulator-5554 exec-out screencap -p > shot.png
```

To walk the UI by hand: tap **show all N days** → a night card → the **Sleep** tab.

---

## Iterate

The loop after a code change:

```powershell
# Kotlin / UI / model changes only — the .so is unchanged:
$env:JAVA_HOME = $JBR; Set-Location "$REPO\apps\android"
.\gradlew.bat :app:assembleLiteDebug
& $ADB -s emulator-5554 install -r $APK
& $ADB -s emulator-5554 shell am force-stop md.thomas.openoura.lite
& $ADB -s emulator-5554 shell am start -n md.thomas.openoura.lite/md.thomas.openoura.MainActivity
```

If you changed **Rust core** (`crates/`), re-run step 2 first, then the loop above.

Unit tests (fast, headless, no emulator):

```powershell
.\gradlew.bat :app:testLiteDebugUnitTest
```

---

## Teardown

```powershell
& $ADB -s emulator-5554 emu kill        # graceful shutdown; -s matters if a device is attached
.\gradlew.bat --stop                    # release the Gradle/Kotlin daemons (~2.5 GB) when idle
```

---

## Caveats

- **Seed data is private.** A real export inside the APK = your health data in the binary.
  Gitignored, but keep the APK local. Use a synthetic seed to share.
- **x86_64 `.so` literal quirk.** Fat LTO drops a few `night_json` string literals
  (`restless_s`, `stages_full`, `staging_source`, `autonomic`) from the x86_64 binary's
  static symbol table. LTO off recovers most of them; a static byte-scan may still flag four
  on x86_64 — but **sleep staging renders correctly at runtime** (verified repeatedly on this
  AVD). arm64 is always clean. Don't chase the scan; trust the screenshot.
- **`JAVA_HOME` must be JDK 21.** The system default (25) fails AGP with a cryptic error.
- **Fresh install = seed visible.** Once a sync/import creates a writable DB, the seed is
  shadowed. On the emulator there's no ring key, so this never happens — but if you ever
  import a DB into the debug build, `adb -s emulator-5554 shell pm clear md.thomas.openoura.lite`
  resets to the seed.
- **Emulator ABI.** This AVD is x86_64 and loads `lib/x86_64/liboura_core.so`. An arm64-only
  image would need the arm64 lib (also staged above) but runs under slow translation.