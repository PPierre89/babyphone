plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "fr.penpenic.babyphone.core.crypto"
}

dependencies {
    testImplementation(libs.junit)
}
