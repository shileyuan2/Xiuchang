package com.tvbox.app.drama

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit
import kotlin.random.Random

/** 一部短剧。字段全部来自黄果列表/详情接口，缺字段时给安全默认值。 */
data class Drama(
    val id: Int,
    val title: String,
    val cover: String,
    val episodeCount: Int,
    val finished: Boolean,
    val hot: Long,
    val collect: Long,
    val like: Long,
    val score: Double,
    val tags: List<String>,
    val description: String,
    val durationSeconds: Int,
    val author: String,
    val createdAt: String = "",
    val commentCount: Long = 0,
) {
    /** 列表页角标用：上线不到 45 天算新剧。 */
    val isFresh: Boolean
        get() {
            val day = createdAt.take(10)
            if (day.length < 10) return false
            return runCatching {
                val date = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.CHINA)
                    .parse(day) ?: return false
                val days = (System.currentTimeMillis() - date.time) / 86_400_000L
                days in 0..45
            }.getOrDefault(false)
        }

    val episodeTotal: Int get() = episodeCount.coerceAtLeast(1)
}

/**
 * 黄果短剧数据接口。
 *
 * 三条明文档位：
 * - 列表 `GET /api/videos?page&size&sort`（sort = new / hot / collect）
 * - 详情 `GET /api/videos/{id}`
 * - 搜索 `GET /api/search?q=`
 * - 播放 `POST /api/videos/{id}/episodes/{ep}/playback`，body 给 `{}` 即可，
 *   返回 `data.streams.main` 是带 auth_key 的 m3u8 直链。
 *
 * 播放地址只在服务端签发，几十分钟后失效，所以一律现取现播，不做长期缓存。
 */
