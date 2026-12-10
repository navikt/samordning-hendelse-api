import org.jetbrains.kotlin.gradle.dsl.JvmTarget

group = "no.nav.samordning"
version = "1"
description = "samordning-hendelse-api"
java.sourceCompatibility = JavaVersion.VERSION_21

// CVE-2026-65905, CVE-2026-68525, CVE-2026-65182: tomcat-embed-core 11.0.24
// (nyeste via Spring Boot-BOM) — tving patchet versjon 11.0.25
extra["tomcat.version"] = "11.0.25"

val logstashEncoderVersion = "9.0"
val logbackAccessVersion = "2.0.16"
val jakartaAnnotationApiVersion = "3.0.0"
val jakartaInjectApiVersion = "2.0.1"
val mockkVersion = "1.14.7"

plugins {
    kotlin("jvm") version "2.4.21"
    kotlin("plugin.spring") version "2.4.21"
    kotlin("plugin.jpa") version "2.4.21"
    id("org.springframework.boot") version "4.2.0"
    id("io.spring.dependency-management") version "1.1.7"
}

repositories {
    mavenCentral()
    maven {
        url = uri("https://maven.pkg.github.com/navikt/maskinporten-validation")
        credentials {
            username = "token"
            password = System.getenv("GITHUB_TOKEN")
        }
    }
}

dependencies {
    implementation(kotlin("reflect"))
    implementation("tools.jackson.module:jackson-module-kotlin:3.3.0")
    implementation("tools.jackson.datatype:jackson-datatype-jsr310:3.0.0-rc2")
    implementation("io.micrometer:micrometer-registry-prometheus:1.18.0")
    implementation("no.nav:vault-jdbc:1.4.1")
    implementation("no.nav.pensjonsamhandling:maskinporten-validation-spring:3.1.10")
    implementation("net.logstash.logback:logstash-logback-encoder:$logstashEncoderVersion")
    implementation("ch.qos.logback.access:logback-access-tomcat:$logbackAccessVersion")
    implementation("org.postgresql:postgresql:42.7.15")
    implementation("org.hibernate.validator:hibernate-validator:9.2.0.Final")
    implementation("org.springframework.boot:spring-boot-starter-web")
    implementation("org.springframework.boot:spring-boot-starter-webflux")
    implementation("org.springframework.boot:spring-boot-starter-data-jpa")
    implementation("org.springframework.boot:spring-boot-starter-actuator")
    implementation("org.springframework.boot:spring-boot-starter-validation")
    implementation("org.springframework.boot:spring-boot-starter-flyway")
    implementation("org.springframework.boot:spring-boot-starter-jackson")
    implementation("org.springframework.boot:spring-boot-starter-kafka")
    implementation("org.springframework:spring-core")
    implementation("jakarta.annotation:jakarta.annotation-api:$jakartaAnnotationApiVersion")
    implementation("jakarta.inject:jakarta.inject-api:$jakartaInjectApiVersion")
    implementation("org.flywaydb:flyway-core:13.13.0")
    implementation("org.flywaydb:flyway-database-postgresql:13.13.0")

    testImplementation(kotlin("test-junit5"))
    testImplementation("org.springframework.boot:spring-boot-starter-data-jpa-test")
    testImplementation("org.springframework.boot:spring-boot-starter-webmvc-test")
    testImplementation("org.springframework.boot:spring-boot-starter-kafka-test")
    testImplementation("io.zonky.test:embedded-database-spring-test:2.8.0")
    testImplementation("io.zonky.test:embedded-postgres:2.2.3")
    testImplementation("jakarta.el:jakarta.el-api:6.0.1")
    testImplementation("com.ninja-squad:springmockk:5.0.1")
    testImplementation("org.mock-server:mockserver-spring-test-listener-no-dependencies:9.4.0")
    testImplementation("no.nav.pensjonsamhandling:maskinporten-validation-spring-test:3.1.10")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.11.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-reactor:1.11.0")

}


tasks {
    kotlin {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_21)
            freeCompilerArgs.add("-Xjsr305=strict")
            freeCompilerArgs.add("-Xannotation-default-target=param-property")
        }
    }

//     maskinporten-validation-spring-test disables production security configuration by classpath presence.
//     Run the wiring test without it to verify production validator and interceptor registration.
    val productionSecurityTest = register<Test>("ProductionSecurityTest") {
        description = "Tests feed authentication using production interceptor registration."
        group = "verification"
        sourceSets {
            testClassesDirs = test.get().output.classesDirs
            configurations {
                classpath = test.get().output + main.get().output + create("productionSecurityTestRuntime") {
                    extendsFrom(testImplementation.get(), testRuntimeOnly.get())
                    exclude(group = "no.nav.pensjonsamhandling", module = "maskinporten-validation-spring-test")
                }
            }
        }
        include("**/FeedAuthenticationWiringTest.class")
        jvmArgs("-Dspring.aot.enabled=false")
        useJUnitPlatform()
        testLogging {
            events("passed", "skipped", "failed")
            exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
        }
    }

    test {
        dependsOn(productionSecurityTest)
        exclude("**/FeedAuthenticationWiringTest.class")
        jvmArgs("-Dspring.aot.enabled=false")
        useJUnitPlatform()
        failFast = true
        testLogging {
            events("passed", "skipped", "failed")
            exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
        }
    }
    configurations.all {
        resolutionStrategy.eachDependency {
            when (requested.group) {
                "at.yawk.lz4" if requested.name == "lz4-java" -> useVersion("1.11.4") // Holder denne på 1.11.4 inntil spring boot bumper kafka versjonen.
                "org.xerial.snappy" if requested.name == "snappy-java" -> useVersion("1.1.10.9") // Holder denne på 1.1.10.9 inntil videre
                "com.fasterxml.jackson.core" if (requested.name == "jackson-core" || requested.name == "jackson-databind")
                    -> useVersion("2.22.4")
                "com.fasterxml.jackson.core" if requested.name == "jackson-annotations" -> useVersion("2.22")
                "tools.jackson.core" -> useVersion("3.2.4")
            }
        }
    }
}
