# ESPORTIX — Native Android App

The player app is an original Android application built with Kotlin and Jetpack Compose. It does not use a Trusted Web Activity, WebView, or another app's interface as a template.

## Native features in this build

- Native animated splash, premium black-and-gold login, signup, password reset, and saved Supabase session refresh
- Premium native Compose styling across Home, Matches, Wallet, My Tournaments, Leaderboard, Profile, Notifications, Invite Friends, Support, and Terms screens
- Native bottom navigation, responsive scrolling layouts, and edge-to-edge Android system bars
- Home, tournament list, slot selection, wallet payment through the existing join RPC, and player profile
- Native wallet deposits through FamGateway dynamic UPI orders, signed webhook verification, automatic wallet credit, payment-status refresh, deposit history, and the existing manual UPI fallback
- Withdrawals through the existing secure withdrawal RPC, 4% fee, transaction history, and delayed bank-statement PDF upload
- Leaderboard, player statistics, referral sharing, tournament history, and secure room-detail access
- Notification inbox and account notification preferences

The existing web player app and separate admin panel remain unchanged. Tournament and wallet data continue to use the existing Supabase project and its RLS policies/RPCs.

## Build an installable test APK

1. Open the repository's **Actions** tab.
2. Select **Build ESPORTIX Android APK**.
3. Select **Run workflow** on the `main` branch.
4. Wait for the workflow to finish successfully.
5. Open the completed run and download `esportix-android-release` for the permanently signed APK, or `esportix-android-debug-test-only` for a debug-only test build.

The debug APK is for testing only. It cannot update a release-signed installation.

## Permanent release signing

A release APK must be signed with the private keystore. Keep the keystore and all passwords private; never commit them to this repository or share them in chat.

In GitHub repository **Settings → Secrets and variables → Actions**, the following repository secrets must be configured:

- `ANDROID_KEYSTORE_BASE64`: Base64 encoding of the release `.jks` keystore file.
- `ANDROID_KEYSTORE_PASSWORD`: keystore password.
- `ANDROID_KEY_ALIAS`: key alias.
- `ANDROID_KEY_PASSWORD`: key password.

The workflow builds and verifies the release certificate when all four secrets are present. It publishes the native beta APK separately from the existing production download. The production `android-latest` release remains gated until native release readiness is explicitly enabled.

**Important:** Back up the keystore and passwords securely. Future APK updates must use the same signing key to update the installed app without uninstalling it.

## App identity

- Android package: `com.elitefftournaments.app`
- Display name: `ESPORTIX`
- Native framework: Kotlin + Jetpack Compose
- Backend: existing Supabase project

## Remaining release integration

Native inbox and notification preferences are implemented. Native push delivery still requires registering the Android package in Firebase and adding its matching `google-services.json` and Firebase Messaging setup. The existing browser push setup does not automatically become Android-native push.

Before making a production release, test login/signup, password recovery, wallet deposit/withdrawal, screenshot/PDF uploads, tournament slot payment, room-release timing, notifications, and update installation on a physical Android device.
