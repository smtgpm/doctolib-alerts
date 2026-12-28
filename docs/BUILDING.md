# Building Doctolib assistant

Run the local tests and Android lint with `./gradlew :app:testDebugUnitTest :app:lintDebug`.

## Building

```bash
ANDROID_HOME=~/Android/Sdk ./gradlew :app:assembleRelease
adb install app/build/outputs/apk/release/app-release.apk
```

The build is signed with `alerts.keystore` (not in the repository). To sign with another key, pass
`-PalertsKeystore=… -PalertsKeystorePassword=… -PalertsKeyAlias=… -PalertsKeyPassword=…` and put
its digest in the patch option (`keytool -list -v -keystore … | grep SHA256`, without colons,
lower case).

## Releases

Pushing a tag `vX.Y.Z` runs `.github/workflows/release.yml`: it builds the APK with version X.Y.Z,
signs it and publishes it as a GitHub release. It needs the repository secret
`ALERTS_KEYSTORE_BASE64` (`base64 -w0 alerts.keystore`), and `ALERTS_KEYSTORE_PASSWORD`,
`ALERTS_KEY_ALIAS`, `ALERTS_KEY_PASSWORD` when they differ from the defaults.
