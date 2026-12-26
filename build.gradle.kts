plugins {
    alias(libs.plugins.kotlin.multiplatform) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.compose.multiplatform) apply false
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.kmp.library) apply false
    alias(libs.plugins.kotlin.serialization) apply false
}

// LICENSE.txt (component list) and THIRD-PARTY-NOTICES.txt are regenerated automatically by every build that packages or
// checks (packaging/licenses/generate.py, from the modules actually bundled). Needs python3 and the Android project, so it
// runs on Linux; the Windows build machine has neither and uses the committed files, which checkThirdPartyNotices verifies.
// A changed list shows up as a change in git: commit it with the update that caused it.
val python3: File? = System.getenv("PATH").orEmpty().split(File.pathSeparator).map { File(it, "python3") }.firstOrNull { it.canExecute() }
val onWindows = System.getProperty("os.name").startsWith("Windows")
val thirdPartyNotices by tasks.registering(Exec::class) {
    group = "distribution"
    description = "Regenerates LICENSE.txt's component list and THIRD-PARTY-NOTICES.txt"
    val generator = layout.projectDirectory.file("packaging/licenses/generate.py")
    if (python3 != null && !onWindows) {
        dependsOn(":app:bundledModules", ":androidApp:bundledModules")
        inputs.files("app/build/licenses/desktop-modules.txt", "androidApp/build/licenses/android-modules.txt")
    }
    inputs.file(generator); inputs.dir("packaging/licenses/texts"); inputs.file("gradle/libs.versions.toml")
    inputs.file("packaging/windows/bereitstellen.sh")
    outputs.files("LICENSE.txt", "THIRD-PARTY-NOTICES.txt")
    val canRun = python3 != null && !onWindows
    onlyIf("python3 and Linux") { canRun }
    workingDir = layout.projectDirectory.asFile
    commandLine(python3?.path ?: "python3", "-I", generator.asFile.path)
}
