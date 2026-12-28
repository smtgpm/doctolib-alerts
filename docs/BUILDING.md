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

A merge or direct push to `main` that changes app code, resources or Gradle files
automatically publishes a signed APK. Documentation, tests and workflow changes alone
do not trigger a release. The workflow runs unit tests and verifies the signing certificate
before publishing the APK and tagging the exact commit it built.

The highest stable tag is the starting point. Since that tag, a breaking change
(`feat!:` or `BREAKING CHANGE:`) bumps the major version, a `feat:` or `feat(scope):`
bumps the minor version, and other changes bump the patch version. For squash merges,
use the appropriate prefix in the squash commit title.

You can still push a `vX.Y.Z` tag manually to choose a version.
The workflow needs the repository secret
`ALERTS_KEYSTORE_BASE64` (`base64 -w0 alerts.keystore`), and `ALERTS_KEYSTORE_PASSWORD`,
`ALERTS_KEY_ALIAS`, `ALERTS_KEY_PASSWORD` when they differ from the defaults.
