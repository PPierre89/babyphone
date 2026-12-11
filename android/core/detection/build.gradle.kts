plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "fr.penpenic.babyphone.core.detection"
}

dependencies {
    testImplementation(libs.junit)
}
