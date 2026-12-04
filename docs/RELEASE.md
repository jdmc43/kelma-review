# Release hardening

## Dependency and license controls

All resolvable configurations use Gradle dependency locking. Compose's
host-selected desktop/Skiko native artifact is the sole coordinate exception;
its version remains pinned by the locked common graph and the cross-platform
SBOM records every supported host artifact. Update locks only with an
intentional dependency change and `--write-locks`. The version catalog
is checked against the permissive dependency-group allowlist:

The committed CycloneDX inventory is deterministic. Regenerate it before
checking the reviewed SPDX allowlist, then verify the result:

```bash
./scripts/generate-sbom.sh
python3 scripts/check_dependency_policy.py
git diff --exit-code -- sbom.cdx.json
```

A release review must inspect lock/SBOM changes and update
`THIRD_PARTY_NOTICES.md` before approval.

Release packages embed exact copies of the Apache license, Kelma notice, and
third-party notices from
`shared/src/commonMain/composeResources/files/legal/`. Keep those copies in
sync and verify each packaged artifact with
`scripts/check_packaged_legal_notices.py`.

## Verification

```bash
./gradlew \
  :shared:jvmTest \
  :shared:iosSimulatorArm64Test \
  :shared:testAndroidHostTest \
  :shared:compileAndroidDeviceTest \
  :shared:verifySqlDelightMigration \
  :desktopApp:compileKotlin \
  :androidApp:assembleDebug
```

### Continuous integration

`.github/workflows/verify.yml` runs on pull requests, on pushes to `rolling`
and `main`, nightly (the default branch, plus a dispatched run on `rolling`),
and on demand. A new push to a pull request cancels its stale run.

- Every run: `jvm-android` and `windows-vault`.
- Pull requests: the fast `ios` gate (iOS main and test compilation, a debug
  framework link, and the store build policy with the App Store Xcode
  settings).
- Everything else: `ios-full`, which runs the same steps and then the
  plugin-free App Store release framework link, its Lua-symbol scan, and the
  signed, Keychain-capable Simulator app. The release link alone takes about
  30 minutes; the tag's `ios` job in `release.yml` links the device framework
  the same way, restores the same Kotlin/Native cache and allows 120 minutes.

A release-only iOS failure therefore surfaces on `rolling` after merge, or in
the nightly run. Fix it on `rolling` before anything is promoted to `main` or
tagged.

`rolling-ios.yml` builds the desktop previews for pull requests into
`rolling`. It builds the rolling IPA only on pushes to `rolling`, on manual
dispatch, or for pull requests labelled `ios-preview`. Only pushes to
`rolling` publish.

Opt-in macOS Keychain acceptance:

```bash
KELMA_REQUIRE_DESKTOP_VAULT_ACCEPTANCE=true \
  ./gradlew :shared:jvmTest \
  --tests tech.kelma.app.DesktopCredentialVaultAcceptanceTest
```

`PluginHostTest` loads real JAR plugins (dependency order, safe mode, capability
enforcement, failure attribution, renderers, JSON boundary values, kept Lua
installations). A desktop release smoke test must also install the example
plugin (`examples/hello-plugin`), run its command from the palette, assign its
renderer to a deck, and review both sides of a card.

CI runs the same acceptance test against Windows PasswordVault (`windows-vault`)
and Linux Secret Service (a gnome-keyring step in `jvm-android`) on every run.

## Desktop JVM arguments

`desktopApp/jvm-args.txt` is the single source of truth for the JVM flags the
desktop application runs with. `desktopApp/build.gradle.kts` folds it into the
packaged `java-options`, and `scripts/run-desktop-dev.sh` passes the same list,
so the packaged app and the development build can never diverge. Do not add a
flag to only one of them.

The file covers rendering flags and resource sizing. Left at its defaults the
JVM derives the heap from host RAM and the GC and JIT worker counts from the
host CPU count, which on a 12-core/24 GB machine gave a 6 GB heap ceiling with
~270 MB permanently committed, 16 GC threads, and 4 compiler slots for an
application whose live set is about 100 MB. Tuning those flags reduced the
measured resident set from ~673 MB to ~450 MB and the thread count from 59 to
43 with no rendering change.

Verify with:

