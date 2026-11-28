plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// ── 签名 ────────────────────────────────────────────────────────────────
// 口令**不做硬编码兜底**（沿用三国线整改后的口径）：只从环境变量取。
//
// 这里不在顶层直接 error()：顶层 val 在 Gradle 的**配置阶段**就会求值，
// 那样连 `:engine-core:palette` 这种纯校验任务都会被拖垮。只在「确实要出签名包」时校验。
val keystorePath: String = System.getenv("WANJIE_KEYSTORE_FILE")
    ?: rootProject.file("keystore/wanjie-release.jks").absolutePath
val keystoreAlias: String = System.getenv("WANJIE_KEYSTORE_ALIAS") ?: "wanjie"
val keystoreStorePassword: String = System.getenv("WANJIE_KEYSTORE_PASSWORD") ?: ""
val keystoreKeyPassword: String = System.getenv("WANJIE_KEYSTORE_KEY_PASSWORD") ?: keystoreStorePassword
val keystoreExists: Boolean = file(keystorePath).exists()
val wantsSignedBuild: Boolean = gradle.startParameter.taskNames.any {
    val t = it.lowercase()
    t.contains("assemble") || t.contains("bundle") || t.contains("install") || t.contains("package")
}
if (keystoreExists && wantsSignedBuild && keystoreStorePassword.isEmpty()) {
    error(
        "WANJIE_KEYSTORE_PASSWORD 未设置 —— 签名口令没有硬编码兜底。\n" +
            "  打包前先设环境变量：\n" +
            "    bash : WANJIE_KEYSTORE_PASSWORD=<口令> node tools/build-xianxia.mjs release\n" +
            "  密钥库 keystore/wanjie-release.jks 已被 .gitignore 排除，不在仓库里。",
    )
}

android {
    namespace = "com.donghan.wanjie"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.donghan.wanjie"
        minSdk = 24
        targetSdk = 34
        // 万界模拟器是独立工程，版本号自成体系（三国线的 alpha.22 口径不适用）
        versionCode = 1
        versionName = "0.1.0"
    }

    signingConfigs {
        create("release") {
            storeFile = file(keystorePath)
            storePassword = keystoreStorePassword
            keyAlias = keystoreAlias
            keyPassword = keystoreKeyPassword
        }
    }

    buildTypes {
        debug {
            // debug 也走同一密钥（与三国线一致）：这样 debug / release 可互相覆盖安装，存档不丢
            if (keystoreExists && keystoreStorePassword.isNotEmpty()) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
        release {
            isMinifyEnabled = false
            isShrinkResources = false
            if (keystoreExists && keystoreStorePassword.isNotEmpty()) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    androidResources {
        // 字体等二进制资产不压缩：Volume 化的 AssetManager 读取更快，且避免解压内存峰值
        noCompress.add("otf")
        noCompress.add("ttf")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation(project(":engine-core"))
}
