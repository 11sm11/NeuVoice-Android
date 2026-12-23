package com.neuvoice.tts

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.speech.tts.TextToSpeech
import com.neuvoice.tts.core.LanguageMap

class GetSampleText : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val lang = intent?.getStringExtra("language")
        val country = intent?.getStringExtra("country")
        val variant = intent?.getStringExtra("variant")
        val resolved = LanguageMap.resolveNeuTtsLanguage(lang, country, variant) ?: "en"
        val sample = LanguageMap.sampleText(resolved)
        val resultIntent = Intent().apply {
            putExtra(TextToSpeech.Engine.EXTRA_SAMPLE_TEXT, sample)
        }
        setResult(TextToSpeech.LANG_AVAILABLE, resultIntent)
        finish()
    }
}
