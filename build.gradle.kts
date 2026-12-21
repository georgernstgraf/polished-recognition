import org.gradle.api.tasks.testing.Test

plugins {
    id("com.android.application") version "9.1.1" apply false
    // #146: :core/:analyzer are pure-JVM Kotlin modules. Pinned to AGP
    // 9.1.1's built-in Kotlin version (:app's compile classpath resolves
    // kotlin-stdlib 2.2.10) so :app's compiler can read :core's metadata.
    kotlin("jvm") version "2.2.10" apply false
}

// #276: Robolectric sandboxes default to java.io.tmpdir, which on the CI
// runner is a PrivateTmp tmpfs (and was a 16-GB tmpfs on think before the
// host /tmp moved to ZFS). A live-take IME test alone wrote ~10 GB
// transiently, so parallel pre-push runs hit the quota. Give every Test JVM a
// per-task temp root on the real build filesystem.
subprojects {
    tasks.withType<Test>().configureEach {
        val testTmp = layout.buildDirectory.dir("tmp/${name}-java-tmp")
        systemProperty("java.io.tmpdir", testTmp.get().asFile.absolutePath)
        doFirst {
            val dir = testTmp.get().asFile
            dir.deleteRecursively()
            dir.mkdirs()
        }
    }
}

