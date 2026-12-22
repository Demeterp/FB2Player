pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
    resolutionStrategy { eachPlugin { if (requested.id.id.startsWith("com.android.")) useModule("com.android.tools.build:gradle:${requested.version}") } }
}
dependencyResolutionManagement { repositories { google(); mavenCentral() } }
rootProject.name = "FB2Player"
include(":library", ":app", ":ru-runtime")
