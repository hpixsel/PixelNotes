import org.jetbrains.compose.desktop.application.dsl.TargetFormat
plugins {
    kotlin("jvm")
    kotlin("plugin.serialization")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.compose")
}
kotlin {
    jvmToolchain(21)
    sourceSets["main"].kotlin.srcDir("../shared/src")
}
dependencies {
    implementation(compose.desktop.currentOs)
    implementation("org.jetbrains.compose.material3:material3:1.9.0")
    implementation("org.jetbrains.compose.material:material-icons-extended:1.7.3")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
    implementation("org.apache.pdfbox:pdfbox:3.0.5")
    testImplementation(kotlin("test"))
}
compose.desktop.application {
    mainClass = "pixel.MainKt"
    nativeDistributions {
        targetFormats(TargetFormat.Msi, TargetFormat.Deb)
        packageName = "PixelNotes"
        packageVersion = property("versionName").toString()
        modules("java.net.http", "jdk.crypto.ec", "java.logging", "java.naming", "jdk.httpserver", "jdk.unsupported", "java.management")
        windows { upgradeUuid = "3857bd33-05ff-4c33-8059-5e0fb68ab42a" }
        linux { packageName = "pixelnotes" }
    }
}
tasks.processResources {
    from("../gradle.properties") { include("gradle.properties") }
}
