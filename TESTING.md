# QRCheck verification checklist

## Build and automated checks

```sh
./gradlew testDebugUnitTest lintDebug verifyPermissions assembleDebug assembleRelease bundleRelease
./gradlew connectedDebugAndroidTest
```

The first command needs Android Platform 37.0 and Build Tools 36.0.0. The second also needs an attached Android emulator or device. The instrumentation tests use isolated preferences.

- [x] JVM tests cover shorteners, tracking tags, HTTPS and HTTP, redirects, suspicious domain endings, numeric hosts, internationalised domains, unsupported formats, and the supported payload types.
- [x] ZXing tests decode the payloads from padded, rotated luminance frames and check the exact text. Blank and truncated camera buffers are ignored.
- [x] The merged debug and release manifests declare only `android.permission.CAMERA`. The packaged debug and release APKs also declare only CAMERA when inspected with `aapt dump permissions`.
- [x] Debug lint finished with zero errors. The debug APK and unsigned release AAB built successfully.

## Android 14 emulator

- [x] Four instrumentation tests checked the browser chooser intent, exact phone and SMS draft data, Wi-Fi handoff intent, and the private history limit, round trip, and clearing.
- [x] CameraX displayed a live virtual camera preview. The offline emulator decoded a shortened URL, a clean URL, a punycode URL, plain text, Wi-Fi, a contact card, a phone number, SMS, and email from camera frames. The input text matched exactly and the punycode domain received a caution.
- [x] Seven opted-in camera scans survived a force-stop and cold restart. The Recent scans screen showed the saved punycode URL. Clear history and switching history off removed the saved entries.
- [x] Expanded a finding, rotated to landscape and back, and confirmed the same verdict and explanation stayed open. Checked the verdict and Settings in system dark theme.
- [x] Tapped **Open in browser** and observed the system chooser activity. Android routed to the only installed web handler on this emulator. Check the visible picker with two browser handlers during device testing.

## Physical-device release gate

Run on two or more physical phones, including an Android 7.0/API 24-era phone and a current phone. Record Android version, model and result for each phone.

- [ ] Launch with a fresh install. Read or skip the intro, grant CAMERA, and check that live preview appears. Restart and confirm the intro stays dismissed. Exercise denial and permission recovery on the test devices.
- [ ] Turn on airplane mode. Scan each fixture below. Confirm that each stops on the verdict, the text matches the code, and the camera stops. Open **Why this matters** on findings.
- [ ] With two web handlers installed, confirm the Android chooser appears for an explicit browser action. Back out without selecting a destination. Check that the dialer and messaging app receive the values shown on the verdict. Leave the call and message unsent.
- [ ] On Android 11 or newer, verify the Android Wi-Fi confirmation shows the expected network. Cancel it. On older phones verify that QRCheck shows the details and offers Copy.
- [ ] Start with history off. Scan a code. Check that Recent scans is empty. Turn history on, scan, force-stop and reopen. Check the time, payload and verdict. Clear the list, and verify that turning history off also removes saved scans.
- [ ] Check system dark theme and rotate on Scan and on a verdict. Confirm the verdict text survives rotation and the camera resumes when returning to Scan.
- [ ] Review the wording and store images before submission. Publish a Tartanleaf privacy policy that covers QRCheck and confirm its public URL.

## Fixtures

Generate codes locally with a QR encoder and use synthetic data. Avoid sending real messages or joining real networks during verification.

| Type | Example | Expected verdict |
| --- | --- | --- |
| Web with findings | `https://bit.ly/field-guide?utm_source=poster&gclid=demo` | Exact query text, shortener caution, tracking inventory, HTTPS and redirect information |
| Clean web link | `https://example.org/field-guide` | No common risk patterns found, with HTTPS and redirect information |
| Internationalised host | `https://xn--pple-43d.example/` | Exact ASCII-form address and domain caution |
| Numeric host | `http://192.0.2.1/` | Numeric-host warning and HTTP caution |
| Plain text | `Bring your radio.` | Plain text and Copy |
| Wi-Fi | `WIFI:T:WPA;S:Club Net;P:practice123;;` | SSID, password type, password visibility caution |
| Contact | `MECARD:N:Example,Sam;TEL:+15550123456;;` | Contact card details in the decoded text and Copy |
| Phone | `tel:+15550123456` | Number displayed and Open phone dialer |
| SMS | `sms:+15550123456?body=%20Bring%20the%20radio%2Bcharger%0AThanks%20` | Exact raw URI and decoded body, including spaces, plus sign and line break |
| Email | `mailto:hello@example.org?subject=Field%20day&body=Bring%20a%20radio` | Recipient, subject, message and Compose email |
