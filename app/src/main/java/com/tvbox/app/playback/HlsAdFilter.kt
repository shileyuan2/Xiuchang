package com.tvbox.app.playback

import java.net.URI
import java.util.Locale

/**
 * 源内贴片广告过滤（1.0.55 强化版）。
 *
 * 采集站的转码系统会把另一部片子的切片整组拼进正片清单：
 *
 * ```
 * c5316b5e050000074.ts                  <- 正片，相对路径，同目录
 * # ppvod-ad-injected v1                <- 注入器自己留下的标记
 * #EXT-X-DISCONTINUITY
 * #EXTINF:4.000000,
 * /20261003/84_9109598f/2000k/hls/751808405d7000000.ts   <- 广告，绝对路径 + 另一个目录
 * ...共 7 段...
 * #EXT-X-DISCONTINUITY
 * c5316b5e050000075.ts                  <- 回到正片
 * ```
 *
 * 判定顺序（越靠前越硬）：
 * 1. 注入器标记出现在该组前面；
 * 2. 该组的分片地址/标题里出现广告词；
 * 3. 分片文件名就是 ad0.ts / gg_01.ts / preroll.mp4 这种；
 * 4. 整组落在另一个目录（正片都按序号切在同一目录），且段数 2~40、时长 5~120 秒。
 *
 * 只整组删、不删单段。删完还要过一道保险：保留下来的时长不能少于原来六成，
 * 否则说明判断跑偏，整条原样放过，宁可漏检不误删。
 *
 * 加密流注意：删掉的组如果带着自己的 #EXT-X-KEY / #EXT-X-MAP / #EXT-X-BYTERANGE，
 * 这些行跟着一起删；但若后面的正片依赖这组设置过的 KEY，会把 KEY 留给下一组。
 */
object HlsAdFilter {

    private val MARKERS = listOf(
        "ad-injected", "ppvod-ad", "ad_insert", "ad-insert",
        "广告插入", "贴片广告", "preroll-ad",
    )

    private val WORDS = listOf(
        "新葡京", "威尼斯人", "太阳城", "银河娱乐", "娱乐城", "娱乐场",
        "六合彩", "时时彩", "真人荷官", "线上娱乐", "首存", "返水",
        "博彩", "赌场", "菠菜", "casino", "gambling",
    )

    private val AD_FILE = Regex(
        "^(ad|adv|advert|gg|guanggao|preroll|piantou)[-_.]?\\d*\\.(ts|m4s|mp4)$",
        RegexOption.IGNORE_CASE,
    )

    private const val MIN_SEGMENTS_TOTAL = 8
    private const val MIN_AD_SEGMENTS = 2
    private const val MAX_AD_SEGMENTS = 40
    private const val MIN_AD_SECONDS = 5.0
    private const val MAX_AD_SECONDS = 120.0
    private const val KEEP_RATIO = 0.6

    data class Result(
        val text: String,
        val blocks: Int = 0,
        val seconds: Double = 0.0,
        val segments: Int = 0,
    ) {
        val changed: Boolean get() = blocks > 0
    }

    private data class Seg(
        val duration: Double,
        val uri: String,
        val title: String,
        val lead: List<String>,
        val extinfLine: String,
        val discontinuityBefore: Boolean,
        val markerBefore: Boolean,
    )

    private class Block(val segs: MutableList<Seg> = ArrayList()) {
        val markedAd: Boolean get() = segs.firstOrNull()?.markerBefore == true
        val seconds: Double get() = segs.sumOf { it.duration }
    }

    private class Parsed(
        val header: List<String>,
        val segs: List<Seg>,
        val hasEndList: Boolean,
    )

