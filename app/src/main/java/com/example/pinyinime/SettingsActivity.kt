package com.example.pinyinime

import android.os.Bundle
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

/**
 * 应用入口 Activity。
 * 作用：在桌面提供一个图标，点开后提示用户去系统设置启用本输入法。
 * 实际输入功能由 [PinyinIME] 服务承担。
 */
class SettingsActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 64, 48, 64)
        }
        val title = TextView(this).apply {
            text = getString(R.string.app_name)
            textSize = 22f
            setPadding(0, 0, 0, 24)
        }
        val tip = TextView(this).apply {
            text = "使用步骤：\n\n" +
                "1. 打开系统「设置 → 语言和输入法 → 当前输入法」\n" +
                "2. 开启「简易拼音输入法」\n" +
                "3. 在任意输入框中切换到本输入法\n\n" +
                "支持功能：\n" +
                "• 26 键 / 九键拼音输入\n" +
                "• 模糊音（点顶部「模糊音」开关）\n" +
                "• 自动联想候选词\n" +
                "• 手写输入（点顶部模式按钮切换）\n" +
                "• 中英文切换"
            textSize = 16f
            setLineSpacing(6f, 1f)
        }
        layout.addView(title)
        layout.addView(tip)
        setContentView(layout)
    }
}
