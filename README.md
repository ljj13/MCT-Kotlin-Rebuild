# MIFARE Classic Tool — Kotlin Rebuild

[![Version](https://img.shields.io/badge/version-v1.4.0%20RC-blue.svg)](https://github.com/ljj13/MCT-Kotlin-Rebuild/releases)
[![License: GPL v3](https://img.shields.io/badge/license-GPLv3-blue.svg)](LICENSE.txt)
[![Kotlin](https://img.shields.io/badge/kotlin-2.2.10-purple.svg)](https://kotlinlang.org)
[![Compose Material 3](https://img.shields.io/badge/UI-Compose%20Material%203-4285F4.svg)](https://developer.android.com/jetpack/compose)
[![minSdk](https://img.shields.io/badge/minSdk-21%20(Android%205.0)-orange.svg)](https://developer.android.com)

An Android NFC app for reading, writing and analyzing MIFARE Classic RFID tags — rewritten in
**Kotlin** with a **Jetpack Compose Material 3** UI on top of upstream MCT 4.3.1.

> Independent modernization fork of [ikarus23/MifareClassicTool](https://github.com/ikarus23/MifareClassicTool)
> by Gerhard Klostermeier. Licensed under **GPLv3**.

*中文说明：[README.zh-CN.md](README.zh-CN.md)*

---

## Features

**Card operations**

- Read MIFARE Classic 1K / 4K with dictionary-attack key mapping (Key A / Key B).
- Write blocks, whole dumps, factory format, value blocks (increment / decrement / restore).
- Write block 0 on magic tags (Gen2 / CUID); BCC handling; UID clone workflow (no writing to normal tags).
- Save, edit, share and diff dumps; export/import key and dump files.

**Analysis & tools**

- **M1 semantic diagnostics** — read-only, offline sector/block analysis: capacity, AC verdicts,
  value blocks, unknown-key sectors, sanitized report export (see [docs/m1](docs/m1)).
- **Semantic diff** — sector-aware dump comparison with byte-level highlighting.
- Tag Info (SAK/ATQA/ATS matrix), BCC calculator, access-condition matrix, value-block codec,
  hex/ASCII/dec converter, UID log.

**Card Library** (`v1.1.0`)

- Local-only card records: name, notes, folder, custom tags, favourite, access time.
- Immutable snapshot history per card (`SHA-256` + diagnostic summary), restore-by-new-version.
- Search / filter / sort over metadata only — never indexes dump content or keys.
- Non-destructive import of existing dump files, dry-run preview, duplicate detection.
- Trash with explicit purge, orphan/missing file detection and a startup consistency check.
- Password-protected `.mctbackup` archives: AES-256-GCM + PBKDF2-HMAC-SHA256 (210k rounds),
  authenticated manifest, verified restore preview with skip / keep-both / dedupe / overwrite.
- Library data lives in app-private storage (`filesDir/library`); no account, no cloud, no network.
  An on-screen lock (biometric / device credential) is **not implemented** — see Known limitations.

**File management & analysis center** (`v1.3.0`)

- Library workspace: list/grid modes, multi-select/select-all/invert, sort by name/size/date/type,
  structured search and combined filters, folders, tags, notes, favourites and explicit confirmations.
- Batch SAF import/export with review, integrity/duplicate checks and per-item outcomes; batch rename,
  notes, tags and trash/restore/purge with progress, cooperative cancellation and partial-failure reporting.
- Local read-only analysis sharing the existing dump/M1/editor semantics: format and structure checks,
  capacity/sector/block evidence counts, readable health summaries, history trends and batch checks.
- Unified Analysis & Report Center: single-file, integrity, snapshot-diff and batch summaries with
  preview and HTML / PDF / Markdown / JSON export; reports are sanitized by default and never uploaded.
- Duplicate detection is advisory only (SHA-256 metadata); suspected duplicates are never deleted
  automatically, and every delete or purge requires an explicit confirmation.

**Compatibility & performance** (`v1.4.0` release candidate)

- SQL-aggregated library summaries and direct conditional snapshot renames reduce batch rename and
  large-library overhead; path canonicalization and hexadecimal encoding avoid repeated allocations.
- Draft persistence moved off the main-thread `onCleared` path; lifecycle-unbounded ViewModels no
  longer retain Activity contexts through lazy repository getters. Drafts now use atomic replacement
  with recovery tests for interrupted writes, corrupt entries and external source changes.
- Android 12+ exported rules tightened, NFC hardware marked optional, launcher monochrome layer
  added, backup extraction rules declared, and HCE diagnostics remain Debug-only.
- Additional Simplified Chinese, Traditional Chinese and English resources cover editor, Diff 2.0,
  HCE diagnostics, library detail/backup/trash/import/compare dialogs and sanitized report bodies.
- Final candidate checks: 222 JVM tests, 86 Android instrumentation tests on API 36, and
  representative launch/SAF/tool checks on API 21, 23, 29, 31, 35 and 36. Lint is 0 errors /
  91 warnings; Release R8 remains deferred.
- Unreleased candidate: version `1.4.0` (`82`), not yet merged to `master` or published as a
  GitHub Release; production signing is handed off to the Windows signing environment. See
  `TASK_REPORT.md` for measured results and remaining limitations.

**Professional Editor** (`v1.2.0`)

- Dedicated document model (`EditorDocument / Block / Sector / Selection / History`) that keeps
  unread blocks, vendor blocks and structural anomalies distinct — unknown data is never rendered
  or edited as `0x00`.
- Offset + HEX + ASCII editor with sector/block headers, current selection, modified-block markers,
  read-only toggle and a per-screen-width layout (8 or 16 bytes per row).
- Bounded undo / redo history (200 steps or 100 000 changed bytes), "restore to opened state",
  dirty-baseline reset after save, no-op edits rejected.
- Draft protection: autosave every 8 s to app-private storage via the atomic file store, crash /
  process-death recovery, explicit discard, exit confirmation.
- Structure overview grid (data / value / trailer / manufacturer) with jump-to-block, HEX and ASCII
  search with match navigation, offset / sector / block jumps.
- **Data Inspector**: HEX / ASCII / Binary / UInt8·16·32·64 / Int8·16·32·64 (LE + BE) / UTF-8,
  refreshed live with the selection, never zero-padded, sensitive bytes masked by default, copyable.
- **Diff 2.0**: read-only comparison of two local files or library snapshots — HEX/ASCII side by side,
  changed-byte highlights, SAME / CHANGED / UNKNOWN / ONE_SIDED stats, only-differences and
  per-sector filters, change navigation, masked by default, sanitized report export.
- Card Library round-trip: open the current snapshot editable or a historical snapshot read-only,
  then save the result as a **new** snapshot (immutable history, `SHA-256` dedupe, transaction).

**UI**

- Material 3 with light/dark themes and a full vector icon set.
- English, Simplified and Traditional Chinese; in-app offline help (WebView).
- Locale switching through `AppCompatDelegate` ("follow system" by default).

**Safety boundaries kept from upstream**

- The `WriteTag` write state machine, retry sequences and key fallback are unchanged.
- `DumpEditor` keeps its multi-threaded native view core.
- HCE-related experiments are read-only observers and never participate in a release build.

---

## Download & install

Grab the latest APK from [Releases](https://github.com/ljj13/MCT-Kotlin-Rebuild/releases):

| Version | versionCode | Notes |
|---|---|---|
| **v1.4.0 RC** | 82 | Compatibility & performance candidate (not yet published) |
| **v1.3.0** | 81 | File management & Analysis Center: batch workflows, duplicate/integrity checks, local analysis, sanitized reports (latest stable release) |
| v1.2.0 | 80 | Professional Editor: document model, undo/redo, draft recovery, Data Inspector, Diff 2.0, library round-trip |
| **v1.1.0** | 79 | Card Library: local card records, immutable history, encrypted backup |
| v1.0.2 | 77 | Home status card productization |
| v1.0.1 | 73 | Audit fixes + UI modernization |
| v1.0.0 (4.3.1) | 71 | First Kotlin rebuild |

- Requires **Android 5.0 (API 21)** or newer.
- NFC hardware must support MIFARE Classic — NFC support alone is not enough.
  See [compatible](docs/COMPATIBLE_DEVICES.md) / [incompatible](docs/INCOMPATIBLE_DEVICES.md) lists.
- Release APKs are signed with the project key; verify `SHA256SUMS.txt` and the certificate
  `1B:5D:A7:2B:...` before installing.
- v1.3.0 is latest on the [v1.3.0 release page](https://github.com/ljj13/MCT-Kotlin-Rebuild/releases/tag/v1.3.0).

An experimental **HCE frame diagnosis** screen exists in **Debug builds only** (used to prove why a
phone cannot emulate MIFARE Classic). It is stripped from release builds — see [docs/experiment](docs/experiment).

---

## Build

Requirements: JDK 17, Android SDK 35, Windows PowerShell 7 (for the helper scripts).

```powershell
cd "Mifare Classic Tool"
.\gradlew.bat :app:testDebugUnitTest    # unit tests
.\gradlew.bat :app:assembleDebug        # debug APK
```

Or use the project entry point from the repository root:

```powershell
.\build_all.ps1 -Target Debug      # debug APK + unit tests
.\build_all.ps1 -Target Release    # signed release APK
.\build_all.ps1 -Target VerifyOnly # verify existing artifacts
```

Signing setup is documented in [docs/build/BUILD_SIGNING_GUIDE.md](docs/build/BUILD_SIGNING_GUIDE.md)
(credentials are stored with Windows DPAPI; nothing secret is committed).

---

## Repository layout

```
.
├── Mifare Classic Tool/     Android project (Gradle: :app, :verifier)
├── docs/                    documentation (see docs/README.md)
│   ├── m1/                  MIFARE Classic semantic diagnostics series
│   ├── ui/                  UI consolidation reports
│   ├── build/               signing & build guide
│   ├── experiment/          HCE frame-diagnosis experiment notes
│   ├── history/             long-running task notes
│   ├── legacy/              upstream changelog
│   └── screenshots/         UI screenshots
├── metadata/                store listing assets (upstream)
├── tools/                   dump/key converter scripts (upstream)
├── build_all.ps1            build & release entry point
├── CHANGELOG.md             version history
└── SHA256SUMS.txt           published artifact checksums
```

---

## Documentation

| Document | Contents |
|---|---|
| [docs/README.md](docs/README.md) | Documentation index |
| [docs/m1](docs/m1) | M1 semantic diagnostics research, audits and reports |
| [docs/ui](docs/ui) | UI consolidation report |
| [docs/build/BUILD_SIGNING_GUIDE.md](docs/build/BUILD_SIGNING_GUIDE.md) | Release signing, keystore and DPAPI setup |
| [docs/experiment/hce-frame-diagnosis.md](docs/experiment/hce-frame-diagnosis.md) | Why a phone cannot emulate MIFARE Classic |
| [docs/PRIVACY_POLICY.md](docs/PRIVACY_POLICY.md) | Privacy policy |
| [CHANGELOG.md](CHANGELOG.md) | Changelog (upstream history in [docs/legacy](docs/legacy)) |

---

## Known limitations

- **No app lock.** The planned biometric / device-credential lock was never implemented; the library
  relies on app-private storage and the OS sandbox. Earlier drafts of this README and of the
  `v1.1.0-pre.1` notes described it as shipped — that was wrong and is corrected here.
- Backup export / restore and the SAF round-trip are covered by unit tests and emulator verification,
  but have not been walked through on a physical device by hand yet.
- Data Inspector masking is based on manufacturer-block UID and trailer key positions; it may mask more
  than necessary, never less.
- Performance benchmarks use synthetic data on the JVM (1K/4K); no on-device profile or Compose frame
  timing has been measured.

---

## License & credits

- Original project: [ikarus23/MifareClassicTool](https://github.com/ikarus23/MifareClassicTool) —
  Gerhard Klostermeier, SySS GmbH / Aalen University (2012–2024), GPLv3.
- Kotlin rebuild: [ljj13/MCT-Kotlin-Rebuild](https://github.com/ljj13/MCT-Kotlin-Rebuild).
- License: [GNU General Public License v3.0](LICENSE.txt).
