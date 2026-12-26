import java.nio.file.Files
import java.nio.file.StandardCopyOption
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp.library)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    jvmToolchain(17)
    jvm()
    android {
        namespace = "de.daywork.app"
        // Compose resources (strings, Inter) must be packaged into the APK.
        androidResources.enable = true
        compileSdk = libs.versions.android.compileSdk.get().toInt()
        minSdk = libs.versions.android.minSdk.get().toInt()
    }
    sourceSets {
        commonMain.dependencies {
            implementation(project(":core"))
            implementation(libs.compose.runtime)
            implementation(libs.compose.foundation)
            implementation(libs.compose.ui)
            implementation(libs.compose.material3)
            implementation(libs.compose.components.resources)
            implementation(libs.kotlinx.serialization.json)
            implementation(libs.ktor.client.core)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.kotlinx.coroutines.test)
        }
        jvmMain.dependencies {
            implementation(compose.desktop.currentOs)
            implementation(libs.jna.platform)
            implementation(libs.dbus.java.core)
            implementation(libs.dbus.java.unixsocket)
        }
        androidMain.dependencies {
            // Google Drive sign-in (AuthorizationClient): the official way on Android, no custom redirect.
            implementation(libs.play.services.auth)
            // Fingerprint or screen lock before the sync password is shown or changed.
            implementation(libs.androidx.biometric)
        }
        jvmTest.dependencies {
            implementation(libs.compose.ui.test)
            implementation(libs.ktor.client.mock)
        }
    }
}

// Google desktop client (plan 9.9, Bastian 26.11.2026): only from the build machine, never in git. Linux:
// ~/.local/share/daywork-google/desktop-client.json; Windows: google-desktop-client.json next to "quelle" (bereitstellen.sh).
// Without it the build works and Google Drive is not offered on the desktop. Google does not treat this secret as confidential.
val googleClientSource: File? = listOfNotNull(
    providers.gradleProperty("daywork.googleClient").orNull,
    System.getProperty("user.home") + "/.local/share/daywork-google/desktop-client.json",
    rootProject.projectDir.parentFile.resolve("google-desktop-client.json").path,
).map { File(it) }.firstOrNull { it.isFile }
val googleClient by tasks.registering {
    val out = layout.buildDirectory.dir("generated/googleClient")
    val source = googleClientSource
    if (source != null) inputs.file(source)
    inputs.property("present", source != null)
    outputs.dir(out)
    doLast {
        val f = out.get().file("daywork/google-desktop-client.json").asFile
        f.parentFile.mkdirs()
        if (source != null) source.copyTo(f, overwrite = true) else f.delete()
    }
}
kotlin.sourceSets.getByName("jvmMain").resources.srcDir(googleClient)

compose.desktop {
    application {
        mainClass = "de.daywork.app.MainKt"
        nativeDistributions {
            targetFormats(TargetFormat.AppImage)
            packageName = "DayWork"
            packageVersion = libs.versions.daywork.get()
            // From `./gradlew :app:suggestRuntimeModules`; jdk.security.auth is needed by dbus-java (tray, D-Bus login).
            // jdk.accessibility: screen readers on Windows (Java Access Bridge). jdk.httpserver: Google sign-in (loopback redirect).
            modules("java.instrument", "java.management", "jdk.accessibility", "jdk.httpserver", "jdk.security.auth", "jdk.unsupported")
            windows { iconFile.set(rootProject.layout.projectDirectory.file("packaging/windows/daywork.ico")) }
        }
    }
}

// Licence (LICENSE.txt) and third-party notices (THIRD-PARTY-NOTICES.txt, made by packaging/licenses/generate.py) ship in
// every package: ZIP root, AppDir root, the app's classpath (Einstellungen → Über) and the APK's assets (androidApp).
val legal: List<File> = listOf(rootProject.file("LICENSE.txt"), rootProject.file("THIRD-PARTY-NOTICES.txt"))

/** Writes group:module:version of every module bundled from [modules], one per line (input of generate.py and the check). */
abstract class BundledModules : DefaultTask() {
    @get:Input abstract val modules: ListProperty<String>
    @get:OutputFile abstract val out: RegularFileProperty
    @TaskAction fun write() { out.get().asFile.writeText(modules.get().distinct().sorted().joinToString("\n", postfix = "\n")) }
}
val bundledModules by tasks.registering(BundledModules::class) {
    modules.set(configurations.named("jvmRuntimeClasspath").flatMap { c ->
        c.incoming.artifacts.resolvedArtifacts.map { all ->
            all.mapNotNull { (it.id.componentIdentifier as? ModuleComponentIdentifier)?.let { m -> "${m.group}:${m.module}:${m.version}" } }
        }
    })
    out.set(layout.buildDirectory.file("licenses/desktop-modules.txt"))
}
/** Fails when a bundled module is missing from THIRD-PARTY-NOTICES.txt (on Linux :thirdPartyNotices regenerates it first). */
val checkThirdPartyNotices by tasks.registering {
    dependsOn(":thirdPartyNotices")
    val list = bundledModules.flatMap { it.out }
    val notices = rootProject.file("THIRD-PARTY-NOTICES.txt")
    inputs.file(list); inputs.file(notices)
    doLast {
        val text = notices.readText()
        val missing = list.get().asFile.readLines().filter { it.isNotBlank() && it !in text }
        check(missing.isEmpty()) { "THIRD-PARTY-NOTICES.txt lacks ${missing.joinToString()}; run python3 packaging/licenses/generate.py" }
    }
}
tasks.named("check") { dependsOn(checkThirdPartyNotices) }

