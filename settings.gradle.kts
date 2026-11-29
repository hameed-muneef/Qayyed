pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}
rootProject.name = "qayyid"
include(":core:domain")
include(":core:export")
include(":core:backup")
// The Android app module needs JDK 17 and the Android SDK. It is skipped when
// -PdomainOnly=true so the pure Kotlin module can be tested on a plain JDK.
if (providers.gradleProperty("domainOnly").orNull != "true") {
    include(":core:database")
    include(":app")
}
