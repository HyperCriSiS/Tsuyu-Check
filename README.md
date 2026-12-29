<p align="center"><img src="docs/icon.svg" alt="Tsuyu Check icon" width="128"></p>

# Tsuyu Check

**Companion app for Tsuyu and Shizuku. Tests whether the one installed on your phone works, and puts the results into a report.**

[![CI](https://github.com/HyperCriSiS/Tsuyu-Check/actions/workflows/ci.yml/badge.svg)](https://github.com/HyperCriSiS/Tsuyu-Check/actions/workflows/ci.yml)
[![Release](https://img.shields.io/github/v/release/HyperCriSiS/Tsuyu-Check?label=Release)](https://github.com/HyperCriSiS/Tsuyu-Check/releases/latest)
[![License](https://img.shields.io/github/license/HyperCriSiS/Tsuyu-Check)](LICENSE)

Some problems exist only on devices of certain manufacturers. This small app tests the service of [Tsuyu](https://github.com/HyperCriSiS/Tsuyu) on your device and writes a report that helps to find them. It also works with Shizuku and other forks. What only Tsuyu offers is then shown as not available.

> [!IMPORTANT]
> Tsuyu or Shizuku has to be installed and running. Tsuyu Check needs Android 7.0 or later.

## ✨ Features

- **Full test:** takes you through the three tests below, one after the other. Start it in the evening, because the last one runs until the next morning.
- **Quick test:** calls the functions that apps use, in less than a minute.
- **Restart test:** you restart the device, and the app notes whether the service came back and after how many seconds.
- **Night test:** looks about every half hour whether the service still runs, until seven in the morning and for at least six hours.
- **Report:** read it, then copy it, share it or open it as an issue on GitHub. Nothing is sent on its own, and the app has no internet access.

## 📦 Installation

<a href="https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/%7B%22id%22%3A%22io.github.hypercrisis.tsuyucheck%22%2C%22url%22%3A%22https%3A%2F%2Fgithub.com%2FHyperCriSiS%2FTsuyu-Check%22%2C%22author%22%3A%22HyperCriSiS%22%2C%22name%22%3A%22Tsuyu%20Check%22%7D"><img src="docs/badge_obtainium.png" alt="Get it on Obtainium" height="48"></a>

Or download the APK from the [latest release](https://github.com/HyperCriSiS/Tsuyu-Check/releases/latest) and open it on your device.

## 🚀 Usage

1. Start the service in Tsuyu and turn on **Start on boot** there.
2. Open Tsuyu Check and allow its request for access.
3. Tap **Start full test**. The single tests are under **Show single tests**.
4. Leave airplane mode off during the night, because it can end the service.
5. Open the report and tap **Create a GitHub report**. The form of Tsuyu opens in your browser with the report filled in, and only you can submit it.

## 🖼️ Screenshots

<img src="docs/screenshot.png" alt="The full test, and a report" width="560">

## 📱 What it changes on the device

- The small app **Tsuyu Check test app** is there during the quick test only. Other apps are not touched.
- To see whether apps can change protected settings, the quick test sets the animation speed to 1x for a moment and then back to what it was.
- If the test is cut off, for example by a restart, Tsuyu Check cleans up the next time you open it while the service runs.

## 🔒 What the report contains

- The versions of the app and the service, how the service was started, and whether it starts on boot.
- Manufacturer, brand and model, the Android version with its build number and security patch.
- The results, and the technical lines of failed checks.
- The settings for debugging, USB and battery that decide whether the service lives, and how the last processes of its app ended.
- Lines of the system log about debugging, USB and the service: from the last hour, from the restart, from a quick test that failed, and from the time before the service ended at night.

Names of other apps, networks, devices and files, keys, accounts and addresses are replaced before you see the log. Times count from the start of a test, so no time zone shows. You see the whole report before you copy or share it. Please read it once: whatever you post on GitHub is public.

## 💬 Support

- **What the app found** about Tsuyu or Shizuku on your device belongs into the [issues of Tsuyu](https://github.com/HyperCriSiS/Tsuyu/issues/new?template=device_report.yml). The button in the report opens the right form.
- **Problems of Tsuyu Check itself**, such as a crash or a test that does not end, belong into the [issues here](https://github.com/HyperCriSiS/Tsuyu-Check/issues).

## 📄 License

Apache 2.0. See [LICENSE](LICENSE).
