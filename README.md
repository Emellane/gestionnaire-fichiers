# Gestionnaire — Local-only Android File Manager

Native Android file manager written in Kotlin, with a French UI and a clean dark theme.
It keeps the essentials of Samsung's "Mes fichiers" (tested on Galaxy A15 5G, Android 15 / One UI 7)
and works **exclusively offline**: no network permission, no FTP/SMB/cloud, no ads, and no
third-party runtime dependencies (only the Android framework and Kotlin; `org.json` is used
only by JVM tests in place of the `android.jar` stub).

- Display name: **Gestionnaire**
- Application ID: `fr.gestionnaire.fichiers`
- Version: `1.7` (versionCode `8`)
- Min SDK: Android 8.0 (API 26) — Target SDK: Android 16 (API 36)

**Website:** [emellane.github.io/gestionnaire-fichiers](https://emellane.github.io/gestionnaire-fichiers/) ·
[French version](https://emellane.github.io/gestionnaire-fichiers/fr/) — bilingual showcase and download page
(source: [`docs/index.html`](docs/index.html), [`docs/fr/index.html`](docs/fr/index.html)).

## Screenshots

![Gestionnaire overview — representative mockup renders](docs/screenshots/overview.jpg)

| Home | Folder browser | Storage |
|---|---|---|
| ![Home screen](docs/screenshots/home-540.webp) | ![Folder browser](docs/screenshots/browser-540.webp) | ![Storage](docs/screenshots/storage-540.webp) |
| **Storage analysis** | **Duplicates** | **Trash** |
| ![Storage analysis](docs/screenshots/analysis-540.webp) | ![Duplicate files](docs/screenshots/duplicates-540.webp) | ![Trash](docs/screenshots/trash-540.webp) |

> **Mockup renders, not device screenshots.** These images are rendered by headless Chrome
> from the self-contained HTML/CSS mockup
> [`docs/mockups/gestionnaire-mockup.html`](docs/mockups/gestionnaire-mockup.html), built from
> the app's real theme palette, vector icons and French UI copy, with fictional sample data.
> Each 360 × 800 dp screen is rendered as a 1080 × 2400 PNG master and exported to
> 360/540/720/1080 px WebP files (`<name>-<width>.webp`, the README uses the 540 px variants);
> the overview banner is a 1200 × 630 JPEG. Regenerate them with
> `python docs/mockups/generate_mockups.py` (Chrome, Chromium or Edge, plus Pillow:
> `pip install pillow`; see `--help` for options).

## Theme

Single dark theme **"Graphite doux"** (soft graphite) with pastel accents: graphite background
`#1A1C22`, surfaces `#262A33` / `#30343F`, champagne light text `#F4F0E8`, champagne accent
`#E0C08A` (primary buttons use `#E0C08A` with dark text `#1E1B16`), and desaturated pastel
category colors (sage, lavender, dusty pink, soft sky blue, amber, peach, mist).
The launcher icon uses the champagne folder on `#20232A`.

## Features

### Home

- **Recents**: the last opened files (max 30), with a clearable history.
- **Categories**: Images, Videos, Audio, Documents, Downloads, APK, Archives, with counts
  and colored tiles.
- **Storage**: usage gauges per volume (internal storage + SD card).
- **Storage analysis**: breakdown by type, largest files, and **duplicates**
  (files up to 64 KiB are hashed once with full SHA-256; larger files use a 64 KiB
  fingerprint followed by full SHA-256; copies are moved to the trash).

### Duplicates (safeguards)

- Only files with **strictly identical content** (full SHA-256) are grouped together;
  hidden and empty files and folders are ignored, and the same file is never counted twice
  (deduplication by canonical path).
- The actual size is read from disk (a stale index is harmless), and a file modified,
  truncated or grown during reading is discarded (size and modification time are re-checked
  after reading).
- **At least one copy always remains in place per group**: the oldest copy (likely the
  original) is kept by default, and checking the last unchecked copy of a group is blocked.
  Moving to the 30-day restorable trash is also refused for safety if a group were to become
  fully selected.

### Navigation and organization

- Folder navigation with **breadcrumbs**, sorting (name, date, size, type; ascending/descending;
  folders always first), **list or grid view**.
- **Default sort: modification date, newest first** (received or modified files at the top,
  e.g. a new APK), with **date and time** shown on each row (`22 déc. 2026 à 14:35`).
  Sort mode is configurable from the Plus menu or Settings.
- **Search** across all storage or the current folder, case-, accent- and ligature-insensitive
  (`œ` → `oe`). The magnifier is available from every main tab (Home, Favorites, Storage, Trash),
  the folder browser and category screens. Input is debounced by 150 ms and filtering/sorting
  runs off the UI thread.
- **Pull to refresh**: pulling down any file list or scrollable screen (Home, Favorites,
  Storage, browser, categories, search, recents, trash, analysis, duplicates, ZIP viewer,
  settings) reloads storage and the index, then refreshes the displayed files.
- **Accessibility**: content descriptions on icon buttons for TalkBack, 48 dp touch targets,
  reinforced contrast for tertiary text and primary buttons.
- **Multi-selection** (long press): Share, Copy, Move, Delete, Plus
  (Rename, Details, Favorites, Compress to ZIP, Extract, Open with).
- Create folders, rename, copy/move/paste (internal clipboard), share, open with another app,
  details (size, date, path…).
- **Favorites**, **hidden files** (display option), **settings**.

### Trash (30 days)

- Every deletion moves the item to an internal trash folder
  (`filesDir/trash/data`, index `filesDir/trash/index.json`).
- Restore to the original location (using a unique name on conflict), delete permanently,
  empty the trash, and automatic purge after 30 days.
- Items in the same directory tree are never duplicated (a selected ancestor hides its
  descendants).

### ZIP archives

- **Compress** one or more selected items to `.zip` (the archive being written is never
  included in itself, and writing goes through a temporary `.part` file).
- **Extract**: built-in entry viewer (checkboxes, all selected by default, folder toggle
  selects/deselects a whole folder) with extraction to a unique subfolder
  (`name/` or `name (1)/`) and protection against "zip slip" path traversal.
- RAR / 7z / tar… archives are recognized as archives but **are not extracted**
  (ZIP extraction only).

### Opening files

- `.zip` files open in the built-in viewer; other files go through an internal read-only
  `content://` provider (`FileShareProvider`, authority `fr.gestionnaire.fichiers.files`)
  for "Open with" and "Share".
- APK files can be opened for installation (`REQUEST_INSTALL_PACKAGES` permission; system
  "Install unknown apps" screen when needed).

## What the app intentionally does not do

- **No network access**: no `INTERNET` permission, no network browser, no FTP/SMB/WebDAV/cloud.
  Remote provider code does not exist.
- No RAR/7z extraction, no archive encryption.
- No light theme (single dark theme).

## Permissions

| Permission | Purpose |
|---|---|
| `MANAGE_EXTERNAL_STORAGE` | Android 11+: read and modify all storage (internal + SD card). The home screen explains why and opens the system settings. |
| `READ_EXTERNAL_STORAGE` (maxSdk 32) / `WRITE_EXTERNAL_STORAGE` (maxSdk 29) | Android 8 to 10. |
| `REQUEST_INSTALL_PACKAGES` | Install an APK chosen from the file manager. |

`android:allowBackup="false"`, `usesCleartextTraffic="false"`, and no other permission.

## Build and test

Requirements: JDK 17/21, Android SDK (compileSdk 36, build-tools 36.0.0).

```powershell
cd gestionnaire-fichiers
.\gradlew.bat --console=plain testReleaseUnitTest   # 235 JUnit 4 tests (JVM + Robolectric)
.\gradlew.bat --console=plain assembleRelease
```

> The project path may contain non-ASCII characters (e.g. "Projet par défaut"): when it does,
> `app/build.gradle.kts` automatically relocates build outputs to
> `%TEMP%\gestionnaire-fichiers-build\GestionnaireFichiers\app`.
> The release APK is then written to `outputs\apk\release\app-release.apk` inside that
> relocated build directory.

`dist/` and release APKs are intentionally ignored by Git; publish them as release assets if
needed.

### Release signing

- Keystore: `keystore/release.jks` (PKCS12, RSA 4096, alias `gestionnaire`).
- Secrets: `keystore.properties` (not versioned; both `keystore.properties` and `keystore/` are
  in `.gitignore`).
- APK schemes: **v2 + v3** (verified with `apksigner verify`).
- Certificate SHA-256 fingerprint: `d0296f93900ec2f0d4bb0a1dbce9f01662570853d5a92738c8ccd5e4af390410`.

Updates must be signed with the same keystore.

### Optional: upload a build to a device

`tools/ftp_phone.py` is a small explicit-FTPS uploader for a phone running DroidServer Pro
(or any FTPS server). It reads its configuration from environment variables and contains no
credentials:

```powershell
$env:PHONE_FTP_HOST = "<phone-ip>"
$env:PHONE_FTP_PORT = "2121"
$env:PHONE_FTP_USER = "<user>"
$env:PHONE_FTP_PASSWORD = "<password>"
python tools\ftp_phone.py put app-release.apk GestionnaireFichiers-1.7.apk
```

## Showcase website

The bilingual site is plain static HTML/CSS/JS served by GitHub Pages from `docs/`
(no build step, no runtime dependencies, no external requests):

- `docs/index.html` (English) and `docs/fr/index.html` (French), sharing `docs/styles.css`
  and `docs/app.js`;
- `docs/screenshots/` (responsive WebP mockup renders and the JPEG overview banner),
  `docs/mockups/`, `docs/assets/` (favicons and SVG icons);
- `docs/sitemap.xml`, `docs/robots.txt`; the mobile navigation collapses below 1100 px
  (`matchMedia` in `app.js` must stay in sync with the `@media` rule in `styles.css`).

Static sanity checks (ids, anchors, local files including `srcset` candidates and `data-shot`
lightbox targets, responsive screenshot images, social/overview image, EN/FR parity, static
live region, JSON-LD, HTTPS links with `noopener noreferrer`, release facts across both pages):

```powershell
node scripts\check-site.mjs
# also compare against a local release APK when available (auto-detected in dist/,
# either gestionnaire-<version>.apk or GestionnaireFichiers-<version>.apk):
node scripts\check-site.mjs --apk dist\GestionnaireFichiers-1.7.apk
```

The same script can run in CI via `.github/workflows/site-check.yml`. The workflow is
currently manual-only (`workflow_dispatch`) because GitHub-hosted runners are unavailable on
the account; the commented `push`/`pull_request` triggers can be restored once they work
again.

### Website release checklist

1. Bump the version, APK size and SHA-256 in **both** `docs/index.html` and
   `docs/fr/index.html` (download links, specs, `brand-ver`, JSON-LD), then run
   `node scripts\check-site.mjs --apk <path-to-apk>`.
2. Check both pages in a browser at 320, 360, 390, 900, 901, 1100, 1101, 1280 and 1440 px:
   no horizontal scroll, inline navigation intact at 1101 px and above, toggle menu below
   1100 px (focus moves to the first link, Escape closes and returns focus, resizing to
   desktop closes it), lightbox (Escape, arrows, backdrop click, swipe, focus return), and
   language switch preserving the current section hash.
3. Run an axe-core scan on both pages at desktop and mobile widths (zero violations
   expected, including colour contrast on `--muted` text).
4. Regenerate the screenshots with `python docs/mockups/generate_mockups.py` if the app UI
   or mockup copy changed.

## Architecture

```
app/src/main/java/fr/gestionnaire/fichiers/
├── MainActivity.kt          single activity, fully programmatic UI, actions
├── Navigation.kt            pure navigation stack (Dest, Navigator, codec, path remapping)
├── model/Models.kt          FileEntry, StorageRoot, ScanIndex, TrashEntry, ZipEntryInfo…
├── core/
│   ├── FileTypes.kt         categories, MIME types, Downloads detection
│   ├── Formatters.kt        French size and date formatting (thread-safe formats)
│   ├── Names.kt             validation, unique names, archive names, relative paths
│   ├── EntrySort.kt         sorting and comparators (folders first, precomputed case/accent/ligature-folded keys)
│   ├── TextMatch.kt         case/accent/ligature normalization
│   ├── TrashPolicy.kt       30-day retention policy
│   ├── TrashStore.kt        trash (move with per-item index write and rollback, restore, purge of expired and ghost entries)
│   ├── ZipUtils.kt          creation, listing, safe extraction (zip slip protection)
│   ├── FileOps.kt           recursive copy/move/delete
│   ├── DuplicatesFinder.kt  duplicates (size → one-pass SHA-256 ≤ 64 KiB, prefix filter → full SHA-256 above)
│   ├── DuplicateSelection.kt safe selection (one copy kept per group)
│   ├── IndexQueries.kt      index queries (categories, search, analysis)
│   ├── IndexStats.kt        precomputed per-index aggregates in one pass (categories, breakdown, top 15, normalized names)
│   ├── Storage.kt           volumes, NIO scanner (attributes + DirectoryStream, symlinks/dedup by fileKey), in-memory index
│   ├── EntryTexts.kt        pure labels and subtitles (thread-safe formatted counts)
│   ├── LocalEntries.kt      NIO local entries (browser listing with sorted rows and empty state, favorites and recents validated in one attribute read)
│   ├── EntryPresenceCache.kt off-thread validated favorites/recents memory cache (index invalidation token)
│   ├── ListingState.kt      off-thread browser/category listing state (one compute per key, index invalidation token)
│   └── Prefs.kt             settings, favorites, recents (in-memory cache synchronized with SharedPreferences)
├── share/FileShareProvider.kt  read-only content:// provider for "Open with" / "Share"
└── ui/
    ├── Ui.kt                "Graphite doux" palette, components, dialogs, progress bars
    ├── Dialogs.kt           specialized dialogs (item details, sort selection)
    ├── Widgets.kt           view factories (cards, tiles, rows, breadcrumbs, permission screen)
    ├── PullRefreshLayout.kt native pull-to-refresh gesture (no AndroidX)
    ├── EntryAdapter.kt      list/grid adapter (rows with subtitles computed on demand)
    └── MiscAdapters.kt      trash, ZIP and duplicates adapters (precomputed/cached metadata)
```

- Single activity, `ListView`/`GridView` + `BaseAdapter`, edge-to-edge with insets.
- File operations run on a single IO executor; results are posted back to the main thread with
  cancellation tokens (navigation, search, trash, duplicates, ZIP). Search input is coalesced
  (150 ms) and filtering/sorting/formatting run on the IO executor.
- Folder browser and category listings (disk read or category query, plus sorting) run off the
  UI thread through `ListingState`, keyed by screen, hidden-files setting and sort order, once
  per render. Header counts and empty-folder states (empty, hidden-only, unreadable, missing)
  come from the same ready listing; toggling list/grid or changing selection reuses it without
  any new I/O. Navigation, pull-to-refresh and index invalidation discard in-flight results.
- Duplicate detection reads one attribute record per candidate (`Files.readAttributes`),
  resolves canonical paths only for files sharing a size, and reuses one SHA-256 digest and
  two buffers across the scan. Hex encoding uses a direct lookup instead of `String.format`.
  Files up to 64 KiB are hashed in a single pass (their fingerprint is the full SHA-256);
  larger files keep the 64 KiB prefix filter before the full hash. Size and modification time
  are re-checked after each read so changed files are discarded.
- The in-memory storage index (`Android` and `.thumbnails` folders excluded) is invalidated
  after every write and rebuilt on demand. Its aggregates (counts and lists per category,
  type breakdown, top 15 largest files, normalized names for search) are precomputed once at
  build time in a single pass over entries and a single pass over files, filling visible and
  all-files views together; top-15 heaps only allocate entries actually kept and discarded
  candidates allocate nothing. Scanning uses NIO (`Files.readAttributes` and
  `Files.newDirectoryStream`): one attribute read per entry, symlinks followed without loops,
  and duplicate folders/roots detected with `fileKey()`.
- Preferences (display, sort, favorites, recents) are cached in memory and kept in sync with
  `SharedPreferences` (app writes and system listener); sort settings are read in a single call.
  Validating whether favorites and recents still exist runs off the main thread, once per list
  version and per index invalidation; UI renders then read the result from memory.
- No third-party library in the APK: no AndroidX, no Material Components, no external JSON.
  JVM tests use `org.json` and Robolectric (`testImplementation` only);
  `android.useAndroidX=true` in `gradle.properties` is required only by the Robolectric test
  runtime and adds no AndroidX dependency to the app.

## Tests

Unit tests (`app/src/test/java/fr/gestionnaire/fichiers/`) — 235 JUnit 4 tests:

- `CoreTest.kt`: file types, formatting (oracle `String.format` over ~140,000 sizes, unit
  promotion on rounding), names (255-byte UTF-8 limit, truncation of long bases/emoji),
  sorting (folded name/extension keys ignoring case, accents and ligatures without `Collator`,
  type extension then name, path tie-breaker, precomputed-key equivalence with the comparator
  for all modes and directions),
  accent-insensitive search (fast normalization equivalent on ASCII and Unicode), 30-day rule,
  ZIP (creation, listing, extraction, selection, zip slip, self-excluding archive, unique
  entries for duplicate top-level names, symlink loop guard), file
  operations (unique names, copy/move into itself refused, cleanup of partial destination on
  failed copy, exact source/destination mapping of moves, per-item completion callback for
  partial batches), duplicates (content, hidden/empty files, large files with common prefix
  or differing first 64 KiB block, 64 KiB boundary, lowercase fixed-width SHA-256 hex,
  canonical path counted once even from an alias path, stale index size, oldest copy kept,
  bounds and two-phase progression, progress ending at 100% even without size groups,
  "one copy remains" safeguard), index
  queries (precomputed aggregate equivalence with
  reference semantics: empty index, single entry, folders only, all hidden, equal sizes,
  limits beyond top 15, scoped search and synthetic index, plus single-pass order, counts,
  unmodifiable collections, hidden/visible breakdown and top tie-breaks);
- `DestCodecTest.kt`, `PathRemapTest.kt`: screen codec (tab bounds, search containing `:` or
  `%` kept in the `s2:` format with legacy `s:` still decoded, unknown categories) and path
  remapping (neighboring prefixes preserved, exact path and descendants, Windows separators);
- `PrefsLogicTest.kt`: default sort migration (v0/v1 → date descending, v2 preserved), favorites/
  recents JSON (invalid entries ignored), capped recents merge, deduplicated recents after
  path remapping (most recent entry kept);
- `EntryTextsTest.kt`, `LocalEntriesTest.kt`: pure presentation texts (volume labels, file/folder
  subtitles, French counts, bounded percentages), adapter rows (`EntryRow`: full/compact
  subtitles computed on demand) and NIO local entries (files, folders, hidden items, browser
  listing: missing path, empty/hidden-only/unreadable states including a failed `listFiles()`,
  folders first and sort orders, existing favorites in order, recents without duplicates or
  folders);
- `StorageScannerTest.kt`: exact equivalence of the NIO scanner with the legacy `File.listFiles()`
  traversal on a temporary tree (entries, sizes, dates, order), nested/duplicate/missing roots in
  both orders, `DirectoryStream`/`listFiles` ordering, and symbolic links (files, folders, loops,
  broken links). The symbolic-link tests are skipped when the OS does not allow creating them
  (Windows without privilege);
- `EntryPresenceCacheTest.kt`: validated favorites/recents cache (single load per version and
  token, no disk read on the calling thread, stale result filtered, revalidation after
  invalidation, loader failure, favorites subtitle call counter);
- `ListingStateTest.kt`: off-thread screen listing state (compute only on the IO executor, single
  compute per key while ready or in flight, publish via post before listener notification,
  obsolete key/result discarded, compute failure releases loading and notifies, reset and
  invalidation-token changes clear ready and in-flight values and reschedule);
- `TrashFilesTest.kt`: trash on a temporary folder (move, deduplicated ancestor, cleaned
  orphans, corrupted index, 30-day purge, restore with renamed conflict, ghost entries without
  a stored file purged, index written after each moved item);
- `ShareAccessTest.kt`: allowed share roots (volumes, trash, app-owned external folder only),
  rejection of neighboring paths and `..` traversal;
- `FileOpsStreamTest.kt`: block stream copy (integrity, zero-length reads not treated as end of
  stream, streams left open);
- `EntryAdapterTest.kt`: adapter selection state when rows are replaced (leaving selection mode,
  dropping missing rows);
- `PaletteConsistencyTest.kt`: `Ui.kt` ("Graphite doux" theme) alignment with `colors.xml`
  and absence of literal colors in `themes.xml`;
- `NavigatorTest.kt`: pure navigation stack (push/pop, tab switching, Home/Close back behavior,
  state restore with invalid entries ignored, path remapping);
- `DialogsRobolectricTest.kt`, `MainActivityRobolectricTest.kt`, `PrefsAndroidTest.kt`,
  `TrashStoreAndroidTest.kt`, `FileShareProviderAndroidTest.kt`, `StorageAndroidTest.kt`,
  `RobolectricSmokeTest.kt`: Android tests under Robolectric 4.15.1 (`sdk=35`) — details and
  sort dialogs, real SharedPreferences and sort migration, in-memory cache consistency after
  mutations and raw writes/clear, Android trash facade, `content://` provider (URIs, read-only,
  allowlist, refused write operations), `MainActivity` flows (permission screen, Home, settings,
  sort dialog and order inversion, new folder with duplicate validation, rename with validation
  then favorites/recents remapping, delete to trash then restore, navigation, state save/restore,
  tabs, 150 ms debounced search with filtered results, search reloads exiting selection mode
  and restoring the search field, ZIP re-extraction into a new folder, asynchronous display of
  validated favorites/recents, empty and hidden-only folders with hidden-files toggle, sorted
  category screen with grid toggle reusing the ready listing, move/copy paste remapping
  favorites and recents, clipboard kept after copy for repeated pastes, partial move failure
  keeping completed remaps and the remaining clipboard, APK install permission dialog shown
  before any recent is recorded, recent recorded only after a successful launch), and
  volumes/scanner/index (exclusions, hidden files, `IndexStore` cache, refresh and invalidation
  during a scan).

Robolectric and `org.json` are declared as `testImplementation` only.
`app/src/test/resources/robolectric.properties` pins `sdk=35` to use the locally available
Android 15 jar.

## Known limitations

- APK installation and execution on a physical device are not automated (no ADB device
  connected); validation relies on the release build, JVM tests, and verification of the APK
  signature and manifest permissions.
- The launcher icon is a generic adaptive vector (folder) without a bitmap image.
- Search covers file and folder names, not file contents.
- Empty and hidden files are ignored by duplicate detection; only strictly identical contents
  are grouped (size + full SHA-256, with a 64 KiB prefix prefilter above that size).

## License

Released under the [MIT License](LICENSE) (`Copyright (c) 2026 Emellane`). You may use, copy,
modify and redistribute the app and its source code, including commercially, provided the
copyright notice and permission notice are kept in all copies or substantial portions.