class HuangguoApi(
    private val baseUrl: String = DEFAULT_BASE_URL,
) {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    suspend fun feed(page: Int, size: Int = 20, sort: String = "hot"): List<Drama> =
        withContext(Dispatchers.IO) {
            val raw = get("$baseUrl/api/videos?page=$page&size=$size&sort=$sort")
            parseItems(raw)
        }

    /**
     * 随机推荐一批剧。
     *
     * 原来的上下滑一直是 `sort=hot` 的第 1 页、第 2 页……，用户体感就是"每次都是排行榜第一"。
     * 这里改成随机挑页 + 随机排序维度，合并后去重、打乱，再排除已经推过的剧。
     * 命中的页全被排除时换一组随机页再试，最多三轮。
     */
    suspend fun randomFeed(
        count: Int,
        excludeIds: Set<Int> = emptySet(),
        pageSize: Int = 20,
    ): List<Drama> = withContext(Dispatchers.IO) {
        repeat(3) {
            val sort = SORTS[Random.nextInt(SORTS.size)]
            val pages = listOf(Random.nextInt(1, MAX_RANDOM_PAGE + 1), Random.nextInt(1, MAX_RANDOM_PAGE + 1))
            val list = pages
                .flatMap { page -> runCatching { feed(page, pageSize, sort) }.getOrNull().orEmpty() }
                .filter { it.id != 0 && it.id !in excludeIds }
                .distinctBy { it.id }
                .shuffled()
            if (list.isNotEmpty()) return@withContext list.take(count)
        }
        emptyList()
    }

    /** 题材分组：`GET /api/tags`，返回 categories[].tags[]，用来做筛选面板的选项。 */
    suspend fun tagGroups(): List<TagGroup> = withContext(Dispatchers.IO) {
        val raw = get("$baseUrl/api/tags") ?: return@withContext emptyList()
        val data = runCatching { json.parseToJsonElement(raw).jsonObject.get("data")?.jsonObjectOrNull() }
            .getOrNull() ?: return@withContext emptyList()
        val cats = data["categories"]?.jsonArrayOrNull() ?: return@withContext emptyList()
        cats.mapNotNull { element ->
            val obj = element.jsonObjectOrNull() ?: return@mapNotNull null
            val code = obj.str("code").orEmpty()
            val name = obj.str("name") ?: return@mapNotNull null
            val tags = obj["tags"]?.jsonArrayOrNull()
                ?.mapNotNull { it.jsonObjectOrNull()?.str("name") }
                .orEmpty()
                .distinct()
            if (tags.isEmpty()) null else TagGroup(code, name, tags)
        }
    }

    suspend fun search(keyword: String, page: Int = 1): List<Drama> = withContext(Dispatchers.IO) {
        val q = java.net.URLEncoder.encode(keyword, "UTF-8")
        val raw = get("$baseUrl/api/search?q=$q&page=$page")
        parseItems(raw)
    }

    /** 详情比列表多给 episodes 数组，用来确认实际可播集数。 */
    suspend fun detail(id: Int): Drama? = withContext(Dispatchers.IO) {
        val raw = get("$baseUrl/api/videos/$id") ?: return@withContext null
        val obj = runCatching { json.parseToJsonElement(raw).jsonObject }
            .getOrNull()?.get("data")?.jsonObjectOrNull() ?: return@withContext null
        obj.toDrama()
    }

    /** 取某一集的 m3u8 直链；失败返回 null，由上层提示重试。 */
    suspend fun streamUrl(dramaId: Int, ep: Int): String? = withContext(Dispatchers.IO) {
        val body = "{}".toRequestBody(jsonMedia)
        val request = Request.Builder()
            .url("$baseUrl/api/videos/$dramaId/episodes/$ep/playback")
            .post(body)
            .header("User-Agent", BROWSER_UA)
            .header("Referer", "$baseUrl/video/$dramaId/$ep/")
            .header("Accept", "application/json, text/plain, */*")
            .build()
        val raw = runCatching {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use null
                response.body?.string()
            }
        }.getOrNull() ?: return@withContext null
        val data = runCatching { json.parseToJsonElement(raw).jsonObject.get("data")?.jsonObjectOrNull() }
            .getOrNull() ?: return@withContext null
        val streams = data["streams"]?.jsonObjectOrNull() ?: return@withContext null
        streams.str("main")?.takeIf { it.startsWith("http") }
            ?: streams.str("preview")?.takeIf { it.startsWith("http") }
    }

    private fun get(url: String): String? = runCatching {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", BROWSER_UA)
            .header("Referer", "$baseUrl/")
            .header("Accept", "application/json, text/plain, */*")
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) null else response.body?.string()
        }
    }.getOrNull()

    private fun parseItems(raw: String?): List<Drama> {
        if (raw.isNullOrBlank()) return emptyList()
        val root = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return emptyList()
        val data = root["data"]?.jsonObjectOrNull() ?: return emptyList()
        val items = data["items"]?.jsonArrayOrNull() ?: return emptyList()
        return items.mapNotNull { element -> runCatching { element.jsonObject.toDrama() }.getOrNull() }
    }

    private fun JsonObject.toDrama(): Drama {
        // 老剧的 total_episodes 常是 0，以 episode_count 为准，取两者较大值。
        val episodes = maxOf(int("episode_count"), int("total_episodes"))
        val images = this["images"]?.jsonObjectOrNull()
        val cover = images?.str("poster")
            ?: str("poster")
            ?: images?.str("cover")
            ?: str("cover")
            ?: ""
        val tagList = tags().ifEmpty {
            this["tag_links"]?.jsonArrayOrNull()?.mapNotNull { it.jsonObjectOrNull()?.str("name") }.orEmpty()
        }
        return Drama(
            id = int("id"),
            title = str("title") ?: "未命名",
            cover = cover,
            episodeCount = episodes.coerceAtLeast(1),
            finished = bool("is_finished"),
            hot = long("hot"),
            collect = long("collect_count"),
            like = long("like_count"),
            score = double("score"),
            tags = tagList,
            description = str("description") ?: str("overview") ?: "",
            durationSeconds = int("duration"),
            author = this["author"]?.jsonObjectOrNull()?.str("name").orEmpty(),
            createdAt = str("created_at").orEmpty(),
            commentCount = long("comment_count"),
        )
    }

    private fun JsonObject.tags(): List<String> =
        (this["tags"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content }.orEmpty()

    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf { it.isNotBlank() }
            ?: (this[key] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() && it != "null" }

    private fun JsonObject.int(key: String): Int =
        (this[key] as? JsonPrimitive)?.content?.toDoubleOrNull()?.toInt() ?: 0

    private fun JsonObject.long(key: String): Long =
        (this[key] as? JsonPrimitive)?.content?.toDoubleOrNull()?.toLong() ?: 0L

    private fun JsonObject.double(key: String): Double =
        (this[key] as? JsonPrimitive)?.content?.toDoubleOrNull() ?: 0.0

    private fun JsonObject.bool(key: String): Boolean =
        (this[key] as? JsonPrimitive)?.content?.let { it == "true" || it == "1" } ?: false

    private fun kotlinx.serialization.json.JsonElement.jsonObjectOrNull(): JsonObject? =
        runCatching { jsonObject }.getOrNull()

    private fun kotlinx.serialization.json.JsonElement.jsonArrayOrNull(): JsonArray? =
        runCatching { jsonArray }.getOrNull()

    private fun JsonObject.jsonArrayOrNull(): JsonArray? = runCatching { jsonArray }.getOrNull()

    companion object {
        const val DEFAULT_BASE_URL = "https://mxz58.rxzfszht.cc"
        const val BROWSER_UA =
            "Mozilla/5.0 (Linux; Android 12; SM-S9080) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/120.0.0.0 Mobile Safari/537.36"

        /** 随机推荐时允许翻到的最深页，太深的页基本没有内容。 */
        private const val MAX_RANDOM_PAGE = 8
        private val SORTS = listOf("hot", "new", "collect")
    }
}
