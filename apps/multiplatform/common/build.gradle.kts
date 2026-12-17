import java.security.MessageDigest

plugins {
  kotlin("multiplatform")
  id("org.jetbrains.compose")
  id("com.android.library")
  id("org.jetbrains.kotlin.plugin.serialization")
  id("org.jetbrains.kotlin.plugin.compose")
  id("dev.icerock.mobile.multiplatform-resources")
  id("com.github.gmazzo.buildconfig") version "5.3.5"
}

group = "chat.simplex"
version = extra["android.version_name"] as String

val simplexAssetsDir = rootProject.findProperty("simplex.assets.dir") as String?
val simplexAssetsLocal = file("src/commonMain/resources/assets/simplex")
val hasSimplexAssets = simplexAssetsDir != null

if (simplexAssetsDir != null) {
  val resolvedAssetsDir = rootProject.rootDir.resolve(simplexAssetsDir)
  val srcImagesDir = resolvedAssetsDir.resolve("multiplatform/resources/MR/images")
  val verifySimplexAssets = tasks.register("verifySimplexAssets") {
    doLast {
      if (!srcImagesDir.isDirectory) {
        throw GradleException("Source assets not found: $srcImagesDir (run resize.sh first)")
      }
    }
  }
  tasks.register<Sync>("copySimplexAssets") {
    dependsOn(verifySimplexAssets)
    from(srcImagesDir)
    into(simplexAssetsLocal.resolve("MR/images"))
  }
} else {
  tasks.register<Delete>("cleanSimplexAssets") {
    delete(simplexAssetsLocal)
  }
}

