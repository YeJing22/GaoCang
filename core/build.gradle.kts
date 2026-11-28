plugins {
    alias(libs.plugins.kotlin.jvm)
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
    api(libs.kotlinx.coroutines.core)
    // compileOnly 避免与 Android SDK 内置 org.json 打架；JVM 端与单测各自引入运行时实现
    compileOnly(libs.org.json)

    testImplementation("junit:junit:4.13.2")
    testImplementation(libs.org.json)
}
