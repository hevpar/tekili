# Third-party notices

Têkilî itself is licensed under the GNU Affero General Public License v3.0 ([LICENSE](LICENSE)). It contains the following components from other projects. Each is used under its own license; the full license texts are in this repository.

## SimpleX Chat

Têkilî is based on SimpleX Chat by SimpleX Chat Ltd and contributors (AGPL-3.0). The source code of the core libraries `libsimplex.so` and `libsupport.so` is in this repository (`src/`, built with `flake.nix`); builds from source, such as the one on F-Droid, compile them from there. The release packages on hevpar.github.io contain them unchanged from the official SimpleX Chat 7.1.2 release; that source code is at tag `v7.1.2` in this repository.

The libraries used by the core and the app (for example SQLCipher, WebRTC, VLC, mozjpeg, libspng and the Haskell packages) and their licenses are listed in [docs/dependencies/README.md](docs/dependencies/README.md) and [docs/dependencies/HASKELL.md](docs/dependencies/HASKELL.md).

## Tor for Linux

The files in `apps/multiplatform/common/src/desktopMain/resources/tor/linux-x86_64/` come unchanged from the Tor Expert Bundle by the Tor Project. Their SHA-256 checksums are in `PRUEFSUMMEN.sha256` in the same folder.

| File | Component | Version | License | License text |
|---|---|---|---|---|
| `tor` | Tor | 0.4.9.15 | BSD-3-Clause (the file also lists the licenses of parts included in Tor) | [tor-LICENSE.txt](docs/dependencies/tor/tor-LICENSE.txt) |
| `libssl.so.3`, `libcrypto.so.3` | OpenSSL | 3.5.9 | Apache-2.0 | [openssl-LICENSE.txt](docs/dependencies/tor/openssl-LICENSE.txt) |
| `libevent-2.1.so.7` | libevent | 2.1.13-stable | BSD-3-Clause | [libevent-LICENSE.txt](docs/dependencies/tor/libevent-LICENSE.txt) |
| `lyrebird` | lyrebird (obfs4, meek_lite, webtunnel, Snowflake) | 0.9.0 | BSD-2-Clause, parts from the Go authors BSD-3-Clause | [lyrebird-LICENSE.txt](docs/dependencies/tor/lyrebird-LICENSE.txt) |

Compiled into `lyrebird`:

| Component | Version | License | License text |
|---|---|---|---|
| Snowflake | 2.14.1 | BSD-3-Clause | [snowflake-LICENSE.txt](docs/dependencies/tor/snowflake-LICENSE.txt) |
| WebTunnel | 0.0.7 | MIT | [webtunnel-LICENSE.txt](docs/dependencies/tor/webtunnel-LICENSE.txt) |
| goptlib | 1.6.0 | CC0-1.0 | [goptlib-COPYING.txt](docs/dependencies/tor/goptlib-COPYING.txt) |

The complete list of Go modules compiled into `lyrebird` can be printed with `go version -m lyrebird`; their licenses are in the source repositories of these modules.

## Tor for Android

| Component | Version | License | License text |
|---|---|---|---|
| tor-android by the Guardian Project, from Maven Central | 0.4.9.14 | BSD-3-Clause, with the licenses of the included parts | [tor-android-LICENSE.txt](docs/dependencies/tor/tor-android-LICENSE.txt) |
| IPtProxy (obfs4 and Snowflake), from Maven Central | 5.7.0 | MIT | [iptproxy-LICENSE.txt](docs/dependencies/tor/iptproxy-LICENSE.txt) |

The build takes only the native `libtor.so` files from the original AAR and checks its SHA-256 (Gradle task `extractTorJni` in `apps/multiplatform/common/build.gradle.kts`). The Java wrapper (`TorService.java` unchanged from tag `v0.4.9.14`, `BuildConfig.java` with the constants of the original) is compiled from source in `apps/multiplatform/common/src/androidMain/java/org/torproject/jni/`.

## Typeface

Albert Sans, SIL Open Font License 1.1 ([apps/multiplatform/common/AlbertSans-OFL.txt](apps/multiplatform/common/AlbertSans-OFL.txt)).
