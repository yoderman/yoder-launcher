import java.net.URI
import java.security.MessageDigest

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Release signing comes from the environment only. Without it, release builds
// are signed with the build machine's throwaway debug key.
val signingKeyFile: String? = System.getenv("SIGNING_KEY_FILE")

android {
    namespace = "io.github.yoderman.yoderlauncher"
    compileSdk = 36

    defaultConfig {
        applicationId = "io.github.yoderman.yoderlauncher"
        minSdk = 28
        targetSdk = 28
        versionCode = System.getenv("GITHUB_RUN_NUMBER")?.toInt() ?: 1
        versionName = "0.3.${System.getenv("GITHUB_RUN_NUMBER") ?: "0"}"
        // One universal APK: armeabi-v7a is the head unit, arm64-v8a newer phones. The CI emulator
        // also needs x86_64, which is left out of releases to keep them small.
        ndk {
            abiFilters += listOf("armeabi-v7a", "arm64-v8a")
            if (System.getenv("EMULATOR_BUILD") == "true") abiFilters += "x86_64"
        }
    }

    signingConfigs {
        if (signingKeyFile != null) {
            create("release") {
                storeFile = file(signingKeyFile)
                storePassword = System.getenv("SIGNING_PASSWORD")
                keyAlias = "yoder"
                keyPassword = System.getenv("SIGNING_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true // Strips unused code.
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName(if (signingKeyFile != null) "release" else "debug")
        }
    }

    // Compressed, the APK is less than half the size; Android unpacks what it needs when installing.
    packaging {
        jniLibs { useLegacyPackaging = true }
        dex { useLegacyPackaging = true }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // The tiles inside are already compressed; storing the file as is makes the first-launch copy faster.
    androidResources { noCompress += "mbtiles" }

    lint {
        // The head unit runs Android 9 and the app is not going to the Play Store.
        disable += listOf("ExpiredTargetSdkVersion", "OldTargetApi")
    }
}

kotlin { jvmToolchain(17) }

dependencies {
    // The OpenGL ES build, because the head unit's GPU may not support Vulkan.
    implementation("org.maplibre.gl:android-sdk-opengl:13.8.1")
}

/**
 * Gathers the map made by ci/make-map.sh and downloads the map fonts. Both are too big to keep in git.
 * The map's text is Yoder Sans: the ranges it has characters in are in git (see ci/make-glyphs.js),
 * and every other range is Open Sans under the same name.
 */
abstract class FetchMapData : DefaultTask() {
    @get:Input abstract val url: Property<String>
    @get:Input abstract val sha256: Property<String>
    @get:InputFile abstract val tiles: RegularFileProperty
    @get:InputFile abstract val license: RegularFileProperty
    @get:InputDirectory abstract val glyphs: DirectoryProperty
    @get:OutputDirectory abstract val outputDir: DirectoryProperty

    @get:Inject abstract val files: FileSystemOperations
    @get:Inject abstract val archives: ArchiveOperations

    @TaskAction
    fun fetch() {
        val zip = temporaryDir.resolve("test_data.zip")
        URI(url.get()).toURL().openStream().use { input -> zip.outputStream().use { input.copyTo(it) } }

        val digest = MessageDigest.getInstance("SHA-256")
        zip.inputStream().use { input ->
            val buffer = ByteArray(1 shl 16)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        val actual = digest.digest().joinToString("") { "%02x".format(it) }
        check(actual == sha256.get()) { "Map data checksum mismatch: expected ${sha256.get()}, got $actual" }

        files.sync {
            from(archives.zipTree(zip)) {
                include("fonts/Open Sans Regular/**", "fonts/Open Sans Bold/**", "fonts/Open Sans Italic/**")
            }
            from(tiles)
            from(license) // Shown on the Software Information page.
            into(outputDir)
        }
        zip.delete()
        for ((open, ours) in listOf("Regular" to "Regular", "Bold" to "Strong", "Italic" to "Oblique")) {
            val dir = outputDir.get().asFile.resolve("fonts/Yoder Sans $ours")
            check(outputDir.get().asFile.resolve("fonts/Open Sans $open").renameTo(dir)) { "No Open Sans $open" }
            // These come from the app's own assets instead.
            glyphs.get().asFile.resolve("Yoder Sans $ours").list()!!.forEach { dir.resolve(it).delete() }
        }
    }
}

val fetchMapData = tasks.register<FetchMapData>("fetchMapData") {
    tiles.set(rootProject.layout.projectDirectory.file("map-data/colorado-springs.mbtiles"))
    license.set(rootProject.layout.projectDirectory.file("LICENSE"))
    glyphs.set(layout.projectDirectory.dir("src/main/assets/fonts"))
    url.set("https://github.com/maptiler/tileserver-gl/releases/download/v1.3.0/test_data.zip")
    sha256.set("5aab7976fbedac04122975b34c8bf420fd4947e4503b14e262653694ea611ec0")
}

androidComponents {
    onVariants { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(fetchMapData, FetchMapData::outputDir)
    }
}
