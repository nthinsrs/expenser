import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.compose.multiplatform)
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

dependencies {
    implementation(project(":shared"))
    implementation(compose.desktop.currentOs)
    implementation(libs.kotlinx.coroutines.swing)
}

compose.desktop {
    application {
        mainClass = "app.expenser.desktop.MainKt"
        jvmArgs += "-Dexpenser.version=${libs.versions.app.version.get()}"
        nativeDistributions {
            targetFormats(TargetFormat.Msi)
            packageName = "Expenser"
            packageVersion = libs.versions.app.version.get()
            description = "Expense and income tracker"
            vendor = "Expenser"
            modules("java.sql", "jdk.unsupported")
            windows {
                iconFile.set(project.file("icons/expenser.ico"))
                // Fixed so later MSIs upgrade this install in place.
                upgradeUuid = "18336c95-d092-4f43-8668-d0b54d420f1a"
                menuGroup = "Expenser"
                shortcut = true
                menu = true
                // Per-user install: no administrator rights needed.
                perUserInstall = true
                dirChooser = false
            }
        }
    }
}

