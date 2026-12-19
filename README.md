# KiwiBasket

New Zealand supermarket price comparison and basket optimization Android app (Woolworths NZ, PAK'nSAVE, New World, and FreshChoice) with unit normalization (`$/kg` and `$/100g`) and cached Gemini piece-weight estimation.

## Download Latest Android APK

- **Direct Chrome download:** [KiwiBasket.apk](https://github.com/Owen-Curran/Kiwibasket/releases/latest/download/KiwiBasket.apk)
- **All Releases:** [GitHub Releases](https://github.com/Owen-Curran/Kiwibasket/releases/latest)

Every push to `main` (and any `v*` tag or manual workflow run) triggers [`.github/workflows/build-apk.yml`](.github/workflows/build-apk.yml), runs the unit test suite, builds `KiwiBasket.apk`, verifies that its signing certificate is registered for Google Sign-In, and updates the `latest` GitHub Release.

> **Upgrading from an earlier GitHub Release APK:** those APKs were debug-signed with a temporary GitHub Actions key. Uninstall the old app once before installing the signed release; Android will not replace an app whose signing key changed. The temporary debug key is not registered for Google Sign-In.

## FreshChoice Cloudflare R2 Integration

KiwiBasket fetches FreshChoice store catalogs directly from Cloudflare R2 (`FRESHCHOICE_R2_BASE_URL` configured in [`.env.example`](.env.example)), reading `stores/index.json` and gzipped per-store snapshots (`stores/{storeSlug}.json.gz`) produced by the FreshChoice scraper, with in-memory + disk caching and automatic Baskt fallback for stores not yet indexed in R2.

To override the R2 bucket URL in local builds, create a gitignored `.env` file with:

```properties
FRESHCHOICE_R2_BASE_URL=https://your-r2-domain.example
```

## GitHub Actions Signed Release Setup

The workflow publishes a **Signed Release APK**. It deliberately fails instead of falling back to a debug APK when signing secrets are missing: GitHub creates a new debug signing key on every runner, and an APK signed with an unregistered key cannot use Google Sign-In.

Configure these repository secrets under **Settings → Secrets and variables → Actions → Secrets**:

- `KEYSTORE_BASE64` *(required)* — Base64-encoded `.jks` keystore (`[Convert]::ToBase64String([IO.File]::ReadAllBytes("my-upload-key.jks"))`)
- `STORE_PASSWORD` *(required)* — Keystore password
- `KEY_PASSWORD` *(required)* — Key password
- `KEY_ALIAS` *(optional, defaults to `upload`)*

### Enable Google Sign-In on Release APKs

Google Sign-In only issues an ID token to an APK whose package name **and signing certificate SHA-1** match an Android OAuth client in the Firebase project. An unregistered certificate still installs normally, but sign-in fails with an error such as `[28444] Developer console is not set up correctly`.

1. Print the release keystore's SHA-1 fingerprint:

   ```powershell
   keytool -list -v -keystore my-upload-key.jks -alias upload | Select-String "SHA1:"
   ```

2. In Firebase Console (`gen-lang-client-0952201474`), open **Project settings → General → Your apps → `com.aistudio.kiwibasket.nzmpqk` → Add fingerprint**, paste the **SHA-1**, and save.
3. Download the refreshed `google-services.json` from the same Firebase app settings and replace [`app/google-services.json`](app/google-services.json).
4. Rebuild the release APK (or re-run the GitHub Actions workflow). CI runs [`scripts/verify_google_signin_signing.py`](scripts/verify_google_signin_signing.py) after building and before publishing. The job fails if the APK signer's SHA-1 is absent from `google-services.json`.

Register every signing certificate that ships an APK, not just the upload key: local debug builds and the Google Play App Signing certificate (if distributed through Play) each have their own SHA-1. Google Sign-In uses SHA-1; SHA-256 is optional and is not a substitute.

### Troubleshooting Google Sign-In

- **`[28444] Developer console is not set up correctly` or `This android application is not registered to use OAuth2.0`** — the installed APK's signing certificate is not registered. Compare the installed APK's SHA-1 with the fingerprints in Firebase, add it, and download a fresh `google-services.json`. For the GitHub APK, check out the release's signed build and uninstall any older debug-signed copy first.
- **`app/google-services.json` is stale after adding a fingerprint** — download it again from Firebase and commit the replacement. The release verification step reads the fingerprints in that file.
- **Google provider disabled** — in Firebase Console, open **Authentication → Sign-in method** and confirm **Google** is enabled.

## Build & Test Locally

**Prerequisites:** JDK 17+ / 21 and Android SDK (configured via `local.properties`).

```powershell
# Run unit tests (excluding Firebase Emulator tests)
.\gradlew.bat :app:testDebugUnitTest `
  --tests "com.example.data.remote.*" `
  --tests "com.example.domain.normalization.*" `
  --tests "com.example.ui.auth.*" `
  --tests "com.example.ExampleUnitTest" `
  --tests "com.example.ExampleRobolectricTest"

# Build a debug APK
.\gradlew.bat :app:assembleDebug

# Build a signed release APK (with KEYSTORE_PATH, STORE_PASSWORD, KEY_PASSWORD set)
.\gradlew.bat :app:assembleRelease

# Verify the release signer is registered for Google Sign-In in google-services.json
python scripts/verify_google_signin_signing.py `
  app/build/outputs/apk/release/app-release.apk app/google-services.json `
  --package com.aistudio.kiwibasket.nzmpqk
```
