# GHC 9.6.3 iPhoneOS 15 toolchain (Intel runner)

Source-built cross compiler from the Têkilî experiment, with device RTS, base, package database and interface files. Intended for GitHub-hosted Intel macOS with Xcode 16.4 and iPhoneOS SDK 18.5. GHC's recorded paths are runner-specific.

Extract to `/Users/runner/work/_temp/ghc963-stage1`, then run `bash restore-toolchain.sh`. The script retrieves LLVM 15.0.7 from the pinned official release, verifies its SHA-256, reconstructs the target C driver, and verifies GHC. The archive's separate `SHA256SUMS` verifies its bytes. The accompanying `Probe.o` is a real arm64 iPhoneOS 15.0 FFI object.

Template Haskell target execution is unavailable in this Intel environment. This toolkit supports the verified FFI test and is a build intermediate. The full SimpleX application and IPA still require a suitable Template Haskell execution environment and dependency/build verification.
