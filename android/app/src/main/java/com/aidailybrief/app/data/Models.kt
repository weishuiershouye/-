package com.aidailybrief.app.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.LocalDate
import java.time.OffsetDateTime

const val SCHEMA_VERSION = 1

/** 与 data/latest.json 中 items[].category 的 enum 完全一致。 */
val CATEGORIES: List<String> = listOf("模型发布", "开源", "融资", "论文", "政策")

@Serializable
data class BriefDto(
    @SerialName("schema_version") val schemaVersion: Int,
    val date: String,
    @SerialName("generated_at") val generatedAt: String,
    val timezone: String = "Asia/Shanghai",
    val model: String,
    val items: List<BriefItemDto>,
    val meta: BriefMetaDto? = null,
)

@Serializable
data class BriefItemDto(
    val id: String,
    val title: String,
    val summary: String,
    val category: String,
    val source: String,
    @SerialName("source_id") val sourceId: String,
    val url: String,
    @SerialName("published_at") val publishedAt: String? = null,
)

@Serializable
data class BriefMetaDto(
    @SerialName("candidate_count") val candidateCount: Int = 0,
    @SerialName("selected_count") val selectedCount: Int = 0,
    @SerialName("sources_ok") val sourcesOk: Int = 0,
    @SerialName("sources_failed") val sourcesFailed: Int = 0,
)

@Serializable
data class IndexDto(
    @SerialName("schema_version") val schemaVersion: Int,
    val latest: String,
    val dates: List<String>,
    @SerialName("updated_at") val updatedAt: String,
)

/** 校验通过、可直接渲染的一期简报。 */
data class BriefIssue(
    val date: String,
    val generatedAt: String,
    val timezone: String,
    val model: String,
    val items: List<BriefItem>,
)

data class BriefItem(
    val id: String,
    val title: String,
    val summary: String,
    val category: String,
    val source: String,
    val sourceId: String,
    val url: String,
    val publishedAt: String?,
    val briefDate: String,
)

object BriefValidator {
    private val ITEM_ID = Regex("^[0-9a-f]{16}$")

    fun isValidDate(value: String): Boolean {
        if (!Regex("^\\d{4}-\\d{2}-\\d{2}$").matches(value)) return false
        return runCatching { LocalDate.parse(value) }.isSuccess
    }

    /** 任何不符合字段约定的数据都会抛出 IllegalArgumentException，由调用方跳过该地址。 */
    fun toIssue(dto: BriefDto): BriefIssue {
        require(dto.schemaVersion == SCHEMA_VERSION) {
            "schema_version 必须为 $SCHEMA_VERSION，实际 ${dto.schemaVersion}"
        }
        require(isValidDate(dto.date)) { "date 不是合法的 YYYY-MM-DD 日期：${dto.date}" }
        require(dto.generatedAt.isNotBlank()) { "generated_at 不能为空" }
        require(dto.timezone == "Asia/Shanghai") { "timezone 必须为 Asia/Shanghai" }
        require(dto.model.isNotBlank()) { "model 不能为空" }
        require(dto.items.size in 5..10) { "items 条数必须在 5~10 之间，实际 ${dto.items.size}" }

        val seen = HashSet<String>()
        val items = dto.items.mapIndexed { index, item ->
            val where = "items[$index]"
            require(ITEM_ID.matches(item.id)) { "$where.id 必须是 16 位小写十六进制" }
            require(seen.add(item.id)) { "$where.id 重复：${item.id}" }
            require(item.title.isNotBlank()) { "$where.title 不能为空" }
            require(item.summary.isNotBlank()) { "$where.summary 不能为空" }
            require(item.category in CATEGORIES) { "$where.category 不在允许分类内：${item.category}" }
            require(item.source.isNotBlank()) { "$where.source 不能为空" }
            require(item.sourceId.isNotBlank()) { "$where.source_id 不能为空" }
            require(item.url.startsWith("https://") || item.url.startsWith("http://")) {
                "$where.url 必须是 http(s) 链接"
            }
            item.publishedAt?.let { raw ->
                require(runCatching { OffsetDateTime.parse(raw) }.isSuccess) {
                    "$where.published_at 不是合法的 ISO-8601 时间：$raw"
                }
            }
            BriefItem(
                id = item.id,
                title = item.title.trim(),
                summary = item.summary.trim(),
                category = item.category,
                source = item.source.trim(),
                sourceId = item.sourceId.trim(),
                url = item.url.trim(),
                publishedAt = item.publishedAt,
                briefDate = dto.date,
            )
        }
        return BriefIssue(
            date = dto.date,
            generatedAt = dto.generatedAt,
            timezone = dto.timezone,
            model = dto.model,
            items = items,
        )
    }

    fun toIndex(dto: IndexDto): IndexDto {
        require(dto.schemaVersion == SCHEMA_VERSION) { "index.schema_version 不受支持" }
        require(isValidDate(dto.latest)) { "index.latest 不是合法日期" }
        require(dto.dates.isNotEmpty()) { "index.dates 不能为空" }
        require(dto.dates.all(::isValidDate)) { "index.dates 含非法日期" }
        require(dto.dates.distinct().size == dto.dates.size) { "index.dates 含重复日期" }
        require(dto.dates == dto.dates.sortedDescending()) { "index.dates 必须按日期倒序" }
        require(dto.latest == dto.dates.first()) { "index.latest 必须等于 dates[0]" }
        require(dto.updatedAt.isNotBlank()) { "index.updated_at 不能为空" }
        return dto
    }
}
