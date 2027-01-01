package kr.secretqr.prototype

import java.net.URI
import java.net.URLEncoder
import java.util.Locale

internal sealed interface QrContent {
    data class Web(val url: String) : QrContent
    data class Wifi(val ssid: String, val auth: String, val password: String, val hidden: Boolean) : QrContent
    data class Contact(
        val name: String?, val phones: List<String>, val emails: List<String>,
        val organization: String?, val address: String?, val raw: String
    ) : QrContent
    data class Action(val kind: QrAction, val uri: String, val raw: String, val body: String? = null) : QrContent
    data class Text(val value: String) : QrContent
}

internal enum class QrAction { PHONE, MESSAGE, EMAIL, MAP, DPP }

internal object QrContents {
    fun webUrl(input: String): String? {
        val value = input.trim()
        val candidate = if (value.startsWith("www.", ignoreCase = true)) "https://$value" else value
        val uri = runCatching { URI(candidate) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase(Locale.ROOT)
        if (scheme !in listOf("http", "https") || uri.rawAuthority.isNullOrBlank()) return null
        return candidate
    }

    fun parse(input: String): QrContent {
        val raw = input.trim()
        webUrl(raw)?.let { return QrContent.Web(it) }
        if (raw.startsWith("BEGIN:VCARD", ignoreCase = true)) return vcard(raw)
        val prefix = raw.substringBefore(':').uppercase(Locale.ROOT)
        val payload = raw.substringAfter(':', "")
        return when (prefix) {
            "WIFI" -> wifi(payload) ?: QrContent.Text(raw)
            "MECARD" -> mecard(raw, payload)
            "TEL" -> if (payload.isNotBlank()) QrContent.Action(QrAction.PHONE, "tel:$payload", raw) else QrContent.Text(raw)
            "SMS", "SMSTO", "MMS", "MMSTO" -> message(raw, prefix, payload)
            "MAILTO" -> QrContent.Action(QrAction.EMAIL, "mailto:$payload", raw)
            "MATMSG" -> {
                val data = fields(payload)
                val address = data.first("TO") ?: return QrContent.Text(raw)
                val query = listOf("subject" to data.first("SUB"), "body" to data.first("BODY"))
                    .mapNotNull { (name, value) -> value?.let { "$name=" + URLEncoder.encode(it, "UTF-8").replace("+", "%20") } }
                    .joinToString("&")
                QrContent.Action(QrAction.EMAIL, "mailto:$address" + if (query.isEmpty()) "" else "?$query", raw)
            }
            "GEO" -> QrContent.Action(QrAction.MAP, "geo:$payload", raw)
            "DPP" -> QrContent.Action(QrAction.DPP, "DPP:$payload", raw)
            else -> QrContent.Text(raw)
        }
    }

    private fun wifi(payload: String): QrContent.Wifi? {
        val data = fields(payload)
        val name = data.first("S") ?: return null
        return QrContent.Wifi(name, data.first("T") ?: "NOPASS", data.first("P").orEmpty(), data.first("H").equals("true", ignoreCase = true))
    }

    private fun mecard(raw: String, payload: String): QrContent.Contact {
        val data = fields(payload)
        return QrContent.Contact(data.first("N"), data["TEL"].orEmpty(), data["EMAIL"].orEmpty(), data.first("ORG"), data.first("ADR"), raw)
    }

    private fun vcard(raw: String): QrContent.Contact {
        val unfolded = raw.replace(Regex("\\r?\\n[ \\t]"), "")
        val rows = unfolded.lineSequence().mapNotNull { row ->
            val colon = row.indexOf(':')
            if (colon <= 0) null else {
                val key = row.substring(0, colon).substringBefore(';').substringAfterLast('.').uppercase(Locale.ROOT)
                key to row.substring(colon + 1)
            }
        }.groupBy({ it.first }, { it.second })
        val name = rows.first("FN")?.let(::unescape) ?: rows.first("N")?.let { splitEscaped(it).map(::unescape).filter(String::isNotBlank).joinToString(" ") }
        val phones = rows["TEL"].orEmpty().map { unescape(it).removePrefix("tel:") }
        val emails = rows["EMAIL"].orEmpty().map(::unescape)
        val address = rows.first("ADR")?.let { splitEscaped(it).map(::unescape).filter(String::isNotBlank).joinToString(", ") }
        return QrContent.Contact(name, phones, emails, rows.first("ORG")?.let(::unescape), address, raw)
    }

    private fun message(raw: String, prefix: String, payload: String): QrContent {
        if (payload.isBlank()) return QrContent.Text(raw)
        val scheme = if (prefix.startsWith("MMS")) "mmsto" else "smsto"
        val isSplitFormat = prefix.endsWith("TO") && ':' in payload && '?' !in payload
        return if (isSplitFormat) QrContent.Action(QrAction.MESSAGE, "$scheme:" + payload.substringBefore(':'), raw, payload.substringAfter(':'))
        else QrContent.Action(QrAction.MESSAGE, "$scheme:$payload", raw)
    }

    private fun fields(payload: String): Map<String, List<String>> = splitEscaped(payload)
        .mapNotNull { field ->
            val colon = field.indexOf(':')
            if (colon < 1) null else field.substring(0, colon).uppercase(Locale.ROOT) to unescape(field.substring(colon + 1))
        }.groupBy({ it.first }, { it.second })

    private fun Map<String, List<String>>.first(key: String): String? = get(key)?.firstOrNull { it.isNotBlank() }

    private fun splitEscaped(value: String): List<String> {
        val parts = mutableListOf<String>()
        var start = 0
        var escaped = false
        value.forEachIndexed { index, char ->
            if (escaped) escaped = false
            else if (char == '\\') escaped = true
            else if (char == ';') { parts.add(value.substring(start, index)); start = index + 1 }
        }
        parts.add(value.substring(start))
        return parts
    }

    private fun unescape(value: String): String = buildString {
        var escaped = false
        for (char in value) {
            if (escaped) {
                append(if (char == 'n' || char == 'N') '\n' else char)
                escaped = false
            } else if (char == '\\') escaped = true else append(char)
        }
        if (escaped) append('\\')
    }
}
