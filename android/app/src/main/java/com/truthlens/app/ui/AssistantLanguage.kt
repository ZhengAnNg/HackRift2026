package com.truthlens.app.ui

import android.content.Context
import java.util.Locale

internal enum class AssistantLanguage(val apiCode: String, val speechTag: String) {
    ENGLISH("en", "en-SG"),
    MANDARIN("zh", "zh-CN");

    val voiceLocale: Locale
        get() = if (this == MANDARIN) Locale.SIMPLIFIED_CHINESE else Locale.ENGLISH

    fun text(english: String, mandarin: String): String =
        if (this == MANDARIN) mandarin else english

    companion object {
        fun preferences(context: Context) = context.getSharedPreferences("assistant", Context.MODE_PRIVATE)

        fun fromCode(code: String?): AssistantLanguage =
            if (code == "zh") MANDARIN else ENGLISH
    }
}
