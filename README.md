# Têkilî

Têkilî is a private messenger in ten languages, published by Hevpar.

A Hevpar program. Developed and published by Senar Zagros.

* Messages are end-to-end encrypted.
* Every connection goes through the embedded Tor network. If Tor is not connected, the app does not connect at all.
* No phone number, no e-mail address, no account.
* Calls are switched off because they would bypass Tor. Instead there is Bêtêl, a walkie-talkie mode: press, talk, release.
* The app starts in Kurmanji. Sorani, German, English, Greek, French, Italian, Dutch, Catalan and Swedish can be selected.

**Kurmancî:** Têkilî peyamnêrek taybet e bi deh zimanan. Peyam ji serî heta dawî şîfrekirî ne. Hemû tişt tenê bi rêya Torê diçe. Ne hejmara telefonê, ne e-name, ne jî hesab pêwîst e. Li şûna bangan Bêtêl heye: bişkokê bigire, biaxive, berde. Lîsans: AGPL-3.0.

**Deutsch:** Têkilî ist ein privater Messenger in zehn Sprachen. Nachrichten sind Ende-zu-Ende verschlüsselt, alles läuft nur über das Tor-Netz, und es braucht weder Telefonnummer noch E-Mail-Adresse noch Konto. Statt Anrufen gibt es den Funkmodus Bêtêl: drücken, sprechen, loslassen. Lizenz: AGPL-3.0.

## Based on SimpleX Chat

