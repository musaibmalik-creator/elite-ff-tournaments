# Elite FF Tournaments — Android APK

The Android app is a Trusted Web Activity (TWA) wrapper around the production player website.

## Build an installable test APK

1. Open the repository's **Actions** tab.
2. Select **Build Elite FF Android APK**.
3. Select **Run workflow** on the `main` branch.
4. Wait for the workflow to finish successfully.
5. Open the completed run, then download the artifact named `elite-ff-tournaments-android-debug-test-only`.
6. Extract the ZIP and install `app-debug.apk` on an Android device. Android may ask to allow installs from the browser/file manager.

The debug APK is for device testing only. It is not the permanent public release.

## Permanent release signing

A release APK must be signed with a private keystore. Keep the keystore and all passwords private; never commit them to this repository or share them in chat.

In GitHub repository **Settings → Secrets and variables → Actions**, add these four repository secrets:

- `ANDROID_KEYSTORE_BASE64`: Base64 encoding of the release `.jks` keystore file.
- `ANDROID_KEYSTORE_PASSWORD`: keystore password.
- `ANDROID_KEY_ALIAS`: key alias.
- `ANDROID_KEY_PASSWORD`: key password.

Then run the same workflow again. When all four secrets are present, it also builds and uploads `elite-ff-tournaments-android-release`.

**Important:** Back up the keystore and passwords securely. Future APK updates must use the same signing key to update the installed app without uninstalling it. Losing the key means users may have to uninstall the old app before installing a differently signed build.

## App identity and website association

- Android package: `com.elitefftournaments.app`
- Production origin: `https://elite-ff-tournaments-nine.vercel.app`
- Player start page: `/user.html`
- Digital Asset Links file: `/.well-known/assetlinks.json`

Before distributing the release publicly, verify that the deployed Digital Asset Links fingerprints match the certificate printed by the release build, and test installation, launch, login, and push notifications on a physical Android device.
