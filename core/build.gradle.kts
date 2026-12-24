plugins { kotlin("jvm"); kotlin("plugin.serialization") }
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
dependencies {
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
    implementation("org.bouncycastle:bcprov-jdk18on:1.87")
    testImplementation(kotlin("test-junit"))
    testImplementation("junit:junit:4.13.2")
    testImplementation("com.microsoft.onnxruntime:onnxruntime:1.32.0")
    testImplementation("ca.uhn.hapi.fhir:hapi-fhir-structures-r4:9.0.1")
    testImplementation("ca.uhn.hapi.fhir:hapi-fhir-validation:9.0.1")
    testImplementation("ca.uhn.hapi.fhir:hapi-fhir-validation-resources-r4:9.0.1")
    testRuntimeOnly("ca.uhn.hapi.fhir:hapi-fhir-caching-caffeine:9.0.1")
    testRuntimeOnly("org.slf4j:slf4j-nop:2.0.20")
}

// Banc de lecture lu par la lecture de l'app (PP-OCRv6) : voir OcrBenchMain et docs/lecture-banc.md.
tasks.register<JavaExec>("ocrBench") {
    group = "verification"
    description = "Lit les images de scripts/reading-bench/out avec PageReader et écrit les .json du banc."
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("fr.carnetsante.core.OcrBenchMainKt")
    workingDir = projectDir
}
