plugins {
    alias(libs.plugins.kotlin.jvm) apply false
}

subprojects {
    group = "io.legado.server"
    version = "1.0.0"

    tasks.withType<JavaCompile>().configureEach {
        options.encoding = "UTF-8"
        sourceCompatibility = "21"
        targetCompatibility = "21"
    }
}
