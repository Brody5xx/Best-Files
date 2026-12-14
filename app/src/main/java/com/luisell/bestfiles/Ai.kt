package com.luisell.bestfiles

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** La IA gratis (Pollinations), igual que en Best Notes. Solo se manda algo cuando TÚ tocas un botón de IA. */
object Ai {
    private val lock = Object()
    private var last = 0L

    private fun post(body: JSONObject, timeout: Int): String? {
        val c = URL("https://text.pollinations.ai/openai").openConnection() as HttpURLConnection
        try {
            c.requestMethod = "POST"; c.doOutput = true
            c.connectTimeout = 15000; c.readTimeout = timeout
            c.setRequestProperty("Content-Type", "application/json")
            c.outputStream.use { it.write(body.toString().toByteArray()) }
            if (c.responseCode !in 200..299) return null
            val j = JSONObject(c.inputStream.bufferedReader().readText())
            return j.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")?.optString("content")?.trim()?.takeIf { it.isNotEmpty() }
        } finally { c.disconnect() }
    }

    private fun getSimple(system: String, text: String, seed: Int): String? {
        val url = "https://text.pollinations.ai/" + URLEncoder.encode(text, "UTF-8") +
            "?model=openai&private=true&referrer=bestfiles&seed=$seed&system=" + URLEncoder.encode(system, "UTF-8")
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 15000; c.readTimeout = 45000
            if (c.responseCode !in 200..299) return null
            return c.inputStream.bufferedReader().readText().trim().takeIf { it.isNotEmpty() }
        } finally { c.disconnect() }
    }

    /** Conversación completa: lista de (rol, texto) */
    fun chat(system: String, msgs: List<Pair<String, String>>, timeout: Int = 90000): String? = synchronized(lock) {
        val waits = longArrayOf(0, 5000, 10000, 16000)
        for (w in waits) {
            if (w > 0) Thread.sleep(w)
            val since = System.currentTimeMillis() - last
            if (since < 3000) Thread.sleep(3000 - since)
            last = System.currentTimeMillis()
            val seed = (Math.random() * 1_000_000).toInt()
            try {
                val arr = JSONArray().put(JSONObject().put("role", "system").put("content", system))
                msgs.forEach { (r, t) -> arr.put(JSONObject().put("role", r).put("content", t)) }
                val body = JSONObject().put("model", "openai").put("seed", seed).put("private", true).put("referrer", "bestfiles").put("messages", arr)
                post(body, timeout)?.let { return@synchronized it }
                body.put("model", "openai-fast")
                post(body, timeout)?.let { return@synchronized it }
            } catch (_: Exception) {}
            val all = msgs.joinToString("\n\n") { it.second }
            if (all.length < 4000) try { getSimple(system, all, seed)?.let { return@synchronized it } } catch (_: Exception) {}
        }
        null
    }
}
