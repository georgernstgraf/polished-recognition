package com.georgernstgraf.polishedrecognition.pipeline

import android.content.Context
import androidx.core.content.edit
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken

class PromptStore(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val gson = Gson()
    private val defaults: Map<String, String> = loadDefaults(context)

    fun get(key: String): String {
        if (key == KEY_USER) return defaults[KEY_USER] ?: throw IllegalArgumentException("Missing prompt key: $key")
        val stored = prefs.getString(key, null)
        return stored ?: defaults[key] ?: throw IllegalArgumentException("Missing prompt key: $key")
    }

    fun set(key: String, value: String) {
        prefs.edit { putString(key, value) }
    }

    fun restoreDefault(key: String) {
        prefs.edit { remove(key) }
    }

    fun restoreAllDefaults() {
        prefs.edit { clear() }
    }

    val systemPrompt: String get() = get(KEY_SYSTEM)
    val userPromptTemplate: String get() = get(KEY_USER)
    val targetLanguageClauseTemplate: String get() = get(KEY_TRANSLATE)

    /**
     * #271/#305: the headline prompt — the instruction behind the share title
     * (`Intent.EXTRA_SUBJECT`) and the Workbench's overview line. Editable
     * like the other two; since #305 it travels inside the combined ✦ request
     * (`TranscriptionPipeline.polishWithSummary`) and serves the separate
     * fallback request, and an empty value is the off switch (no summary is
     * requested or stored).
     */
    val summaryPrompt: String get() = get(KEY_SUMMARY)

    companion object {
        const val KEY_SYSTEM = "system"
        const val KEY_USER = "user"
        const val KEY_TRANSLATE = "translate"

        /** #271: the summary/headline prompt — travels with config export. */
        const val KEY_SUMMARY = "summary"

        /**
         * #223: the prompt overrides file — public so
         * `ConfigTransfer` exports and replaces it.
         */
        const val PREFS_NAME = "polished_recognition_prompts"
        private const val DEFAULTS_ASSET = "prompts.json"
    }

    private fun loadDefaults(context: Context): Map<String, String> {
        val json = context.assets.open("prompts.json").bufferedReader().use { it.readText() }
        val type = object : TypeToken<Map<String, String>>() {}.type
        return gson.fromJson(json, type)
            ?: error("prompts.json parsed to null")
    }
}