```bash
python3 scripts/check_desktop_jvm_args.py                                    # format and parity
python3 scripts/check_desktop_jvm_args.py desktopApp/build/compose/binaries/main/app  # packaged image
```

CI runs the first form in `verify.yml` and the second in `release.yml`. If you
change a memory flag, re-measure the packaged app rather than assuming: raising
`-Xmx` costs address space, and lowering it risks an import-time OOM.

## Packages

Compose Desktop defines DMG, MSI, DEB, and RPM targets; the Linux release also
ships a portable tar.gz of the app image (`scripts/package_linux_portable.sh`):

```bash
./gradlew :desktopApp:packageDistributionForCurrentOS
python3 scripts/check_desktop_runtime_modules.py
python3 scripts/check_desktop_runtime_javafx.py desktopApp/build/compose/binaries/main/app
```

The runtime-module check protects dynamically loaded SQLite, JavaFX WebView,
and Swing interoperability classes that `jlink` cannot reliably infer from the
application bytecode.

JavaFX comes only from the `org.openjfx` jars on the class path. The packaging
JDK is Gradle's daemon toolchain (`gradle/gradle-daemon-jvm.properties`) and
must not bundle JavaFX: Windows x64 once resolved to Zulu's "fx" build, so
`includeAllModules` copied JavaFX 23 into the runtime beside the 21 jars and
every Windows build from 1.0.19 to 1.0.28 crashed on start (0xC0000005 after
`jfxwebkit.dll`). `check_desktop_runtime_javafx.py` fails any package whose
runtime carries JavaFX modules or natives.

The MSI installs per machine with a Start menu entry (group "Kelma") and a
desktop shortcut. Its `upgradeUuid` is pinned to the UpgradeCode every earlier
MSI carried, so a newer MSI replaces an older install. Release and rolling CI
install the MSI on the Windows runner (`scripts/smoke_windows_msi.ps1`), check
both shortcuts, and require the app to keep running for 45 seconds; Linux CI
starts the portable app under Xvfb for 40 seconds.

### Desktop updates

The desktop app compares its `jpackage.app-version` with
`https://kelma.tech/releases/kelma-review/latest.json` at start and every 12
hours, and from "Check for updates" in the account dialog. It uses the entry for
how it was installed: `macos`, `windows`, `linux` (DEB), `linux-rpm`, or
`linux-portable` (keys must keep these names). "Update now" downloads the file,
checks its size and SHA-256, and opens it with the system installer (msiexec,
Finder, the Linux software installer, or the download folder for the portable
tar.gz). Publishing a release therefore includes uploading every desktop file to
`/var/www/kelma-releases/kelma-review/`, updating those entries, and running
`kelma-releases-sync` (see "Download hosting" below).
Release builds take their version from the tag (`-PkelmaPackageVersion`).
Rolling builds are built with `-PkelmaUpdateChannel=rolling` and never offer
updates.

Tagged GitHub releases include a developer-signed Android preview APK and an
unsigned device IPA intended for AltStore to re-sign with the user's Apple ID.
These are direct-install previews, not Play Store or App Store packages.

The Android Play path is `:androidApp:bundlePlay`. It reads the upload key only
from `KELMA_ANDROID_KEYSTORE_PATH`, `KELMA_ANDROID_KEYSTORE_PASSWORD`,
`KELMA_ANDROID_KEY_ALIAS`, and `KELMA_ANDROID_KEY_PASSWORD`. It emits native
symbol tables for every packaged ABI. A local build without those variables is
unsigned and exists only for policy and package verification.

The iOS App Store path uses the shared `iosApp-AppStore` scheme and `AppStore`
configuration. That configuration requests `-PkelmaAppStoreBuild=true` (kept for
compatibility; no iOS build has plugins any more) and removes plugin entry points. Archive with Apple-managed distribution signing:

```bash
xcodebuild -project iosApp/iosApp.xcodeproj -scheme iosApp-AppStore \
  -configuration AppStore -destination 'generic/platform=iOS' \
  -archivePath build/KelmaReview.xcarchive archive
xcodebuild -exportArchive -archivePath build/KelmaReview.xcarchive \
  -exportOptionsPlist iosApp/Configuration/ExportOptions-AppStore.plist \
  -exportPath build/app-store
```

