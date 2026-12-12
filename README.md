# QRCheck

QRCheck shows you what a QR code does before anything happens. Point the camera at the code, read the exact text and the plain-language findings, then decide what to do.

The Android app is published by Tartanleaf.com Inc. The Google Play listing title is **QRCheck — Safe QR Scanner**. This source tree builds version **1.0.0** (code **1**) as `com.tartanleaf.qrcheck`.

The **Made by Tartanleaf** credit on the scanner uses the publisher’s logo bundled with the app. Tap it to open the homepage in your browser. The link contains no tracking tags or scan data. [Tartanleaf homepage](https://www.tartanleaf.com/)

## Privacy

All decoding and analysis happen on the device. QRCheck keeps camera frames in memory while scanning. It has no internet permission, accounts, ads, telemetry, tracking SDKs, or reputation lookups. QRCheck never uploads or logs camera images, scanned text, web addresses, or history.

Recent scans are off by default. If you turn them on, QRCheck keeps the last 50 scans with their timestamp, exact decoded text, and verdict in app-private storage. **Clear history** removes the saved scans. Turning history off also clears them. History is excluded from Android cloud backup and device transfer. It can contain private text and Wi-Fi passwords.

The exact payload is held in memory while you review it, including if you rotate the screen. Release builds block app screenshots and task previews to protect that text. If you choose Copy or open an action, the Android clipboard, Settings, or the chosen app handles what you give it. A browser can connect to the site after you choose to open it.

## What the app checks

- Web links show the whole address, including query strings and tracking tags. QRCheck checks for shorteners, internationalised or lookalike names, numeric hosts, certain domain endings, unencrypted HTTP, and common tracking tags. It explains HTTPS and redirects on the verdict screen. The rules run against the text on the screen and cannot see what a site does next.
- **Open in browser** uses Android's chooser for web links. Only explicit HTTP and HTTPS addresses with a supported host format get that button. Unusual IPv4 forms, Unicode host spellings, embedded user details and ambiguous formats stay as text. Valid ASCII-form internationalised addresses such as `xn--` still get a caution when opened.
- **Open phone dialer** fills a normal phone number. **Compose text message** and **Compose email** fill supported drafts and show the data first. The chosen app handles the draft. QRCheck does not place calls or send messages. Complex addresses, multiple recipients, extra fields and special dial strings stay as text.
- **Join this Wi-Fi network** hands open, WPA/WPA2 personal and WPA3 personal configurations to Android's own confirmation on Android 11 and later. Older Android versions and unsupported network types show the details and offer Copy. The password may be visible in the decoded text.
- Plain text, vCard/MECARD, and unknown schemes stay as text. A bare domain stays as text because QRCheck would have to guess how to open it.

Tap **Why this matters** on any finding for more detail. A clean result means that the local rules found no common risk patterns. Use your judgment about the code and where it came from.

## Build and verify

Install a JDK (17 or newer), Android SDK Platform 37.0, and Build Tools 36.0.0. Point `ANDROID_HOME` at the SDK, or use Android Studio. The Gradle wrapper fetches build dependencies. The installed app works offline. Minimum Android version is 7.0 (API 24). The target is Android 17 (API 37).

```sh
./gradlew testDebugUnitTest lintDebug verifyPermissions assembleDebug bundleRelease
```

`verifyPermissions` checks every merged app manifest for exactly `android.permission.CAMERA`. To check the compiled APK as well, run `aapt dump permissions app/build/outputs/apk/debug/app-debug.apk` with the SDK Build Tools copy of `aapt`. The release bundle is unsigned until configured with an upload key.

See [porting notes](PORTING-NOTES.md), [test checklist](TESTING.md), and [Play listing draft](store/PLAY-LISTING.md). The MIT licence covers QRCheck code. The app packages the Apache 2.0 licence and ZXing notice for its dependencies. Tartanleaf names and branding identify the official app.
