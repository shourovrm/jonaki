plugins {
    id("jonaki.jvm.library")
}

dependencies {
    api(project(":core:provider-api"))
    api(project(":core:balance-api"))
    api(libs.okhttp)
    testImplementation(libs.okhttp.mockwebserver)
}
