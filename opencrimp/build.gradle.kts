plugins {
    id("com.android.library")
}

android {
    namespace = "app.intervals.opencrimp"
    compileSdk = 37

    defaultConfig {
        minSdk = 26
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    // the force maths runs on the PC, with real recordings in src/test/resources
    testImplementation("junit:junit:4.13.2")
    testImplementation(kotlin("test"))
}