// Linux AppImage: jpackage app image from createDistributable + appimagetool.
// Tool path: -Pappimagetool=/path (default ~/.local/bin/appimagetool); runtime: -PappimageRuntime=/path
// (default ~/.local/share/appimagetool/runtime-x86_64, avoids a download per build).
val packageLinuxAppImage by tasks.registering(Exec::class) {
    group = "distribution"
    description = "Builds build/appimage/DayWork-x86_64.AppImage"
    dependsOn("createDistributable", checkThirdPartyNotices)
    val dist = layout.buildDirectory.dir("compose/binaries/main/app/DayWork")
    val appDir = layout.buildDirectory.dir("appimage/DayWork.AppDir")
    val out = layout.buildDirectory.file("appimage/DayWork-x86_64.AppImage")
    val packaging = rootProject.layout.projectDirectory.dir("packaging/linux")
    val tool = (findProperty("appimagetool") as String?) ?: "${System.getProperty("user.home")}/.local/bin/appimagetool"
    val legalFiles = legal
    // The release script checks this: the AppImage's name carries no version.
    val versionFile = layout.buildDirectory.file("appimage/DayWork-x86_64.AppImage.version")
    val appVersion = libs.versions.daywork.get()
    inputs.dir(dist); inputs.dir(packaging); inputs.files(legalFiles); inputs.property("version", appVersion); outputs.file(out); outputs.file(versionFile)
    doFirst {
        val dir = appDir.get().asFile
        dir.deleteRecursively()
        // copyRecursively drops the executable bits of bin/ and the bundled runtime; copy with attributes instead.
        val src = dist.get().asFile.toPath()
        Files.walk(src).use { paths ->
            paths.forEach { p ->
                val target = dir.toPath().resolve(src.relativize(p).toString())
                if (Files.isDirectory(p)) Files.createDirectories(target)
                else Files.copy(p, target, StandardCopyOption.COPY_ATTRIBUTES)
            }
        }
        packaging.file("AppRun").asFile.copyTo(dir.resolve("AppRun")).setExecutable(true, false)
        packaging.file("DayWork.desktop").asFile.copyTo(dir.resolve("DayWork.desktop"))
        packaging.file("daywork.png").asFile.copyTo(dir.resolve("daywork.png"))
        legalFiles.forEach { it.copyTo(dir.resolve(it.name)) }
    }
    environment("ARCH", "x86_64")
    val runtime = (findProperty("appimageRuntime") as String?) ?: "${System.getProperty("user.home")}/.local/share/appimagetool/runtime-x86_64"
    commandLine(tool, "--appimage-extract-and-run", "--runtime-file", runtime, appDir.get().asFile.absolutePath, out.get().asFile.absolutePath)
    doLast { versionFile.get().asFile.writeText("$appVersion\n") }
}

// Portable folder as a ZIP (Windows: packaging/windows/bauen.bat). It never contains `data`, so unpacking a newer ZIP over
// an old folder keeps the user's data.
val packagePortableZip by tasks.registering(Zip::class) {
    group = "distribution"
    description = "Builds build/portable/DayWork-<version>-<os>.zip"
    dependsOn("createDistributable", checkThirdPartyNotices)
    val os = if (System.getProperty("os.name").startsWith("Windows")) "windows" else "linux"
    // Windows launcher is DayWork.exe again (1.3.0): the short-lived DW.exe rename was a workaround for a Defender ASR block on
    // the work notebook, which went away after a full Defender scan (Bastian, 27.11.2026).
    from(layout.buildDirectory.dir("compose/binaries/main/app")) { exclude("DayWork/data/**") }
    // The manual next to DayWork.exe, readable without starting the app (also inside: ⋯ → Handbuch).
    from(rootProject.file("docs/handbuch/DayWork-Handbuch.html")) { into("DayWork") }
    // Licence and third-party notices at the ZIP root, next to the DayWork folder.
    from(legal)
    archiveFileName.set("DayWork-${libs.versions.daywork.get()}-$os.zip")
    destinationDirectory.set(layout.buildDirectory.dir("portable"))
}

// The user manual ships with the app (⋯ → Handbuch); docs/handbuch stays the only copy in the repo.
// Desktop reads it from the classpath (daywork/handbuch.html), Android from the APK's assets (androidApp).
val handbuch by tasks.registering(Copy::class) {
    dependsOn(":thirdPartyNotices")
    from(rootProject.file("docs/handbuch/DayWork-Handbuch.html")) { rename { "handbuch.html" } }
    from(legal)
    into(layout.buildDirectory.dir("generated/handbuch/daywork"))
}
kotlin.sourceSets.getByName("jvmMain").resources.srcDir(handbuch.map { layout.buildDirectory.dir("generated/handbuch").get() })

compose.resources {
    packageOfResClass = "de.daywork.app.generated.resources"
}

// UI tests check the German texts, whatever the machine's language is.
tasks.withType<Test>().configureEach { systemProperty("user.language", "de") }

// `./gradlew :app:run` never touches real data: development data lives in build/dev-data.
tasks.withType<JavaExec>().matching { it.name == "run" }.configureEach {
    systemProperty("daywork.dataDir", layout.buildDirectory.dir("dev-data").get().asFile.absolutePath)
}
