plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

kotlin {
    jvmToolchain(17)
}

android {
    namespace = "de.daywork.android"
    compileSdk = libs.versions.android.compileSdk.get().toInt()
    defaultConfig {
        applicationId = "de.daywork.app"
        minSdk = libs.versions.android.minSdk.get().toInt()
        targetSdk = libs.versions.android.targetSdk.get().toInt()
        versionCode = 11
        versionName = libs.versions.daywork.get()
    }
    // Doubled or signing files of the SMB library's jars.
    packaging { resources { excludes += setOf("META-INF/versions/**", "META-INF/*.SF", "META-INF/*.DSA", "META-INF/*.RSA", "META-INF/DEPENDENCIES", "META-INF/LICENSE*", "META-INF/NOTICE*") } }
}

dependencies {
    implementation(project(":app"))
    implementation(project(":core"))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.work.runtime)
    implementation(libs.play.services.auth)
    implementation(libs.androidx.biometric)
}

// The user manual (handbuch.html), the licence (LICENSE.txt) and the third-party notices (THIRD-PARTY-NOTICES.txt) as APK
// assets, read by the app (⋯ → Handbuch, Einstellungen → Über). Part of the regular build, so they are inside the signed APK.
abstract class HandbuchAssets : DefaultTask() {
    @get:InputFile abstract val source: RegularFileProperty
    @get:InputFiles abstract val legal: ConfigurableFileCollection
    @get:OutputDirectory abstract val out: DirectoryProperty
    @TaskAction fun copy() {
        source.get().asFile.copyTo(out.get().file("handbuch.html").asFile, overwrite = true)
        legal.forEach { it.copyTo(out.get().file(it.name).asFile, overwrite = true) }
    }
}
val handbuchAssets = tasks.register<HandbuchAssets>("handbuchAssets") {
    dependsOn(":thirdPartyNotices")
    source.set(rootProject.layout.projectDirectory.file("docs/handbuch/DayWork-Handbuch.html"))
    legal.from(rootProject.file("LICENSE.txt"), rootProject.file("THIRD-PARTY-NOTICES.txt"))
}

/** group:module:version of every module in the release APK (input of packaging/licenses/generate.py and the check). */
abstract class BundledModules : DefaultTask() {
    @get:Input abstract val modules: ListProperty<String>
    @get:OutputFile abstract val out: RegularFileProperty
    @TaskAction fun write() { out.get().asFile.writeText(modules.get().distinct().sorted().joinToString("\n", postfix = "\n")) }
}
val bundledModules by tasks.registering(BundledModules::class) {
    modules.set(configurations.named("releaseRuntimeClasspath").flatMap { c ->
        // Artifacts as AGP packs them (classes of every aar and jar), so metadata-only modules are left out.
        c.incoming.artifactView { attributes { attribute(Attribute.of("artifactType", String::class.java), "android-classes-jar") } }
            .artifacts.resolvedArtifacts.map { all ->
                all.mapNotNull { (it.id.componentIdentifier as? org.gradle.api.artifacts.component.ModuleComponentIdentifier)?.let { m -> "${m.group}:${m.module}:${m.version}" } }
            }
    })
    out.set(layout.buildDirectory.file("licenses/android-modules.txt"))
}
/** Fails when a module of the APK is missing from THIRD-PARTY-NOTICES.txt (on Linux :thirdPartyNotices regenerates it first). */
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
tasks.named("preBuild") { dependsOn(checkThirdPartyNotices) }
androidComponents {
    onVariants { v -> v.sources.assets?.addGeneratedSourceDirectory(handbuchAssets, HandbuchAssets::out) }
}
