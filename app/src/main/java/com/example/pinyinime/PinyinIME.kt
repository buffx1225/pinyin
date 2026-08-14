package com.example.pinyinime

import android.inputmethodservice.InputMethodService
import android.text.InputType
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import com.example.pinyinime.databinding.InputBinding

/**
 * 输入法主服务。
 *
 * 功能：
 * - 中文拼音输入（26 键 / 九键）+ 候选联想 + 模糊音
 * - 英文直接上屏模式
 *
 * 布局（从顶到底）：
 * - 顶部状态栏：模糊音开关 + 删除
 * - 拼音显示行：大号显示正在输入的拼音
 * - 候选词行：横滑选择
 * - 键盘：26键 或 九键
 * - 键盘底部行：符 | 标点 | 空格 | 中英切换 | 换行
 */
class PinyinIME : InputMethodService() {

    private enum class KeyboardMode { QWERTY, T9 }
    private enum class Lang { ZH, EN }

    private lateinit var binding: InputBinding
    private lateinit var dict: Dictionary
    private lateinit var engine: PinyinEngine
    private lateinit var t9: T9Decoder

    private var keyboardMode = KeyboardMode.QWERTY
    private var lang = Lang.ZH
    private var fuzzyOn = false

    private var compose = StringBuilder()
    private var candidates = listOf<Candidate>()

    override fun onCreate() {
        super.onCreate()
        dict = Dictionary.load(this)
        engine = PinyinEngine(dict)
        t9 = T9Decoder(engine)
    }

    override fun onCreateInputView(): View {
        binding = InputBinding.inflate(LayoutInflater.from(this))
        binding.btnFuzzy.setOnClickListener { toggleFuzzy() }
        binding.btnBackspace.setOnClickListener { onBackspace() }
        applyKeyboard()
        updateFuzzyBtn()
        return binding.root
    }

    private fun toggleFuzzy() {
        fuzzyOn = !fuzzyOn
        engine.fuzzy = if (fuzzyOn) PinyinEngine.FuzzyRule.values().toSet() else emptySet()
        refreshCandidates()
        updateFuzzyBtn()
    }

    private fun updateFuzzyBtn() {
        binding.btnFuzzy.text = if (fuzzyOn) "模糊音✓" else getString(R.string.settings_fuzzy)
    }

    /** 根据当前模式加载对应键盘布局并绑定按键监听 */
    private fun applyKeyboard() {
        val container = binding.keyboardContainer
        container.removeAllViews()
        val view = LayoutInflater.from(this).inflate(
            when (keyboardMode) {
                KeyboardMode.QWERTY -> R.layout.keyboard_qwerty
                KeyboardMode.T9 -> R.layout.keyboard_t9
            },
            container, false
        )
        container.addView(view)
        bindKeys(view)
        updateBottomRowTexts(view)
    }

    /** 更新底部模式切换按钮的文字 */
    private fun updateBottomRowTexts(view: View) {
        val modeBtn = view.findViewById<TextView>(R.id.modeSwitch)
        modeBtn?.text = when (keyboardMode) {
            KeyboardMode.QWERTY -> "九键"
            KeyboardMode.T9 -> "26键"
        }
        val langBtn = view.findViewById<TextView>(R.id.langSwitch)
        langBtn?.text = when (lang) {
            Lang.ZH -> "中英"
            Lang.EN -> "中"
        }
    }

