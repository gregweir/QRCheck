# QRCheck porting notes

## Decoder and Android versions

CameraX provides preview and in-memory frame analysis. QRCheck ships ZXing Core 3.5.4 and uses its QR reader on the camera's luminance plane. There is no model, Play Services dependency or runtime download. The Play Services variant of ML Kit would need a model download. Bundled ML Kit also exists, but ZXing meets this app's QR-only requirement with a small, direct dependency. [ML Kit packaging options](https://developers.google.com/ml-kit/vision/barcode-scanning/android)

Android 7.0 (API 24) is the minimum. The Android 17 target is API 37. Quarterly platform releases use minor SDK versions and keep `targetSdk = 37`. QRCheck does not need their newer APIs. [Android 17 SDK guidance](https://developer.android.com/blog/posts/android-17-qpr-2-is-live-in-aosp)

Android 11 and later support user-approved Wi-Fi setup through `ACTION_WIFI_ADD_NETWORKS`. QRCheck does not call the Wi-Fi management APIs. The scanned password is visible on the verdict. On Android 7 through 10, the user can read the details and enter them in Settings. [Android Wi-Fi setup intent](https://developer.android.com/develop/connectivity/wifi/wifi-save-network-passpoint-config)

## Google Play Data safety

Proposed answer to “Does your app collect or share any of the required user data types?” **No.**

Camera frames are decoded in memory. The scan and analysis do not leave the device. The optional history is app-private, limited to the newest 50 rows, and excluded from cloud backup and device transfer. The app does not log scan data. The browser, dialer, SMS composer, email app and Android Wi-Fi settings receive data only when the user chooses that action. Android handles explicit copies to the clipboard. Google Play's user-initiated transfer rules apply to these handoffs. [Google Play Data safety guidance](https://support.google.com/googleplay/android-developer/answer/10787469)

The merged app manifest declares **CAMERA only**. The manifest merger removes the unused network-state access from CameraX's transitive media dependency and AndroidX's unused signature broadcast permission. The Gradle permission task checks each variant. Also check the packaged APK with SDK Build Tools before submitting a release.

## Play policy

Use the **Tools** category for this QR scanner. It uses Android's dialer and message composer without SMS or call-log permissions. It has no storage, location, contact or internet permission. The restricted SMS and call-log declaration does not apply to this permission set. Google describes the independent Data safety security review as optional for this type of app. Play's ordinary review, Data safety form and privacy policy requirements still apply. [Restricted SMS and Call Log policy](https://support.google.com/googleplay/android-developer/answer/10208820), [Independent security review](https://developer.android.com/about/versions/14/features/app-metadata)

QRCheck includes privacy text under **Privacy policy** on the Scan screen. The Tartanleaf website's policy checked on December 12, 2026 names Smart Tech Toolkit for Android. It needs a QRCheck section before it can be used as the QRCheck listing URL. The proposed section is saved for Greg's review. [Current Tartanleaf policy](https://www.tartanleaf.com/privacy-policy/), [Google Play User Data policy](https://support.google.com/googleplay/android-developer/answer/10144311)