kotlin {
  androidTarget()
  jvm("desktop")
  applyDefaultHierarchyTemplate()
  sourceSets {
    all {
      languageSettings {
        optIn("kotlinx.coroutines.DelicateCoroutinesApi")
        optIn("androidx.compose.foundation.ExperimentalFoundationApi")
        optIn("androidx.compose.ui.text.ExperimentalTextApi")
        optIn("androidx.compose.material.ExperimentalMaterialApi")
        optIn("com.arkivanov.decompose.ExperimentalDecomposeApi")
        optIn("kotlinx.serialization.InternalSerializationApi")
        optIn("kotlinx.serialization.ExperimentalSerializationApi")
        optIn("androidx.compose.ui.ExperimentalComposeUiApi")
        optIn("com.google.accompanist.permissions.ExperimentalPermissionsApi")
      }
    }

    val commonMain by getting {
      dependencies {
        api(compose.runtime)
        api(compose.foundation)
        api(compose.material)
        api("org.jetbrains.kotlinx:kotlinx-serialization-json:1.6.3")
        api("org.jetbrains.kotlinx:kotlinx-datetime:0.5.0")
        api("com.russhwolf:multiplatform-settings:1.1.1")
        api("com.charleskorn.kaml:kaml:0.59.0")
        api("org.jetbrains.compose.ui:ui-text:${rootProject.extra["compose.version"] as String}")
        implementation("org.jetbrains.compose.material:material-icons-core:1.7.3")
        implementation("org.jetbrains.compose.material:material-icons-extended:1.7.3")
        //Barcode
        api("org.boofcv:boofcv-core:1.1.3")
        implementation("com.godaddy.android.colorpicker:compose-color-picker-jvm:0.7.0")
        // Link Previews
        implementation("org.jsoup:jsoup:1.17.2")
        implementation("com.squareup.okhttp3:okhttp:4.12.0") // Têkilî: requests over Tor SOCKS without local DNS lookup
        // Resources
        api("dev.icerock.moko:resources:0.27.1")
        api("dev.icerock.moko:resources-compose:0.27.1")

        // Markdown
        implementation("com.mikepenz:multiplatform-markdown-renderer:0.34.0")
        implementation("com.mikepenz:multiplatform-markdown-renderer-m2:0.34.0")
      }
    }
    val commonTest by getting {
      dependencies {
        implementation(kotlin("test"))
        implementation(kotlin("test-junit"))
        implementation(kotlin("test-common"))
        implementation(kotlin("test-annotations-common"))
      }
    }
    val androidMain by getting {
      kotlin.srcDir("src/androidMain/java") // Têkilî: tor-android wrapper (Java), see org/torproject/jni/README.md
      dependencies {
        implementation("androidx.activity:activity-compose:1.9.1")
        val workVersion = "2.9.1"
        implementation("androidx.work:work-runtime-ktx:$workVersion")

        // Video support
        implementation("com.google.android.exoplayer:exoplayer:2.19.1")

        // Biometric authentication
        implementation("androidx.biometric:biometric:1.2.0-alpha05")

        //Barcode
        implementation("org.boofcv:boofcv-android:1.1.3")

        //Camera Permission
        implementation("com.google.accompanist:accompanist-permissions:0.34.0")

        implementation("androidx.webkit:webkit:1.11.0")

        // GIFs support
        implementation("io.coil-kt:coil-compose:2.6.0")
        implementation("io.coil-kt:coil-gif:2.6.0")

        // Emojis
        implementation("androidx.emoji2:emoji2-emojipicker:1.4.0")

        implementation("com.jakewharton:process-phoenix:3.0.0")

        // https://issuetracker.google.com/issues/351313880
        val cameraXVersion = "1.5.1"
        implementation("androidx.camera:camera-core:${cameraXVersion}")
        implementation("androidx.camera:camera-camera2:${cameraXVersion}")
        implementation("androidx.camera:camera-lifecycle:${cameraXVersion}")
        implementation("androidx.camera:camera-view:${cameraXVersion}")

        // Calls lifecycle listener
        implementation("androidx.lifecycle:lifecycle-process:2.8.4")

        // Têkilî: embedded Tor (Guardian Project tor-android 0.4.9.14, same library as Orbot) + bridges obfs4/Snowflake
        // (IPtProxy). libtor.so comes from the original AAR on Maven Central (task extractTorJni below), the Java
        // wrapper is compiled from src/androidMain/java/org/torproject/jni (see the README there).
        implementation("info.guardianproject:jtorctl:0.4.5.7")
        implementation("com.netzarchitekten:IPtProxy:5.7.0")
        implementation("androidx.localbroadcastmanager:localbroadcastmanager:1.1.0")
      }
    }
    val desktopMain by getting {
      dependencies {
        implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.8.0")
        implementation("com.github.Dansoftowner:jSystemThemeDetector:3.8") {
          exclude("net.java.dev.jna")
        }
        // For jSystemThemeDetector only
        implementation("net.java.dev.jna:jna-platform:5.14.0")
        implementation("com.github.oshi:oshi-core:6.4.13")
        implementation("com.sshtools:two-slices:0.9.1")
        implementation("org.slf4j:slf4j-simple:2.0.12")
        implementation("uk.co.caprica:vlcj:4.8.3")
        implementation("net.java.dev.jna:jna:5.14.0")
        implementation(project(":external:nanohttpd"))
      }
    }
    val desktopTest by getting {
      dependencies {
        implementation(compose.desktop.currentOs)
      }
    }
  }
}

// Têkilî: native Tor libraries from the original tor-android AAR on Maven Central (signed by the Guardian Project).
// Only jni/ is used; the SHA-256 of the AAR is fixed here, so a changed file stops the build.
val torAndroidAar: Configuration by configurations.creating { isTransitive = false }
dependencies { torAndroidAar("info.guardianproject:tor-android:0.4.9.14@aar") }
val torAndroidAarSha256 = "28ff2bb6d4d42eabe57183dedd7a97fce77e8ce4b6f5af6fa03993b3ca054edd"
val torJniDir = layout.buildDirectory.dir("tor-android/jni")
val extractTorJni = tasks.register<Sync>("extractTorJni") {
  val aar = torAndroidAar
  inputs.files(aar)
  inputs.property("sha256", torAndroidAarSha256)
  from({ zipTree(aar.singleFile) }) {
    include("jni/**")
    eachFile { relativePath = RelativePath(true, *relativePath.segments.drop(1).toTypedArray()) }
    includeEmptyDirs = false
  }
  into(torJniDir)
  doFirst {
    val f = aar.singleFile
    val sha = MessageDigest.getInstance("SHA-256").digest(f.readBytes()).joinToString("") { "%02x".format(it) }
    if (sha != torAndroidAarSha256) throw GradleException("SHA-256 of ${f.name} is $sha, expected $torAndroidAarSha256")
  }
}
tasks.matching { it.name.startsWith("merge") && it.name.endsWith("JniLibFolders") }.configureEach { dependsOn(extractTorJni) }

