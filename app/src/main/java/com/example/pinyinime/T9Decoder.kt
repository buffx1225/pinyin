package com.example.pinyinime

/**
 * 九键 T9 解码器：把数字串翻译成可能的拼音音节组合。
 *
 * 按键映射：
 *   2:abc  3:def  4:ghi  5:jkl  6:mno  7:pqrs  8:tuv  9:wxyz
 *
 * 思路：在合法拼音音节集合上做 Trie 式回溯，把数字串切成音节组合，
 * 然后交给 [PinyinEngine] 查候选（复用模糊音与词组逻辑）。
 */
class T9Decoder(private val engine: PinyinEngine) {

    private val digitToLetters: Map<Char, String> = mapOf(
        '2' to "abc", '3' to "def", '4' to "ghi", '5' to "jkl",
        '6' to "mno", '7' to "pqrs", '8' to "tuv", '9' to "wxyz"
    )

    /** 合法拼音音节（与 PinyinEngine 保持一致） */
    private val syllables: Set<String> = buildSet {
        addAll(listOf(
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
        ))
    }

    /** 音节 -> 对应数字串（预计算，用于快速匹配） */
    private val syllableToDigits: Map<String, String> = syllables.associateWith { syl ->
        syl.map { ch -> letterToDigit(ch) }.joinToString("")
    }

    /** 按数字串前缀索引的音节列表，加速回溯 */
    private val digitTrie: Map<String, List<String>> = run {
        val m = HashMap<String, ArrayList<String>>()
        for ((syl, digits) in syllableToDigits) {
            for (i in 1..digits.length) {
                val prefix = digits.substring(0, i)
                m.getOrPut(prefix) { ArrayList() }.add(syl)
            }
        }
        m
    }

    private fun letterToDigit(c: Char): Char {
        for ((d, letters) in digitToLetters) {
            if (c in letters) return d
        }
        return '?'
    }

    /**
     * 把数字串切分为多种音节组合，返回所有可能（去重，限制数量）。
     */
    fun segment(digits: String): List<List<String>> {
        if (digits.isBlank()) return emptyList()
        val results = ArrayList<List<String>>()
        val current = ArrayList<String>()
        backtrack(digits, 0, current, results)
        return results
    }

    private fun backtrack(
        digits: String, start: Int,
        current: ArrayList<String>, results: ArrayList<List<String>>
    ) {
        if (results.size >= 8) return
        if (start == digits.length) {
            results.add(ArrayList(current))
            return
        }
        // 从长到短尝试音节（最大匹配优先）
        val maxLen = minOf(6, digits.length - start)
        for (len in maxLen downTo 1) {
            val prefix = digits.substring(start, start + len)
            val syls = digitTrie[prefix]
            if (syls != null) {
                // 取该数字前缀对应的"恰好等长"的音节
                val exact = syls.filter { syllableToDigits[it] == prefix }
                for (syl in exact) {
                    current.add(syl)
                    backtrack(digits, start + len, current, results)
                    current.removeAt(current.size - 1)
                }
            }
        }
    }

    /**
     * 主查询：数字串 -> 候选。
     * 把每种音节组合的连写交给 [PinyinEngine] 查询，合并去重。
     */
    fun query(digits: String): List<Candidate> {
        if (digits.isBlank()) return emptyList()
        val segs = segment(digits)
        val merged = ArrayList<Candidate>()
        val seen = HashSet<String>()
        for (seg in segs) {
            val pinyinStr = seg.joinToString("")
            for (c in engine.query(pinyinStr)) {
                if (seen.add(c.word)) merged.add(c)
            }
        }
        return merged
    }
}
