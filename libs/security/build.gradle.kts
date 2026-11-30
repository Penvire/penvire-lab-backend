plugins {
    id("penvire.quarkus-library")
    id("io.quarkus") version libs.versions.quarkus.get()
}

dependencies {
    api(project(":libs:fga"))
    implementation(project(":libs:jwt"))
    implementation(project(":libs:clock"))
    implementation("io.quarkus:quarkus-security")
    implementation("io.quarkus:quarkus-vertx-http")

    testImplementation(testFixtures(project(":libs:clock")))
    testImplementation(testFixtures(project(":libs:fga")))
    testImplementation("io.quarkus:quarkus-rest")
    testImplementation("io.quarkus:quarkus-test-security")
    testImplementation("io.rest-assured:rest-assured")
}
