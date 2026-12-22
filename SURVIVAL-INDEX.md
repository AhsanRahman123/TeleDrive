# Survival Index — Pranto Drive (updated 2026-12-22)

Plain map of where everything lives, so the work survives even if one
machine, account, or assistant is lost. No passwords or keys are in
this file or in these public repos — ever.

## Code
- Android + old PC: github.com/AhsanRahman123/TeleDrive
  - Android rounds are branches `feat/android-vcNNN-...` (latest vc256).
  - `master` is old (Nov 2026); the real app lives on the vc branches.
- PC v2: github.com/AhsanRahman123/teledrive-v2
  - Rounds are branches `pc-fix-2.1.N-...` (latest 2.1.12).
  - Default branch `v2-redesign`.

## Installers (GitHub Releases, with SHA-256 in each release note)
- Android: android-vc249 (protected baseline), android-vc253,
  android-vc254 (phone-confirmed), android-vc255 (DO NOT INSTALL —
  duplicate sheet blocks uploads), android-vc256 (held, prerelease).
  Older: android-vc186 and earlier.
- PC v2: pc-v2.1.11 (installed), pc-v2.1.12 (held, prerelease).
- PC old: v1.6.27 / v1.6.26 (1.6.26 is the untouched fallback on his PC).
- Failed Android builds vc250/vc251 are NOT published as usable;
  they exist only as branches/history.

## Data (Telegram, private)
- Pranto Drive 1, 2, 3 and TeleDrive All Google Drive are the main
  storage channels; each has Backup 1/2/3 (12 backups), mirrored daily.
- Muse workspace files live in Pranto Drive 3 under "Muse Workspace 1".
- A survival pack (memory, notes, reports, restore guide, small app
  signing keys) is uploaded to the same private channel area.
  It is private-only: never put it on GitHub.

## Signing keys
- TeleDrive main signing key: on Pranto's PC, with a backup copy on
  his backup drive. Exact paths are in the private survival pack.
  Never delete or rotate it; new builds must sign with it to install
  over the current app.
- Small keys for his other apps: in the private survival pack.
- Passwords: his KeePass only. Nothing in GitHub, nothing in chat.

## Rebuild
- Pick the branch for the version, push, GitHub Actions builds it.
- Android APK and PC MSI come out as Actions artifacts; publish a
  Release with the file attached so it does not expire.
- Install rules: Android installs over the previous build, never
  uninstall/clear data. PC v2 installs separately from 1.6.26.
  Held/prerelease builds install only on Pranto's word.