Store distribution requires project-owned signing identities supplied by the
release environment. Signing credentials must never be committed, printed, or
copied into acceptance reports. Run `python3 scripts/check_store_build.py`
before either store build and run its artifact mode against the resulting AAB
or IPA before upload.

The first macOS production path is direct distribution, separate from iOS and a
future Mac App Store path. `.github/workflows/macos-release.yml` imports a
protected Developer ID Application certificate into an ephemeral keychain,
builds with hardened-runtime entitlements, notarizes (with an App Store Connect
API key: secrets `KELMA_ASC_API_KEY_P8_BASE64`, `KELMA_ASC_API_KEY_ID`,
`KELMA_ASC_API_ISSUER_ID`) and staples the DMG, optionally replaces the unsigned
DMG and its checksum in the GitHub release `v<version>`, then
checks Gatekeeper, the signature authority, bundle ID, version, legal notices,
runtime modules, and JVM arguments. Its package version is supplied through
`-PkelmaPackageVersion=X.Y.Z`; the checked-in default remains aligned with the
other platform defaults. The workflow requires only protected secrets and must
never read persistent developer-machine credential directories.

## Rolling preview packages

The `rolling` branch is an explicitly non-production test channel. A push to
that branch builds the community configuration as a fresh unsigned IPA and
unsigned DMG, MSI, and DEB desktop packages. Every workflow run verifies legal
notices and platform packaging before replacing the complete asset set on the
mutable `rolling` GitHub prerelease.

The iOS preview uses bundle ID `tech.kelma.app.KelmaReview.Rolling`, display name
`Kelma Rolling`, and a distinct gold `R` icon badge, so it can coexist with the
stable app and cannot replace its data container. Download
`KelmaReview-Rolling.ipa` from the rolling prerelease and open it with AltStore.
The rolling channel deliberately does **not** create or modify an AltStore
source. The canonical source URL, source identifier, app metadata, and stable
IPA remain untouched.

Desktop preview packages are published as `KelmaReview-Rolling-macOS.dmg`,
`KelmaReview-Rolling-Windows.msi`, `KelmaReview-Rolling-Linux.deb`,
`KelmaReview-Rolling-Linux.rpm`, and `KelmaReview-Rolling-Linux-x64.tar.gz`. They use
the normal desktop application identity and local data directory. Close Kelma
Review before installing one, do not run stable and rolling desktop packages at
the same time, and retain a backup before testing a newer local schema.

Rolling builds may be broken and receive no migration support, but signed-in
clients use real KelmaSync account data. Reviews, cards, media, and account
changes can affect production data. Only user-reviewed changes merged or pushed
to `rolling` trigger publication.

Run the source policy locally with:

```bash
python3 scripts/check_rolling_build.py
```

The `rolling` release tag is a fixed channel anchor. Its assets and release
notes are intentionally mutable, but the tag itself is never moved or
recreated. Normal `vX.Y.Z` tags and their release assets remain immutable.

## Version and AltStore invariants

A release tag is the public product version. Keep these defaults aligned before
tagging:

- `desktopApp/build.gradle.kts`: `packageVersion`
- `androidApp/build.gradle.kts`: `versionName` and monotonically increasing
  `versionCode`
- `iosApp/Configuration/Config.xcconfig`: `MARKETING_VERSION` and
  `CURRENT_PROJECT_VERSION`

The iOS release job derives `MARKETING_VERSION` from `vX.Y.Z`, derives a numeric
build as `major * 1,000,000 + minor * 1,000 + patch`, and asserts both values in
the built application's `Info.plist` before creating the IPA. Do not weaken or
remove those assertions. An IPA filename does not establish its version.
Kelma Review 1.0.4 was invalid because its filename/source said 1.0.4 while its
`Info.plist` said 1.0.0/build 1; it must never be restored to the source.

The canonical update identities are immutable:

- Source URL: `https://kelma.tech/altstore/source.json`
- Source identifier: `tech.kelma.altstore`
- Kelma Review bundle ID: `tech.kelma.app.KelmaReview`

AltStore discovers updates by refreshing that same source. Do not version the
source URL or change its identifier. The released IPA is unsigned; AltStore or
AltServer re-signs it for the user's Apple ID. A physical trusted device is
required only for direct AltServer installation, not for producing the IPA.

