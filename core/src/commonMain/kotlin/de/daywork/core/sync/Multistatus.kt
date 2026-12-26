package de.daywork.core.sync

/** Minimal parser for WebDAV PROPFIND (Depth: 1) answers; any namespace prefix. */
object Multistatus {
    private val opt = RegexOption.DOT_MATCHES_ALL
    private val response = Regex("""<(?:[\w-]+:)?response\b[^>]*>(.*?)</(?:[\w-]+:)?response>""", opt)
    private val href = Regex("""<(?:[\w-]+:)?href\b[^>]*>([^<]*)</""")
    private val etag = Regex("""<(?:[\w-]+:)?getetag\b[^>]*>([^<]*)</""")
    private val collection = Regex("""<(?:[\w-]+:)?collection\b\s*/?>""")

    fun parse(xml: String, requestedPath: String): List<RemoteEntry> {
        val wanted = requestedPath.trim('/')
        val all = response.findAll(xml).map { m ->
            val block = m.groupValues[1]
            val path = percentDecode(unescape(href.find(block)?.groupValues?.get(1)?.trim() ?: "")).trimEnd('/')
            val tag = etag.find(block)?.groupValues?.get(1)?.let { unescape(it).trim().removePrefix("W/").trim('"') }
            path to RemoteEntry(path.substringAfterLast('/'), collection.containsMatchIn(block), tag?.ifEmpty { null })
        }.toList()
        // The answer also lists the requested folder itself (first entry on Nextcloud).
        val withoutSelf = if (wanted.isEmpty()) all.drop(1) else all.filterNot { it.first == wanted || it.first.endsWith("/$wanted") }
        return withoutSelf.map { it.second }
    }

    private fun unescape(s: String) = s.replace("&quot;", "\"").replace("&apos;", "'").replace("&lt;", "<")
        .replace("&gt;", ">").replace("&amp;", "&")

    private fun percentDecode(s: String): String {
        if ('%' !in s) return s
        val out = mutableListOf<Byte>()
        var i = 0
        while (i < s.length) {
            val code = if (s[i] == '%' && i + 2 <= s.lastIndex) s.substring(i + 1, i + 3).toIntOrNull(16) else null
            if (code != null) {
                out += code.toByte()
                i += 3
            } else {
                out += s[i].toString().encodeToByteArray().toList()
                i++
            }
        }
        return out.toByteArray().decodeToString()
    }
}
