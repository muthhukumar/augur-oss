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

rootProject.name = "Augur"
include(":app")
include(":core:design")
include(":core:data")
include(":core:context")
include(":engine")
include(":eval")
include(":feature:home")
include(":feature:onboarding")
include(":feature:settings")
include(":benchmark")
