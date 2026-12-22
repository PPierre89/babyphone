plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "fr.penpenic.babyphone.core.detection"
}

dependencies {
    testImplementation(libs.junit)
    testImplementation(project(":core:media")) // les vraies berceuses, pour vérifier qu'elles n'alertent pas
}
