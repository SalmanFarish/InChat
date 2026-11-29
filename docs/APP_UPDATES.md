# InChat in-app updates

InChat checks the public GitHub Releases page for this repository. No backend, Firebase function, token, paid service, or background update is used.

## Publishing a release

1. Increment both `versionCode` and `versionName` in `app/build.gradle.kts`. Use a stable version such as `1.2.3`.
2. Build a release APK signed with the **same signing certificate as the installed InChat app**. Android will reject an APK signed with a different key; the in-app updater also checks the certificate before opening the installer.
3. Create a published (not draft or prerelease) GitHub Release with the matching tag, for example `v1.2.3`.
4. Upload the APK using the exact asset name `InChat.apk`.
5. Publish the release. GitHub exposes the asset SHA-256 digest through its public Releases API; InChat requires that digest before it will download the APK.

## User flow

Open **Settings → App updates → Check again**. InChat compares the stable release tag with the installed version, downloads the APK into app-private storage, verifies its SHA-256 digest, package name, version code, version name, and signing certificate, then offers the Android package installer. Android still requires the user to approve installation.

The app does not silently install, request broad storage access, or download APKs from arbitrary URLs. Only the named APK asset from this repository's GitHub release is accepted. If Android's per-app “Install unknown apps” setting is disabled, the user can choose to enable it for InChat before installing.

## Signing warning

Do not rotate or replace the signing key for an existing installation unless a valid Android signing-key upgrade/rotation process is planned. Keep the signing key private; never commit it to GitHub.
