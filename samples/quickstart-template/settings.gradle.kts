pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        exclusiveContent {
            forRepository { maven { url = uri(providers.gradleProperty("duskTestRepository").get()) } }
            filter { includeGroup("io.github.asasa868") }
        }
        google()
        mavenCentral()
    }
}
rootProject.name = "DuskQuickstart"
include(":androidApp")
