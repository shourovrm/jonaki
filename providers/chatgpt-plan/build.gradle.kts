plugins {
    id("jonaki.jvm.library")
}

dependencies {
    api(project(":core:provider-api"))
    // Only for the ImageGenerator interface that CodexImageGenerator implements.
    implementation(project(":core:tool-api"))
    api(libs.okhttp)
    testImplementation(libs.okhttp.mockwebserver)
}
