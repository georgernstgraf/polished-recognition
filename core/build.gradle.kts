import org.gradle.language.jvm.tasks.ProcessResources

// #146: shared pure-JVM module — the transcription/audio/API core both :app
// and :analyzer compile against. Package names are UNCHANGED from :app so
// :app keeps its imports; :analyzer compiles the REAL production sources.
// Pure JVM by contract: no android.* / androidx.* anywhere under src/.
plugins {
    kotlin("jvm")
}

java {
    toolchain {
        // Same pin as :app (#107): MockK/ASM cannot read newer bytecode.
        languageVersion.set(JavaLanguageVersion.of(21))
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21)
        // #309: the warning-free baseline is a gate, not a convention.
        allWarningsAsErrors.set(true)
    }
}

dependencies {
    // Same versions :app resolves (retrofit 2.9.0 pulls gson 2.8.5) so the
    // merged :app classpath is byte-identical — no version drift.
    api("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.7.3")
    api("com.squareup.retrofit2:retrofit:2.9.0")
    api("com.squareup.retrofit2:converter-gson:2.9.0")
    api("com.squareup.okhttp3:okhttp:4.12.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("io.mockk:mockk:1.14.4")
    testImplementation("com.google.truth:truth:1.4.4")
}

// #354: package the ONE committed STT audio probe as a Java resource — the
// files stay at scripts/stt-probe/audio/ (#347), never copied into a second
// committed copy. The input directory is resolved at configuration time so
// the task stays configuration-cache safe.
tasks.named<ProcessResources>("processResources") {
    val probeDir = rootProject.file("scripts/stt-probe/audio")
    from(probeDir) {
        include("probe.wav", "probe.ogg")
        into("com/georgernstgraf/polishedrecognition/stt-probe")
    }
}

tasks.withType<Test> {
    // Same headroom as :app's unit tests (PITFALLS: executor exit 2 on
    // undersized heap).
    maxHeapSize = "2048m"
    jvmArgs("-Xshare:off")
}