    fun filter(text: String, playlistUri: String): Result {
        if (!text.startsWith("#EXTM3U")) return Result(text)
        // 多码率主清单没有分片，原样放过；子清单会被单独请求，同样过这里。
        if (text.contains("#EXT-X-STREAM-INF")) return Result(text)
        // 没有 ENDLIST 是滚动直播清单，删任何一段都会让时间轴错乱。
        if (!text.contains("#EXT-X-ENDLIST")) return Result(text)

        val parsed = parse(text)
        val segs = parsed.segs
        if (segs.size < MIN_SEGMENTS_TOTAL) return Result(text)

        val blocks = splitBlocks(segs)
        if (blocks.size < 2) return Result(text)

        val totalSeconds = segs.sumOf { it.duration }
        val mainDir = dominantDir(segs, playlistUri)

        val kept = ArrayList<Block>(blocks.size)
        var removedSegments = 0
        var removedSeconds = 0.0
        var removedBlocks = 0
        // 被删组里出现过的 KEY，交给下一个保留组，避免后续正片解不出来。
        var carriedKey: String? = null

        blocks.forEach { block ->
            if (isAdBlock(block, mainDir, playlistUri)) {
                removedSegments += block.segs.size
                removedSeconds += block.seconds
                removedBlocks += 1
                block.segs.forEach { seg ->
                    seg.lead.firstOrNull { it.startsWith("#EXT-X-KEY") }?.let { carriedKey = it }
                }
            } else {
                val carry = carriedKey
                if (carry != null && block.segs.none { s -> s.lead.any { it.startsWith("#EXT-X-KEY") } }) {
                    val first = block.segs.first()
                    block.segs[0] = first.copy(lead = listOf(carry) + first.lead)
                }
                carriedKey = null
                kept.add(block)
            }
        }
        if (removedSegments == 0 || kept.isEmpty()) return Result(text)

        val keptSeconds = kept.sumOf { it.seconds }
        if (keptSeconds < totalSeconds * KEEP_RATIO) {
            // 判断跑偏了：删掉的内容超过四成，整条放过。
            return Result(text)
        }

        val out = StringBuilder(text.length)
        parsed.header.forEach { out.append(it).append('\n') }
        kept.forEachIndexed { index, block ->
            if (index > 0 && block.segs.first().discontinuityBefore) {
                out.append("#EXT-X-DISCONTINUITY\n")
            }
            block.segs.forEach { seg ->
                seg.lead.forEach { out.append(it).append('\n') }
                out.append(seg.extinfLine).append('\n')
                out.append(seg.uri).append('\n')
            }
        }
        if (parsed.hasEndList) out.append("#EXT-X-ENDLIST\n")
        return Result(out.toString(), removedBlocks, removedSeconds, removedSegments)
    }

    private fun isAdBlock(block: Block, mainDir: String, playlistUri: String): Boolean {
        if (block.segs.isEmpty()) return false
        val seconds = block.seconds
        if (seconds <= 0.0) return false
        if (block.segs.size > MAX_AD_SEGMENTS) return false

        // 1) 注入器标记，最可靠
        if (block.markedAd) return true

        // 2) 分片地址或标题里带广告词
        if (block.segs.any { seg ->
                WORDS.any { w -> seg.uri.lowercase().contains(w) || seg.title.lowercase().contains(w) }
            }
        ) return true

        // 3) 文件名本身就是 ad0.ts / gg_01.ts / preroll.mp4
        if (block.segs.any { AD_FILE.matches(fileName(it.uri)) }) return true

        // 4) 整组落在另一个目录：正片都按序号切在同一目录，广告组是另一个日期/剧 ID 的绝对路径。
        if (block.segs.size in MIN_AD_SEGMENTS..MAX_AD_SEGMENTS &&
            seconds in MIN_AD_SECONDS..MAX_AD_SECONDS
        ) {
            val dir = dominantDir(block.segs, playlistUri)
            if (dir.isNotEmpty() && mainDir.isNotEmpty() && dir != mainDir) return true
        }
        return false
    }

