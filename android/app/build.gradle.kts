plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

// Package just the offline KaTeX runtime, fonts and license, not a WebJar on the classpath.
val katex by configurations.creating { isTransitive = false }
val katexVersion = "0.16.47"
val katexAssets = tasks.register<Sync>("katexAssets") {
    val prefix = "META-INF/resources/webjars/katex/$katexVersion/"
    from(katex.elements.map { files -> zipTree(files.single().asFile) }) {
        include("${prefix}dist/katex.min.*", "${prefix}dist/fonts/*.woff2", "${prefix}LICENSE*")
        eachFile { path = "katex/" + path.removePrefix(prefix).removePrefix("dist/") }
        includeEmptyDirs = false
    }
    into(layout.buildDirectory.dir("generated/katexAssets"))
    doLast {
        check(destinationDir.resolve("katex/katex.min.js").isFile &&
            destinationDir.resolve("katex/katex.min.css").isFile &&
            destinationDir.resolve("katex/fonts/KaTeX_Main-Regular.woff2").isFile)
    }
}

android {
    namespace = "com.afkhw.study"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.afkhw.study"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
    }
    sourceSets["main"].assets.srcDir(katexAssets)
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            excludes += "/META-INF/DEPENDENCIES"
            excludes += "/META-INF/LICENSE*"
            excludes += "/META-INF/NOTICE*"
        }
    }
}

dependencies {
    katex("org.webjars.npm:katex:$katexVersion")
    implementation(platform("androidx.compose:compose-bom:2025.04.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.work:work-runtime-ktx:2.10.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.8.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.1")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    // Извлечение текста из PDF (двухбуквенные кириллические шрифты, ToUnicode и т. д.)
    implementation("com.tom-roush:pdfbox-android:2.0.27.0")

    debugImplementation("androidx.compose.ui:ui-tooling")

    testImplementation("junit:junit:4.13.2")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.1")
}
