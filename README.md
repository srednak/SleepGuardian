# Sleep Guardian

Android TV app that helps you avoid falling asleep in front of the TV.

During a schedule you choose (for example 22:30–06:00 on selected weekdays),
the app asks whether you are still awake. If you do not respond, it tries to put
the TV box into standby. Remote activity during the window postpones the next check.

Everything runs locally on the device — no cloud service, Home Assistant, MQTT, or HTTP API.

The UI follows the device language (English and Swedish).

## Features

- Weekday selection and overnight time windows
- Overlay prompt with countdown
- Snooze after “Keep watching” or remote use
- Standby via accessibility service
- Restarts after reboot

With no weekdays selected, the guardian is off.

## Requirements

- Android TV (Leanback), API 24+
- Overlay permission (`SYSTEM_ALERT_WINDOW`) — often granted via ADB on TV boxes
- Accessibility: enable **Sleep Guardian** once (standby + remote detection)

Package ID: `com.sleepguardian.tv`

## Build and install

Debug:

```bash
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell appops set com.sleepguardian.tv SYSTEM_ALERT_WINDOW allow
```

Release (requires your own signing configuration in `app/build.gradle`):

```bash
./gradlew :app:assembleRelease
```

## First run

1. Open the app.
2. Grant overlay permission if prompted (ADB command above on many boxes).
3. Enable the accessibility service when asked (Settings → Accessibility → Sleep Guardian).
4. Select active days and times.

## Logging

```bash
adb logcat -s StandbyAction:* StandbyA11y:* GuardianService:*
```

Press the version number (bottom right) to open a small debug menu
(test dialog / test standby).
