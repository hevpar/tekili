# Unsigned iOS build for sideloading

The workflow `.github/workflows/ios-ipa.yml` builds the iOS app from this branch with the real Haskell core library and packs it as an unsigned `.ipa`. The `.ipa` is meant to be installed with AltStore or SideStore, which sign it with the user's own Apple ID; a free Apple ID is enough.

## How the build works

It runs on every push to the branch `ios`. The Run workflow button in the Actions tab appears only once the workflow file is also in the default branch. Both jobs run on an arm64 macOS runner; the label is set once at the top of the workflow.

1. `core`: GHC 9.6.3 and cabal 3.10.2.0, then `scripts/ci/ios-sim/build-core.sh` builds `lib:simplex-chat` with the iOS flags (`+swift +client_library`) and packs it with `libffi` and `libgmp` into a zip. The zip is kept in the Actions cache under a key made from `simplex-chat.cabal`, `cabal.project`, `src/**`, the build script, the SDK script, the GHC and cabal versions and the runner label, so the core is built again only when one of them changes. A build takes up to a few hours; the job may run 300 minutes. The zip is also uploaded as the artifact `ios-core` (kept 3 days) when it was built in the run; `app` takes it from the cache and falls back to the artifact. `app` compares the zip's SHA-256 with the one `core` reports and stops if they differ. The sum is in the log and in the job summary.
2. `app`:
   1. `scripts/ios/tekili-device-libs.sh` unpacks the zip into `apps/ios/Libraries/ios`, marks every object as built for iOS 15.0 with `scripts/ios/tekili-mac2ios.py` (the objects are compiled for macOS on arm64, which is the same code with another platform field) and points `project.pbxproj` at the library names of this build with `scripts/ios/update-pbxproj.sh`.
   2. `xcodebuild archive` builds the scheme "SimpleX (iOS)" for `generic/platform=iOS`, Release, arm64, without code signing.
   3. `scripts/ios/tekili-package-ipa.sh` copies the app into `Payload/`, removes the app extensions, old signatures and provisioning profiles, adds the entitlements of `scripts/ios/tekili-sideload.entitlements` with an ad hoc signature, and zips it with fixed time stamps and a fixed file order.
   4. The artifact `tekili-ios-unsigned` holds `tekili-ios-unsigned.ipa` and `SHA256SUMS`, kept 7 days.

## Checking a download

The artifact downloads as a zip with both files. In its folder:

```sh
shasum -a 256 -c SHA256SUMS      # macOS
sha256sum -c SHA256SUMS          # Linux
```

Compare the sum with the one in the summary of the run the file came from. The core library's SHA-256 is in the same summary. Packing the same build twice gives the same sum; two builds of the same sources may still differ, since the Xcode build is not checked for reproducibility.

## What is in the package

- No app extensions: the notification service extension depends on push, and the share extension would take one more of the app IDs a free Apple ID may register.
- Entitlements: the app group only. Push, associated domains, multicast and the device name need a paid membership or Apple's approval and are left out.
- The app is otherwise the unchanged iOS app of this branch.

## Known limits

- Messages arrive only while the app is open, or now and then when iOS lets it refresh in the background. There is no push.
- A free Apple ID signs for 7 days; AltStore or SideStore must refresh the app before that, or it stops starting. Its data stays.
- Sideloading apps register the app group under a name of their own for each Apple ID, while the app asks for `group.chat.simplex.app`. If the system then gives the app no group container, the app stops at launch; this has to be checked on a device and is the first thing the next change addresses.
- Built and packed on GitHub's runners only; the steps above have not been run on another Mac.
- The core is built here with a standard GHC, whose runtime reserves a large virtual address space at start. The official build path (`flake.nix`, `smallAddressSpace`) turns this off. Whether the runtime starts on a real device is shown only by the device test; if it fails, the core has to be built through the Nix path.
