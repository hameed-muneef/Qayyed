plugins {
    id("org.jetbrains.kotlin.jvm")
}
kotlin { jvmToolchain(11) }
dependencies {
    testImplementation(kotlin("test"))
}
tasks.test { useJUnitPlatform() }