    /** 递归绑定键盘内所有带 tag 的按键 */
    private fun bindKeys(root: View) {
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) bindKeys(root.getChildAt(i))
        }
        val tag = root.tag ?: return
        if (tag !is String) return
        root.setOnClickListener { onKey(tag) }
    }

    private fun onKey(tag: String) {
        when {
            tag.length == 1 && tag[0].isLetter() -> {
                if (lang == Lang.EN) {
                    currentInputConnection?.commitText(tag, 1)
                } else {
                    compose.append(tag)
                    refreshCandidates()
                }
            }
            tag.length == 1 && tag[0].isDigit() -> {
                if (lang == Lang.EN) {
                    currentInputConnection?.commitText(tag, 1)
                } else {
                    compose.append(tag)
                    refreshCandidates()
                }
            }
            tag == "space" -> onSpace()
            tag == "enter" -> onEnter()
            tag == "delete" -> onBackspace()
            tag == "comma" -> commitPunct("，")
            tag == "period" -> commitPunct("。")
            tag == "symbol" -> commitPunct("、")
            tag == "modeSwitch" -> switchMode()
            tag == "langSwitch" -> switchLang()
        }
    }

    private fun switchMode() {
        keyboardMode = when (keyboardMode) {
            KeyboardMode.QWERTY -> KeyboardMode.T9
            KeyboardMode.T9 -> KeyboardMode.QWERTY
        }
        applyKeyboard()
    }

    private fun switchLang() {
        lang = if (lang == Lang.ZH) Lang.EN else Lang.ZH
        if (lang == Lang.EN) {
            // 英文模式：清空 compose 和候选，直接上屏字母
            compose.clear()
            candidates = emptyList()
            binding.composeView.text = ""
            showCandidates()
        } else {
            refreshCandidates()
        }
        // 更新底部按钮文字
        val view = binding.keyboardContainer.getChildAt(0)
        updateBottomRowTexts(view)
    }

    private fun onSpace() {
        if (compose.isNotEmpty() && candidates.isNotEmpty()) {
            pickCandidate(0)
        } else {
            currentInputConnection?.commitText(" ", 1)
        }
    }

    private fun onEnter() {
        if (compose.isNotEmpty()) {
            currentInputConnection?.commitText(compose.toString(), 1)
            compose.clear()
            refreshCandidates()
        } else {
            currentInputConnection?.performEditorAction(EditorInfo.IME_ACTION_UNSPECIFIED)
        }
    }

    private fun onBackspace() {
        if (compose.isNotEmpty()) {
            compose.deleteAt(compose.length - 1)
            refreshCandidates()
        } else {
            currentInputConnection?.deleteSurroundingText(1, 0)
        }
    }

    private fun commitPunct(p: String) {
        if (compose.isNotEmpty() && candidates.isNotEmpty()) {
            pickCandidate(0)
        }
        currentInputConnection?.commitText(p, 1)
    }

    /** 重新计算候选并刷新候选栏 */
    private fun refreshCandidates() {
        val input = compose.toString()
        candidates = if (input.isBlank() || lang == Lang.EN) emptyList()
        else when (keyboardMode) {
            KeyboardMode.T9 -> t9.query(input)
            else -> engine.query(input)
        }
        // 显示拼音：如果是九键，把数字映射回拼音显示
        binding.composeView.text = input
        showCandidates()
    }

    private fun showCandidates() {
        val container = binding.candidateContainer
        container.removeAllViews()
        for (c in candidates) {
            val tv = TextView(this).apply {
                text = c.word
                setPadding(28, 0, 28, 0)
                setTextColor(resources.getColor(R.color.candidate_text, null))
                textSize = 17f
                gravity = android.view.Gravity.CENTER
                setOnClickListener { pickCandidate(candidates.indexOf(c)) }
            }
            container.addView(tv)
        }
        binding.candidateScroll.post {
            binding.candidateScroll.fullScroll(HorizontalScrollView.FOCUS_LEFT)
        }
    }

    /** 选择一个候选上屏 */
    private fun pickCandidate(index: Int) {
        if (index < 0 || index >= candidates.size) return
        val c = candidates[index]
        currentInputConnection?.commitText(c.word, 1)

        val consumed = when (keyboardMode) {
            KeyboardMode.T9 -> estimateT9Consumed(c.pinyin)
            KeyboardMode.QWERTY -> c.pinyin.length
        }
        if (consumed > 0 && compose.length >= consumed) {
            compose.delete(0, consumed)
        } else {
            compose.clear()
        }

        if (compose.isNotEmpty()) {
            refreshCandidates()
        } else {
            candidates = emptyList()
            binding.composeView.text = ""
            showCandidates()
        }
    }

    /** 粗略估算拼音串对应的九键数字位数 */
    private fun estimateT9Consumed(pinyin: String): Int {
        if (pinyin.isEmpty()) return 0
        val map = mapOf(
            'a' to '2', 'b' to '2', 'c' to '2',
            'd' to '3', 'e' to '3', 'f' to '3',
            'g' to '4', 'h' to '4', 'i' to '4',
            'j' to '5', 'k' to '5', 'l' to '5',
            'm' to '6', 'n' to '6', 'o' to '6',
            'p' to '7', 'q' to '7', 'r' to '7', 's' to '7',
            't' to '8', 'u' to '8', 'v' to '8',
            'w' to '9', 'x' to '9', 'y' to '9', 'z' to '9'
        )
        var n = 0
        for (ch in pinyin) if (map[ch] != null) n++
        return n
    }

    override fun onStartInput(info: EditorInfo, restarting: Boolean) {
        super.onStartInput(info, restarting)
        val variation = info.inputType and InputType.TYPE_MASK_VARIATION
        if (variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
            variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
        ) {
            compose.clear()
            candidates = emptyList()
        }
    }
}
