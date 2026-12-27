pluginManagement {
    repositories {
        exclusiveContent {
            forRepository {
                maven("https://jitpack.io")
            }
            filter {
                includeModule("com.github.gazon1", "pkl-kotlin-gradle-plugin")
            }
        }
        google()
        gradlePluginPortal()
        mavenCentral()
    }
    val jitpackVersion = providers.gradleProperty("jitpackVersion")
    resolutionStrategy.eachPlugin {
        if (requested.id.id == "dev.gazon1.pkl-kmp") {
            useModule("com.github.gazon1:pkl-kotlin-gradle-plugin:${jitpackVersion.get()}")
        }
    }
}

dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "external-pkl-consumer"
