plugins {
    id("com.android.application")
}

android {
    namespace = "app.smtgpm.doctolibalerts"
    compileSdk = 36

    defaultConfig {
        applicationId = "app.smtgpm.doctolibalerts"
        minSdk = 26
        targetSdk = 35 // 36 would force edge-to-edge drawing under the status bar
        // Release builds get the version from the tag: -PappVersion=1.2.3.
        val version = providers.gradleProperty("appVersion").orElse("0.1.0").get()
        val (major, minor, patch) = version.split('.').map { it.toInt() }
        versionCode = major * 10000 + minor * 100 + patch
        versionName = version
    }

    signingConfigs {
        create("release") {
            // The patched Doctolib only answers apps signed with the certificate set in the
            // "Availability service" patch option.
            storeFile = file(providers.gradleProperty("alertsKeystore").orElse("../alerts.keystore").get())
            storePassword = providers.gradleProperty("alertsKeystorePassword").orElse("morphe").get()
            keyAlias = providers.gradleProperty("alertsKeyAlias").orElse("alerts").get()
            keyPassword = providers.gradleProperty("alertsKeyPassword").orElse("morphe").get()
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
        }
        debug {
            signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20260814")
}
