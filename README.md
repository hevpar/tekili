# Têkilî

Têkilî is a private messenger in Kurmanji, German and English. It is published by Hevpar, a small group that makes free software in the Kurdish language.

* **End-to-end encrypted.** Messages are encrypted on your phone and can only be opened by the person you write to. Servers cannot read them.
* **Tor only.** Every connection of the app goes through the embedded Tor network (fail-closed): if Tor is not connected, the app does not connect at all. There is no fallback to the open internet.
* **No phone number.** No phone number, no e-mail address, no account. You choose a name yourself and share a link or QR code.
* **Bêtêl instead of calls.** Calls (WebRTC) would bypass Tor, so they are switched off. Instead there is a walkie-talkie mode: press, talk, release. The audio travels in small encrypted chunks through the same Tor connection as text messages.
* **Kurmanji first.** The app starts in Kurmanji. German and English can be selected.

## Based on SimpleX Chat

Têkilî is a modified version of [SimpleX Chat](https://github.com/simplex-chat/simplex-chat) (tag `v7.1.3`), made by SimpleX Chat Ltd and contributors and licensed under the AGPL-3.0.

* The core (`libsimplex`, the Haskell library that does all the cryptography and networking) is **unchanged**. It is taken byte for byte from the official, signed SimpleX Chat release and is not part of this repository.
* Têkilî changes only the app around the core: user interface, texts, languages, design, the embedded Tor, the update check and the Bêtêl mode.
* The history of this repository is the unchanged SimpleX Chat history up to `v7.1.3`, followed by one commit per Têkilî release. `git diff v7.1.3` shows every change.

Têkilî is not affiliated with or endorsed by SimpleX Chat Ltd.

## Download and verification

Releases are published as files on the release page of this repository and on <https://hevpar.github.io>.

All Android packages are signed with the same key. The SHA-256 fingerprint of the signing certificate is:

```
74dc750783b6fb8d3a3025b1fb60fd398a1c51304fdfb9a3a7b4720329b11c4c
```

Check it before installing:

```sh
apksigner verify --print-certs tekili.apk | grep SHA-256
```

The app's own update check only installs updates that carry exactly this fingerprint.

## Building

The build needs JDK 17, the Android SDK (platform 36, build tools 35.0.0) and the Android NDK `23.1.7779620`. All commands run from the repository root.

### 1. Core libraries from the official SimpleX Chat release

The core is not built here. Download the official release files of SimpleX Chat from <https://github.com/simplex-chat/simplex-chat/releases>, check their signatures, and copy the libraries:

| Target | Release file | Copy to |
|---|---|---|
| Android arm64 | `simplex-aarch64.apk` | `apps/multiplatform/common/src/commonMain/cpp/android/libs/arm64-v8a/` (`libsimplex.so`, `libsupport.so`) |
| Android armv7a | `simplex-armv7a.apk` | `apps/multiplatform/common/src/commonMain/cpp/android/libs/armeabi-v7a/` (`libsimplex.so`, `libsupport.so`) |
| Linux x86_64 | `simplex-desktop-ubuntu-24_04-x86_64.deb` | `apps/multiplatform/common/src/commonMain/cpp/desktop/libs/linux-x86_64/` (all `*.so*` from `opt/simplex/lib/app/resources/`) |

Example for arm64:

```sh
unzip -j simplex-aarch64.apk 'lib/arm64-v8a/libsimplex.so' 'lib/arm64-v8a/libsupport.so' \
  -d apps/multiplatform/common/src/commonMain/cpp/android/libs/arm64-v8a/
```

The Têkilî 7.1.3 releases use the core of SimpleX Chat 7.1.2; the core of 7.1.3 differs from it only by a comment.

### 2. Android

```sh
scripts/build.sh android
```

This runs `./gradlew assembleFossRelease` in `apps/multiplatform`. The unsigned APKs are in `apps/multiplatform/android/build/outputs/apk/foss/release/`. Sign them with your own key (`apksigner sign`); only packages signed with the key above will be accepted as updates by installed copies of Têkilî.

### 3. Linux (.deb)

```sh
scripts/build.sh deb
```

This runs `./gradlew :desktop:packageDeb` (needs `cmake`, a C compiler and `dpkg`) and then repairs the package:

The small JNI library `libapp-lib.so` is built by CMake during packaging. CMake writes the absolute path of the build folder into its `RUNPATH`, so the finished package would contain the path of the machine it was built on. The script therefore unpacks the `.deb`, sets the run path with

```sh
patchelf --set-rpath '$ORIGIN' libapp-lib.so
```

repacks it and checks every shared library in the package with

```sh
readelf -d <library> | grep -E 'RPATH|RUNPATH'
```

The build fails if the run path of `libapp-lib.so` is anything other than `$ORIGIN`, or if any library contains a path of the build machine. The core libraries keep the run paths of the official SimpleX build, because they are not modified. `patchelf` and `readelf` (binutils) must be installed. `scripts/build.sh check-deb <file.deb>` runs only the check.

### Third-party components

* **Tor for Android:** `tor-android` 0.4.9.14 by the Guardian Project (`vendor-maven/`). Only the small Java wrapper was recompiled for Java 11; the `libtor.so` files are byte-identical with the signed original from Maven Central (PGP key `34637F8EE098D268BAE1FDD450CCD9677A9373B5`).
* **Bridges for Android:** IPtProxy 5.7.0 (obfs4 and Snowflake) from Maven Central.
* **Tor for Linux:** Tor Expert Bundle 16.0 by the Tor Project, stored in `common/src/desktopMain/resources/tor/linux-x86_64/` together with a checksum list that the app checks on every start.
* **Typeface:** Albert Sans, SIL Open Font License (`apps/multiplatform/common/AlbertSans-OFL.txt`).

## License

Têkilî is free software under the GNU Affero General Public License v3.0, the same license as SimpleX Chat. See [LICENSE](LICENSE). The source code of every published release is in this repository.

## Contact

* Website: <https://hevpar.github.io>
* E-mail: hevpar@protonmail.com

Please report security problems by e-mail and not in public issues.

## Kurmancî

Têkilî peyamnêrek taybet e bi Kurmancî, Almanî û Îngilîzî. Peyam ji serî heta dawî şîfrekirî ne. Hemû tişt tenê li ser tora Tor diçe. Ne hejmara telefonê, ne e-name, ne hesab pêwîst e. Li şûna lêgerîna telefonê, Bêtêl heye: bişkokê bigire, biaxive, berde. Têkilî li ser bingeha SimpleX Chat ava bûye. Beşa şîfrekirinê (libsimplex) nehatiye guhertin. Lîsans: AGPL-3.0.

## Deutsch

Têkilî ist ein privater Messenger auf Kurmancî, Deutsch und Englisch. Nachrichten sind Ende-zu-Ende verschlüsselt, alles läuft ausschließlich über das Tor-Netz, und es braucht weder Telefonnummer noch E-Mail-Adresse noch Konto. Statt Anrufen gibt es den Funkmodus Bêtêl: drücken, sprechen, loslassen. Têkilî beruht auf SimpleX Chat; der Kern (libsimplex) ist unverändert. Lizenz: AGPL-3.0.