android {
  namespace = "chat.simplex.common"
  compileSdk = 36
  sourceSets["main"].manifest.srcFile("src/androidMain/AndroidManifest.xml")
  sourceSets["main"].jniLibs.srcDir(torJniDir)
  sourceSets["main"].java.srcDir("src/androidMain/java")
  defaultConfig {
    minSdk = 26
  }
  testOptions.targetSdk = 36
  lint.targetSdk = 36
}

multiplatformResources {
  resourcesPackage.set("chat.simplex.res")
  resourcesSourceSets {
    getByName("commonMain").srcDirs(if (hasSimplexAssets) simplexAssetsLocal.resolve("MR") else file("src/commonMain/resources/assets/default/MR"))
  }
}

buildConfig {
  forClass("BuildConfigCommon") {
    buildConfigField("String", "ANDROID_VERSION_NAME", "\"${extra["android.version_name"]}\"")
    buildConfigField("int", "ANDROID_VERSION_CODE", "${extra["android.version_code"]}")
    buildConfigField("String", "DESKTOP_VERSION_NAME", "\"${extra["desktop.version_name"]}\"")
    buildConfigField("int", "DESKTOP_VERSION_CODE", "${extra["desktop.version_code"]}")
    buildConfigField("String", "DATABASE_BACKEND", "\"${extra["database.backend"]}\"")
    buildConfigField("Boolean", "SIMPLEX_ASSETS", "$hasSimplexAssets")
    // Têkilî: own onion servers (gradle.properties tekili.smp / tekili.xftp)
    buildConfigField("String", "TEKILI_SMP", "\"${(extra["tekili.smp"] as String).trim()}\"")
    buildConfigField("String", "TEKILI_XFTP", "\"${(extra["tekili.xftp"] as String).trim()}\"")
    // Têkilî: address of the help contact for "Report a problem" (gradle.properties tekili.hilfe; empty = entry hidden)
    val tekiliHilfe = (extra["tekili.hilfe"] as String).trim()
    if (!Regex("[A-Za-z0-9:/._#=?&%+-]*").matches(tekiliHilfe)) throw GradleException("tekili.hilfe contains unexpected characters")
    buildConfigField("String", "TEKILI_HILFE", "\"$tekiliHilfe\"")
    // Têkilî: donation addresses for "Support" (gradle.properties tekili.spende.xmr / .btc / .sol; empty = way hidden)
    val spendeXmr = ((extra.properties["tekili.spende.xmr"] as String?) ?: "").trim()
    val spendeBtc = ((extra.properties["tekili.spende.btc"] as String?) ?: "").trim()
    val spendeSol = ((extra.properties["tekili.spende.sol"] as String?) ?: "").trim()
    val base58 = "[1-9A-HJ-NP-Za-km-z]"
    if (spendeXmr.isNotEmpty() && !Regex("[48]$base58{94}|4$base58{105}").matches(spendeXmr)) throw GradleException("tekili.spende.xmr is not a Monero address")
    if (spendeBtc.isNotEmpty() && !Regex("bc1[ac-hj-np-z02-9]{11,71}|[13]$base58{25,34}").matches(spendeBtc)) throw GradleException("tekili.spende.btc is not a Bitcoin address")
    // A Solana address is a public key of 32 bytes in Base58 (usually 43 or 44 characters)
    fun base58Length(s: String): Int? {
      val alphabet = "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz"
      val bytes = ArrayList<Int>() // the number in base 256, lowest byte first, without leading zero bytes
      for (c in s) {
        var carry = alphabet.indexOf(c)
        if (carry < 0) return null
        for (j in bytes.indices) {
          carry += bytes[j] * 58
          bytes[j] = carry and 0xff
          carry = carry shr 8
        }
        while (carry > 0) {
          bytes.add(carry and 0xff)
          carry = carry shr 8
        }
      }
      return s.takeWhile { it == '1' }.length + bytes.size
    }
    if (spendeSol.isNotEmpty() && (spendeSol.length !in 32..44 || base58Length(spendeSol) != 32)) throw GradleException("tekili.spende.sol is not a Solana address")
    buildConfigField("String", "TEKILI_SPENDE_XMR", "\"$spendeXmr\"")
    buildConfigField("String", "TEKILI_SPENDE_BTC", "\"$spendeBtc\"")
    buildConfigField("String", "TEKILI_SPENDE_SOL", "\"$spendeSol\"")
    buildConfigField("int", "TEKILI_VERSION_CODE", "${(extra["tekili.version_code"] as String).trim().toInt()}")
  }
}

