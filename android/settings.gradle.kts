// settings.gradle.kts: o "índice" do projeto Gradle (de onde vêm plugins/bibliotecas e quais módulos existem).
pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories { google(); mavenCentral() }
}
rootProject.name = "Musicas"
include(":app")
