// Memberi tahu Gradle tempat mengunduh komponen dan nama proyek ini.
pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
    }
}
rootProject.name = "tv-saya"
include(":app")
