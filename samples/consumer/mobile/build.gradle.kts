/**
 * @projectName DuskKMP
 * @author Lzq
 * @date 2026/12/16
 * @version 0.1.0-alpha02
 * @description 安卓仓外应用分别检查调试、测试和压缩发布入口。
 */
plugins { id("com.android.application") }
val profile = extra["profile"] as String
val candidate = providers.gradleProperty("duskCandidateVersion").get()
android {
    namespace = "consumer.mobile"
    compileSdk = 37
    compileSdkMinor = 2
    defaultConfig {
        applicationId = "consumer.mobile"
        minSdk = 24
        targetSdk = 37
    }
    buildTypes.named("release") {
        isMinifyEnabled = true
        signingConfig = signingConfigs.getByName("debug")
        proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
    }
    if (profile == "debug") {
        sourceSets.getByName("debug").kotlin.directories.add("../entries/debug")
        sourceSets.getByName("release").kotlin.directories.add("../entries/state")
        sourceSets.getByName("debug").manifest.srcFile("src/network/AndroidManifest.xml")
    } else {
        sourceSets.getByName("main").kotlin.directories.add("../entries/$profile")
        if (profile == "full") {
            sourceSets.getByName("main").manifest.srcFile("src/full/AndroidManifest.xml")
        } else if (profile in setOf("starter", "small")) {
            sourceSets.getByName("debug").manifest.srcFile("src/network/AndroidManifest.xml")
            sourceSets.getByName("release").manifest.srcFile("src/network/AndroidManifest.xml")
        }
    }
    if (profile == "testing") sourceSets.getByName("test").kotlin.directories.add("../test-entries")
}
androidComponents {
    beforeVariants(selector().all()) { variant ->
        val unitTest = variant.hostTests.values.single {
            it.type == com.android.build.api.variant.HostTestBuilder.UNIT_TEST_TYPE
        }
        unitTest.enable = true
    }
}
dependencies {
    (project.extra["coordinates"] as List<*>).forEach { implementation(it.toString()) }
    if (profile == "debug") debugImplementation("io.github.asasa868:dusk-debug:$candidate")
    if (profile == "testing") testImplementation("io.github.asasa868:dusk-testing:$candidate")
    testImplementation(kotlin("test-junit"))
}
