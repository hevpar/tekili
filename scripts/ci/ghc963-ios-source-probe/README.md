# GHC 9.6.3 iPhoneOS source-build experiment

This isolated, single-attempt experiment builds a cross GHC for `aarch64-apple-ios` on an Intel macOS runner. It uses Apple iPhoneOS SDK 18.5, minimum iOS 15.0, and a version-pinned LLVM 15.0.7 toolchain. The official GHC 9.4.3 macOS bindist is used solely as the native bootstrap compiler. It is not a prebuilt iOS cross compiler. The workflow never builds the SimpleX application.

## Input provenance

- Official GHC 9.6.3 source archive and 9.4.3 Intel host bindist: SHA-256 values from the respective official `downloads.haskell.org/ghc/9.6.3/SHA256SUMS` and `9.4.3/SHA256SUMS` manifests.
- Official Hadrian bootstrap source archive for GHC 9.4.3: outer SHA-256 pinned from the inspected official archive. Its plan is compared with the verified GHC source archive's `plan-bootstrap-9_4_3.json`, and each Hackage source tarball and cabal revision is checked against that plan. No floating Hackage dependency resolution or downloads are used by the bootstrap.
- LLVM 15.0.7: official LLVM GitHub release asset, SHA-256 independently recorded in [Bazel toolchains_llvm](https://github.com/bazel-contrib/toolchains_llvm/blob/master/tests/WORKSPACE) for the corresponding Intel Darwin archive. The GHC 9.6.3 LLVM support range is 11–15.
- GHC 9.6.3 source release includes the generated parser/lexer sources used by this recipe. No unpinned Alex/Happy downloads are performed.

## Compatibility patch review

The patch is a narrow GHC-source adaptation of [Novavero v44](https://github.com/Novavero-AI/ghc-ios/tree/ffae68cf64f65f520806fec074d9032e90859ceb/cross-compiler/patches), checked against the actual 9.6.3 source archive. The source project and upstream patches are BSD licensed.

- Hadrian classifies iOS as an Apple target to select Darwin linker and library conventions.
- Cabal recognizes the iOS dynamic-library suffix. The experiment builds static libraries, retaining ABI conventions for any toolchain paths that consult that suffix.
- The memory-map diagnostic avoids the SDK-unavailable macOS-specific `mach_vm` API on iPhoneOS, using the existing fallback. Memory protections, allocation checks and enforcement are unchanged.
- `process` uses the existing unsupported-operation fallback when iOS lacks the spawn working-directory API. It does not report that such a spawn succeeded.

No CFI-disabling libffi modification, W^X bypass, no-op security check, object-platform rewriting or cross-compiler binary from another project is used. GHC's existing `--disable-large-address-space` option selects the smaller runtime address-space strategy appropriate to iOS. The static `quickest+native_bignum` build retains the supported threaded RTS. The source compiler's target remains `aarch64-apple-ios`, and C wrappers append `arm64-apple-ios15.0` and the real SDK sysroot.

The 90-minute job has a host, disk, memory, SDK, and dependency integrity gate. A configure or build failure ends the attempt without an automated retry. The in-tree stage-1 compiler, its target RTS archives, and the FFI object are examined if construction succeeds.
