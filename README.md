# Doctolib alerts

Companion app that watches Doctolib for free appointment slots and notifies you, without Doctolib
being open. It runs no search of its own: every request goes through the Doctolib app, patched with
the **Availability service** patch of [morphe-patches-smtgpm](https://github.com/smtgpm/morphe-patches-smtgpm), which executes
Doctolib's own search requests with the app's session.

<p>
  <img src="docs/screenshots/home.png" alt="Alerts" width="200">
  <img src="docs/screenshots/search.png" alt="Doctolib's suggestions" width="200">
  <img src="docs/screenshots/address.png" alt="Address" width="200">
  <img src="docs/screenshots/motives.png" alt="Types of appointment" width="200">
</p>

The app is in English, French, German, Italian and Dutch (Settings → Language). It searches
Doctolib France (doctolib.fr) or Doctolib Germany (doctolib.de): pick the country in
Settings → Doctolib country (the Doctolib app is the same in both). Each practitioner keeps the
country they were found in, and a shared or pasted link of either site works whatever the
setting. Germany needs patches 1.8.0 or later (or a 1.8.0-dev prerelease).

> [!WARNING]
> Not affiliated with Doctolib. Every check is a request made by your Doctolib app, with its
> session, so while you are signed in it is made as your account. I have no idea whether Doctolib
> can notice it, or whether it can affect your account (a warning, a block, a suspension). Use it
> at your own risk, and prefer a long check interval with few practitioners.

## Installation

Two apps are needed: Doctolib patched with [Morphe](https://morphe.software), which runs the
requests, and Doctolib alerts. Both must be in the same Android profile (not one in a work
profile and the other outside).

### 1. Patch Doctolib with Morphe

1. Install **Morphe Manager** from [morphe.software](https://morphe.software).
2. Add the patch source: open
   [this link](https://morphe.software/add-source?github=smtgpm/morphe-patches-smtgpm) on the
   phone, or in Morphe Manager add `https://github.com/smtgpm/morphe-patches-smtgpm` as a patch
   source.
3. Download the Doctolib **APKM bundle** (`fr.doctolib.www`), version **5.19.0**, from
   [APKMirror](https://www.apkmirror.com/apk/doctolib/doctolib-prise-de-rendez-vous-en-ligne/doctolib-your-health-partner-5-19-0-release/).
   Newer versions can be patched as experimental: a patch that can't find its target stops with
   the reason.
4. In Morphe Manager, patch an app from storage and pick the `.apkm` file.
5. Patch selection. **Availability service** is off by default, and Morphe Manager only lets you
   turn on a patch that is off by default in **Expert mode**: enable it in Morphe Manager's
   settings first.

   | Patch | Default | |
   |---|---|---|
   | Disable analytics and tracking | on | |
   | Refuse cookies and consent | on | |
   | Disable AI features | on | |
   | Disable over-the-air updates | on | Keeps the patched app as it is. |
   | **Availability service** | **off** | **Turn it on**: it is what this app talks to. Keep the default of its option `allowedCertificates` (the certificate of the released APKs). |
   | Log network requests | off | Leave off: it writes your health data to the system log. |

6. **Uninstall the original Doctolib**: the patched app is signed differently, so Android does not
   install it over the Play Store one. Then install the patched app and sign in again (your
   appointments and documents are on your account, not on the phone).
7. The Play Store no longer updates Doctolib. To update, patch the newer version the same way;
   Morphe Manager signs it with the same key, so it installs over the previous one.

### 2. Install Doctolib alerts

Download the APK of the [latest release](https://github.com/smtgpm/doctolib-alerts/releases/latest)
on the phone and open it (allow installing from your browser or file manager when Android asks).

**Updates:** the app does not check for new versions itself (it has no internet access; everything
goes through Doctolib). To be notified and update in one tap, add it to
[Obtainium](https://obtainium.imranr.dev), which follows the GitHub releases:
[add Doctolib alerts to Obtainium](https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/smtgpm/doctolib-alerts),
or in Obtainium tap *Add app* and paste `https://github.com/smtgpm/doctolib-alerts`. Otherwise,
download the new APK from the releases and open it: it installs over the previous version and
keeps your alerts.

### 3. First launch

The home screen shows a yellow banner for each thing that still prevents alerts from working,
with a button to fix it:

- **Doctolib not installed / not patched with Availability service**: see step 1.
- **Notifications off**: allow them, or you will not be told about slots.
- **Doctolib's battery usage**: the checks run inside Doctolib, and while the phone sleeps Android
  cuts the network of apps that are battery-optimised. *Open* leads to Doctolib's battery page:
  tap the text *Allow background usage* (not its switch), then choose *Unrestricted*.
- **This app's battery optimisation**: turn it off so that checks are not spaced out.

Then search a specialty and an address, tick the practitioners to watch, and choose the period.

### Troubleshooting

| Message | What to do |
|---|---|
| *Doctolib is not installed, or not patched with "Availability service"* | Patch Doctolib with Availability service turned on (step 1). |
| *The installed Doctolib was patched with an older version of the patches* | Update the patch source in Morphe Manager and patch Doctolib again. |
| *Doctolib refuses this app* | This app is signed with another key than the one in the patch option: use the released APK, or put your key's digest in `allowedCertificates` (see [Building](#building)). |
| *Doctolib does not answer* / *Failed to fetch* in checks | Set Doctolib's battery usage to *Unrestricted* (step 3), and check the connection. |

## Alerts

An alert is a named group of practitioners and a period:

- within the next N days,
- before a date,
- or between two dates.

You are notified when one of its practitioners has a free slot in that period, and again only
when the set of practitioners/days changes. Tapping the notification opens the earliest one in
Doctolib; "View the alert" opens it. Alerts whose period is over are no longer checked.

Practitioners are added to an alert by:

- **Search**: type a specialty or a name and pick one of Doctolib's suggestions, then type an
  address and pick one of Doctolib's places (that validates it). The results come closest first,
  20 at a time, with their distance, visit motive and whether they take new patients; tick the
  ones to watch. Picking a practitioner or practice in the suggestions adds it directly.
- **Type of appointment** (optional, in the search): Doctolib's search gives one visit motive
  per practitioner, often not the one you need (a follow-up, a massage). The button reads the
  profiles of the results loaded (one request each, once) and lists every motive they offer,
  most offered first, with a filter field; tick one or more ("First session of physiotherapy",
  "First consultation of physiotherapy"…). Only the practitioners offering one of them are then
  shown, each with the matching motive.
- **Link**: paste a profile link, or use Doctolib's Share button → *Doctolib alerts*, then pick
  the visit motive. The motive of a practitioner already in an alert can be changed with the
  "Change" link next to it.

Checks run with `JobScheduler` every 30 minutes, 1 hour, 6 hours or a custom interval (15 minutes
at least; the system may delay them), with a 0.3 s pause between two practitioners. "Check"
starts one right away. Settings → Check history lists the last 30 checks.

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
