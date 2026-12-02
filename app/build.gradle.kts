[1mdiff --git a/app/build.gradle.kts b/app/build.gradle.kts[m
[1mindex 23f0950..acde7ca 100644[m
[1m--- a/app/build.gradle.kts[m
[1m+++ b/app/build.gradle.kts[m
[36m@@ -12,8 +12,8 @@[m [mandroid {[m
         applicationId = "com.portablerescue.android"[m
         minSdk = 26[m
         targetSdk = 36[m
[31m-        versionCode = 1[m
[31m-        versionName = "0.1.0"[m
[32m+[m[32m        versionCode = 2[m
[32m+[m[32m        versionName = "0.2.0"[m
     }[m
 [m
     buildFeatures {[m
[36m@@ -32,6 +32,8 @@[m [mandroid {[m
 [m
 dependencies {[m
     implementation(platform("androidx.compose:compose-bom:2025.05.00"))[m
[32m+[m[32m    implementation("com.flyfishxu:kadb-android:2.1.5")[m
[32m+[m[32m    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")[m
     implementation("androidx.activity:activity-compose:1.10.1")[m
     implementation("androidx.compose.ui:ui")[m
     implementation("androidx.compose.ui:ui-tooling-preview")[m
[1mdiff --git a/build.gradle.kts b/build.gradle.kts[m
[1mindex ebdfa7c..facfd82 100644[m
[1m--- a/build.gradle.kts[m
[1m+++ b/build.gradle.kts[m
[36m@@ -1,5 +1,5 @@[m
 plugins {[m
     id("com.android.application") version "8.10.1" apply false[m
[31m-    id("org.jetbrains.kotlin.android") version "2.1.20" apply false[m
[31m-    id("org.jetbrains.kotlin.plugin.compose") version "2.1.20" apply false[m
[32m+[m[32m    id("org.jetbrains.kotlin.android") version "2.4.20" apply false[m
[32m+[m[32m    id("org.jetbrains.kotlin.plugin.compose") version "2.4.20" apply false[m
 }[m
