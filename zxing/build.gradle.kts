plugins {
    alias(libs.plugins.android.library)
}

// zxing-cpp's Android wrapper, built from the pinned submodule in third_party/zxing-cpp.
// Reader-only (no barcode writers) and arm64-v8a only, to keep the native library small.
val wrapper = rootProject.file("third_party/zxing-cpp/wrappers/android/zxingcpp")

android {
    namespace = "zxingcpp.lib"
    compileSdk = 37
    ndkVersion = "28.2.13676358"

    defaultConfig {
        minSdk = 28
        ndk { abiFilters += "arm64-v8a" }
        externalNativeBuild {
            cmake {
                arguments(
                    "-DCMAKE_BUILD_TYPE=MinSizeRel",
                    "-DZXING_READERS=ON",
                    "-DZXING_WRITERS=OFF",
                    "-DANDROID_ARM_NEON=ON",
                )
            }
        }
        consumerProguardFiles(wrapper.resolve("consumer-rules.pro"))
    }

    sourceSets {
        getByName("main") {
            kotlin.directories.add(wrapper.resolve("src/main/java").path)
        }
    }

    externalNativeBuild {
        cmake {
            path = wrapper.resolve("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    api(libs.camera.core)
}
