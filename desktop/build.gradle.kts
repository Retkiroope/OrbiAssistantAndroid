import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
  alias(libs.plugins.kotlin.jvm)
  alias(libs.plugins.jetbrains.compose)
  alias(libs.plugins.kotlin.compose)
}

kotlin {
  compilerOptions {
    jvmTarget.set(JvmTarget.JVM_17)
  }
}

java {
  sourceCompatibility = JavaVersion.VERSION_17
  targetCompatibility = JavaVersion.VERSION_17
}

dependencies {
  implementation(project(":shared"))
  implementation(compose.desktop.currentOs)
  implementation(libs.kotlinx.coroutines.core)
  implementation(libs.kotlinx.coroutines.swing)
  implementation(libs.okhttp)
  implementation(libs.org.json)
  implementation(libs.jna)
  implementation(libs.jna.platform)
  testImplementation(libs.junit)
}

compose.desktop {
  application {
    mainClass = "com.example.orbi.desktop.MainKt"
    nativeDistributions {
      targetFormats(TargetFormat.Exe, TargetFormat.Msi)
      packageName = "Orbi"
      packageVersion = "2.0.8"
      vendor = "Orbi"
      description = "Orbi Assistant for Windows"
      windows {
        shortcut = true
        menuGroup = "Orbi"
      }
    }
  }
}
