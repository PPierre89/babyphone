plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "fr.penpenic.babyphone.core.network"
}

dependencies {
    api(project(":core:crypto"))
    api(libs.kotlinx.serialization.json)
    api(libs.kotlinx.coroutines.android)
    api(libs.okhttp) // apparaît dans le constructeur de RemoteSignaling (client injectable pour les tests)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
