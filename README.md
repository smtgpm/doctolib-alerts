# Doctolib assistant

> [!IMPORTANT]
> **⚠️ This app needs a patched Doctolib app**
>
> Doctolib assistant does **not** work with Doctolib from the Play Store. It has no network access
> of its own: every search and check is run **by the Doctolib app**, which must be patched with
> [Morphe](https://morphe.software) and the **Allow Doctolib assistant** patch (on by default).
>
> 👉 **Patches and how to apply them:** [morphe-patches-smtgpm](https://github.com/smtgpm/morphe-patches-smtgpm#readme)
> (open *Doctolib* in the list of patched apps) · step-by-step guide below: [1. Patch Doctolib with Morphe](#1-patch-doctolib-with-morphe)

Find the appointment you actually need on Doctolib, not just a doctor.

Doctolib's search finds practitioners by specialty and shows one visit motive for each, often not
the one you want. Doctolib assistant searches by **type of appointment**: "First session of
physiotherapy", "Shockwave session", "New patient", "Follow-up consultation"… Pick one or more,
and you get the practitioners near you who offer them, with their **next free slot** for those
very appointments.

- 🔍 **Search now**: every practitioner offering the type of appointment you chose, within the
  distance you set, with their next slot and their week of times. Sort by the earliest slot, and
  tap a time to book it in Doctolib.
- 🔔 **Or get an alert**: tick the practitioners (or "Select all") and make an alert of them. The
  app checks them in the background and notifies you as soon as one has a free slot in the period
  you chose, even with Doctolib closed.

It runs no search of its own: every request goes through the Doctolib app, patched with the
**Allow Doctolib assistant** patch of [morphe-patches-smtgpm](https://github.com/smtgpm/morphe-patches-smtgpm),
which executes Doctolib's own search requests with the app's session.

<p>
  <img src="docs/screenshots/types.png" alt="Search by type of appointment, within 2 km" width="250">
  <img src="docs/screenshots/search.png" alt="Next slot and week of each practitioner" width="250">
  <img src="docs/screenshots/home.png" alt="Alerts, with the first slot and its type" width="250">
</p>

The app is in English, French, German, Italian and Dutch (Settings → Language). It searches
Doctolib France (doctolib.fr) or Doctolib Germany (doctolib.de): pick the country in
Settings → Doctolib country (the Doctolib app is the same in both). Each practitioner keeps the
country they were found in, and a shared or pasted link of either site works whatever the
setting. Germany needs patches 1.8.0 or later (or a 1.8.0-dev prerelease).

## Privacy

- **No internet access.** The app does not have Android's internet permission, so it cannot
  connect to anything, Doctolib included: every request is run by your Doctolib app, through the
  patch. Its only permissions are notifications, starting its checks again after a reboot, and
  asking to be left out of battery optimisation.
- **No data collected.** No account, no analytics, no tracker, no ads, no crash reporting, no
  library at all besides Android itself. Your alerts, searches, recent addresses and settings
  stay on the phone, in the app's private storage, and are excluded from Android backups.
- **Nothing sent anywhere else.** The only requests made are Doctolib's own (search,
  practitioners' profiles and availabilities), made by Doctolib, to Doctolib.
- **Open source** (GPL-3.0): the code is all in this repository, and the released APKs are built
  from it by GitHub Actions.

> [!WARNING]
> Not affiliated with Doctolib. Every check is a request made by your Doctolib app, with its
> session, so while you are signed in it is made as your account. I have no idea whether Doctolib
> can notice it, or whether it can affect your account (a warning, a block, a suspension). Use it
> at your own risk, and prefer a long check interval with few practitioners.

## Installation

Two apps are needed: Doctolib patched with [Morphe](https://morphe.software), which runs the
requests, and Doctolib assistant. Both must be in the same Android profile (not one in a work
profile and the other outside).

### 1. Patch Doctolib with Morphe

1. Install **Morphe Manager** from [morphe.software](https://morphe.software).
2. Add the patch source: open
   [this link](https://morphe.software/add-source?github=smtgpm/morphe-patches-smtgpm) on the
   phone, or in Morphe Manager add `https://github.com/smtgpm/morphe-patches-smtgpm` as a patch
   source.
3. Download the Doctolib **APKM bundle** (`fr.doctolib.www`), version **5.21.0** (the version in the [patches list](https://github.com/smtgpm/morphe-patches-smtgpm#-patched-apps)), from
   [APKMirror](https://www.apkmirror.com/apk/doctolib/doctolib-prise-de-rendez-vous-en-ligne/doctolib-your-health-partner-5-21-0-release/).
   Newer versions can be patched as experimental: a patch that can't find its target stops with
   the reason.
4. In Morphe Manager, patch an app from storage and pick the `.apkm` file.
5. Patch selection: keep the defaults. **Allow Doctolib assistant** is what this app talks to.

   | Patch | Default | |
   |---|---|---|
   | Disable analytics and tracking | on | |
   | Refuse cookies and consent | on | |
   | Disable AI features | on | |
   | Disable over-the-air updates | on | Keeps the patched app as it is. |
   | **Allow Doctolib assistant** | **on** | **Keep it on**: it is what this app talks to. Keep the default of its option `allowedCertificates` (the certificate of the released APKs). |
   | Log network requests | off | Leave off: it writes your health data to the system log. |

6. **Uninstall the original Doctolib**: the patched app is signed differently, so Android does not
   install it over the Play Store one. Then install the patched app and sign in again (your
   appointments and documents are on your account, not on the phone).
7. The Play Store no longer updates Doctolib. To update, patch the newer version the same way;
   Morphe Manager signs it with the same key, so it installs over the previous one.

### 2. Install Doctolib assistant

Download the APK of the [latest release](https://github.com/smtgpm/doctolib-alerts/releases/latest)
on the phone and open it (allow installing from your browser or file manager when Android asks).

**Updates:** the app does not check for new versions itself (it has no internet access; everything
goes through Doctolib). To be notified and update in one tap, add it to
[Obtainium](https://obtainium.imranr.dev), which follows the GitHub releases:
[add Doctolib assistant to Obtainium](https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/smtgpm/doctolib-alerts),
or in Obtainium tap *Add app* and paste `https://github.com/smtgpm/doctolib-alerts`. Otherwise,
download the new APK from the releases and open it: it installs over the previous version and
keeps your alerts.

### 3. First launch

The home screen shows a yellow banner for each thing that still prevents alerts from working,
with a button to fix it:

- **Doctolib not installed / not patched with Allow Doctolib assistant**: see step 1.
- **Notifications off**: allow them, or you will not be told about slots.
- **Doctolib's battery usage**: the checks run inside Doctolib, and while the phone sleeps Android
  cuts the network of apps that are battery-optimised. *Open* leads to Doctolib's battery page:
  tap the text *Allow background usage* (not its switch), then choose *Unrestricted*.
- **This app's battery optimisation**: turn it off so that checks are not spaced out.

Then search a specialty and an address, tick the practitioners to watch, and choose the period.

### Troubleshooting

| Message | What to do |
|---|---|
| *Doctolib is not installed, or not patched with "Allow Doctolib assistant"* | Patch Doctolib with Allow Doctolib assistant turned on (step 1). |
| *The installed Doctolib was patched with an older version of the patches* | Update the patch source in Morphe Manager and patch Doctolib again. |
| *Doctolib refuses this app* | This app is signed with another key than the one in the patch option: use the released APK, or put your key's digest in `allowedCertificates` (see [Building](#building)). |
| *Doctolib does not answer* / *Failed to fetch* in checks | Set Doctolib's battery usage to *Unrestricted* (step 3), and check the connection. |

## Search

1. Type a specialty or a name and pick one of Doctolib's suggestions, then type an address and pick
   one of Doctolib's places (that validates it); the last 3 addresses picked are suggested before
   you type. Choose a **max distance** under the address (2 km by default).
2. The results come closest first, 20 at a time, with their distance, visit motive, whether they
   take new patients and their next free slot. Results past the max distance are never loaded.
3. **Type of appointment**: Doctolib gives one visit motive per practitioner, often not the one you
   need. This button reads the profiles of the results (one request each, once) and shows every
   type of appointment they offer as chips, most offered first, with a filter field. Tap one or
   more ("First session of physiotherapy", "Shockwave session"…): only the practitioners offering
   one of them stay, each with its first slot among those types.
4. "Week" opens a practitioner's seven days with the times, as in Doctolib, with arrows to the next
   weeks; tapping a time opens the profile in Doctolib to book it. "Sort" puts the earliest slots
   first.
5. To be notified instead, tick practitioners ("Select all" ticks every one shown) and make an
   alert of them. A practitioner offering several of the chosen types is watched for all of them.

## Alerts

An alert is a named group of practitioners and a period:

- within the next N days,
- until a date, included,
- or between two dates, both included.

You are notified when one of its practitioners has a free slot in that period, and again only
when the set of practitioners/days changes. Tapping the notification opens the earliest one in
Doctolib; "View the alert" opens it. Alerts whose period is over are no longer checked.

To delete alerts, tap "Delete" on one in the home screen, or long press one to select it, tap
others to add them, and delete them together.

Practitioners are added to an alert by:

- **Search** (above): the practitioners ticked, with the chosen types of appointment. Picking a
  practitioner or practice in the suggestions adds it directly.
- **Link**: paste a profile link, or use Doctolib's Share button → *Doctolib assistant*, then pick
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
