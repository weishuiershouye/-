package com.aidailybrief.app.network

import java.net.URI

enum class SourceMode(val key: String) {
    AUTO("auto"),
    GITHUB("github"),
    JSDELIVR("jsdelivr"),
    GHPROXY("ghproxy"),
    CUSTOM("custom");

    companion object {
        fun fromKey(key: String?): SourceMode = entries.firstOrNull { it.key == key } ?: AUTO
    }
}

data class DataEndpoint(
    val label: String,
    val latestUrl: String,
    /** data/ 目录的根地址；自定义 URL 不是以 latest.json 结尾时为空，无法拼出历史/索引地址。 */
    val baseUrl: String?,
)

object EndpointBuilder {
    const val GITHUB_RAW = "https://raw.githubusercontent.com"
    const val JSDELIVR_BASE = "https://fastly.jsdelivr.net"
    private const val LATEST_SUFFIX = "/latest.json"

    fun endpoints(
        mode: SourceMode,
        customUrl: String,
        owner: String,
        repo: String,
        branch: String,
        ghproxyBase: String,
    ): List<DataEndpoint> {
        val githubBase = "$GITHUB_RAW/$owner/$repo/$branch/data/"
        val github = DataEndpoint("GitHub Raw", githubBase + "latest.json", githubBase)
        val jsdelivrBase = "$JSDELIVR_BASE/gh/$owner/$repo@$branch/data/"
        val jsdelivr = DataEndpoint("jsDelivr", jsdelivrBase + "latest.json", jsdelivrBase)
        val proxyPrefix = ghproxyBase.trim().trimEnd('/')
        val proxy = if (proxyPrefix.isEmpty()) {
            null
        } else {
            val proxyBase = "$proxyPrefix/$githubBase"
            DataEndpoint("ghproxy", proxyBase + "latest.json", proxyBase)
        }
        return when (mode) {
            SourceMode.AUTO -> listOfNotNull(github, jsdelivr, proxy)
            SourceMode.GITHUB -> listOf(github)
            SourceMode.JSDELIVR -> listOf(jsdelivr)
            SourceMode.GHPROXY -> listOfNotNull(proxy)
            SourceMode.CUSTOM -> customEndpoint(customUrl)?.let { listOf(it) } ?: emptyList()
        }
    }

    fun customUrlError(raw: String): String? {
        val url = raw.trim()
        if (url.isEmpty()) return "请输入自定义 JSON 地址"
        if (!url.startsWith("https://") && !url.startsWith("http://")) {
            return "地址必须以 https:// 或 http:// 开头"
        }
        val uri = runCatching { URI(url) }.getOrNull() ?: return "地址格式不正确"
        if (uri.host.isNullOrBlank()) return "地址缺少主机名"
        return null
    }

    fun customEndpoint(raw: String): DataEndpoint? {
        val url = raw.trim()
        if (customUrlError(url) != null) return null
        // 仅当无查询参数且以 /latest.json 结尾时，才能推导同目录的 index.json / archive/日期.json。
        val base = if (!url.contains('?') && url.endsWith(LATEST_SUFFIX)) {
            url.removeSuffix("latest.json")
        } else {
            null
        }
        return DataEndpoint("自定义地址", url, base)
    }
}
