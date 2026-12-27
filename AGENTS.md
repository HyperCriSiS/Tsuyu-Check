# Agent notes

- Language for code, comments, commits and docs: American English. UI texts: English in `values`, German in `values-de`.
- `api` is a submodule that points at HyperCriSiS/Shizuku-API.
- The app has no internet permission, and the report leaves out everything private (`Logs.clean`, `Report`). A new line in the report needs a test for what it leaves out.
- Reports of the app go to the issues of HyperCriSiS/Tsuyu, whose form `device_report.yml` the link in `Report` fills in. The issues here are for the app itself only.
- The app ID `io.github.hypercrisis.tsuyucheck` and the signing key never change. The key is not in the repository.

## README style

- Centered icon on top, title, bold tagline, one badge row (at most six).
- Every `##` heading starts with an emoji. Fixed ones: ✨ Features,
  📦 Installation, 🚀 Usage, ⚙️ Configuration, 🖼️ Screenshots,
  🩺 Troubleshooting, 💬 Support, 🙏 Credits, 📄 License. Other sections get
  a fitting emoji of their own, never one twice per file.
- Install path first, features as bullets, configuration as a table, one
  screenshot when there is a UI, GitHub alerts for warnings.

## Verified for real

A change counts as checked only when:

1. `./gradlew :app:testCheckerDebugUnitTest :app:lintCheckerDebug :app:assembleCheckerDebug` passes.
2. The app ran on an emulator or device with the service, and every touched screen and the report were looked at.

## Branches and releases

- Default branch: `main`. Pull requests are squash merged.
- A change to the README alone is pushed straight to `main`, without a pull request.
- A release is the signed APK of `:app:assembleCheckerRelease`, built with `signing.properties` in the root folder (not in the repository). Raise `versionCode` and `versionName` first. Releases need the owner's approval.

## Release notes

- Title `Tsuyu Check <version>`, one opening sentence on the theme, a closing
  line on updating.
- Plain `##` sections without emoji, only those with content.
- One change per bullet from the user's view, headline features in bold.
- No commit hashes, pull request numbers or internal refactors.
