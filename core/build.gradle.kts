plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp.library)
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    jvmToolchain(17)
    jvm()
    android {
        namespace = "de.daywork.core"
        compileSdk = libs.versions.android.compileSdk.get().toInt()
        minSdk = libs.versions.android.minSdk.get().toInt()
    }
    sourceSets {
        commonMain.dependencies {
            implementation(libs.kotlinx.serialization.json)
            api(libs.kotlinx.datetime)
            api(libs.kotlinx.io.core)
            implementation(libs.ktor.client.core)
            api(libs.kotlinx.coroutines.core)
        }
        // SMB: the same Java library on desktop and Android.
        val jvmCommonMain by creating {
            dependsOn(commonMain.get())
            dependencies { implementation(libs.smbj); implementation(libs.bcprov) }
        }
        jvmMain { dependsOn(jvmCommonMain) }
        androidMain { dependsOn(jvmCommonMain) }
        jvmMain.dependencies {
            implementation(libs.ktor.client.cio)
        }
        androidMain.dependencies {
            implementation(libs.ktor.client.okhttp)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.ktor.client.mock)
            implementation(libs.kotlinx.coroutines.test)
        }
    }
}

// Version string for AppInfo, generated from the version catalog.
val generateVersion by tasks.registering {
    val version = libs.versions.daywork.get()
    val outDir = layout.buildDirectory.dir("generated/version/commonMain/kotlin")
    inputs.property("version", version)
    outputs.dir(outDir)
    doLast {
        val file = outDir.get().file("de/daywork/core/GeneratedVersion.kt").asFile
        file.parentFile.mkdirs()
        file.writeText("package de.daywork.core\n\ninternal const val GENERATED_VERSION = \"$version\"\n")
    }
}
kotlin.sourceSets.commonMain {
    kotlin.srcDir(generateVersion)
}

// Public key for update signatures (Base64, 32 raw bytes), from packaging/release/update-public-key.txt;
// empty if the file is missing: then every update information counts as invalid.
val generateUpdateKey by tasks.registering {
    val keyFile = rootProject.layout.projectDirectory.file("packaging/release/update-public-key.txt")
    val outDir = layout.buildDirectory.dir("generated/updatekey/jvmCommonMain/kotlin")
    inputs.files(keyFile).optional()
    outputs.dir(outDir)
    doLast {
        val key = keyFile.asFile.takeIf { it.exists() }?.readText()?.trim().orEmpty()
        require(key.all { it.isLetterOrDigit() || it in "+/=" }) { "update-public-key.txt: not Base64" }
        val file = outDir.get().file("de/daywork/core/update/GeneratedUpdateKey.kt").asFile
        file.parentFile.mkdirs()
        file.writeText("package de.daywork.core.update\n\ninternal const val UPDATE_PUBLIC_KEY = \"$key\"\n")
    }
}
kotlin.sourceSets.getByName("jvmCommonMain") {
    kotlin.srcDir(generateUpdateKey)
}
