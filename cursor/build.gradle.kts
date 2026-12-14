plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// App pequeñita que Best Files instala en la TV para mostrar el cursor (modo ratón)
android {
    namespace = "com.luisell.bestfiles.cursor"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.luisell.bestfiles.cursor"
        minSdk = 22
        targetSdk = 34
        versionCode = 2
        versionName = "1.1"
    }
    signingConfigs {
        create("fija") {
            storeFile = rootProject.file("app-keystore.jks")
            storePassword = "bestfiles"; keyAlias = "bestfiles"; keyPassword = "bestfiles"
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.getByName("fija")
        }
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    lint { abortOnError = false; checkReleaseBuilds = false }
}

android.testOptions.unitTests.isIncludeAndroidResources = true
dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.13")
}
tasks.withType<Test>().configureEach { if (System.getenv("CI") != null) exclude("**/Prueba*") }
