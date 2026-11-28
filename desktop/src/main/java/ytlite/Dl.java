package ytlite;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.RequestBody;
import okhttp3.ResponseBody;
import org.schabi.newpipe.extractor.downloader.Downloader;
import org.schabi.newpipe.extractor.downloader.Request;
import org.schabi.newpipe.extractor.downloader.Response;
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

public class Dl extends Downloader {
    private final OkHttpClient c = new OkHttpClient.Builder()
            .readTimeout(30, TimeUnit.SECONDS).build();

    @Override
    public Response execute(Request req) throws IOException, ReCaptchaException {
        byte[] data = req.dataToSend();
        String method = req.httpMethod();
        RequestBody body = null;
        if (data != null) body = RequestBody.create(data, (MediaType) null);
        else if (method.equals("POST")) body = RequestBody.create(new byte[0], (MediaType) null);

        okhttp3.Request.Builder rb = new okhttp3.Request.Builder().method(method, body).url(req.url());
        rb.header("User-Agent", Main.UA);
        for (Map.Entry<String, List<String>> e : req.headers().entrySet()) {
            rb.removeHeader(e.getKey());
            for (String v : e.getValue()) rb.addHeader(e.getKey(), v);
        }
        try (okhttp3.Response r = c.newCall(rb.build()).execute()) {
            if (r.code() == 429) throw new ReCaptchaException("rate limited", req.url());
            ResponseBody rbd = r.body();
            return new Response(r.code(), r.message(), r.headers().toMultimap(),
                    rbd == null ? "" : rbd.string(), r.request().url().toString());
        }
    }
}
