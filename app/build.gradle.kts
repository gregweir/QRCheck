import com.android.build.api.artifact.SingleArtifact
import javax.xml.parsers.DocumentBuilderFactory

plugins {
    id("com.android.application")
}

android {
    namespace = "com.tartanleaf.qrcheck"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.tartanleaf.qrcheck"
        minSdk = 24
        targetSdk = 37
        versionCode = 1
        versionName = "1.0.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation("androidx.appcompat:appcompat:1.7.1")
    // Referenced by the manifest to turn off the optional emoji font initializer.
    implementation("androidx.startup:startup-runtime:1.1.1")
    implementation("com.google.android.material:material:1.13.0")
    implementation("androidx.camera:camera-camera2:1.7.0")
    implementation("androidx.camera:camera-lifecycle:1.7.0")
    implementation("androidx.camera:camera-view:1.7.0")
    implementation("com.google.zxing:core:3.5.4")
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
}

val verifyPermissions by tasks.registering {
    group = "verification"
    description = "Checks that CAMERA is the only permission in every merged app manifest."
}
androidComponents.onVariants { variant ->
    val mergedManifest = variant.artifacts.get(SingleArtifact.MERGED_MANIFEST)
    val verification = tasks.register("verify${variant.name.replaceFirstChar { it.uppercaseChar() }}Permissions") {
        inputs.file(mergedManifest)
        doLast {
            val xml = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
                .newDocumentBuilder().parse(mergedManifest.get().asFile)
            val children = xml.documentElement.childNodes
            val permissions = (0 until children.length).map { children.item(it) }
                .filter { it.nodeName.startsWith("uses-permission") }
                .map { it.attributes.getNamedItemNS("http://schemas.android.com/apk/res/android", "name").nodeValue }
            check(permissions == listOf("android.permission.CAMERA")) {
                "Expected CAMERA only in the ${variant.name} manifest. Found $permissions."
            }
        }
    }
    verifyPermissions.configure { dependsOn(verification) }
}
