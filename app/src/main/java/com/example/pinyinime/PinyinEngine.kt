package com.example.pinyinime

/**
 * 拼音引擎：负责把用户输入的拼音串切分成音节，并查询候选。
 * 支持：
 * 1. 模糊音（可在设置开关）：z/zh, c/ch, s/sh, n/l, an/ang, en/eng, in/ing
 * 2. 音节最大匹配 + 剩余回溯
 * 3. 自动联想：优先整词，再单字逐音节
 */
class PinyinEngine(private val dict: Dictionary) {

    /** 模糊音开关集合 */
    var fuzzy: Set<FuzzyRule> = emptySet()

    enum class FuzzyRule(val from: String, val to: String) {
        Z_ZH("z", "zh"),
        C_CH("c", "ch"),
        S_SH("s", "sh"),
        N_L("n", "l"),
        AN_ANG("an", "ang"),
        EN_ENG("en", "eng"),
        IN_ING("in", "ing")
    }

    /** 合法拼音音节表（覆盖词库中出现的全部音节） */
    private val syllables: Set<String> = setOf(
        "a","ai","an","ang","ao","ba","bai","ban","bang","bao","bei","ben","beng",
        "bi","bian","biao","bie","bin","bing","bo","bu","ca","cai","can","cang",
        "cao","ce","ceng","cha","chai","chan","chang","chao","che","chen","cheng",
        "chi","chong","chou","chu","chuai","chuan","chuang","chui","chun","chuo",
        "ci","cong","cou","cu","cuan","cui","cun","cuo","da","dai","dan","dang",
        "dao","de","dei","deng","di","dian","diao","die","ding","diu","dong","dou",
        "du","duan","dui","dun","duo","e","en","er","fa","fan","fang","fei","fen",
        "feng","fo","fou","fu","ga","gai","gan","gang","gao","ge","gei","gen","geng",
        "gong","gou","gu","gua","guai","guan","guang","gui","gun","guo","ha","hai",
        "han","hang","hao","he","hei","hen","heng","hong","hou","hu","hua","huai",
        "huan","huang","hui","hun","huo","ji","jia","jian","jiang","jiao","jie",
        "jin","jing","jiong","jiu","ju","juan","jue","jun","ka","kai","kan","kang",
        "kao","ke","ken","keng","kong","kou","ku","kua","kuai","kuan","kuang","kui",
        "kun","kuo","la","lai","lan","lang","lao","le","lei","leng","li","lia",
        "lian","liang","liao","lie","lin","ling","liu","long","lou","lu","lv",
        "luan","lue","lun","luo","ma","mai","man","mang","mao","me","mei","men",
        "meng","mi","mian","miao","mie","min","ming","miu","mo","mou","mu","na",
        "nai","nan","nang","nao","ne","nei","nen","neng","ni","nian","niang","niao",
        "nie","nin","ning","niu","nong","nu","nv","nuan","nue","nuo","o","ou","pa",
        "pai","pan","pang","pao","pei","pen","peng","pi","pian","piao","pie","pin",
        "ping","po","pou","pu","qi","qia","qian","qiang","qiao","qie","qin","qing",
        "qiong","qiu","qu","quan","que","qun","ran","rang","rao","re","ren","reng",
        "ri","rong","rou","ru","ruan","rui","run","ruo","sa","sai","san","sang",
        "sao","se","sen","seng","sha","shai","shan","shang","shao","she","shei",
        "shen","sheng","shi","shou","shu","shua","shuai","shuan","shuang","shui",
        "shun","shuo","si","song","sou","su","suan","sui","sun","suo","ta","tai",
        "tan","tang","tao","te","teng","ti","tian","tiao","tie","ting","tong","tou",
        "tu","tuan","tui","tun","tuo","wa","wai","wan","wang","wei","wen","weng",
        "wo","wu","xi","xia","xian","xiang","xiao","xie","xin","xing","xiong","xiu",
        "xu","xuan","xue","xun","ya","yan","yang","yao","ye","yi","yin","ying","yo",
        "yong","you","yu","yuan","yue","yun","za","zai","zan","zang","zao","ze",
        "zei","zen","zeng","zha","zhai","zhan","zhang","zhao","zhe","zhen","zheng",
        "zhi","zhong","zhou","zhu","zhua","zhuai","zhuan","zhuang","zhui","zhun",
        "zhuo","zi","zong","zou","zu","zuan","zui","zun","zuo"
    )