Têkilî is a modified version of the app of [SimpleX Chat](https://github.com/simplex-chat/simplex-chat) 7.1.3 by SimpleX Chat Ltd and contributors, licensed under the AGPL-3.0. This repository contains the source code of SimpleX Chat 7.1.3 that is needed to build it, including the unchanged Haskell core (`src/`, `flake.nix`, `cabal.project`), with the Têkilî changes on top. `git diff v7.1.3 main -- apps scripts` shows every change. The website, blog, documentation, iOS app and CI of SimpleX Chat are not in the current tree; they are at tag `v7.1.3`. The release packages on hevpar.github.io contain the core libraries (encryption and protocol) unchanged from the official signed SimpleX Chat **7.1.2** release; their source code is at tag `v7.1.2`, and in the core it differs from `v7.1.3` only by a comment. Têkilî is not affiliated with or endorsed by SimpleX Chat Ltd; how the encryption and the protocol work is documented at <https://simplex.chat>. Licenses of all included third-party components: [THIRD-PARTY-NOTICES.md](THIRD-PARTY-NOTICES.md). The Haskell dependencies of the core are the ones pinned in `cabal.project` at tags `v7.1.2` and `v7.1.3`.

Modified by Hevpar, 2026.

## Download and verification

Releases are published on <https://hevpar.github.io>. All Android packages are signed with the same key. The SHA-256 fingerprint of the signing certificate is:

```
74dc750783b6fb8d3a3025b1fb60fd398a1c51304fdfb9a3a7b4720329b11c4c
```

Check it before installing with `apksigner verify --print-certs tekili.apk | grep SHA-256`. The app's own update check only installs updates that carry exactly this fingerprint.

Every APK has its own version code: `tekili.version_code` from `apps/multiplatform/gradle.properties` × 10, plus 1 for armeabi-v7a or 2 for arm64-v8a (for example 395151 and 395152). Built with `-Ptekili.self_update=false`, the app has no update check of its own and no permission to install packages; app stores such as F-Droid build it this way and deliver the updates themselves.

## Building

The build needs JDK 17, the Android SDK (platform 36, build tools 35.0.0), the Android NDK `23.1.7779620`, `unzip` and `zip`. The Linux package also needs `cmake`, a C compiler, `dpkg`, `file`, `patchelf` and `readelf` (binutils). All commands run from the repository root.

**1. Sources.** The Linux build also needs the nanohttpd submodule:

```sh
git clone https://github.com/hevpar/tekili.git && cd tekili
git submodule update --init
```

**2. Core libraries.** There are two ways. To build the core from source like F-Droid does, use `scripts/android/build-android.sh` (step 3b). Otherwise download these files of the official SimpleX Chat **7.1.2** release from <https://github.com/simplex-chat/simplex-chat/releases/tag/v7.1.2>, check them and copy the libraries:

| Target | Release file | Copy to |
|---|---|---|
| Android arm64 | `simplex-aarch64.apk` | `apps/multiplatform/common/src/commonMain/cpp/android/libs/arm64-v8a/` (`libsimplex.so`, `libsupport.so`) |
| Android armv7a | `simplex-armv7a.apk` | `apps/multiplatform/common/src/commonMain/cpp/android/libs/armeabi-v7a/` (`libsimplex.so`, `libsupport.so`) |
| Linux x86_64 | `simplex-desktop-ubuntu-24_04-x86_64.deb` | `apps/multiplatform/common/src/commonMain/cpp/desktop/libs/linux-x86_64/` (all `*.so*` from `opt/simplex/lib/app/resources/`) |

```sh
unzip -j simplex-aarch64.apk 'lib/arm64-v8a/libsimplex.so' 'lib/arm64-v8a/libsupport.so' \
  -d apps/multiplatform/common/src/commonMain/cpp/android/libs/arm64-v8a/
```

SHA-256 of the release files: `simplex-aarch64.apk` 1ce128d20ba2eb5c15117fa9cd3017d90481d161b3681b6fa95c1ad4dd107e3a, `simplex-armv7a.apk` 8c79b41586c881073f141494828580c804375621f3786bc460f8c081511d572c, `simplex-desktop-ubuntu-24_04-x86_64.deb` 9185b6fe3bc19e5f2104b7679ac03a7fd07ef5d608d1e42fe686f8cbabdfabdb.

**3. Android.** `scripts/build.sh android` runs `./gradlew assembleFossRelease` in `apps/multiplatform`. The release builds set the Hevpar servers with `-Ptekili.smp=… -Ptekili.xftp=…` (and the help contact and donation addresses with `-Ptekili.hilfe=…`, `-Ptekili.spende.xmr=…`, `-Ptekili.spende.btc=…`, `-Ptekili.spende.sol=…`). Without the server values the app uses the preset SimpleX servers over Tor. Without `tekili.hilfe` it hides “Report a problem”; “Support” is hidden only when all three donation values are empty. The unsigned APKs are in `apps/multiplatform/android/build/outputs/apk/foss/release/`. Sign them with your own key (`apksigner sign`); installed copies of Têkilî only accept updates signed with the key above.

**3b. Android with the core built from source.** `scripts/android/build-android.sh` installs Nix 2.22 (checksum checked), builds `libsimplex.so` and `libsupport.so` with `nix build` from `flake.nix` in this tree and then the app, one architecture at a time. It takes the APK version code and the architecture, and writes `tekili-arm64-v8a.apk` or `tekili-armeabi-v7a.apk` into the current folder:

```sh
ARCHES=aarch64 scripts/android/build-android.sh -gs 395152
```

`-s` builds this checkout instead of a fresh clone, `-g` keeps the current commit. The Nix build of the core takes many hours and a lot of disk space. This script builds without the app's own update check; set `TEKILI_SELF_UPDATE=true` to keep it.

To get compressed and signed packages like the releases, set the compression level in `apps/multiplatform/local.properties` and build there with your keystore. `scripts/android/compress-and-sign-apk.sh` then repacks, aligns and signs the packages; the result is `tekili.apk` (arm64) and `tekili-armv7a.apk` in the same folder:

```sh
cd apps/multiplatform
echo 'compression.level=9' >> local.properties
./gradlew assembleFossRelease \
  -Pandroid.injected.signing.store.file=/path/to/keystore.jks -Pandroid.injected.signing.store.password=... \
  -Pandroid.injected.signing.key.alias=... -Pandroid.injected.signing.key.password=...
```

**4. Linux (.deb).** `scripts/build.sh deb` runs `./gradlew :desktop:packageDeb`. CMake writes the build folder into the run path of `libapp-lib.so`, so the script sets it to `$ORIGIN` and then fails if any library in the package still contains a path of the build machine. `scripts/build.sh check-deb <file.deb>` runs only this check.

## Third-party components

* **Tor for Android:** `tor-android` 0.4.9.14 by the Guardian Project. The build takes the `libtor.so` files from the original AAR on Maven Central (signed with PGP key `34637F8EE098D268BAE1FDD450CCD9677A9373B5`) and stops if its SHA-256 differs. The small Java wrapper is compiled from source together with the app (`apps/multiplatform/common/src/androidMain/java/org/torproject/jni/`), because the classes in the AAR need a newer Java.
* **Bridges for Android:** IPtProxy 5.7.0 (obfs4 and Snowflake) from Maven Central.
* **Tor for Linux:** Tor 0.4.9.15 with OpenSSL, libevent and lyrebird from the Tor Expert Bundle by the Tor Project, in `apps/multiplatform/common/src/desktopMain/resources/tor/linux-x86_64/` together with a checksum list that the app checks on every start.
* **Typeface:** Albert Sans, SIL Open Font License.

Versions and license texts: [THIRD-PARTY-NOTICES.md](THIRD-PARTY-NOTICES.md).

## License

Têkilî is free software under the GNU Affero General Public License v3.0, see [LICENSE](LICENSE). The source code of every published release is in this repository.

## Contact

* Website: <https://hevpar.github.io>
* E-mail: hevpar@protonmail.com

Please report security problems by e-mail and not in public issues.
