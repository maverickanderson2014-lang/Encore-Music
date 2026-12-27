plugins { id("com.android.application") }

val appVersion = 1

android {
    namespace = "app.encore.player"
    compileSdk = 35
    defaultConfig {
        applicationId = "app.encore.player"
        minSdk = 29
        targetSdk = 35
        versionCode = appVersion
        versionName = "1.$appVersion"
        resourceConfigurations += "en"
        buildConfigField("String", "SITE", "\"https://music.amazon.com\"")
        buildConfigField("boolean", "STANDIN", "false")
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        // The test build is the same shrunk code, but it never opens Amazon. It plays a stand-in page kept inside the app.
        create("trial") {
            initWith(getByName("release"))
            applicationIdSuffix = ".trial"
            signingConfig = signingConfigs.getByName("debug")
            buildConfigField("String", "SITE", "\"https://encore.test\"")
            buildConfigField("boolean", "STANDIN", "true")
        }
    }
    buildFeatures { buildConfig = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    dependenciesInfo { includeInApk = false; includeInBundle = false }
    packaging { resources.excludes += setOf("META-INF/**", "kotlin/**", "**.properties") }
    lint { abortOnError = false; checkReleaseBuilds = false }
}

dependencies { implementation("androidx.webkit:webkit:1.12.1") }