    /**
     * 对一个音节应用模糊音，返回所有等价音节（含自身）。
     */
    private fun expand(syl: String): Set<String> {
        val result = mutableSetOf(syl)
        for (rule in fuzzy) {
            if (syl == rule.from) result.add(rule.to)
            if (syl == rule.to) result.add(rule.from)
            // 处理含该后缀的音节，如 ban -> bang
            if (syl.endsWith(rule.from) && syl != rule.from) {
                val alt = syl.substring(0, syl.length - rule.from.length) + rule.to
                if (syllables.contains(alt)) result.add(alt)
            }
            if (syl.endsWith(rule.to) && syl != rule.to) {
                val alt = syl.substring(0, syl.length - rule.to.length) + rule.from
                if (syllables.contains(alt)) result.add(alt)
            }
        }
        return result
    }

    /**
     * 将拼音串切分为多种音节方案（最大匹配优先，回溯得备选）。
     * 返回每种方案为一个音节列表。
     */
    private fun segment(input: String): List<List<String>> {
        val results = ArrayList<List<String>>()
        val current = ArrayList<String>()
        backtrack(input, 0, current, results)
        if (results.isEmpty()) {
            // 无法切分，整串当一个伪音节
            results.add(listOf(input))
        }
        return results
    }

    private fun backtrack(
        s: String, start: Int, current: ArrayList<String>, results: ArrayList<List<String>>
    ) {
        if (results.size >= 6) return // 限制备选方案数量
        if (start == s.length) {
            results.add(ArrayList(current))
            return
        }
        // 从长到短尝试，最大匹配优先
        val maxLen = minOf(6, s.length - start)
        for (len in maxLen downTo 1) {
            val syl = s.substring(start, start + len)
            if (syllables.contains(syl)) {
                current.add(syl)
                backtrack(s, start + len, current, results)
                current.removeAt(current.size - 1)
            }
        }
    }

    /**
     * 主查询：给定拼音串，返回候选列表（候选已去重，按优先级排序）。
     * 优先级：词组 > 多音节逐字 > 单音节
     */
    fun query(input: String): List<Candidate> {
        if (input.isBlank()) return emptyList()
        val candidates = ArrayList<Candidate>()
        val seen = HashSet<String>()

        // 1) 词组整词匹配（含模糊音展开后的音节连写）
        val segmentations = segment(input)
        for (seg in segmentations) {
            // 尝试整串作为词组拼音连写
            val joined = seg.joinToString("")
            dict.queryPhrase(joined)?.let { addUnique(candidates, seen, it, joined, seg.size) }
            // 模糊音展开后再次匹配词组
            for (exp in expandJoined(seg)) {
                dict.queryPhrase(exp)?.let { addUnique(candidates, seen, it, exp, seg.size) }
            }
        }

        // 2) 联想：词组前缀匹配（输入未完成时提示整词）
        for (exp in expandJoined(segmentations.first())) {
            for ((p, w) in dict.queryPhrasePrefix(exp)) {
                addUnique(candidates, seen, w, p, p.length)
            }
        }

        // 3) 逐音节单字匹配（取每种切分的第一音节候选）
        for (seg in segmentations) {
            if (seg.isEmpty()) continue
            val first = seg[0]
            for (syl in expand(first)) {
                for (ch in dict.querySingle(syl)) {
                    addUnique(candidates, seen, ch, first, 1)
                }
            }
        }

        return candidates
    }

    private fun expandJoined(seg: List<String>): Set<String> {
        // 对每个音节做模糊展开后笛卡尔积连写（限制规模）
        var set = setOf("")
        for (syl in seg) {
            val exp = expand(syl)
            val next = HashSet<String>()
            for (prefix in set) {
                for (e in exp) {
                    next.add(prefix + e)
                    if (next.size > 32) break
                }
                if (next.size > 32) break
            }
            set = next
        }
        return set
    }

    private fun addUnique(
        list: ArrayList<Candidate>, seen: HashSet<String>,
        word: String, pinyin: String, length: Int
    ) {
        if (seen.add(word)) {
            list.add(Candidate(word, pinyin, length))
        }
    }
}
