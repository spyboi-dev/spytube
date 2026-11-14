# SPYTube — Build & Release Guide

## Current Version

| Field | Current Active | Notes |
|---|---|---|
| **versionName** | `"1.7"` | Displayed to users |
| **versionCode** | `8` | Android build version code |

> [!IMPORTANT]
> `versionCode` must **always go up** on each new release — never reuse or decrease it.
> `versionName` is what users see (e.g. "1.7", "1.8", "2.0").

---

## Release Checklist

When you release a new version, update **all 4 places** below.
Current active version is **v1.7** (versionCode **8**).
When releasing the next update (e.g. **v1.8**, versionCode **9**), change these 4 files:

### 1. `app/build.gradle` — Source of truth

```groovy
defaultConfig {
    versionCode 8          // ← current: 8 (increment for next release)
    versionName "1.7"      // ← current: 1.7 (new version name for next release)
}
```

The build auto-generates `R.string.app_version_name` and `R.string.app_version_code`
from these values so the app always knows its own version at runtime.

### 2. Firebase Remote Config — Primary update check

Open [Firebase Console → Remote Config](https://console.firebase.google.com/project/spytube-app/config) and update:

| Key | Current Value | Notes |
|---|---|---|
| `latest_version_code` | `8` | Same as build.gradle versionCode |
| `latest_version_name` | `1.7` | Same as build.gradle versionName |
| `update_url` | `https://spytube.in/api/download` | Direct APK download link |
| `update_message` | `SPYTube v1.7 is available with improvements and bug fixes.` | Release notes |
| `is_force_update` | `false` | `true` only for breaking changes |

> [!TIP]
> Set `is_force_update` to `true` only when old versions have critical bugs
> (broken streaming, security issues). For normal releases use `false`.

### 3. `SPYTube_Web/functions/api/version.js` — Fallback update check

```js
const VERSION_CONFIG = {
  latest_version_code: 8,         // ← same as build.gradle versionCode
  latest_version_name: "1.7",     // ← same as build.gradle versionName
  update_url: "https://spytube.in/api/download",
  update_message: "A new version of SPYTube is available with improvements and bug fixes.",
  is_force_update: false
};
```

### 4. `SPYTube_Web/functions/api/download.js` — Same-origin APK delivery

```js
const APK_VERSION = "1.7";    // ← same as versionName
```

Then **deploy the webapp**:

```bash
cd SPYTube_Web
/usr/local/bin/wrangler pages deploy dist --project-name=spytube --branch=main --commit-dirty=true
```

---

## How the Update Check Works

```
App launches
    │
    ▼
┌──────────────────────────┐
│  Firebase Remote Config  │ ← Primary
│  (latest_version_code,   │
│   latest_version_name,   │
│   update_url, is_force)  │
└──────────┬───────────────┘
           │
     success? ──── YES ──→ Compare versions → Show dialog if newer
           │
           NO (fetch failed / timeout / ISP blocked)
           │
           ▼
┌──────────────────────────┐
│  spytube.in/api/version  │ ← Fallback
│  (same fields as above)  │
└──────────┬───────────────┘
           │
     success? ──── YES ──→ Compare versions → Show dialog if newer
           │
           NO
           │
           ▼
       No update shown (silent fail)
```

---

## Build Commands

### Android APK (Release)

Run builds from the root workspace `/Users/spyboy/Documents/SPYTube` (not the legacy `SPYTube/` subfolder):

```bash
JAVA_HOME="/usr/local/Cellar/openjdk@17/17.0.19/libexec/openjdk.jdk/Contents/Home" \
  ./gradlew :app:assembleRelease \
  -Dorg.gradle.java.installations.paths="$JAVA_HOME" \
  -Dorg.gradle.java.installations.auto-detect=false
```

The signed APK is at: `app/build/outputs/apk/release/app-release.apk`

Rename and copy:
```bash
cp app/build/outputs/apk/release/app-release.apk SPYTube.apk
```

### Upload APK to GitLab Packages

```bash
VERSION="1.8"
curl --http1.1 \
  --header "PRIVATE-TOKEN: $GITLAB_TOKEN" \
  --upload-file SPYTube.apk \
  "https://gitlab.com/api/v4/projects/88340155/packages/generic/spytube/${VERSION}/SPYTube.apk"
```

### Deploy Webapp

```bash
cd SPYTube_Web
/usr/local/bin/wrangler pages deploy dist --project-name=spytube --branch=main --commit-dirty=true
```

### Install on Device

```bash
adb install -r SPYTube.apk
```

---

## Signing

The release keystore is at `app/release.keystore`. Credentials are in
`local.properties` (gitignored — never commit this file).

```properties
# local.properties
spytube.keystore.file=app/release.keystore
spytube.keystore.password=spytube123
spytube.key.alias=spytube_release
spytube.key.password=spytube123
```

The `build.gradle` reads these automatically and signs builds (`release` and `debug` when `hasReleaseSigning` is present).

### Important Signing & Play Protect Rules
- **Original v1.0 Keystore (NEVER rotate/regenerate):** Every build (both `release` and `debug` installs onto test devices) must be signed with `app/release.keystore` matching:
  - **DN:** `CN=SpyTube, OU=SpyTube, O=SpyTube, L=Unknown, ST=Unknown, C=Unknown`
  - **SHA-256:** `9a0789457f989363eac563df3bab944ccfe060de0a3fb6fcc155588591e40377`
- **Why this matters:** Shipping a debug-keystore APK or rotating keystores causes `INSTALL_FAILED_UPDATE_INCOMPATIBLE` on existing users' phones and triggers Play Protect unverified-signer warnings.
- **Verify certificate before copying to `SPYTube.apk` or installing:**
  ```bash
  "$HOME/Library/Android/sdk/build-tools/36.0.0/apksigner" verify --print-certs app/build/outputs/apk/release/app-release.apk
  ```
- **Play Protect hygiene checklist:**
  - Keep internal non-launcher activities (`MainActivity`, `DetailActivity`, `PlayerActivity`) set to `android:exported="false"` in `app/src/main/AndroidManifest.xml`.
  - Keep release R8 shrinking/minification enabled (`minifyEnabled true`).
  - Note: `REQUEST_INSTALL_PACKAGES` is required only for in-app OTA APK installation (`UpdateManager.installApk`) and is heavily scrutinized by Play Protect on sideloaded APKs; browser-based update downloads (`UpdateManager.openWebsite`) allow removing it if preferred.

---

## Quick Reference: Version History

| versionName | versionCode | Notes |
|---|---|---|
| 1.4 | 5 | — |
| 1.5 | 6 | — |
| 1.6 | 7 | Added download notifications |
| 1.7 | 8 | Apple iOS 26 Liquid Glass nav bar, APK v3 signing, same-origin spytube.in download |
