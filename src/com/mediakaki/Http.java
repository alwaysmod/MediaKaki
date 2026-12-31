package com.mediakaki;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.zip.GZIPInputStream;
import java.util.zip.InflaterInputStream;

/** The lyrics services' text answers, always asked for compressed. */
final class Http {
    private static final int LIMIT = 2 << 20;  // Far more than any answer needs.

    static String get(String url, String referer) throws IOException {
        return send(url, referer, null);
    }

    /** With a form, posts it; without one, gets. */
    static String send(String url, String referer, String form) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(8000);
        c.setReadTimeout(8000);
        // Setting this ourselves means unpacking ourselves too.
        c.setRequestProperty("Accept-Encoding", "gzip, deflate");
        c.setRequestProperty("User-Agent", "lyrics-widget/1.0");
        if (referer != null) c.setRequestProperty("Referer", referer);
        boolean whole = false;
        try {
            if (form != null) {
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
                try (OutputStream out = c.getOutputStream()) {
                    out.write(form.getBytes(StandardCharsets.UTF_8));
                }
            }
            int status = c.getResponseCode();
            if (status != 200) throw new IOException("HTTP " + status);
            try (InputStream in = c.getInputStream()) {
                String answer = read(in, c.getContentEncoding());
                whole = true;
                return answer;
            }
        } finally {
            // Disconnecting closes the connection, which the next request could have used.
            if (!whole) c.disconnect();
        }
    }

    static String read(InputStream in, String encoding) throws IOException {
        if ("gzip".equalsIgnoreCase(encoding)) in = new GZIPInputStream(in);
        else if ("deflate".equalsIgnoreCase(encoding)) in = new InflaterInputStream(in);
        ByteArrayOutputStream all = new ByteArrayOutputStream();
        byte[] some = new byte[8192];
        for (int n; (n = in.read(some)) != -1; ) {
            all.write(some, 0, n);
            if (all.size() > LIMIT) throw new IOException("Answer too long");
        }
        return new String(all.toByteArray(), StandardCharsets.UTF_8);
    }
}
