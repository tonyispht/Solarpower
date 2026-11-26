# Solar Power

Live monitor for a solar panel connected to an Android phone's USB-C charging port.
Built for a rooted phone (tested target: OnePlus 13r on LineageOS) but works unrooted with reduced detail.

**Features:** live watts / volts / amps gauge, battery charge power and estimated phone load,
battery temperature and time-to-full, 1 m to 24 h scrubbable charts, daily Wh totals and peaks,
CSV log export, alerts (connect/disconnect, low power, hot battery), foreground service so it keeps
logging with the screen off, and a sysfs explorer to pick the right charger files for any phone.

## Build

Pushing to `main` runs the GitHub Actions workflow, which builds the APK and publishes it under
**Releases**. Locally: `gradle assembleRelease` (Gradle 8.7, JDK 17, Android SDK 34).
The APK is signed with the bundled fixed key so new releases install over old ones.
