import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    kotlin("jvm") version "2.4.21"
    id("org.jetbrains.compose") version "1.13.0-rc01"
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.21"
    kotlin("plugin.serialization") version "2.4.21"
}

group = "com.ytdownloader"
version = "1.0.5"

kotlin {
    jvmToolchain(21)
}

dependencies {
    implementation("dev.chrisbanes.haze:haze:2.1.0")
    implementation(compose.desktop.currentOs)

    // Miuix official HyperOS component library. 0.9.5-rc02 is required for miuix-window.
    implementation("top.yukonga.miuix.kmp:miuix-ui-desktop:0.9.5-rc02")
    implementation("top.yukonga.miuix.kmp:miuix-preference-desktop:0.9.5-rc02")
    implementation("top.yukonga.miuix.kmp:miuix-icons-desktop:0.9.5-rc02")
    implementation("top.yukonga.miuix.kmp:miuix-window:0.9.5-rc02")
    implementation("top.yukonga.miuix.kmp:miuix-glass-desktop:0.9.5-rc02")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.10.2")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
}

compose.desktop {
    application {
        mainClass = "com.ytdownloader.desktop.MainKt"

        jvmArgs += listOf(
            "-Dfile.encoding=UTF-8",
            "-Dsun.java2d.uiScale.enabled=true",
        )

        nativeDistributions {
            targetFormats(TargetFormat.Exe)
            packageName = "Mistsora"
            packageVersion = "1.0.5"
            description = "Mistsora — Open-source Media Downloader"
            vendor = "Mistvithra"
            copyright = "Mistsora"
            windows {
                iconFile.set(project.file("src/main/resources/branding/mistsora.ico"))
            }
        }
    }
}




