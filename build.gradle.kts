plugins {
    // this is necessary to avoid the plugins to be loaded multiple times
    // in each subproject's classloader
    alias(libs.plugins.androidMultiplatformLibrary) apply false
    alias(libs.plugins.kotlinMultiplatform) apply false
    alias(libs.plugins.vanniktech.mavenPublish) apply false
    alias(libs.plugins.kotlinxKover)
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.buildconfig) apply false
}

dependencies {
    // Tell the root Kover plugin to aggregate the coverage data from these projects
    kover(project(":statemachine-core"))

    // TODO: Re-enable when we can test the compiler plugin again with Kover instrumentation enabled.
//    kover(project(":plugins:compiler-plugin"))
}
