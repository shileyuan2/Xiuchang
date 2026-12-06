package com.tvbox.app.domain

/**
 * 片源里常见的“广告片”过滤：澳门赌场、博彩注册、涉黄引流这类条目，
 * 名字/分类/简介命中就直接丢弃，不进入首页、搜索和详情。
 */
private val blockedKeywords = listOf(
    "伦理", "电影解说",
    // 博彩 / 赌场
    "澳门", "普京", "葡京", "新葡京", "娱乐城", "博彩", "菠菜", "棋牌", "百家乐", "时时彩",
    "六合彩", "老虎机", "真人娱乐", "电子游艺", "首存", "洗码", "返水", "彩金", "送彩",
    "威尼斯人", "银河娱乐", "皇家娱乐", "太阳城", "金莎", "美高梅", "永利", "赌场", "赌博",
    "下注", "押注", "开奖", "快三", "一分彩", "北京赛车", "幸运飞艇", "极速赛车", "龙虎斗",
    "牛牛", "炸金花", "棋牌游戏", "电玩城", "捕鱼", "打鱼", "娱乐平台", "娱乐注册", "投注",
    // 涉黄引流
    "三级片", "色情", "成人片", "黄片", "无码", "av女", "女优", "约炮", "一夜情", "楼凤",
    "激情视频", "偷拍", "裸聊", "成人视频", "情色",
    // 通用广告话术
    "加微信", "加微", "微信号", "永久地址", "最新地址", "发布页", "备用网址", "免费注册",
    "注册送", "点击进入", "招代理", "代理加盟", "日赚", "日结", "稳赚", "秒到账", "充值优惠",
    "客服微信", "官方网址", "官网入口",
)

/** 只在标题/分类这类短字段上用的强过滤词，避免误伤简介里的正常用词。 */
private val strictAdKeywords = listOf("澳门", "普京", "娱乐城", "赌场", "博彩", "葡京", "威尼斯人")

private val adPatterns = listOf(
    Regex("(澳门|葡京|威尼斯人|太阳城).{0,6}(赌|娱乐|普京|城|官网|注册)"),
    Regex("(注册|首充|充值).{0,4}(送|返|优惠|彩金)"),
    Regex("(加|联系).{0,2}(微信|QQ|飞机|Telegram)", RegexOption.IGNORE_CASE),
    Regex("(免费|永久).{0,3}(观看|网址|地址|入口)"),
    Regex("\\b(av|porn)\\b", RegexOption.IGNORE_CASE),
)

fun isBlockedContent(vararg fields: String?): Boolean {
    return fields.any { field ->
        val value = field.orEmpty()
        if (value.isBlank()) return@any false
        blockedKeywords.any { keyword -> value.contains(keyword, ignoreCase = true) } ||
            adPatterns.any { pattern -> pattern.containsMatchIn(value) }
    }
}

/** 影片标题/分类名的强过滤：宁可漏一点，也别把赌场广告放上首页。 */
fun isAdTitle(vararg fields: String?): Boolean {
    return fields.any { field ->
        val value = field.orEmpty()
        value.isNotBlank() && strictAdKeywords.any { value.contains(it, ignoreCase = true) }
    }
}
