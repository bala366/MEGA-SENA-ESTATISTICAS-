plugins {
    id("com.android.application")
}

android {
    namespace = "br.com.megasena.verde"
    compileSdk = 35

    defaultConfig {
        applicationId = "br.com.megaestudo.grupocampeao20"
        minSdk = 23
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"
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
}
