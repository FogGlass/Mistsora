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
    implementation(compose.desktop.currentOs)

    implementation("top.yukonga.miuix.kmp:miuix-ui-desktop:0.9.5-rc02")
    implementation("top.yukonga.miuix.kmp:miuix-icons-desktop:0.9.5-rc02")
    implementation("top.yukonga.miuix.kmp:miuix-window:0.9.5-rc02")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.10.2")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
}

// The installer shares the application's MiSans bundle so both windows look identical.
sourceSets.main {
    resources.srcDir("../desktop/src/main/resources")
}

compose.desktop {
    application {
        mainClass = "com.ytdownloader.setup.MainKt"

        jvmArgs += listOf(
            "-Dfile.encoding=UTF-8",
            "-Dsun.java2d.uiScale.enabled=true",
        )

        nativeDistributions {
            targetFormats(TargetFormat.AppImage)
            packageName = "MistsoraSetup"
            packageVersion = "1.0.5"
            description = "Mistsora 安装程序"
            vendor = "Mistvithra"
            copyright = "Mistsora"
            windows {
                iconFile.set(project.file("../desktop/src/main/resources/branding/mistsora.ico"))
            }
        }
    }
}



