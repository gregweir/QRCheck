# QRCheck for iPhone and iPad

QRCheck reads QR codes on the device and shows the full decoded text and plain-language findings before you choose what to do. The prototype targets iOS and iPadOS 17 and uses SwiftUI, AVFoundation, and MessageUI. The app icon and quiet Tartanleaf credit use the same branding as Android. QRCheck code is covered by the repository’s MIT licence.

## Behavior and privacy

- Camera access is requested by an explicit button. QRCheck uses AVFoundation’s QR metadata detector while the Scan screen is active. A readable code opens the review and stops scanning. A code with no readable string opens an explanation.
- The Swift rules port the Android payload tests, including literal plus signs in draft values, Wi-Fi escaping, shorteners, tracking tags, numeric hosts, and internationalized hosts. The decoded string is shown verbatim. Foundation can parse URLs differently from Android’s Java URI APIs. Website actions require a supported ASCII authority and an unchanged strict Foundation URL round trip. An address that fails those checks stays copy-only.
- Open Link hands the validated address to iOS only after a tap. iOS can choose an associated app or the default browser. SMS and email actions prefill Apple’s composers when available and leave sending to the user. Phone and Wi-Fi codes show details for manual use. Contact cards and unrecognized types can be copied as text. Copies stay on the local iOS clipboard. The Tartanleaf credit passes only the fixed homepage URL.
- QRCheck makes no network requests and includes no tracking, accounts, reputation services, third-party SDKs, or cloud sync. iOS has no Android-style internet permission. User-initiated system handoffs give the chosen app the displayed destination or draft. The in-app privacy screen explains the distinction.
- History is off by default. Turning it on creates a private, file-protected store capped at 50 entries. Clear removes entries and keeps history enabled. Turning history off removes the store. The history directory and saved file are marked for exclusion from backup. Apple treats that flag as system guidance. Full file protection and restore behavior need physical-device checks. [Apple backup guidance](https://developer.apple.com/documentation/foundation/optimizing-your-app-s-data-for-icloud-backup)
- The interface covers the review and composer during scene inactivity to limit sensitive app-switcher snapshots. iOS users can still take screenshots while the verdict is visible. Check the app switcher, screen capture, and draft presentation on hardware before using release copy that describes those behaviors. [Apple screenshot notification](https://developer.apple.com/documentation/uikit/uiapplication/userdidtakescreenshotnotification)

## Native verification after approval

The prepared workflow uses the standard public `macos-26` runner, Xcode 26.6 and iOS 26.5 simulators. It runs only when changes under `ios/` or the workflow itself are pushed to `ios/qrcheck-prototype`. Approval to push that branch also needs to cover the resulting CI run. The job receives read-only repository access and compiles a generic iOS Release build with signing disabled. It then runs the tests on a simulated iPhone 17 and iPad (A16). [GitHub standard runners](https://docs.github.com/en/actions/reference/runners/github-hosted-runners) · [Runner image software](https://github.com/actions/runner-images/blob/main/images/macos/macos-26-arm64-Readme.md)

With that Xcode selected, equivalent commands from the repo root are:

```sh
xcodebuild -project ios/QRCheck.xcodeproj -scheme QRCheck \
  -configuration Release -destination 'generic/platform=iOS' CODE_SIGNING_ALLOWED=NO build
xcrun simctl list devices available
xcodebuild -project ios/QRCheck.xcodeproj -scheme QRCheck \
  -destination 'platform=iOS Simulator,id=SIMULATOR_UDID' \
  -parallel-testing-enabled NO CODE_SIGNING_ALLOWED=NO test
```

Use the command once for each simulator. The unit tests cover the rule fixtures and history. Debug UI tests launch the app, feed synthetic text through the same review transition as camera results, verify that opening requires a tap, and check history after relaunch. They replace the external opener with an observable test result. A simulated run establishes the compiled UI and action intent. Physical tests establish real capture and system handoffs.

- [ ] Record the workflow commit, runner image, SDK, and test results. Inspect the app target’s capabilities and packaged privacy manifest.
- [ ] On an approved signed install, exercise real QR capture and permission denial on iPhone and iPad in airplane mode. Include Unicode, unreadable QR, repeated codes, and interrupted or rotated camera capture.
- [ ] Verify the OS link destination, SMS and email draft fields, local clipboard behavior, and copy-only phone and Wi-Fi review. Cancel drafts during testing.
- [ ] Verify VoiceOver focus order, large Dynamic Type, dark appearance, rotation, and iPad multitasking layouts. Check app-switcher redaction, device lock file protection, and backup and restore behavior.
- [ ] Review the iOS privacy wording, bundle identifier availability, device signing, and any distribution decisions separately.
