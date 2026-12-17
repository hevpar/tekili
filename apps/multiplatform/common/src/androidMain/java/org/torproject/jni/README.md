# Java wrapper of tor-android 0.4.9.14

Têkilî uses `info.guardianproject:tor-android:0.4.9.14` by the Guardian Project (BSD 3-Clause, see the LICENSE of
https://github.com/guardianproject/tor-android).

The original AAR on Maven Central ships its Java classes in class file format Java 24, which the Android Gradle plugin
of this app cannot read. So the build takes only the native `libtor.so` files from the original AAR (Gradle task
`extractTorJni` in `common/build.gradle.kts`, which checks the SHA-256 of the AAR) and compiles the wrapper from these
sources together with the app:

- `TorService.java`: unchanged from tag `v0.4.9.14` of https://github.com/guardianproject/tor-android.
- `BuildConfig.java`: the same constants as in the original AAR (read with `javap -constants`).

The service entry of the original AAR manifest (`org.torproject.jni.TorService`) is in
`common/src/androidMain/AndroidManifest.xml`. The dependencies of the original POM (`jtorctl`, `localbroadcastmanager`)
are declared in `common/build.gradle.kts`.
