package com.muizweb.akukatsini

import android.content.Context
import android.content.SharedPreferences
import java.io.File

object Prefs {
    private fun p(c: Context): SharedPreferences =
        c.getSharedPreferences("aku_kat_sini", Context.MODE_PRIVATE)

    fun keywordRaw(c: Context): String = p(c).getString("kw", "phone") ?: "phone"
    fun setKeyword(c: Context, v: String) = p(c).edit().putString("kw", v).apply()

    /** Senarai keyword, contoh "phone, hello phone" -> [phone, hello phone] */
    fun keywords(c: Context): List<String> {
        val list = keywordRaw(c).split(",")
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }
        return if (list.isEmpty()) listOf("phone") else list
    }

    fun twice(c: Context): Boolean = p(c).getBoolean("twice", true)
    fun setTwice(c: Context, v: Boolean) = p(c).edit().putBoolean("twice", v).apply()

    fun enabled(c: Context): Boolean = p(c).getBoolean("on", false)
    fun setEnabled(c: Context, v: Boolean) = p(c).edit().putBoolean("on", v).apply()

    fun smsOn(c: Context): Boolean = p(c).getBoolean("sms_on", false)
    fun setSmsOn(c: Context, v: Boolean) = p(c).edit().putBoolean("sms_on", v).apply()

    fun smsCode(c: Context): String = p(c).getString("sms_code", "CARIPHONE") ?: "CARIPHONE"
    fun setSmsCode(c: Context, v: String) = p(c).edit().putString("sms_code", v).apply()

    fun voiceFile(c: Context): File = File(c.filesDir, "suara.m4a")
}
