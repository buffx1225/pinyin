package com.example.pinyinime

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View

/**
 * 手写画板：采集用户笔画，绘制轨迹。
 *
 * 识别策略说明：
 * 真正的离线手写识别需要训练好的模型（如 CNN）。为保持本工程轻量、可独立编译，
 * 这里实现一个"笔画特征匹配"的演示识别器：把每个字定义为若干笔画的方向序列，
 * 用户写完后计算每条笔画的方向码，与内置模板比对，返回最接近的候选。
 *
 * 内置模板覆盖少量常用字（一二三人山大中小上下）。如需扩展，往 [TEMPLATES] 加即可，
 * 或接入 MLKit / 第三方模型（在 [recognize] 处替换）。
 */
class HandwritingView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs) {

    /** 一条笔画：点的序列 */
    private data class Stroke(val points: MutableList<Pair<Float, Float>> = mutableListOf())

    private val strokes = mutableListOf<Stroke>()
    private var current: Stroke? = null

    private val paint = Paint().apply {
        color = Color.parseColor("#FF1677FF")
        style = Paint.Style.STROKE
        strokeWidth = 8f
        isAntiAlias = true
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    /** 识别结果回调 */
    var onRecognized: ((List<String>) -> Unit)? = null

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        for (s in strokes) {
            if (s.points.size < 2) continue
            val path = Path()
            path.moveTo(s.points[0].first, s.points[0].second)
            for (i in 1 until s.points.size) {
                path.lineTo(s.points[i].first, s.points[i].second)
            }
            canvas.drawPath(path, paint)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val x = event.x
        val y = event.y
        when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                current = Stroke().apply { points.add(x to y) }
                strokes.add(current!!)
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                current?.points?.add(x to y)
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP -> {
                current?.points?.add(x to y)
                current = null
                invalidate()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    /** 清空画板 */
    fun clear() {
        strokes.clear()
        invalidate()
    }

    /** 触发识别，通过回调返回候选字列表 */
    fun recognize() {
        if (strokes.isEmpty()) {
            onRecognized?.invoke(emptyList())
            return
        }
        val candidates = TemplateRecognizer.recognize(strokes.map { it.points })
        onRecognized?.invoke(candidates)
        clear()
    }
}