### Download hosting (Cloudflare R2)

Release files are served from the public Cloudflare R2 bucket `kelma-releases`
at `https://downloads.kelma.tech/<app>/<file>`, not from the home server.
`/var/www/kelma-releases/` on bev stays the source of truth and the place to
publish to. Cloudflare redirects (302) every installer URL under
`https://kelma.tech/releases/` (`.msi .dmg .apk .ipa .deb .rpm .gz .zst .zip`)
to the same path on downloads.kelma.tech. So the relative `url` entries in
`latest.json`, old installed apps, and old links all keep working. The
updater's `HttpClient` follows redirects. `latest.json` and `SHA256SUMS.txt`
are still served from bev at `kelma.tech/releases/...` (one-minute cache) and
are also copied to R2.

After changing anything in `/var/www/kelma-releases/`, run this on bev:

```bash
~/bin/kelma-releases-sync --dry-run   # what would be copied
~/bin/kelma-releases-sync
```

It uploads binaries first and the manifests last, with the right Content-Type,
so `latest.json` never points at a file that isn't there yet. It then purges
Cloudflare's cache for every changed file and fails unless each `latest.json`
entry is publicly available at its published size. It never deletes from the
bucket. Its credentials are in `~/.config/kelma-releases/r2.env` on bev
(an R2 token scoped to this bucket and a purge-only token). Never print them or
commit them. Never reuse a released file name for different bytes: the installers
are cached for a day in browsers and 30 days at Cloudflare. The script purges
Cloudflare on a change, but it can't reach browsers.

The AltStore source and IPAs (`kelma.tech/altstore/`) are part of the website
build. Cloudflare caches the site's pages and JSON for two minutes, and every
frontend deploy purges that cache.

## Publishing checklist

1. Run the verification, dependency, package, and hardware checks above. Commit
   all intended changes; never release from a dirty tree.
2. Bump all platform defaults, commit, push `main`, then create and push a new
   `vX.Y.Z` tag. The public `jdmc43/kelma-review` workflow builds APK, DMG,
   IPA, MSI, DEB, RPM, the Linux portable tar.gz, and `SHA256SUMS.txt`.
3. Wait for the workflow to succeed and confirm every expected release asset.
   Copy the desktop and Android files to `/var/www/kelma-releases/kelma-review/`
   on bev, update `latest.json` and `SHA256SUMS.txt`, and run
   `~/bin/kelma-releases-sync`. It must end with an `ok` line per platform.
   Extract `Payload/*.app/Info.plist` from the released IPA and verify bundle ID,
   marketing version, and build number before updating the AltStore source.
4. In `anki_ai_frontend`, copy the verified IPA to `public/altstore/`. Update the
   Kelma Review top-level metadata and first `versions` entry in
   `public/altstore/source.json`: version, buildVersion, date, description,
   download URL, exact byte size, and SHA-256. Remove invalid entries. Update the
   Downloads component's direct IPA fallback without changing its primary
   canonical-source action.
5. Run both checks before publishing:

   ```bash
   npm run validate:altstore
   npm run build
   ```

6. Commit and push the frontend changes. If its private-repo Actions deployment
   is unavailable, connect to `bev-server` (or the tailnet alias only when off
   LAN), fast-forward the server checkout, and run `frontend_deploy.sh`. Assets
   must originate under `public/`; never place them directly in the production
   build directory because deployment replaces it.
7. Verify production with a fresh request: source identifier, bundle ID,
   version/build, URL, size, SHA-256, IPA HTTP 200, nginx configuration, and the
   latest GitHub release. Cloudflare should not serve stale source metadata.
   For the desktop files, check that
   `curl -sI https://kelma.tech/releases/kelma-review/<file>` redirects to
   `downloads.kelma.tech` and that the target returns 200 with the right size.
8. Point `README.md`'s download badges and Download table at the new tag: the
   `releases/download/vX.Y.Z/` asset links, the version in each file name, the
   `SHA256SUMS.txt` link, and the version mentioned beside them. Open each link
   and confirm it downloads.

## Known hardware gates

Before a public mobile release, run sign-in/vault, attachment picker, rich card
audio, optimizer interruption, and multi-device profile/media reconciliation
on physical Android and iOS devices with a dedicated account.
