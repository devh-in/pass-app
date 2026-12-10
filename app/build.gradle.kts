import java.security.MessageDigest
import java.util.zip.ZipFile

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

// The on-device AI runtime (LiteRT-LM's native library, ~23 MB) isn't packaged. The app downloads it from
// Google's Maven repository when on-device AI is turned on, and checks it against the hash and size taken
// here from the very AAR the app is compiled against, so the two can never drift apart.
val litertlmVersion: String = libs.versions.litertlm.get()
val litertlmSo: Pair<String, Long> = run {
    val aar = configurations.detachedConfiguration(
        dependencies.create("com.google.ai.edge.litertlm:litertlm-android:$litertlmVersion@aar"),
    ).singleFile
    ZipFile(aar).use { zip ->
        val entry = zip.getEntry("jni/arm64-v8a/liblitertlm_jni.so")
        val md = MessageDigest.getInstance("SHA-256")
        zip.getInputStream(entry).use { input ->
            val buf = ByteArray(1 shl 16)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        md.digest().joinToString("") { "%02x".format(it) } to entry.size
    }
}

android {
    namespace = "dev.sexywallet"
    compileSdk = 37

    defaultConfig {
        minSdk = 28
        targetSdk = 36
        // CI sets these from its run number; local builds stay 1
        versionCode = System.getenv("VERSION_CODE")?.toIntOrNull() ?: 1
        versionName = System.getenv("VERSION_NAME") ?: "1.0"
        ndk { abiFilters += listOf("arm64-v8a") }
        buildConfigField("String", "LITERTLM_VERSION", "\"$litertlmVersion\"")
        buildConfigField("String", "LITERTLM_SO_SHA256", "\"${litertlmSo.first}\"")
        buildConfigField("long", "LITERTLM_SO_SIZE", "${litertlmSo.second}L")
    }

    defaultConfig { applicationId = "in.devh.pass"; manifestPlaceholders["appLabel"] = "DevH Password Manager"; manifestPlaceholders["authScheme"] = "devhpass"; buildConfigField("String", "PASS_APP", "\"pass\"") }

    signingConfigs {
        // release key from the environment (CI); without it, release builds are signed with the debug key
        System.getenv("SIGNING_STORE")?.let { store ->
            create("release") {
                storeFile = file(store)
                storePassword = System.getenv("SIGNING_STORE_PASSWORD")
                keyAlias = System.getenv("SIGNING_KEY_ALIAS")
                keyPassword = System.getenv("SIGNING_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        // a test build that installs next to the real app: own package, own data
        create("beta") {
            initWith(getByName("debug"))
            applicationIdSuffix = ".beta"
            matchingFallbacks += "debug"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures { compose = true; buildConfig = true }

    testOptions { unitTests { isReturnDefaultValues = true } }

    packaging {
        // store native code and dex compressed: about half the download; Android extracts the libraries at install
        jniLibs {
            useLegacyPackaging = true
            // downloaded at runtime instead, see AiRuntime
            excludes += "**/liblitertlm_jni.so"
        }
        dex { useLegacyPackaging = true }
        resources {
            excludes += listOf(
                "META-INF/**/LICENSE*",
                "META-INF/*.version",
                "META-INF/**/*.kotlin_module.txt",
                // Picnic cipher tables. R8 drops the classes; these files would still ship (~1.2 MB).
                "org/bouncycastle/pqc/**",
            )
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.biometric)
    implementation(libs.androidx.fragment)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.icons.extended)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.zxing.core)
    implementation(libs.bouncycastle)
    implementation(libs.androidx.credentials)
    implementation(libs.androidx.autofill)
    implementation(libs.okhttp)
    implementation(libs.lottie.compose)
    implementation(project(":zxing"))
    implementation(libs.camera.camera2)
    implementation(libs.camera.lifecycle)
    implementation(libs.camera.view)
    implementation(libs.mlkit.barcode)
    implementation(libs.play.services.base)
    implementation(libs.coroutines.play)
    implementation(libs.jj2000)
    testImplementation(libs.junit)
    // real org.json for unit tests (the android.jar stub throws "not mocked")
    testImplementation("org.json:json:20240303")
    implementation(libs.litertlm)
}

// pass -Dqr.* through to unit tests (paths to personal QR samples, which are never committed)
tasks.withType<Test>().configureEach {
    System.getProperties().stringPropertyNames().filter { it.startsWith("qr.") }.forEach { systemProperty(it, System.getProperty(it)) }
}
