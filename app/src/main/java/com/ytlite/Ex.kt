package com.ytlite

import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.search.SearchInfo
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import java.util.concurrent.TimeUnit

const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:128.0) Gecko/20100101 Firefox/128.0"

class Dl : Downloader() {
    private val client = OkHttpClient.Builder()
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    override fun execute(request: Request): Response {
        val method = request.httpMethod()
        var body = request.dataToSend()?.toRequestBody()
        if (body == null && method == "POST") body = ByteArray(0).toRequestBody()
        val rb = okhttp3.Request.Builder().method(method, body).url(request.url())
        rb.header("User-Agent", UA)
        for ((k, vals) in request.headers()) {
            rb.removeHeader(k)
            vals.forEach { rb.addHeader(k, it) }
        }
        client.newCall(rb.build()).execute().use { r ->
            if (r.code == 429) throw ReCaptchaException("rate limited", request.url())
            return Response(
                r.code, r.message, r.headers.toMultimap(),
                r.body?.string() ?: "", r.request.url.toString()
            )
        }
    }
}

object Ex {
    @Volatile private var ready = false

    @Synchronized
    fun init() {
        if (!ready) {
            NewPipe.init(Dl(), Localization("en", "US"))
            ready = true
        }
    }

    // ---- small cache so reopening / prefetched videos start instantly ----
    private class Cached(val t: Long, val si: StreamInfo)
    private val cache = object : LinkedHashMap<String, Cached>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Cached>?) = size > 10
    }

    fun streamInfo(url: String): StreamInfo {
        synchronized(cache) {
            val c = cache[url]
            if (c != null && System.currentTimeMillis() - c.t < 20 * 60_000) return c.si
        }
        init()
        val si = StreamInfo.getInfo(ServiceList.YouTube, url)
        synchronized(cache) { cache[url] = Cached(System.currentTimeMillis(), si) }
        return si
    }

    fun invalidate(url: String) { synchronized(cache) { cache.remove(url) } }

    private fun thumb(s: StreamInfoItem): String {
        val t = s.thumbnails
        return (t.filter { it.width in 100..450 }.maxByOrNull { it.width } ?: t.firstOrNull())?.url ?: ""
    }

    private fun itemJson(s: StreamInfoItem) = JSONObject()
        .put("url", s.url)
        .put("title", s.name)
        .put("by", s.uploaderName ?: "")
        .put("dur", s.duration)
        .put("views", s.viewCount)
        .put("thumb", thumb(s))

    fun search(q: String): String {
        init()
        val yt = ServiceList.YouTube
        val qh = yt.searchQHFactory.fromQuery(q, listOf(YoutubeSearchQueryHandlerFactory.VIDEOS), "")
        val info = SearchInfo.getInfo(yt, qh)
        val arr = JSONArray()
        for (i in info.relatedItems) if (i is StreamInfoItem) arr.put(itemJson(i))
        return arr.toString()
    }

    fun shorts(q: String): String {
        init()
        val yt = ServiceList.YouTube
        val base = if (q.isBlank()) listOf("viral shorts", "funny shorts", "#shorts", "trending shorts").random() else "$q shorts"
        val qh = yt.searchQHFactory.fromQuery(base, listOf(YoutubeSearchQueryHandlerFactory.VIDEOS), "")
        val arr = JSONArray()
        val seen = HashSet<String>()
        val all = ArrayList<StreamInfoItem>()
        fun add(items: List<InfoItem>) {
            for (i in items) {
                if (i !is StreamInfoItem) continue
                all.add(i)
                // flagged as short, or short enough to behave like one
                if ((i.isShortFormContent || i.duration in 1..90) && seen.add(i.url)) arr.put(itemJson(i))
            }
        }
        val info = SearchInfo.getInfo(yt, qh)
        add(info.relatedItems)
        var page = info.nextPage
        var n = 0
        while (page != null && n < 6 && arr.length() < 30) {
            val p = SearchInfo.getMoreItems(yt, qh, page)
            add(p.items)
            page = p.nextPage
            n++
        }
        if (arr.length() == 0) {
            // relax: anything up to 4 minutes
            for (i in all) if (i.duration in 1..240 && seen.add(i.url)) arr.put(itemJson(i))
        }
        return arr.toString()
    }

    fun suggest(q: String): String {
        init()
        val list = ServiceList.YouTube.suggestionExtractor.suggestionList(q)
        val arr = JSONArray()
        list.take(8).forEach { arr.put(it) }
        return arr.toString()
    }
}
