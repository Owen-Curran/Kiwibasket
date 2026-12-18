# KiwiBasket

New Zealand supermarket price comparison and basket optimization Android app (Woolworths NZ, PAK'nSAVE, New World, and FreshChoice) with unit normalization (`$/kg` and `$/100g`) and cached Gemini piece-weight estimation.

## Download Latest Android APK

- **Direct Chrome download:** [KiwiBasket.apk](https://github.com/Owen-Curran/Kiwibasket/releases/latest/download/KiwiBasket.apk)
- **All Releases:** [GitHub Releases](https://github.com/Owen-Curran/Kiwibasket/releases/latest)

Every push to `main` (and any `v*` tag or manual workflow run) triggers [`.github/workflows/build-apk.yml`](.github/workflows/build-apk.yml), runs the unit test suite, builds `KiwiBasket.apk`, and updates the `latest` GitHub Release.

## FreshChoice Cloudflare R2 Integration

KiwiBasket fetches FreshChoice store catalogs directly from Cloudflare R2 (`FRESHCHOICE_R2_BASE_URL` configured in [`.env.example`](.env.example)), reading `stores/index.json` and gzipped per-store snapshots (`stores/{storeSlug}.json.gz`) produced by the FreshChoice scraper, with in-memory + disk caching and automatic Baskt fallback for stores not yet indexed in R2.

To override the R2 bucket URL in local builds, create a gitignored `.env` file with:

```properties
FRESHCHOICE_R2_BASE_URL=https://your-r2-domain.example
```

## GitHub Actions Signed Release Setup

The workflow publishes a **Signed Release APK** whenever these repository secrets are configured under **Settings → Secrets and variables → Actions → Secrets** (otherwise it falls back to a debug APK):

- `KEYSTORE_BASE64` — Base64-encoded `.jks` keystore (`[Convert]::ToBase64String([IO.File]::ReadAllBytes("my-upload-key.jks"))`)
- `STORE_PASSWORD` — Keystore password
- `KEY_PASSWORD` — Key password
- `KEY_ALIAS` *(optional, defaults to `upload`)*

### Enable Google Sign-In on Release APKs

In Firebase Console (`gen-lang-client-0952201474`), open **Project settings → Your apps → `com.aistudio.kiwibasket.nzmpqk`** and add the signing certificate **SHA-1** fingerprint of your release keystore so Google Sign-In works on APKs downloaded from GitHub Releases.

## Build & Test Locally

**Prerequisites:** JDK 17+ / 21 and Android SDK (configured via `local.properties`).

```powershell
# Run unit tests (excluding Firebase Emulator tests)
.\gradlew.bat :app:testDebugUnitTest `
  --tests "com.example.data.remote.*" `
  --tests "com.example.domain.normalization.*" `
  --tests "com.example.ExampleUnitTest" `
  --tests "com.example.ExampleRobolectricTest"

# Build a debug APK
.\gradlew.bat :app:assembleDebug

# Build a signed release APK (with KEYSTORE_PATH, STORE_PASSWORD, KEY_PASSWORD set)
.\gradlew.bat :app:assembleRelease
```
