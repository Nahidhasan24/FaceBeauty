plugins {
    alias(libs.plugins.android.library)
    `maven-publish`
}

android {
    namespace = "com.facebeauty.livekit"
    compileSdk = 36

    defaultConfig {
        minSdk = 24
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // JVM tests cover the pure geometry rules; GPU behaviour is covered by androidTest
    // (BeautyVideoProcessorGeometryTest, needs a device or emulator).
    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    publishing {
        singleVariant("release") {
            withSourcesJar()
        }
    }
}

dependencies {
    api(project(":beauty"))
    // Provided by the app, so the app's LiveKit version is the one used.
    compileOnly(libs.livekit.android)
    // BeautyLiveKit calls LiveKit's suspend functions; coroutines come with LiveKit at runtime.
    compileOnly(libs.kotlinx.coroutines.android)

    testImplementation(libs.junit)
    // Device tests run the real WebRTC classes, so LiveKit is bundled into the test APK only.
    androidTestImplementation(libs.livekit.android)
    androidTestImplementation(libs.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
}

afterEvaluate {
    publishing {
        publications {
            create<MavenPublication>("release") {
                from(components["release"])
                artifactId = "beauty-livekit"
                pom {
                    name.set("FaceBeauty for LiveKit")
                    description.set("LiveKit VideoProcessor and camera capturer for FaceBeauty.")
                }
            }
        }
    }
}
