pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}

val candidateRepository = providers.gradleProperty("duskTestRepository").get()
dependencyResolutionManagement {
    versionCatalogs { create("libs") { from(files("../../gradle/libs.versions.toml")) } }
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        exclusiveContent {
            forRepository {
                maven {
                    name = "isolatedCandidate"
                    url = file(candidateRepository).toURI()
                    metadataSources { gradleMetadata() }
                }
            }
            filter { includeGroup("io.github.asasa868") }
        }
        google()
        mavenCentral()
    }
}
rootProject.name = "DuskExternalConsumer"
include(":plain", ":state-only", ":compose", ":per-module", ":no-logging")
include(":mobile", ":multiplatform")
