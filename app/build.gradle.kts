import java.net.URL
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.example.screenai"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.example.screenai"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "0.1"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-ktx:1.9.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("cz.adaptech.tesseract4android:tesseract4android:4.9.0")
}

// Скачиваем языковые файлы Tesseract (rus, eng) в assets перед сборкой
val tessLangs = listOf("rus", "eng")
val downloadTessdata by tasks.registering {
    val outDir = layout.projectDirectory.dir("src/main/assets/tessdata").asFile
    outputs.dir(outDir)
    doLast {
        outDir.mkdirs()
        tessLangs.forEach { lang ->
            val f = File(outDir, "$lang.traineddata")
            if (!f.exists() || f.length() == 0L) {
                java.net.URL("https://github.com/tesseract-ocr/tessdata_fast/raw/main/$lang.traineddata")
                    .openStream().use { i -> f.outputStream().use { o -> i.copyTo(o) } }
            }
        }
    }
}
tasks.named("preBuild") { dependsOn(downloadTessdata) }
