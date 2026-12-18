package com.brumeh.pockethinge.panel

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Reading a guide page in the panel's web view, the page the user opened, at their tap. The page's
 * own script only measures it ([MEASURE]) and hands over its text ([TEXT]); what kind of page it is
 * is decided here, so the rules are checked in tests.
 */
object GuidePage {
    enum class Kind { PLAIN, HTML, IMAGE }

    data class Image(val src: String, val w: Int, val h: Int)

    /** The page as measured: its longest `<pre>`, its main block's text, its large images. */
    data class Measure(val title: String, val author: String, val pre: Int, val main: Int, val images: List<Image>)

    data class Found(val kind: Kind, val title: String, val author: String, val image: String? = null)

    /** A classic text FAQ: one long block of preformatted text. */
    private const val PLAIN_MIN = 2_000
    /** A written guide page: this much text in its main block. */
    private const val HTML_MIN = 1_500
    /** A map or chart: a large picture (about 800 × 500 or more) with little text around it. */
    private const val IMAGE_MIN_PX = 400_000
    private const val IMAGE_TEXT_MAX = 3_000

    fun kind(m: Measure): Found? {
        val big = m.images.filter { it.w.toLong() * it.h >= IMAGE_MIN_PX }
        return when {
            m.pre >= PLAIN_MIN -> Found(Kind.PLAIN, m.title, m.author)
            big.size == 1 && m.main < IMAGE_TEXT_MAX -> Found(Kind.IMAGE, m.title, m.author, big[0].src)
            m.main >= HTML_MIN -> Found(Kind.HTML, m.title, m.author)
            else -> null
        }
    }

    fun parse(json: String): Measure? = runCatching {
        val o = Json.parseToJsonElement(json).jsonObject
        fun s(k: String) = o[k]?.jsonPrimitive?.contentOrNull.orEmpty().trim()
        Measure(
            s("title"), s("author"), o["pre"]!!.jsonPrimitive.int, o["main"]!!.jsonPrimitive.int,
            o["images"]!!.jsonArray.map { (it as JsonObject).let { i -> Image(i["src"]!!.jsonPrimitive.content, i["w"]!!.jsonPrimitive.int, i["h"]!!.jsonPrimitive.int) } },
        )
    }.getOrNull()

    /** evaluateJavascript hands back a JSON value: a string comes quoted. */
    fun unquote(json: String?): String? = runCatching { Json.parseToJsonElement(json ?: return null).jsonPrimitive.contentOrNull }.getOrNull()

    // The guide's blocks, most specific first; the one with the most text wins.
    private const val FIND = """
var pres=[].slice.call(document.querySelectorAll('pre'));
var pre=pres.sort(function(a,b){return b.innerText.length-a.innerText.length})[0];
var cands=[].slice.call(document.querySelectorAll('#faqtext,#faqwrap,.faqtext,.ffaq,article,main,[role=main]'));
var main=cands.sort(function(a,b){return b.innerText.length-a.innerText.length})[0]||document.body;
"""

    const val MEASURE = """(function(){$FIND
var h=document.querySelector('h1');
var a=document.querySelector('meta[name=author]');
var au=a?a.content:'';
if(!au){var c=document.querySelector('[class*=author] a,a[href*="/community/"]');if(c)au=c.innerText;}
var imgs=[].slice.call(document.images).filter(function(i){return i.naturalWidth>0}).map(function(i){return {src:i.currentSrc||i.src,w:i.naturalWidth,h:i.naturalHeight}});
return {title:(h?h.innerText:document.title)||'',author:au||'',pre:pre?pre.innerText.length:0,main:main.innerText.length,images:imgs};
})()"""

    /** The text exactly as the page shows it: the `<pre>` block of a text FAQ, else the main block. */
    fun text(kind: Kind) = """(function(){$FIND
return ${if (kind == Kind.PLAIN) "pre?pre.innerText:''" else "main.innerText"};
})()"""
}

/** A map's picture as the page shows it: from a data: address, or read with the view's cookies and agent. */
object GuideImage {
    private const val MAX = 40 * 1024 * 1024

    /** "png", "jpg", "gif" or "webp" from a content type; null for anything that isn't a picture. */
    fun ext(type: String?): String? = when (type?.substringBefore(';')?.trim()?.lowercase()) {
        "image/png" -> "png"
        "image/jpeg", "image/jpg" -> "jpg"
        "image/gif" -> "gif"
        "image/webp" -> "webp"
        else -> null
    }

    fun read(src: String, page: String, agent: String): Pair<ByteArray, String>? {
        if (src.startsWith("data:")) {
            val ext = ext(src.substringAfter("data:").substringBefore(',').substringBefore(";base64")) ?: return null
            return android.util.Base64.decode(src.substringAfter(','), android.util.Base64.DEFAULT) to ext
        }
        val c = java.net.URL(src).openConnection() as java.net.HttpURLConnection
        try {
            android.webkit.CookieManager.getInstance().getCookie(src)?.let { c.setRequestProperty("Cookie", it) }
            c.setRequestProperty("User-Agent", agent)
            c.setRequestProperty("Referer", page)
            c.connectTimeout = 15_000
            c.readTimeout = 30_000
            if (c.responseCode !in 200..299) return null
            val ext = ext(c.contentType) ?: return null
            val bytes = c.inputStream.use { it.readNBytes(MAX + 1) }
            return if (bytes.size > MAX) null else bytes to ext
        } finally {
            c.disconnect()
        }
    }
}