afterEvaluate {
  tasks.named("generateMRcommonMain") {
    dependsOn("adjustFormatting")
    if (hasSimplexAssets) {
      dependsOn("copySimplexAssets")
    } else {
      dependsOn("cleanSimplexAssets")
    }
  }
  tasks.create("adjustFormatting") {
    doLast {
      val debug = false
      val stringRegex = Regex(".*<string .*</string>.*")
      val startStringRegex = Regex("<string [^>]*>")
      val endStringRegex = Regex("</string>[ ]*")
      val endTagRegex = Regex("</")
      val anyHtmlRegex = Regex("[^>]*>.*(<|>).*</string>|[^>]*>.*(&lt;|&gt;).*</string>")
      val fontLtGtRegex = Regex("[^>]*>.*&lt;font[^>]*&gt;.*&lt;/font&gt;.*</string>")
      val unbracketedColorRegex = Regex("color=#[abcdefABCDEF0-9]{3,6}")
      val correctHtmlRegex = Regex("[^>]*>.*<b>.*</b>.*</string>|[^>]*>.*<i>.*</i>.*</string>|[^>]*>.*<u>.*</u>.*</string>|[^>]*>.*<font[^>]*>.*</font>.*</string>")
      val possibleFormat = listOf("s", "d", "1\$s", "2\$s", "3\$s", "4\$s", "1\$d", "2\$d", "3\$d", "4\$d", "1\$02d", "2\$02d", "3\$02d", "2s", "f")

      fun String.id(): String = replace("<string name=\"", "").trim().substringBefore("\"")

      fun String.formatting(filepath: String): List<String> {
        if (!contains("%")) return emptyList()
        val value = substringAfter("\">").substringBeforeLast("</string>")

        val formats = ArrayList<String>()
        var substring = value.substringAfter("%")
        while (true) {
          var foundFormat = false
          for (format in possibleFormat) {
            if (substring.startsWith(format)) {
              formats.add(format)
              foundFormat = true
              break
            }
          }
          if (!foundFormat) {
            throw Exception("Unknown formatting in string. Add it to 'possibleFormat' in common/build.gradle.kts if needed: $this \nin $filepath")
          }
          val was = substring
          substring = substring.substringAfter("%")
          if (was.length == substring.length) break
        }
        return if (formats.any { it.startsWith("1$") || it.startsWith("2$") || it.startsWith("3$") || it.startsWith("4$") }) {
          formats.sortedBy { it.substringBefore('$').toIntOrNull() ?: throw Exception("Formatting don't have positional arguments: $this \nin $filepath") }
        } else {
          formats
        }
      }

      fun String.removeCDATA(): String =
        if (contains("<![CDATA")) {
          replace("<![CDATA[", "").replace("]]></string>", "</string>")
        } else {
          this
        }

      fun String.addCDATA(filepath: String): String {
        //return this
        if (anyHtmlRegex.matches(this)) {
          val prepared = if (fontLtGtRegex.matches(this) || unbracketedColorRegex.containsMatchIn(this)) {
            replace("&lt;", "<").replace("&gt;", ">").replace(unbracketedColorRegex) { it.value.replace("color=#", "color=\"#") + "\"" }
          } else this
          val countOfStartTag = prepared.count { it == '<' }
          val countOfEndTag = prepared.count { it == '>' }
          if (countOfStartTag != countOfEndTag || countOfStartTag != endTagRegex.findAll(prepared).count() * 2 || !correctHtmlRegex.matches(prepared)) {
            if (debug) {
              println("Wrong string:")
              println(this)
              println("in $filepath")
              println("   ")
            } else {
              throw Exception("Wrong string: $this \nin $filepath")
            }
          }
          val res = prepared.replace(startStringRegex) { it.value + "<![CDATA[" }.replace(endStringRegex) { "]]>" + it.value }
          if (debug) {
            println("Changed string:")
            println(this)
            println(res)
            println("   ")
          }
          return res
        }
        if (debug) {
          println("Correct string:")
          println(this)
          println("   ")
        }
        return this
      }
      val fileRegex = Regex("moko-resources/../strings.xml$|moko-resources/..-.../strings.xml$|moko-resources/..-../strings.xml$|moko-resources/base/strings.xml$")
      val tree = fileTree("src/commonMain/moko-resources").filter { fileRegex.containsMatchIn(it.absolutePath.replace("\\", "/")) }.asFileTree
      val baseStringsFile = tree.firstOrNull { it.absolutePath.replace("\\", "/").endsWith("base/strings.xml") } ?: throw Exception("No base/strings.xml found")
      val lvStringsFile = tree.firstOrNull { it.absolutePath.replace("\\", "/").endsWith("lv/strings.xml") } ?: throw Exception("No base/strings.xml found")
      val treeList = ArrayList(tree.toList())
      treeList.remove(baseStringsFile)
      // removed lv/strings.xml file with 100+ errors
      treeList.remove(lvStringsFile)
      treeList.add(0, baseStringsFile)
      val baseFormatting = mutableMapOf<String, List<String>>()
      treeList.forEachIndexed { index, file ->
        val isBase = index == 0
        val initialLines = ArrayList<String>()
        val finalLines = ArrayList<String>()
        val errors = ArrayList<String>()

        file.useLines { lines ->
          val multiline = ArrayList<String>()
          lines.forEach { line ->
            initialLines.add(line)
            if (stringRegex.matches(line)) {
              val fixedLine = line.removeCDATA().addCDATA(file.absolutePath)
              val lineId = fixedLine.id()
              if (isBase) {
                baseFormatting[lineId] = fixedLine.formatting(file.absolutePath)
              } else if (baseFormatting[lineId] != fixedLine.formatting(file.absolutePath)) {
                errors.add("Incorrect formatting in string: $fixedLine \nin ${file.absolutePath}.\n" +
                    "If you want to remove non-base translation, search this Regex and replace with empty value in IDE:\n" +
                    "[ ]*<.*\"${line.substringAfter("\"").substringBefore("\"")}\"[^/]*\\n*.*string>\\n")
              }
              finalLines.add(fixedLine)
            } else if (multiline.isEmpty() && startStringRegex.containsMatchIn(line)) {
              multiline.add(line)
            } else if (multiline.isNotEmpty() && endStringRegex.containsMatchIn(line)) {
              multiline.add(line)
              val fixedLines = multiline.joinToString("\n").removeCDATA().addCDATA(file.absolutePath).split("\n")
              val fixedLinesJoined = fixedLines.joinToString("")
              val lineId = fixedLinesJoined.id()
              if (isBase) {
                baseFormatting[lineId] = fixedLinesJoined.formatting(file.absolutePath)
              } else if (baseFormatting[lineId] != fixedLinesJoined.formatting(file.absolutePath)) {
                errors.add("Incorrect formatting in string: $fixedLinesJoined \nin ${file.absolutePath}")
              }
              finalLines.addAll(fixedLines)
              multiline.clear()
            } else if (multiline.isNotEmpty()) {
              multiline.add(line)
            } else {
              finalLines.add(line)
            }
          }
          if (multiline.isNotEmpty()) {
            errors.add("Unclosed string tag: ${multiline.joinToString("\n")} \nin ${file.absolutePath}")
          }
        }

        if (errors.isNotEmpty()) {
          throw Exception("Found errors: \n\n${errors.joinToString("\n\n")}")
        }

        if (!debug && finalLines != initialLines) {
          file.writer().use {
            finalLines.forEachIndexed { index, line ->
              it.write(line)
              if (index != finalLines.lastIndex) {
                it.write("\n")
              }
            }
          }
        }
      }
    }
  }
}
