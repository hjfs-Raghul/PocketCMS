pluginManagement {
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

rootProject.name = "PocketCMS"
include(
    ":app",
    ":domain",
    ":data",
    ":core:database",
    ":core:designsystem",
    ":core:security",
    ":integrations:github",
    ":feature:onboarding",
    ":feature:content",
    ":feature:editor",
    ":feature:publishing",
    ":feature:media",
    ":feature:dashboard",
    ":feature:projects",
    ":feature:settings",
)
