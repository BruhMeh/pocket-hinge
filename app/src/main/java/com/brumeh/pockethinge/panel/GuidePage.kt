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

    /**
     * The page as measured: its preformatted text, its main block's text, its large images. [sub]: the
     * first h2, a map's own title on GameFAQs, where the h1 names only the game's guides.
     */
    data class Measure(val title: String, val author: String, val pre: Int, val main: Int, val images: List<Image>, val sub: String = "")

    data class Found(val kind: Kind, val title: String, val author: String, val image: String? = null)

    /** A classic text FAQ: one long block of preformatted text. */
    private const val PLAIN_MIN = 2_000
    /** A written guide page: this much text in its main block. */
    private const val HTML_MIN = 1_500
    /** A map or chart: a large picture (about 800 × 500 or more) with little text around it. */
    private const val IMAGE_MIN_PX = 400_000
    private const val IMAGE_TEXT_MAX = 3_000

    fun kind(m: Measure): Found? {
        // A map viewer may hold the same picture twice.
        val big = m.images.filter { it.w.toLong() * it.h >= IMAGE_MIN_PX }.distinctBy { it.src }
        return when {
            m.pre >= PLAIN_MIN -> Found(Kind.PLAIN, m.title, m.author)
            big.size == 1 && m.main < IMAGE_TEXT_MAX -> Found(Kind.IMAGE, m.sub.ifEmpty { m.title }, m.author, big[0].src)
            // A written guide's h1 is the page's section; its h2 names the guide: "Walkthrough (NS) by vasomi".
            m.main >= HTML_MIN -> Found(Kind.HTML, guideName(m.sub, m.author).ifEmpty { m.title }, m.author)
            else -> null
        }
    }

    /** A guide's name from its heading, without the " by <author>" GameFAQs puts after it. */
    fun guideName(heading: String, author: String): String =
        if (author.isNotEmpty() && heading.endsWith(" by $author")) heading.removeSuffix(" by $author").trim() else heading.trim()

    fun parse(json: String): Measure? = runCatching {
        val o = Json.parseToJsonElement(json).jsonObject
        fun s(k: String) = o[k]?.jsonPrimitive?.contentOrNull.orEmpty().trim()
        Measure(
            s("title"), s("author"), o["pre"]!!.jsonPrimitive.int, o["main"]!!.jsonPrimitive.int,
            o["images"]!!.jsonArray.map { (it as JsonObject).let { i -> Image(i["src"]!!.jsonPrimitive.content, i["w"]!!.jsonPrimitive.int, i["h"]!!.jsonPrimitive.int) } },
            s("sub"),
        )
    }.getOrNull()

    /** evaluateJavascript hands back a JSON value: a string comes quoted. */
    fun unquote(json: String?): String? = runCatching { Json.parseToJsonElement(json ?: return null).jsonPrimitive.contentOrNull }.getOrNull()

    // GameFAQs keeps a text FAQ in #faqtext as several <pre> blocks (joined exactly, as one text), and a
    // written (HTML) guide in #faqwrap. Elsewhere: the longest <pre>, or the page's article or main.
    private const val FIND = """
var ft=document.querySelector('#faqtext');
var pres=[].slice.call((ft||document).querySelectorAll('pre'));
var plain=ft?pres.map(function(p){return p.textContent}).join(''):pres.map(function(p){return p.textContent}).sort(function(a,b){return b.length-a.length})[0]||'';
var main=ft||document.querySelector('#faqwrap')||[].slice.call(document.querySelectorAll('article,main,[role=main]')).sort(function(a,b){return b.innerText.length-a.innerText.length})[0]||null;
"""

    const val MEASURE = """(function(){$FIND
var h=document.querySelector('h1');var h2=document.querySelector('#content h2,h2');
var a=document.querySelector('meta[name=author]');
var au=a?a.content:'';
if(!au){var c=document.querySelector('[class*=author] a,a[href*="/community/"]');if(c)au=c.innerText;}
var imgs=[].slice.call(document.images).filter(function(i){return i.naturalWidth>0}).map(function(i){return {src:i.currentSrc||i.src,w:i.naturalWidth,h:i.naturalHeight}});
return {title:(h?h.innerText:document.title)||'',sub:h2?h2.innerText:'',author:au||'',pre:plain.length,main:main?main.innerText.length:0,images:imgs};
})()"""

    /** The text exactly as the page has it: a text FAQ's <pre> text, else the main block's text. */
    fun text(kind: Kind) = """(function(){$FIND
return ${if (kind == Kind.PLAIN) "plain" else "main?main.innerText:''"};
})()"""
}

/**
 * A map's picture as the page has it: read inside the page from the view's own cache and session
 * (no second download by Hinge), handed back as a data: address, bytes as served.
 */
object GuideImage {
    private const val MAX = 40 * 1024 * 1024

    /** Starts the read; [POLL] gives the data: address when done, "x" on failure, null meanwhile. */
    fun start(src: String) = """(function(){window.__hingeImg=null;
fetch(${kotlinx.serialization.json.JsonPrimitive(src)},{cache:'force-cache',credentials:'include'})
.then(function(r){if(!r.ok)throw 0;return r.blob()})
.then(function(b){var f=new FileReader();f.onload=function(){window.__hingeImg=f.result};f.onerror=function(){window.__hingeImg='x'};f.readAsDataURL(b)})
.catch(function(){window.__hingeImg='x'});return 1})()"""

    const val POLL = "window.__hingeImg"

    /** "png", "jpg", "gif" or "webp" from a content type; null for anything that isn't a picture. */
    fun ext(type: String?): String? = when (type?.substringBefore(';')?.trim()?.lowercase()) {
        "image/png" -> "png"
        "image/jpeg", "image/jpg" -> "jpg"
        "image/gif" -> "gif"
        "image/webp" -> "webp"
        else -> null
    }

    /** The bytes and file type of a data: address; null when it isn't a picture or is too big. */
    fun decode(data: String): Pair<ByteArray, String>? {
        if (!data.startsWith("data:")) return null
        val ext = ext(data.substringAfter("data:").substringBefore(',').substringBefore(";base64")) ?: return null
        if (data.length > MAX / 3 * 4 + 64) return null
        return java.util.Base64.getDecoder().decode(data.substringAfter(',')) to ext
    }
}
