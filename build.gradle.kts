buildscript {
  repositories {
    google()
    mavenCentral()
  }
  dependencies {
    // AGP 9 compiles Kotlin itself; this pins the Kotlin version it uses
    classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:2.4.21")
    // The Android Gradle Plugin's own libraries lag behind their security fixes; build with the fixed versions
    constraints {
      classpath("com.google.guava:guava:33.8.0-jre")
      classpath("org.bouncycastle:bcprov-jdk18on:1.87")
      classpath("org.bouncycastle:bcpkix-jdk18on:1.87")
      classpath("org.bouncycastle:bcutil-jdk18on:1.87")
      classpath("org.bitbucket.b_c:jose4j:0.9.7")
      classpath("org.apache.commons:commons-lang3:3.22.0")
      classpath("org.jdom:jdom2:2.0.6.1")
    }
  }
}
plugins {
  id("com.android.application") version "9.5.3" apply false
}
