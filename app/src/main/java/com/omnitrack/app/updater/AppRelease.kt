package com.omnitrack.app.updater

import kotlinx.serialization.Serializable

@Serializable
data class AppRelease(
    val version: String,
    val versionCode: Long = 0,
    val releaseNotes: String = "",
    val apkDownloadUrl: String = "",
    val releasePageUrl: String = "",
    val apkSha256: String = "",
    val isNewer: Boolean = false,
    val isBuilding: Boolean = false,
    val buildRunNumber: Long = 0,
    val buildCommitMessage: String = "",
    val actionsUrl: String = "https://github.com/${com.omnitrack.app.BuildConfig.GITHUB_REPO}/actions",
    val latestRunConclusion: String = ""
)

@Serializable
data class VersionManifest(
    val version: String = "",
    val versionCode: Long = 0,
    val apkUrl: String = "",
    val debugApkUrl: String = "",
    val apkSha256: String = "",
    val debugApkSha256: String = "",
    val releaseNotes: String = ""
)
