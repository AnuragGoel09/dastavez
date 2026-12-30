pluginManagement {
    // A newer R8 than the Android plugin brings along. The on-phone model library is built for Java 25,
    // which the bundled version cannot pack. Remove this after moving to Android plugin 9.1 or later.
    buildscript {
        repositories {
            google()
            mavenCentral()
        }
        dependencies {
            classpath("com.android.tools:r8:9.1.29")
        }
    }
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}
rootProject.name = "dastavez"
include(":core", ":app")