    /** 全片出现最多的目录即「正片目录」；相对路径先按清单地址解析成绝对路径再取目录。 */
    private fun dominantDir(segs: List<Seg>, playlistUri: String): String {
        if (segs.isEmpty()) return ""
        return segs.groupingBy { absoluteDir(playlistUri, it.uri) }
            .eachCount()
            .maxByOrNull { it.value }
            ?.key.orEmpty()
    }

    private fun absoluteDir(base: String, ref: String): String {
        val resolved = runCatching { URI(base).resolve(ref.trim()).toString() }.getOrElse { ref }
        return runCatching {
            val path = URI(resolved).path ?: return ""
            path.substringBeforeLast('/', "")
        }.getOrElse { "" }
    }

    private fun fileName(uri: String): String = uri.substringAfterLast('/').substringBefore('?')

    private fun parse(raw: String): Parsed {
        val header = ArrayList<String>()
        val segs = ArrayList<Seg>()
        val lead = ArrayList<String>()
        var duration = 0.0
        var title = ""
        var extinfLine = ""
        var discontinuity = false
        var marker = false
        var hasEndList = false

        raw.lineSequence().forEach { rawLine ->
            val line = rawLine.trim()
            if (line.isEmpty()) return@forEach
            when {
                line.startsWith("#EXT-X-DISCONTINUITY") -> discontinuity = true
                line.startsWith("#EXTINF") -> {
                    extinfLine = line
                    duration = line.substringAfter(':').substringBefore(',').trim().toDoubleOrNull() ?: 0.0
                    title = line.substringAfter(',', "")
                }
                line.startsWith("#EXT-X-BYTERANGE") || line.startsWith("#EXT-X-KEY") ||
                    line.startsWith("#EXT-X-MAP") || line.startsWith("#EXT-X-PROGRAM-DATE-TIME") ||
                    line.startsWith("#EXT-X-GAP") || line.startsWith("#EXT-X-BITRATE") -> lead.add(line)
                line.startsWith("#EXT-X-ENDLIST") -> hasEndList = true
                line.startsWith("#") -> {
                    if (segs.isEmpty() && isHeaderTag(line)) {
                        header.add(line)
                    } else if (isMarker(line)) {
                        marker = true
                    }
                }
                else -> {
                    segs.add(Seg(duration, line, title, lead.toList(), extinfLine, discontinuity, marker))
                    lead.clear()
                    duration = 0.0
                    title = ""
                    extinfLine = ""
                    discontinuity = false
                    marker = false
                }
            }
        }
        return Parsed(header, segs, hasEndList)
    }

    private fun isHeaderTag(line: String): Boolean {
        if (line.startsWith("#EXTM3U")) return true
        return listOf(
            "#EXT-X-VERSION", "#EXT-X-TARGETDURATION", "#EXT-X-MEDIA-SEQUENCE",
            "#EXT-X-PLAYLIST-TYPE", "#EXT-X-ALLOW-CACHE", "#EXT-X-INDEPENDENT-SEGMENTS",
            "#EXT-X-I-FRAMES-ONLY", "#EXT-X-START", "#EXT-X-DISCONTINUITY-SEQUENCE",
        ).any { line.startsWith(it) }
    }

    private fun isMarker(line: String): Boolean {
        val lower = line.lowercase()
        return MARKERS.any { lower.contains(it) }
    }

    private fun splitBlocks(segs: List<Seg>): List<Block> {
        val blocks = ArrayList<Block>()
        var current = Block()
        segs.forEachIndexed { index, seg ->
            if (index > 0 && seg.discontinuityBefore && current.segs.isNotEmpty()) {
                blocks.add(current)
                current = Block()
            }
            current.segs.add(seg)
        }
        if (current.segs.isNotEmpty()) blocks.add(current)
        return blocks
    }

    fun describe(blocks: Int, seconds: Double): String {
        if (blocks <= 0) return ""
        val text = if (seconds >= 1) "${seconds.toInt()} 秒" else String.format(Locale.US, "%.0f 秒", seconds)
        return "已屏蔽 $blocks 条广告（$text）"
    }
}
