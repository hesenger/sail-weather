plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
}

android {
    namespace = "io.simplestcode.sailweather"
    compileSdk = 37

    defaultConfig {
        applicationId = "io.simplestcode.sailweather"
        minSdk = 26
        targetSdk = 36
        versionCode = 2
        versionName = "1.1"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildFeatures { compose = true }

    androidResources { localeFilters += listOf("en", "es", "pt") }

    // The release is signed only when the four variables are given. Nothing about the key is in this repository.
    val keystore = providers.environmentVariable("SAIL_KEYSTORE").orNull
    if (keystore != null) {
        signingConfigs.create("release") {
            storeFile = file(keystore)
            storePassword = providers.environmentVariable("SAIL_KEYSTORE_PASSWORD").get()
            keyAlias = providers.environmentVariable("SAIL_KEY_ALIAS").get()
            keyPassword = providers.environmentVariable("SAIL_KEY_PASSWORD").get()
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.findByName("release")
        }
    }

    // The list of libraries that Android Studio adds is encrypted for Google, so nobody else can check it.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    // The language can be changed in the app, so every language is always installed.
    bundle { language { enableSplit = false } }

    // List of domains that OkHttp needs only for cookies, which are not used here. It has another license (MPL).
    packaging { resources.excludes += "okhttp3/internal/publicsuffix/**" }

    testOptions { unitTests.isIncludeAndroidResources = true }

    lint {
        abortOnError = true
        checkReleaseBuilds = true
    }
}

kotlin { jvmToolchain(17) }

/** Map, font and license texts come from the folders shared with the iOS app, so there is only one copy in Git. */
abstract class SharedAssets : DefaultTask() {
    @get:Inject abstract val files: FileSystemOperations

    @get:InputDirectory @get:PathSensitive(PathSensitivity.RELATIVE) abstract val map: DirectoryProperty
    @get:InputFile @get:PathSensitive(PathSensitivity.NAME_ONLY) abstract val font: RegularFileProperty
    @get:InputDirectory @get:PathSensitive(PathSensitivity.RELATIVE) abstract val licenses: DirectoryProperty
    @get:OutputDirectory abstract val output: DirectoryProperty

    @TaskAction
    fun copy() {
        files.sync {
            into(output)
            from(map)
            from(font) { into("fonts") }
            from(licenses) {
                into("licenses")
                // These two are only for the iOS libraries.
                exclude("License-GRDB.txt", "License-MapLibre.txt")
            }
        }
    }
}

val repository = layout.projectDirectory.dir("../..")
val sharedAssets = tasks.register<SharedAssets>("sharedAssets") {
    map = repository.dir("shared/MapData")
    font = repository.file("ios/App/Resources/Fonts/Archivo.ttf")
    licenses = repository.dir("ios/App/Resources/Licenses")
}

androidComponents.onVariants { variant ->
    variant.sources.assets?.addGeneratedSourceDirectory(sharedAssets, SharedAssets::output)
}

tasks.withType<Test>().configureEach {
    systemProperty("fixtures", repository.dir("shared/fixtures").asFile.path)
    // LIVE=1 ./gradlew test also reads the real server.
    providers.environmentVariable("LIVE").orNull?.let { systemProperty("live", it) }
    inputs.file(repository.file("shared/MapData/basemap.mbtiles")).withPathSensitivity(PathSensitivity.NONE)
    inputs.dir(repository.dir("shared/fixtures")).withPathSensitivity(PathSensitivity.RELATIVE)
    testLogging { events("failed", "skipped"); showStandardStreams = true }
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.material3)
    implementation(libs.activity.compose)
    implementation(libs.core)
    implementation(libs.coroutines.android)
    implementation(libs.maplibre)
    implementation(libs.work)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)

    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.ui.test.junit4)
    androidTestImplementation(libs.test.ext)
    androidTestImplementation(libs.test.runner)
    debugImplementation(libs.compose.ui.test.manifest)
}
