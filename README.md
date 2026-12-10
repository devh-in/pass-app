# DevH Password Manager

An Android password manager and wallet: logins, 2FA codes, passkeys, notes, cards, UPI IDs and IDs, in one vault
encrypted on the phone (Argon2id + AES-256-GCM) with your master password.

- Autofill in apps and browsers, plus an accessibility fill button where autofill isn't supported
- Passkeys through Android's Credential Manager
- Unlock with fingerprint, PIN or the master password
- Aadhaar and PAN from their secure QR codes, read on the phone; cards by tapping them (NFC) or from a photo
- Optional sync with [pass.devh.in](https://pass.devh.in): end-to-end encrypted, also on the web and in the
  [browser extension](https://github.com/devh-in/pass)
- Import from Bitwarden, 1Password and CSV; export to Bitwarden JSON

Downloads: [Releases](https://github.com/devh-in/pass-app/releases).

## Building

Needs JDK 21 and the Android SDK (Gradle fetches the NDK and CMake for the QR reader).

    git clone --recursive https://github.com/devh-in/pass-app
    cd pass-app
    ./gradlew assembleRelease

The APK is in `app/build/outputs/apk/release/`. Without `SIGNING_STORE` (and `SIGNING_STORE_PASSWORD`,
`SIGNING_KEY_ALIAS`, `SIGNING_KEY_PASSWORD`) in the environment it is signed with your debug key.

This repository is published from the app's main repository; pull requests are welcome and are carried over by hand.

## License

MIT, see [LICENSE](LICENSE). zxing-cpp (third_party/zxing-cpp) is Apache-2.0.
