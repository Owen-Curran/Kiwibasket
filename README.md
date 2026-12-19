# KiwiBasket

New Zealand supermarket price comparison and basket optimization Android app (Woolworths NZ, PAK'nSAVE, New World, and FreshChoice) with unit normalization (`$/kg` and `$/100g`) and built-in local piece-weight estimation.

## Download Latest Android APK

- **Direct Chrome download:** [KiwiBasket.apk](https://github.com/Owen-Curran/Kiwibasket/releases/latest/download/KiwiBasket.apk)
- **All Releases:** [GitHub Releases](https://github.com/Owen-Curran/Kiwibasket/releases/latest)

Every push to `main` (and any `v*` tag or manual workflow run) triggers [`.github/workflows/build-apk.yml`](.github/workflows/build-apk.yml), runs the unit test suite, builds `KiwiBasket.apk`, and updates the `latest` GitHub Release.

## Local-First Storage & Weight Estimation

KiwiBasket launches directly into the comparison screen with no sign-in required:

- **On-device Room database (`kiwibasket_local.db`):** Stores your shopping baskets, preferred NZ store branches, default display unit (`$/kg` or `$/100g`), manual shelf price logs, and saved piece-weight estimates/overrides locally.
- **Built-in NZ weight estimation (`LocalWeightEstimator`):** When a piece-priced or pack-priced product does not print a weight on the label, KiwiBasket estimates a typical NZ supermarket gram range locally (covering produce, bakery items, eggs, and pack sizes) and caches the result in Room so any custom gram adjustments you save are reused automatically.

## Multi-Chain Cloudflare R2 Integration

KiwiBasket fetches store catalogs directly from Cloudflare R2 (`FRESHCHOICE_R2_BASE_URL` configured in [`.env.example`](.env.example)), reading per-chain indexes (`stores/{chain}/index.json`) and gzipped per-store snapshots (`stores/{chain}/{storeSlug}.json.gz`) for FreshChoice (`freshchoice`), PAK'nSAVE (`paknsave`), New World (`newworld`), and Woolworths NZ (`woolworths`), with in-memory + per-chain disk caching and automatic Baskt / direct fallback for chains or branches not yet indexed in R2.

To override the R2 bucket URL in local builds, create a gitignored `.env` file with:

```properties
FRESHCHOICE_R2_BASE_URL=https://your-r2-domain.example
```

## GitHub Actions Release Signing Setup

When release signing secrets are configured, the workflow publishes a **Signed Release APK** (falling back to a debug APK if any secret is omitted).

Optional repository secrets under **Settings → Secrets and variables → Actions → Secrets**:

- `KEYSTORE_BASE64` — Base64-encoded `.jks` keystore (`[Convert]::ToBase64String([IO.File]::ReadAllBytes("my-upload-key.jks"))`)
- `STORE_PASSWORD` — Keystore password
- `KEY_PASSWORD` — Key password
- `KEY_ALIAS` *(optional, defaults to `upload`)*

## Build & Test Locally

**Prerequisites:** JDK 17+ / 21 and Android SDK (configured via `local.properties`).

```powershell
# Run the full local unit test suite
.\gradlew.bat :app:testDebugUnitTest

# Build a debug APK
.\gradlew.bat :app:assembleDebug

# Build a signed release APK (with KEYSTORE_PATH, STORE_PASSWORD, KEY_PASSWORD set)
.\gradlew.bat :app:assembleRelease
```
