import com.android.build.api.dsl.ApplicationBuildType

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// Google's public sample IDs: real test ads that earn nothing. Set admobAppId and admobRewardedId in
// gradle.properties to use your own. Debug builds always use these, since testing with live ads can get an account suspended.
val testAppId = "ca-app-pub-3940256099942544~3347511713"
val testRewardedId = "ca-app-pub-3940256099942544/5224354917"
fun ApplicationBuildType.adIds(app: String, rewarded: String) {
    manifestPlaceholders["admobAppId"] = app
    buildConfigField("String", "ADMOB_APP_ID", "\"$app\"")
    buildConfigField("String", "ADMOB_REWARDED_ID", "\"$rewarded\"")
}

android {
    namespace = "com.unbooxers.tumblelume"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.unbooxers.tumblelume"
        minSdk = 24
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        debug { adIds(testAppId, testRewardedId) }
        release {
            val app = providers.gradleProperty("admobAppId").orNull
            val rewarded = providers.gradleProperty("admobRewardedId").orNull
            require((app == null) == (rewarded == null)) { "Set both admobAppId and admobRewardedId, or neither." }
            adIds(app ?: testAppId, rewarded ?: testRewardedId)
            optimization {
                enable = true
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    testOptions {
        unitTests.all {
            it.maxHeapSize = "2g"
            // Editing a level file must re-run the campaign checks.
            it.inputs.dir("src/main/assets/levels")
            it.testLogging.showStandardStreams = true
        }
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.ktx)
    implementation(libs.admob)
    implementation(libs.ump)
    // Not used directly. AdMob brings in a version so old that the shrunk release build crashes at launch.
    implementation(libs.androidx.work)
    testImplementation(libs.junit)
    testImplementation(libs.json)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}