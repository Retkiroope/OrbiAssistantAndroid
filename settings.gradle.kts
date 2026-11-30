pluginManagement {
  repositories {
    google {
      content {
        includeGroupByRegex("com\\.android.*")
        includeGroupByRegex("com\\.google.*")
        includeGroupByRegex("androidx.*")
      }
    }
    mavenCentral()
    gradlePluginPortal()
  }
}

plugins { id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0" }

dependencyResolutionManagement {
  repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
  repositories {
    google()
    mavenCentral()
  }
}

rootProject.name = "My Application"

include(":app", ":shared")

// Include Windows/Desktop JVM target on desktop OSes (or when -PincludeDesktop=true is passed),
// while keeping Google AI Studio's Linux Android cloud builder fast and Android-only.
val hostOs = System.getProperty("os.name").orEmpty().lowercase()
val includeDesktop = hostOs.contains("win") ||
  hostOs.contains("mac") ||
  providers.gradleProperty("includeDesktop").map { it.toBoolean() }.getOrElse(false)
if (includeDesktop) {
  include(":desktop")
}
