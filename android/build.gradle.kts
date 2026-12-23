buildscript {
    dependencies {
        // O AGP 9 traz o próprio Kotlin; aqui só se escolhe a versão, a mesma do plugin do Compose.
        classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:2.4.21")
    }
}
plugins {
    id("com.android.application") version "9.5.3" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.21" apply false
}
