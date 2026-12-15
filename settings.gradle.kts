pluginManagement {
    includeBuild("build-logic")
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.PREFER_PROJECT)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "DuskKMP"
include(":dusk-core", ":dusk-state", ":dusk-logging", ":dusk-network", ":dusk-starter", ":dusk-storage", ":dusk-session", ":dusk-navigation", ":dusk-auth", ":dusk-compose", ":dusk-telemetry", ":dusk-media", ":dusk-camera", ":dusk-notification", ":dusk-share", ":dusk-work", ":dusk-update", ":dusk-webview", ":dusk-push", ":dusk-testing", ":dusk-debug", ":dusk-preset", ":dusk-starter-full", ":composeApp", ":androidApp", ":desktopApp")

rootProject.children.forEach { module ->
    val directory = if (module.name.startsWith("dusk-")) "modules" else "apps"
    module.projectDir = file("$directory/${module.name}")
}

include(":samples:recipes", ":samples:recipes:hilt-demo")

include(":samples:benchmark")
