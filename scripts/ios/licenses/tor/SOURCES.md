# Embedded Tor provenance

- [Tor.framework 409.18.1](https://github.com/iCepa/Tor.framework/releases/tag/409.18.1), MIT wrapper/packaging source. Device archive: `tor-nolzma.xcframework.zip`, SHA-256 `366fcc5b32979c160811b3580b30b209b39c434d259606d07d23c2a49949696a`.
- [Release build recipe](https://github.com/iCepa/Tor.framework/blob/409.18.1/build-xcframework.sh), which identifies Tor 0.4.9.18, OpenSSL 4.1.1 and libevent 2.1.13.
- [Tor 0.4.9.18 source and notices](https://gitlab.torproject.org/tpo/core/tor/-/tree/tor-0.4.9.18).
- [OpenSSL 4.1.1 source](https://github.com/openssl/openssl/tree/openssl-4.1.1).
- [Libevent 2.1.13 source](https://github.com/libevent/libevent/tree/release-2.1.13-stable).

The pinned release declares iOS 15 as deployment minimum. The device static slice contains 1,215 ARM64 Mach-O iPhoneOS objects at minimum 15.0, verified read-only by the archive checker. The publisher states that the builds are not reproducible. The Xcode linker must still verify compatibility with the SDK used by this project.

The small Têkilî C wrapper is linked into its own framework and exports only the two local entry points. The existing SimpleX core is linked independently.
