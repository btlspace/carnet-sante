plugins { kotlin("jvm"); kotlin("plugin.serialization") }
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
dependencies {
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.8.1")
    implementation("org.bouncycastle:bcprov-jdk18on:1.80")
    testImplementation(kotlin("test-junit"))
    testImplementation("junit:junit:4.13.2")
    testImplementation("ca.uhn.hapi.fhir:hapi-fhir-structures-r4:7.6.1")
    testImplementation("ca.uhn.hapi.fhir:hapi-fhir-validation:7.6.1")
    testImplementation("ca.uhn.hapi.fhir:hapi-fhir-validation-resources-r4:7.6.1")
    testRuntimeOnly("ca.uhn.hapi.fhir:hapi-fhir-caching-caffeine:7.6.1")
    testRuntimeOnly("org.slf4j:slf4j-nop:2.0.16")
}
