// Security floors for libraries the build plugins pull in (issue #39).
// Remove each one once AGP brings a fixed version itself.
buildscript {
    dependencies {
        constraints {
            classpath(libs.guava.jre)
            classpath(libs.bouncycastle.bcprov)
            classpath(libs.bouncycastle.bcpkix)
            classpath(libs.jose4j)
            classpath(libs.jdom2)
            classpath(libs.commons.lang3)
        }
    }
}

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
}
