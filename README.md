# Task Master

Modern Compose task manager: launched-app counter, RAM pie chart, internal + SD storage, user/system
app lists with CPU/RAM chips, multi-select, quick kill, and automated force-stop.

## Build
Open this folder in Android Studio (Koala or newer) → let Gradle sync → Run.
(Android Studio generates the Gradle wrapper jar for you.)

## One-time setup on the phone (in-app "Tune" icon shows live status)
1. Usage access  – Settings → Special app access → Usage access → Task Master.
2. Live CPU/RAM + real process list (USB debugging on, from a PC):
       adb shell pm grant com.example.taskmaster android.permission.DUMP
3. Auto force-stop (optional) – Settings → Accessibility → Task Master Force-Stop Helper.

## Honest limitations (Android, not the app)
* Normal apps can't read other apps' CPU/process list. Without step 2 the list is *estimated*
  (apps used since boot and not in "stopped" state) and CPU shows "n/a".
* Normal apps can't force-stop other apps. "Quick kill" = killBackgroundProcesses (background only);
  "Force stop" opens App info and, with step 3, taps Force stop + OK for you.
* Sideload only: QUERY_ALL_PACKAGES + accessibility use would be rejected by Google Play.
* Accessibility auto-tapping targets stock/Pixel layouts plus common translations; heavy OEM skins may differ.
