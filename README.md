# Doctolib alerts

Companion app that watches Doctolib for free appointment slots and notifies you, without Doctolib
being open. It runs no search of its own: every request goes through the Doctolib app, patched with
the **Availability service** patch of [morphe-patches-smtgpm](https://github.com/smtgpm/morphe-patches-smtgpm), which executes
Doctolib's own search requests with the app's session.

<p>
  <img src="docs/screenshots/home.png" alt="Alerts" width="250">
  <img src="docs/screenshots/search.png" alt="Doctolib's suggestions" width="250">
  <img src="docs/screenshots/address.png" alt="Address" width="250">
</p>

The app is in English, French, German, Italian and Dutch. It searches Doctolib France
(doctolib.fr) only, like the patched app.

## Alerts

An alert is a named group of practitioners and a period:

- within the next N days,
- before a date,
- or between two dates.

You are notified when one of its practitioners has a free slot in that period, and again only
when the set of practitioners/days changes. Tapping the notification opens the earliest one in
Doctolib; "Voir l'alerte" opens the alert. Alerts whose period is over are no longer checked.

Practitioners are added to an alert by:

- **Search**: type a specialty or a name and pick one of Doctolib's suggestions, then type an
  address and pick one of Doctolib's places (that validates it). The results come closest first,
  20 at a time, with their distance, visit motive and whether they take new patients; tick the
  ones to watch. Picking a practitioner or practice in the suggestions adds it directly.
- **Link**: paste a profile link, or use Doctolib's Share button → *Doctolib alerts*, then pick
  the visit motive.

Checks run with `JobScheduler` every 30 minutes, 1 hour, 6 hours or a custom interval (15 minutes
at least; the system may delay them), with a 1.5 s pause between two practitioners.

## Setup

1. In Morphe Manager, add the patch source `https://github.com/smtgpm/morphe-patches-smtgpm` and
   patch Doctolib with **Availability service** (off by default) and the other patches you want.
   Keep the default of its option `allowedCertificates`: it is the certificate of the released APKs.
2. Install the APK of the [latest release](https://github.com/smtgpm/doctolib-alerts/releases/latest).
3. Open the app and follow the banners: allow notifications, and set Doctolib's battery usage to
   *Unrestricted* (Doctolib runs the requests, and Android cuts its network while the phone sleeps).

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

## Code

| Class | Role |
|---|---|
| `DoctolibClient` | Binds to Doctolib's service, blocking `get`/`post`. |
| `DoctolibApi` | Suggestions, places, search, availabilities and profile requests. |
| `Checker` | Checks each alert, deduplicates and notifies. |
| `CheckJobService` | Periodic and immediate jobs. |
| `Alert` | Model (alert, period, practitioners) and storage (SharedPreferences). |
| `MainActivity` | Alert list, interval, share target. |
| `AlertActivity` | One alert: period, practitioners. |
| `SearchActivity` | Search with Doctolib's suggestions and selection of results. |
| `Ui` | Layout helpers, period dialog, profile link → visit motive. |

## License

[GPL-3.0](LICENSE), like [morphe-patches-smtgpm](https://github.com/smtgpm/morphe-patches-smtgpm).
