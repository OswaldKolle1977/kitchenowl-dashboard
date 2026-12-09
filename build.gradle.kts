import java.security.MessageDigest

plugins {
    kotlin("jvm") version "2.0.21"
}

val resolvedVersion = (findProperty("pluginVersion") as String?)?.takeIf { it.isNotBlank() } ?: "1.0.0"

group = "de.homelab.kiosksatellite.kitchenowl"
version = resolvedVersion

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

fun findAndroidJar(): File? {
    val sdkRoot = System.getenv("ANDROID_HOME") ?: System.getenv("ANDROID_SDK_ROOT") ?: return null
    val platformsDir = File(sdkRoot, "platforms")
    if (!platformsDir.isDirectory) return null
    return platformsDir.listFiles()
        ?.filter { it.isDirectory && File(it, "android.jar").isFile }
        ?.sortedByDescending { it.name }
        ?.firstOrNull()
        ?.let { File(it, "android.jar") }
}

dependencies {
    // Android-Framework nur zur Kompilierzeit (wird vom Kiosk-Satellite-Host bereitgestellt)
    val androidJar = findAndroidJar()
    if (androidJar != null) {
        compileOnly(files(androidJar))
    } else {
        compileOnly("com.google.android:android:4.1.1.4")
    }

    // Kiosk Satellite Plugin SDK 1 (wird von GitHub Actions automatisch aus jxlarrea/kiosk-satellite-plugins gebaut)
    compileOnly(fileTree("libs") { include("*.jar") })

    // HTTP-Client & JSON für die direkte Verbindung zur selbst gehosteten KitchenOwl-Instanz
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.json:json:20240303")
}

tasks.jar {
    archiveFileName.set("plugin.jar")
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    from(configurations.runtimeClasspath.get().map { if (it.isDirectory) it else zipTree(it) })
}

tasks.register<Zip>("packagePlugin") {
    dependsOn(tasks.jar)
    archiveFileName.set("kitchenowl-dashboard-$resolvedVersion.zip")
    destinationDirectory.set(layout.buildDirectory.dir("distributions"))

    from(layout.projectDirectory.file("kiosk-satellite-plugin.json")) {
        filter { line ->
            line.replace("\"version\": \"1.0.0\"", "\"version\": \"$resolvedVersion\"")
        }
    }
    from(layout.projectDirectory.file("LICENSE"))
    from(layout.projectDirectory.dir("assets")) { into("assets") }
    from(tasks.jar.get().archiveFile)

    doLast {
        val zipFile = archiveFile.get().asFile
        val digest = MessageDigest.getInstance("SHA-256").digest(zipFile.readBytes())
        val hex = digest.joinToString("") { "%02x".format(it) }
        val shaFile = File(zipFile.parentFile, "${zipFile.name}.sha256")
        shaFile.writeText("$hex  ${zipFile.name}\n")
        println("Plugin-Paket erstellt: ${zipFile.name} (SHA-256: $hex)")
    }
}
