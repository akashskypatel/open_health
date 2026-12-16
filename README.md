# Open Health

Your health data, on your own devices.

Open Health tracks sleep, activity, heart rate, HRV, and long-term trends with your Oura Ring.
Use the Android or iOS app or the local web dashboard to sync over Bluetooth and analyze your data.

<p align="center">
  <img src="docs/screenshots/overview.png" width="32%" alt="Daily overview with sleep, activity and vital trends" />
  <img src="docs/screenshots/sleep.png" width="32%" alt="Sleep report with sleep stages and overnight signals" />
  <img src="docs/screenshots/activity.png" width="32%" alt="Activity report with movement, steps and workouts" />
</p>

<p align="center"><sub>iOS · Overview, sleep and activity · Real data from a Ring 5, July 2026</sub></p>

The web dashboard also brings together local blood reports and DNA analysis.
Ring communication and portable algorithms are powered by
[open_oura](https://github.com/Th0rgal/open_oura).

## Get started

**Android** — [Install with Obtainium](https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/%7B%22id%22%3A%22md.thomas.openoura%22%2C%22url%22%3A%22https%3A%2F%2Fgithub.com%2Fakashskypatel%2Fopen_health%22%2C%22author%22%3A%22akashskypatel%22%2C%22name%22%3A%22Open%20Oura%22%2C%22additionalSettings%22%3A%22%7B%5C%22includePrereleases%5C%22%3Afalse%2C%5C%22fallbackToOlderReleases%5C%22%3Atrue%2C%5C%22filterReleaseTitlesByRegEx%5C%22%3A%5C%22%5EOpen%20Health%20for%20Android%20%5C%22%2C%5C%22apkFilterRegEx%5C%22%3A%5C%22%5Eopen-health-android-full-.*-arm64-v8a%5B.%5Dapk%24%5C%22%2C%5C%22versionExtractionRegEx%5C%22%3A%5C%22%5B0-9%5D%2B%5B.%5D%5B0-9%5D%2B%5B.%5D%5B0-9%5D%2B%24%5C%22%7D%22%7D) or [download the APK](https://github.com/akashskypatel/open_health/releases).
You can also import [obtainium.json](https://raw.githubusercontent.com/akashskypatel/open_health/main/obtainium.json) in Obtainium.
This fork publishes the Full build for ARM64 devices with Android 9 or later and Bluetooth LE.
The app appears as **Open Oura** on your device.

The APK omits LibTorch and the `.ptl` model files. Torch sleep staging, cardiovascular age,
automatic activity recognition, step-motion decoding, and illness detection (Symptom Radar)
are unavailable in this build.

**iOS** — [Build with Xcode](apps/ios/TESTFLIGHT.md) or [Xcode Cloud](apps/ios/XCODE_CLOUD.md).

**Web** — Run locally, then open [localhost:8090](http://127.0.0.1:8090):

```sh
cargo run --release -p oura-cli -- dashboard
```

[Dashboard guide](dashboard/README.md) · [Algorithms](docs/algorithms/README.md) · [Architecture](docs/clients-web-and-ios.md) · [macOS setup](docs/macos-setup.md)

MIT licensed. See [LICENSE](LICENSE).
