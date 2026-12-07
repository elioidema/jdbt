plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.shadow)
    application
}

group = "io.jdbt"
version = "2.0.0"

repositories {
    mavenCentral()
}

dependencies {
    implementation(libs.jackson.databind)
    implementation(libs.jackson.dataformat.yaml)
    implementation(libs.jackson.module.kotlin)
    implementation(libs.jinjava)
    implementation(libs.clikt)
    implementation(libs.slf4j.api)
    implementation(libs.logback.classic)
    implementation(libs.postgresql)
    implementation(libs.ojdbc)
    implementation(libs.duckdb)

    testImplementation(libs.junit.jupiter)
    testImplementation(libs.mockito.core)
    testRuntimeOnly(libs.junit.platform.launcher)
}

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(21)
    }
}

application {
    mainClass = "io.jdbt.MainKt"
}

tasks.named<Test>("test") {
    useJUnitPlatform()
    testLogging {
        events("passed", "skipped", "failed")
    }
}

tasks.shadowJar {
    archiveBaseName.set("jdbt")
    archiveClassifier.set("")
    archiveVersion.set(project.version.toString())
    duplicatesStrategy = DuplicatesStrategy.INCLUDE
    manifest {
        attributes["Main-Class"] = "io.jdbt.MainKt"
    }
    mergeServiceFiles()
}

distributions {
    main {
        contents {
            exclude("bin/**")
            from(tasks.shadowJar) {
                into("lib")
            }
            from("src/dist") {
                into("")
            }
        }
    }
}

tasks.register("packageAll") {
    dependsOn("shadowJar", "distZip", "distTar")
    group = "distribution"
    description = "Build all distribution packages (fat JAR, ZIP, TAR)"
}
