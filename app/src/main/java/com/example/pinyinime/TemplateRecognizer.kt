package com.example.pinyinime

/**
 * 手写模板识别器（演示实现）。
 *
 * 原理：
 * 1. 把每条笔画重采样为固定段数，计算每段方向角并量化为 8 方向码。
 * 2. 每个字模板 = 若干笔画的 8 方向码序列。
 * 3. 用户笔画与模板做"笔画数 + 方向码编辑距离"加权比对，取最接近的若干候选。
 *
 * 这只是轻量演示，覆盖少量常用字。要达到可用准确率，请替换为训练好的模型
 * （如 TensorFlow Lite / ML Kit）。模板在 [TEMPLATES] 中维护。
 */
object TemplateRecognizer {

    /** 8 方向码：0右 1右下 2下 3左下 4左 5左上 6上 7右上 */
    private fun dirCode(dx: Float, dy: Float): Int {
        val ang = Math.toDegrees(Math.atan2(dy.toDouble(), dx.toDouble()))
        val normalized = ((ang + 360.0) % 360.0)
        return ((normalized + 22.5) / 45.0).toInt() % 8
    }

    /**
     * 把一条笔画的点序列重采样为 n 段，返回 n 个方向码。
     */
    private fun resampleDirs(points: List<Pair<Float, Float>>, n: Int): IntArray {
        if (points.size < 2) return IntArray(0)
        // 计算总长度
        var total = 0f
        for (i in 1 until points.size) {
            total += dist(points[i - 1], points[i])
        }
        if (total <= 0f) return IntArray(0)
        val step = total / n
        val dirs = IntArray(n)
        var idx = 0
        var accum = 0f
        var prev = points[0]
        var i = 1
        while (idx < n && i < points.size) {
            val cur = points[i]
            val segLen = dist(prev, cur)
            if (accum + segLen >= step) {
                val need = step - accum
                val ratio = need / segLen
                val nx = prev.first + (cur.first - prev.first) * ratio
                val ny = prev.second + (cur.second - prev.second) * ratio
                dirs[idx] = dirCode(nx - prev.first, ny - prev.second)
                idx++
                prev = nx to ny
                accum = 0f
            } else {
                accum += segLen
                prev = cur
                i++
            }
        }
        while (idx < n) {
            val last = points.last()
            val prevLast = if (points.size >= 2) points[points.size - 2] else last
            dirs[idx] = dirCode(last.first - prevLast.first, last.second - prevLast.second)
            idx++
        }
        return dirs
    }

    private fun dist(a: Pair<Float, Float>, b: Pair<Float, Float>): Float {
        val dx = a.first - b.first
        val dy = a.second - b.second
        return Math.sqrt((dx * dx + dy * dy).toDouble()).toFloat()
    }

    /** 方向码序列的简单编辑距离 */
    private fun editDistance(a: IntArray, b: IntArray): Int {
        val dp = Array(a.size + 1) { IntArray(b.size + 1) }
        for (i in 0..a.size) dp[i][0] = i
        for (j in 0..b.size) dp[0][j] = j
        for (i in 1..a.size) for (j in 1..b.size) {
            val cost = if (a[i - 1] == b[j - 1]) 0 else 1
            dp[i][j] = minOf(dp[i - 1][j] + 1, dp[i][j - 1] + 1, dp[i - 1][j - 1] + cost)
        }
        return dp[a.size][b.size]
    }

    /**
     * 字模板：字 -> 笔画方向码序列列表（每笔画 6 段方向码）。
     * 方向码：0右 1右下 2下 3左下 4左 5左上 6上 7右上
     * 坐标系：x向右增，y向下增（屏幕坐标）。
     */
    private val TEMPLATES: List<Pair<String, List<IntArray>>> = listOf(
        "一" to listOf(intArrayOf(0, 0, 0, 0, 0, 0)),
        "二" to listOf(
            intArrayOf(0, 0, 0, 0, 0, 0),
            intArrayOf(0, 0, 0, 0, 0, 0)
        ),
        "三" to listOf(
            intArrayOf(0, 0, 0, 0, 0, 0),
            intArrayOf(0, 0, 0, 0, 0, 0),
            intArrayOf(0, 0, 0, 0, 0, 0)
        ),
        "十" to listOf(
            intArrayOf(0, 0, 0, 0, 0, 0),
            intArrayOf(2, 2, 2, 2, 2, 2)
        ),
        "人" to listOf(
            intArrayOf(3, 3, 3, 3, 3, 3),
            intArrayOf(1, 1, 1, 1, 1, 1)
        ),
        "大" to listOf(
            intArrayOf(0, 0, 0, 0, 0, 0),
            intArrayOf(2, 2, 2, 2, 2, 2),
            intArrayOf(1, 1, 1, 1, 1, 1)
        ),
        "小" to listOf(
            intArrayOf(2, 2, 2, 2, 2, 2),
            intArrayOf(3, 3, 3, 3, 3, 3),
            intArrayOf(1, 1, 1, 1, 1, 1)
        ),
        "山" to listOf(
            intArrayOf(2, 2, 2, 2, 2, 2),
            intArrayOf(6, 6, 2, 2, 2, 2),
            intArrayOf(6, 6, 2, 2, 2, 2)
        ),
        "上" to listOf(
            intArrayOf(2, 2, 2, 2, 2, 2),
            intArrayOf(0, 0, 0, 0, 0, 0),
            intArrayOf(0, 0, 0, 0, 0, 0)
        ),
        "下" to listOf(
            intArrayOf(0, 0, 0, 0, 0, 0),
            intArrayOf(2, 2, 2, 2, 2, 2),
            intArrayOf(0, 0, 0, 0, 0, 0)
        )
    )

    /**
     * 识别：返回按相似度排序的候选字列表。
     * 笔画数不符的模板会被惩罚。
     */
    fun recognize(strokes: List<List<Pair<Float, Float>>>): List<String> {
        val n = 6
        val userDirs = strokes.map { resampleDirs(it, n) }
        val scored = ArrayList<Pair<String, Int>>()
        for ((word, template) in TEMPLATES) {
            // 笔画数差异惩罚
            val strokePenalty = kotlin.math.abs(userDirs.size - template.size) * n
            var total = strokePenalty
            val minStrokes = minOf(userDirs.size, template.size)
            for (i in 0 until minStrokes) {
                total += editDistance(userDirs[i], template[i])
            }
            scored.add(word to total)
        }
        scored.sortBy { it.second }
        return scored.take(5).map { it.first }
    }
}
