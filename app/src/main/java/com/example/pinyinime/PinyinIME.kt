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
 * - 手写输入（笔画采集 + 模板识别）
 * - 键盘模式切换：26键 / 九键 / 手写 / 英文
 *
 * 输入状态：
 * - compose：当前正在输入的拼音串（未上屏）
 * - candidates：当前候选列表
 */
class PinyinIME : InputMethodService() {

    private enum class KeyboardMode { QWERTY, T9, HANDWRITING, ENGLISH }
    private enum class Lang { ZH, EN }

    private lateinit var binding: InputBinding
    private lateinit var dict: Dictionary
    private lateinit var engine: PinyinEngine
    private lateinit var t9: T9Decoder

    private var keyboardMode = KeyboardMode.QWERTY
    private var lang = Lang.ZH
    private var fuzzyOn = false

    private var compose = StringBuilder()        // 正在输入的拼音/数字串
    private var candidates = listOf<Candidate>() // 当前候选

    override fun onCreate() {
        super.onCreate()
        dict = Dictionary.load(this)
        engine = PinyinEngine(dict)
        t9 = T9Decoder(engine)
    }

    override fun onCreateInputView(): View {
        binding = InputBinding.inflate(LayoutInflater.from(this))
        binding.btnMode.setOnClickListener { cycleMode() }
        binding.btnFuzzy.setOnClickListener { toggleFuzzy() }
        binding.btnLang.setOnClickListener { toggleLang() }
        binding.btnBackspace.setOnClickListener { onBackspace() }
        applyKeyboard()
        return binding.root
    }

    /** 切换键盘模式：26键 -> 九键 -> 手写 -> 26键 */
    private fun cycleMode() {
        keyboardMode = when (keyboardMode) {
            KeyboardMode.QWERTY -> KeyboardMode.T9
            KeyboardMode.T9 -> KeyboardMode.HANDWRITING
            KeyboardMode.HANDWRITING -> KeyboardMode.QWERTY
            KeyboardMode.ENGLISH -> KeyboardMode.QWERTY
        }
        if (lang == Lang.EN) lang = Lang.ZH
        applyKeyboard()
    }

    private fun toggleLang() {
        lang = if (lang == Lang.ZH) Lang.EN else Lang.ZH
        if (lang == Lang.EN) {
            keyboardMode = KeyboardMode.ENGLISH
        } else {
            keyboardMode = KeyboardMode.QWERTY
        }
        applyKeyboard()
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
                KeyboardMode.HANDWRITING -> R.layout.keyboard_handwriting
                KeyboardMode.ENGLISH -> R.layout.keyboard_qwerty
            },
            container, false
        )
        container.addView(view)
        bindKeys(view)

        binding.btnMode.text = when (keyboardMode) {
            KeyboardMode.QWERTY -> getString(R.string.mode_qwerty)
            KeyboardMode.T9 -> getString(R.string.mode_t9)
            KeyboardMode.HANDWRITING -> getString(R.string.mode_handwriting)
            KeyboardMode.ENGLISH -> getString(R.string.mode_english)
        }
        binding.btnLang.text = if (lang == Lang.EN) getString(R.string.mode_english) else "中文"

        if (keyboardMode == KeyboardMode.HANDWRITING) {
            val hw = view.findViewById<HandwritingView>(R.id.handwritingView)
            hw.onRecognized = { cands ->
                if (cands.isNotEmpty()) {
                    // 把识别候选显示在候选栏供用户选择
                    candidates = cands.map { Candidate(it, "", 1) }
                    showCandidates()
                }
            }
        }
        updateFuzzyBtn()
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
                // 九键数字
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
            tag == "shift" -> { /* 预留：大小写切换，英文模式可扩展 */ }
            tag == "hw_clear" -> {
                val v = binding.keyboardContainer.findViewById<HandwritingView>(R.id.handwritingView)
                v?.clear()
            }
            tag == "hw_recognize" -> {
                val v = binding.keyboardContainer.findViewById<HandwritingView>(R.id.handwritingView)
                v?.recognize()
            }
        }
    }

    private fun onSpace() {
        if (compose.isNotEmpty() && candidates.isNotEmpty()) {
            // 优先上屏首选候选
            pickCandidate(0)
        } else {
            currentInputConnection?.commitText(" ", 1)
        }
    }

    private fun onEnter() {
        if (compose.isNotEmpty()) {
            // 放弃候选，把拼音原文上屏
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
        candidates = if (input.isBlank()) emptyList()
        else when (keyboardMode) {
            KeyboardMode.T9 -> t9.query(input)
            KeyboardMode.ENGLISH -> emptyList()
            else -> engine.query(input)
        }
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
        // 滚回开头
        binding.candidateScroll.post {
            binding.candidateScroll.fullScroll(HorizontalScrollView.FOCUS_LEFT)
        }
    }

    /** 选择一个候选上屏，并从 compose 中消耗对应长度 */
    private fun pickCandidate(index: Int) {
        if (index < 0 || index >= candidates.size) return
        val c = candidates[index]
        currentInputConnection?.commitText(c.word, 1)

        if (keyboardMode == KeyboardMode.T9) {
            // 九键：根据该候选对应拼音的音节数估算消耗的数字位数
            val consumed = estimateT9Consumed(c.pinyin)
            if (consumed > 0 && compose.length >= consumed) {
                compose.delete(0, consumed)
            } else {
                compose.clear()
            }
        } else {
            // 26键：按候选拼音长度消耗
            val consumed = c.pinyin.length
            if (consumed > 0 && compose.length >= consumed) {
                compose.delete(0, consumed)
            } else {
                compose.clear()
            }
        }
        // 若仍有剩余拼音，继续给出候选；否则尝试整词联想后的下一字联想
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
        // 进入密码/数字字段时，重置输入态
        val variation = info.inputType and InputType.TYPE_MASK_VARIATION
        if (variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
            variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
        ) {
            compose.clear()
            candidates = emptyList()
        }
    }
}
