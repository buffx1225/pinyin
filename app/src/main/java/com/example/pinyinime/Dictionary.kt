package com.example.pinyinime

import android.content.Context
import org.json.JSONObject

/**
 * 词库加载与查询。
 * - 单字：按音节查询，返回该音节下的所有候选字（按字典顺序，常用字在前）
 * - 词组：按完整拼音连写查询
 *
 * 词库来源：res/raw/dict.json
 */
class Dictionary private constructor(
    private val single: Map<String, String>,   // 音节 -> 候选汉字串
    private val phrases: Map<String, String>   // 拼音连写 -> 词组
) {
    companion object {
        @Volatile private var INSTANCE: Dictionary? = null

        fun load(context: Context): Dictionary {
            INSTANCE?.let { return it }
            synchronized(this) {
                INSTANCE?.let { return it }
                val raw = context.resources.openRawResource(R.raw.dict).bufferedReader()
                    .use { it.readText() }
                val json = JSONObject(raw)
                val single = HashMap<String, String>()
                val arr = json.getJSONArray("words")
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    single[o.getString("p")] = o.getString("w")
                }
                val phrases = HashMap<String, String>()
                val parr = json.getJSONArray("phrases")
                for (i in 0 until parr.length()) {
                    val o = parr.getJSONObject(i)
                    phrases[o.getString("p")] = o.getString("w")
                }
                return Dictionary(single, phrases).also { INSTANCE = it }
            }
        }
    }

    /** 单音节查询：返回该音节的候选字列表 */
    fun querySingle(syllable: String): List<String> {
        return single[syllable]?.toList()?.map { it.toString() } ?: emptyList()
    }

    /** 词组查询：返回完整拼音连写对应的词组 */
    fun queryPhrase(pinyin: String): String? = phrases[pinyin]

    /** 词组前缀查询：用于自动联想（输入拼音过程中提示整词） */
    fun queryPhrasePrefix(prefix: String): List<Pair<String, String>> {
        if (prefix.length < 4) return emptyList() // 至少两音节才联想
        val result = ArrayList<Pair<String, String>>()
        for ((p, w) in phrases) {
            if (p.startsWith(prefix)) result.add(p to w)
        }
        return result.sortedBy { it.first.length }
    }
}

/** 查询候选结果 */
data class Candidate(
    val word: String,     // 上屏文本
    val pinyin: String,   // 该候选对应的完整拼音（用于显示）
    val length: Int = 1   // 消耗的拼音音节数，用于分音节上屏
)
