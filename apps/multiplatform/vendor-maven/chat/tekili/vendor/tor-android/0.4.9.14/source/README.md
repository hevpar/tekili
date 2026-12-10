# Source of the rebuilt Java wrapper in tor-android-0.4.9.14.aar

The original AAR `info.guardianproject:tor-android:0.4.9.14` (Maven Central, signed by the Guardian Project) ships its
Java wrapper classes in class file format Java 24, which the Android Gradle plugin of this app cannot read. Only that
wrapper is rebuilt here; the native `libtor.so` files for all four ABIs are byte-identical to the signed original.

- `TorService.java`: unchanged from tag `v0.4.9.14` of https://github.com/guardianproject/tor-android (BSD 3-Clause, see
  the LICENSE of that repository).
- `BuildConfig.java`: the same constants as in the original AAR (read with `javap -constants`).

## Rebuild

1. Get the original AAR and `info.guardianproject:jtorctl:0.4.5.7` from Maven Central and check their signatures.
2. Compile with JDK 17 for Java 11:

   ```sh
   javac --release 11 -d out \
     -cp $ANDROID_HOME/platforms/android-35/android.jar:jtorctl-0.4.5.7.jar:annotation-jvm-1.8.0.jar:localbroadcastmanager-1.1.0-classes.jar \
     TorService.java BuildConfig.java
   ```

   `annotation-jvm-1.8.0.jar` is `androidx.annotation:annotation-jvm:1.8.0`, and `localbroadcastmanager-1.1.0-classes.jar`
   is `classes.jar` from `androidx.localbroadcastmanager:localbroadcastmanager:1.1.0`.
3. Put the six class files (`org/torproject/jni/BuildConfig.class`, `TorService.class`, `TorService$1.class`,
   `TorService$1$1.class`, `TorService$2.class`, `TorService$LocalBinder.class`) into `classes.jar` and that into the
   original AAR in place of its `classes.jar`. Everything else in the AAR stays as it is (the AAR here was repacked
   with zip, so it also lists the directory entries).

With javac 17.0.21 the six class files come out byte-identical to the ones in `../tor-android-0.4.9.14.aar`.
