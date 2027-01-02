# Doctolib assistant

> [!IMPORTANT]
> **You need [Doctolib patched with Morphe](https://github.com/smtgpm/morphe-patches-smtgpm#readme).**
> The Play Store version alone won’t work. [Follow the installation guide](#installation).

Looking for a **first physiotherapy session within 2 km**? Pick the appointment types you need,
sort by the next free slot, or get an alert when a time opens up. You book in Doctolib.

[Download the APK](https://github.com/smtgpm/doctolib-assistant/releases/latest) ·
[Add to Obtainium](https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/smtgpm/doctolib-assistant)

<p>
  <img src="docs/screenshots/types.png" alt="Search by type of appointment, within 2 km" width="250">
  <img src="docs/screenshots/search.png" alt="Next slot and week of each practitioner" width="250">
  <img src="docs/screenshots/home.png" alt="Alerts, with the first slot and its type" width="250">
</p>

Choose France or Germany in **Settings → Doctolib country**. The interface is available in
English, French, German, Italian and Dutch.

> [!WARNING]
> This is an independent project. Checks use your Doctolib session. I don’t know whether
> automated checks could affect your account. Start with a few practitioners and a long interval.

## Installation

Install both apps in the same Android profile.

### 1. Patch Doctolib with Morphe

1. Install [Morphe Manager](https://morphe.software) and [add the patch source](https://morphe.software/add-source?github=smtgpm/morphe-patches-smtgpm).
   To add it manually, paste `https://github.com/smtgpm/morphe-patches-smtgpm` into Manager.
2. Find **Doctolib** in the [supported apps table](https://github.com/smtgpm/morphe-patches-smtgpm#-patched-apps) and follow its APKMirror link to download the recommended APKM bundle.
3. In Manager, select the `.apkm` from storage and patch it with the defaults.
   Keep **Allow Doctolib assistant** on and **Log network requests** off to keep health data out of logs.
   Enable **Expert mode** if you need to select a disabled patch.
4. Once the patched APK is ready, uninstall the Play Store version, install the patched APK and sign in again.
   Android requires this because the signatures differ.

To update **Doctolib**, patch the new version with the same Morphe signing key and install it over the old one.

### 2. Install Doctolib assistant

Open the [latest APK](https://github.com/smtgpm/doctolib-assistant/releases/latest) on your phone.

**Recommended for updates · [Obtainium](https://obtainium.imranr.dev).** The assistant has no Internet
permission, so it can’t check GitHub for updates. [Add the assistant to Obtainium](https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/smtgpm/doctolib-assistant)
or paste `https://github.com/smtgpm/doctolib-assistant` into **Add app**.
You can also install each new release APK over the previous one to keep your alerts.

### 3. Enable alerts

Follow the banners on the home screen. Allow notifications and unrestricted battery use for both apps.
On Android, tap the **Allow background usage** label to find **Unrestricted**. The switch alone may leave battery optimisation on.

## Search and alerts

- Choose a specialty, address and radius. Tap **Type of appointment** and select one or more options.
  Each result shows the earliest matching slot. Tap **Week** for more times.
- The empty fields suggest your last three searches and addresses per country.
- Tick practitioners or tap **Select all**, then create an alert. You can also share a profile from Doctolib.
- Fixed end dates are inclusive. Rolling alerts keep running. Change the interval in **Settings** (15 minutes minimum).
- Long-press an alert to delete several at once.

## Troubleshooting

| Problem | Try this |
|---|---|
| Missing or outdated patch | Update the source in Manager and repeat [step 1](#1-patch-doctolib-with-morphe). Germany requires patches 1.8.0 or later. |
| Doctolib refuses the assistant | Use the APK from this repository’s releases and the default `allowedCertificates` option. |
| Checks fail or time out | Check your connection and Doctolib’s battery setting. **Settings → Check history** shows the last 30 checks. |

## Privacy

I collect no data. There are no ads or trackers. Your alerts, history and settings stay on your device.
Doctolib handles searches and availability checks. Android permissions cover notifications,
resuming checks after a reboot and requesting a battery optimisation exemption.

[Build and test](docs/BUILDING.md) · [GPL-3.0](LICENSE)
