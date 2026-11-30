import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
  alias(libs.plugins.kotlin.multiplatform)
  alias(libs.plugins.android.kotlin.multiplatform.library)
  alias(libs.plugins.jetbrains.compose)
  alias(libs.plugins.kotlin.compose)
}

kotlin {
  android {
    namespace = "com.example.orbi.shared"
    compileSdk { version = release(36) { minorApiLevel = 1 } }
    minSdk = 24
    withHostTestBuilder {}
    compilerOptions {
      jvmTarget.set(JvmTarget.JVM_11)
    }
    androidResources {
      enable = true
    }
  }

  jvm("desktop") {
    compilerOptions {
      jvmTarget.set(JvmTarget.JVM_17)
    }
  }

  sourceSets {
    val commonMain by getting {
      dependencies {
        api(compose.runtime)
        api(compose.foundation)
        api(compose.material3)
        api(compose.materialIconsExtended)
        api(compose.ui)
        api(libs.kotlinx.coroutines.core)
        api(libs.okhttp)
        compileOnly(libs.org.json)
      }
    }
    val androidMain by getting {
      dependencies {
        implementation(libs.androidx.activity.compose)
        implementation(libs.androidx.core.ktx)
        implementation(libs.kotlinx.coroutines.android)
      }
    }
    val desktopMain by getting {
      dependencies {
        api(compose.desktop.common)
        api(libs.org.json)
        api(libs.kotlinx.coroutines.swing)
      }
    }
  }
}
