import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose.multiplatform)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(project(":core"))
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(compose.foundation)
    implementation(compose.ui)
    implementation(libs.kotlinx.coroutines.swing)
    implementation(libs.org.json)
    implementation(libs.metadata.extractor)

    testImplementation("junit:junit:4.13.2")
}

compose.desktop {
    application {
        mainClass = "com.yejing.artvault.desktop.MainKt"

        nativeDistributions {
            targetFormats(TargetFormat.Msi, TargetFormat.Exe)
            packageName = "GaoCang"
            packageVersion = "0.1.1"
            description = "稿仓 GaoCang · 离线约稿收藏与整理工具"
            vendor = "GaoCang"
            modules("java.desktop", "java.logging", "jdk.unsupported")

            windows {
                menuGroup = "GaoCang"
                shortcut = true
                dirChooser = true
                perUserInstall = true
                val ico = project.file("src/main/resources/gaocang.ico")
                if (ico.isFile) {
                    iconFile.set(ico)
                }
            }
        }
    }
}

tasks.register<Sync>("syncPortableJars") {
    dependsOn(tasks.named("jar"))
    val cfg = configurations.runtimeClasspath
    inputs.files(cfg)
    from(tasks.named("jar"))
    doFirst {
        // 避免 org.jetbrains.compose.* 转发壳包与 androidx.compose.* 真实包因文件名相同互相覆盖
    }
    into(layout.buildDirectory.dir("portable/app"))
    from(cfg.map { c ->
        c.resolvedConfiguration.resolvedArtifacts.map { it.file }
    }) {
        var idx = 0
        rename { name -> "${(idx++).toString().padStart(3, '0')}_$name" }
    }
}
