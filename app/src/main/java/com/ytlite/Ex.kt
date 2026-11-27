package com.ytlite

import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.search.SearchInfo
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory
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

    fun search(q: String): String {
        init()
        val yt = ServiceList.YouTube
        val qh = yt.searchQHFactory.fromQuery(q, listOf(YoutubeSearchQueryHandlerFactory.VIDEOS), "")
        val info = SearchInfo.getInfo(yt, qh)
        val arr = JSONArray()
        for (i in info.relatedItems) {
            if (i is StreamInfoItem) {
                arr.put(
                    JSONObject()
                        .put("url", i.url)
                        .put("title", i.name)
                        .put("by", i.uploaderName ?: "")
                        .put("dur", i.duration)
                        .put("views", i.viewCount)
                        .put("thumb", i.thumbnails.firstOrNull()?.url ?: "")
                )
            }
        }
        return arr.toString()
    }
}
