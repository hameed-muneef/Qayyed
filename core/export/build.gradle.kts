plugins {
    id("org.jetbrains.kotlin.jvm")
}
kotlin { jvmToolchain(11) }
dependencies {
    implementation(project(":core:domain"))
    testImplementation(kotlin("test"))
}
tasks.test { useJUnitPlatform() }
