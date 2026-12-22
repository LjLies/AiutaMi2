// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.aiutami.er

import io.github.ljlies.aiutami.BuildConfig
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

data class Request(val url: String, val body: String? = null, val headers: Map<String, String> = emptyMap())

class HttpError(val code: Int) : IOException("HTTP $code")

/** Sends a request (POST if it has a body) and returns the text of the answer. */
fun interface Http {
    @Throws(IOException::class)
    fun send(request: Request): String

    fun get(url: String) = send(Request(url))
}

object WebHttp : Http {
    /** What the app uses; tests put something else here. */
    @Volatile var current: Http = this

    override fun send(request: Request): String = try {
        once(request)
    } catch (e: HttpError) {
        // Their servers now and then fail once and then answer
        if (e.code >= 500) once(request) else throw e
    }

    private fun once(request: Request): String {
        val c = URL(request.url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 10_000
            c.readTimeout = 20_000
            c.setRequestProperty("User-Agent", "AiutaMi/${BuildConfig.VERSION_NAME}")
            for ((k, v) in request.headers) c.setRequestProperty(k, v)
            request.body?.let {
                val bytes = it.toByteArray()
                c.doOutput = true
                c.setFixedLengthStreamingMode(bytes.size)
                c.outputStream.use { out -> out.write(bytes) }
            }
            if (c.responseCode !in 200..299) throw HttpError(c.responseCode)
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }
}
