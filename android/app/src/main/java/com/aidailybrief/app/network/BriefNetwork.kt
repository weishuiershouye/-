package com.aidailybrief.app.network

import com.aidailybrief.app.data.BriefDto
import com.aidailybrief.app.data.BriefIssue
import com.aidailybrief.app.data.BriefValidator
import com.aidailybrief.app.data.IndexDto
import com.aidailybrief.app.util.BeijingDate
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

class HttpStatusException(val code: Int) : IOException("HTTP $code")

/** 拉取 JSON 并应用“旧于今天则继续试下一个地址”的规则。 */
class BriefNetwork(
    private val http: OkHttpClient = defaultHttpClient(),
    private val json: Json = Json { ignoreUnknownKeys = true },
    private val todayProvider: () -> String = { BeijingDate.today() },
) {
    sealed interface LatestResult {
        /** 某个地址返回了不早于北京时间今天的数据。 */
        data class Fresh(val issue: BriefIssue, val sourceLabel: String) : LatestResult

        /** 所有可用地址都只返回了旧数据；bestIssue 是其中日期最新的一份。 */
        data class Stale(
            val issue: BriefIssue,
            val sourceLabel: String,
            val errors: List<String>,
        ) : LatestResult

        data class Failed(val errors: List<String>) : LatestResult
    }

    sealed interface SimpleResult<out T> {
        data class Success<T>(val data: T, val sourceLabel: String) : SimpleResult<T>
        data class Failure(val errors: List<String>) : SimpleResult<Nothing>
    }

    /**
     * 按顺序尝试地址。地址失败或解析校验失败都会记录原因并继续；
     * 日期早于 today 也记录原因并继续；只有全部地址都是旧数据时，才采用日期最新的一份。
     */
    fun fetchLatest(endpoints: List<DataEndpoint>, today: String = todayProvider()): LatestResult {
        if (endpoints.isEmpty()) {
            return LatestResult.Failed(listOf("没有可用的数据地址"))
        }
        val errors = mutableListOf<String>()
        var bestStale: Pair<BriefIssue, String>? = null

        for (endpoint in endpoints) {
            val fetched = runCatching { fetchBrief(endpoint.latestUrl) }
            val issue = fetched.getOrNull()
            if (issue == null) {
                errors += "${endpoint.label}：${describeError(fetched.exceptionOrNull())}"
                continue
            }
            if (issue.date < today) {
                if (bestStale == null || issue.date > bestStale.first.date) {
                    bestStale = issue to endpoint.label
                }
                errors += "${endpoint.label}：返回的数据日期 ${issue.date} 早于今天 $today"
                continue
            }
            return LatestResult.Fresh(issue, endpoint.label)
        }

        val stale = bestStale
        return if (stale != null) {
            LatestResult.Stale(stale.first, stale.second, errors)
        } else {
            LatestResult.Failed(errors)
        }
    }

    fun fetchIndex(endpoints: List<DataEndpoint>): SimpleResult<IndexDto> {
        val usable = endpoints.filter { it.baseUrl != null }
        if (usable.isEmpty()) {
            return SimpleResult.Failure(listOf("当前数据地址不支持历史目录（需要可推导 data/ 目录）"))
        }
        val errors = mutableListOf<String>()
        for (endpoint in usable) {
            val fetched = runCatching {
                val text = getText(endpoint.baseUrl!! + "index.json")
                BriefValidator.toIndex(json.decodeFromString(IndexDto.serializer(), text))
            }
            fetched.getOrNull()?.let { return SimpleResult.Success(it, endpoint.label) }
            errors += "${endpoint.label}：${describeError(fetched.exceptionOrNull())}"
        }
        return SimpleResult.Failure(errors)
    }

    fun fetchArchive(endpoints: List<DataEndpoint>, date: String): SimpleResult<BriefIssue> {
        if (!BriefValidator.isValidDate(date)) {
            return SimpleResult.Failure(listOf("历史日期格式不正确：$date"))
        }
        val usable = endpoints.filter { it.baseUrl != null }
        if (usable.isEmpty()) {
            return SimpleResult.Failure(listOf("当前数据地址不支持历史归档（需要可推导 data/ 目录）"))
        }
        val errors = mutableListOf<String>()
        for (endpoint in usable) {
            val fetched = runCatching {
                val text = getText(endpoint.baseUrl!! + "archive/$date.json")
                val issue = BriefValidator.toIssue(json.decodeFromString(BriefDto.serializer(), text))
                require(issue.date == date) { "归档数据的日期 ${issue.date} 与请求的 $date 不一致" }
                issue
            }
            fetched.getOrNull()?.let { return SimpleResult.Success(it, endpoint.label) }
            errors += "${endpoint.label}：${describeError(fetched.exceptionOrNull())}"
        }
        return SimpleResult.Failure(errors)
    }

    private fun fetchBrief(url: String): BriefIssue {
        val text = getText(url)
        return BriefValidator.toIssue(json.decodeFromString(BriefDto.serializer(), text))
    }

    private fun getText(url: String): String {
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .header("Cache-Control", "no-cache")
            .header("User-Agent", "AiDailyBrief-Android/1.0")
            .build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw HttpStatusException(response.code)
            return response.body.string().ifBlank { throw IOException("响应内容为空") }
        }
    }

    companion object {
        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .callTimeout(20, TimeUnit.SECONDS)
            .build()

        fun describeError(error: Throwable?): String {
            if (error == null) return "未知错误"
            val raw = error.message?.takeIf { it.isNotBlank() } ?: error.javaClass.simpleName
            return raw.replace(Regex("\\s+"), " ").take(160)
        }
    }
}
