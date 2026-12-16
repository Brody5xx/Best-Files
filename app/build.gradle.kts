plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Número de construcción: lo pone GitHub Actions solo (1, 2, 3...)
val buildNumber = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()

android {
    namespace = "com.luisell.bestfiles"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.luisell.bestfiles"
        minSdk = 26
        targetSdk = 34
        versionCode = buildNumber
        versionName = "1.0 (build $buildNumber)"
        // solo los procesadores de teléfonos (la app pesa menos)
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
    }

    // Firma fija: cada APK nuevo se instala ENCIMA del anterior sin borrar nada
    signingConfigs {
        create("fija") {
            storeFile = rootProject.file("app-keystore.jks")
            storePassword = "bestfiles"
            keyAlias = "bestfiles"
            keyPassword = "bestfiles"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("fija")
        }
        debug {
            signingConfig = signingConfigs.getByName("fija")
        }
    }

    packaging {
        // las librerías nativas van comprimidas: el APK pesa menos al descargarlo
        jniLibs.useLegacyPackaging = true
        resources.excludes += setOf("META-INF/versions/**", "META-INF/*.md", "META-INF/LICENSE*", "META-INF/NOTICE*", "META-INF/DEPENDENCIES", "org/bouncycastle/pqc/**", "org/bouncycastle/x509/*.properties")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    sourceSets["main"].assets.srcDir(layout.buildDirectory.dir("generated/cursor"))
    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
}

// El ayudante del modo ratón (cursor en la TV) va guardado adentro de Best Files
val copiarCursor by tasks.registering(Copy::class) {
    dependsOn(":cursor:assembleRelease")
    from(rootProject.layout.projectDirectory.file("cursor/build/outputs/apk/release/cursor-release.apk"))
    into(layout.buildDirectory.dir("generated/cursor"))
    rename { "cursor.apk" }
}
tasks.named("preBuild") { dependsOn(copiarCursor) }

// Las fotos de pantallas (Robolectric) solo se sacan aquí para revisar el diseño; en GitHub no se corren
tasks.withType<Test>().configureEach {
    if (System.getenv("CI") != null) exclude("**/Capturas*")
}

dependencies {
    // Listas rápidas (solo dibuja lo que se ve en pantalla)
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    // Compartir y abrir archivos con otras apps
    implementation("androidx.core:core:1.13.1")
    // Red: LAN (carpetas compartidas de Windows/SMB), FTP y WebDAV
    implementation("eu.agno3.jcifs:jcifs-ng:2.1.10")
    implementation("commons-net:commons-net:3.11.1")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    // Abrir RAR, 7z, TAR, GZ...
    implementation("org.apache.commons:commons-compress:1.21")
    implementation("org.tukaani:xz:1.9")
    implementation("com.github.junrar:junrar:7.5.5")
    // Motor de 7-Zip: RAR5, y ZIP/7z/RAR con contraseña
    implementation("com.github.omicronapps:7-Zip-JBinding-4Android:Release-16.02-2.03")
    // Control de TV por depuración ADB (Wi-Fi)
    implementation("dev.mobile:dadb:1.2.10")
    // Emparejar con código (Depuración inalámbrica, Android 11+)
    implementation("com.github.MuntashirAkon:libadb-android:3.1.1") { exclude(group = "org.bouncycastle") }
    implementation("org.bouncycastle:bcprov-jdk18on:1.78.1")
    implementation("org.bouncycastle:bcpkix-jdk18on:1.78.1")
    // Escanear documentos (cámara -> PDF) y códigos QR
    implementation("com.google.android.gms:play-services-mlkit-document-scanner:16.0.0-beta1")
    implementation("com.google.zxing:core:3.5.3")
    // ZIP con contraseña (AES-256)
    implementation("net.lingala.zip4j:zip4j:2.11.5")
    // Llenar y firmar PDF
    implementation("com.tom-roush:pdfbox-android:2.0.27.0") { exclude(group = "org.bouncycastle") }
    // Reducir videos (720p)
    implementation("androidx.media3:media3-transformer:1.4.1")
    implementation("androidx.media3:media3-effect:1.4.1")
    implementation("androidx.media3:media3-common:1.4.1")
    implementation("androidx.media3:media3-exoplayer:1.4.1")
    // Leer el texto de fotos y PDF para la IA (letras normales y chino, sin internet)
    implementation("com.google.android.gms:play-services-mlkit-text-recognition-chinese:16.0.1")
    implementation("com.google.android.gms:play-services-mlkit-image-labeling:16.0.8")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.13")
}
