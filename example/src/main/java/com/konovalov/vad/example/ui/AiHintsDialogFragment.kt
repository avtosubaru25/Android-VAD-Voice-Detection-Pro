package com.konovalov.vad.example.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.ScrollView
import android.widget.TextView
import androidx.fragment.app.DialogFragment
import com.google.android.material.floatingactionbutton.FloatingActionButton

/**
 * Полноэкранный оверлей для AI подсказок во время записи.
 * Отображается в полноэкранном режиме с только круглой кнопкой записи.
 * Показывает AI-подсказки и транскрипцию после окончания записи.
 */
class AiHintsDialogFragment : DialogFragment() {

    interface Callback {
        fun onStopRequested()
        fun onHintUpdated(text: String)
    }

    private var callback: Callback? = null
    private lateinit var hintsText: TextView
    private lateinit var scrollView: ScrollView
    private lateinit var stopButton: FloatingActionButton
    private val hintsBuilder = StringBuilder()

    fun setCallback(cb: Callback) { this.callback = cb }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Полноэкранный стиль диалога
        setStyle(STYLE_NORMAL, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        val view = inflater.inflate(
            com.konovalov.vad.example.R.layout.dialog_ai_hints, container, false
        )

        hintsText = view.findViewById(com.konovalov.vad.example.R.id.hintsText)
        scrollView = view.findViewById(com.konovalov.vad.example.R.id.scrollView)
        stopButton = view.findViewById(com.konovalov.vad.example.R.id.stopButton)

        stopButton.setOnClickListener {
            // Если уже есть результат транскрипции, просто закрываем диалог
            if (hintsBuilder.toString().contains("✅ ТРАНСКРИПЦИЯ:")) {
                dismissAllowingStateLoss()
            } else {
                // Иначе останавливаем запись
                callback?.onStopRequested()
            }
        }

        // Начальное сообщение
        hintsText.text = "Записываю... AI подсказки появятся после завершения."

        return view
    }

    override fun onStart() {
        super.onStart()
        // Делаем диалог полноэкранным
        dialog?.window?.apply {
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            // Устанавливаем флаг для полноэкранного режима
            addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
            // Скрываем системные UI элементы
            decorView.systemUiVisibility = (
                View.SYSTEM_UI_FLAG_FULLSCREEN
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            )
        }
    }

    /**
     * Обновляет текст подсказок на экране
     */
    fun updateHints(hints: String) {
        if (isAdded && ::hintsText.isInitialized) {
            hintsText.text = hints
            scrollView.post { scrollView.fullScroll(View.FOCUS_DOWN) }
            callback?.onHintUpdated(hints)
        }
    }

    /**
     * Добавляет новую подсказку к существующему тексту
     */
    fun appendHint(hint: String) {
        hintsBuilder.append(hint).append("\n\n")
        updateHints(hintsBuilder.toString())
    }

    /**
     * Получить текущие подсказки
     */
    fun getHints(): String = hintsBuilder.toString()

    override fun onDestroyView() {
        super.onDestroyView()
        hintsBuilder.clear()
    }
}
