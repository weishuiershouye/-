import org.gradle.api.GradleException

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

fun buildConfigString(value: String): String =
    "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

fun projectString(name: String, fallback: String): String =
    (project.findProperty(name) as String?)?.trim()?.takeIf { it.isNotEmpty() } ?: fallback

val briefRepoOwner = projectString("BRIEF_REPO_OWNER", "YOUR_GITHUB_NAME")
val briefRepoName = projectString("BRIEF_REPO_NAME", "ai-daily-brief")
val briefRepoBranch = projectString("BRIEF_REPO_BRANCH", "main")
val briefGhproxyBase = projectString("BRIEF_GHPROXY_BASE", "https://ghproxy.net/")

// 版本号可由 CI（github.run_number）或本机 -P 参数覆盖，保证每次发布的 versionCode 递增。
val briefVersionCode = (project.findProperty("BRIEF_VERSION_CODE") as String?)
    ?.trim()?.toIntOrNull()?.takeIf { it > 0 } ?: 1
val briefVersionName = projectString("BRIEF_VERSION_NAME", "1.0.0")

// 本地与 CI 使用同一套环境变量签名；仓库内不保存任何 keystore 或密码。
val signingStorePath = System.getenv("BRIEF_KEYSTORE_PATH").orEmpty().trim()
val signingStorePassword = System.getenv("BRIEF_KEYSTORE_PASSWORD").orEmpty()
val signingKeyAlias = System.getenv("BRIEF_KEY_ALIAS").orEmpty().trim()
val signingKeyPassword = System.getenv("BRIEF_KEY_PASSWORD").orEmpty()

val buildingRelease = gradle.startParameter.taskNames.any { name ->
    name.contains("Release", ignoreCase = true) || name.equals("build", ignoreCase = true)
}
val missingSigning = listOf(
    "BRIEF_KEYSTORE_PATH" to signingStorePath,
    "BRIEF_KEYSTORE_PASSWORD" to signingStorePassword,
    "BRIEF_KEY_ALIAS" to signingKeyAlias,
    "BRIEF_KEY_PASSWORD" to signingKeyPassword,
).filter { it.second.isBlank() }.map { it.first }

if (buildingRelease && missingSigning.isNotEmpty()) {
    throw GradleException(
        "Release 构建需要固定签名：缺少环境变量 ${missingSigning.joinToString("、")}。" +
            "请按 README 生成并配置签名密钥（GitHub Secrets 或本机环境变量）。"
    )
}

android {
    namespace = "com.aidailybrief.app"
    // Compose 1.13.x 要求至少编译到 Android 37.1，这里固定使用稳定的 37.2。
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        applicationId = "com.aidailybrief.app"
        minSdk = 26
        targetSdk = 37
        versionCode = briefVersionCode
        versionName = briefVersionName

        buildConfigField("String", "BRIEF_REPO_OWNER", buildConfigString(briefRepoOwner))
        buildConfigField("String", "BRIEF_REPO_NAME", buildConfigString(briefRepoName))
        buildConfigField("String", "BRIEF_REPO_BRANCH", buildConfigString(briefRepoBranch))
        buildConfigField("String", "BRIEF_GHPROXY_BASE", buildConfigString(briefGhproxyBase))
    }

    signingConfigs {
        create("release") {
            if (signingStorePath.isNotBlank()) {
                storeFile = file(signingStorePath)
            }
            storePassword = signingStorePassword
            keyAlias = signingKeyAlias
            keyPassword = signingKeyPassword
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            isShrinkResources = false
            signingConfig = signingConfigs.getByName("release")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.activity.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
