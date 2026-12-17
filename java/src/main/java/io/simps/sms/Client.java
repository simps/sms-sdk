package io.simps.sms;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.Strictness;
import java.io.IOException;
import java.io.UnsupportedEncodingException;
import java.net.URI;
import java.net.URLEncoder;
import java.security.GeneralSecurityException;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.StringJoiner;
import java.util.TreeMap;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.apache.hc.client5.http.classic.methods.HttpUriRequestBase;
import org.apache.hc.client5.http.config.ConnectionConfig;
import org.apache.hc.client5.http.config.RequestConfig;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.apache.hc.core5.http.ContentType;
import org.apache.hc.core5.http.io.entity.EntityUtils;
import org.apache.hc.core5.http.io.entity.StringEntity;
import org.apache.hc.core5.util.Timeout;
import static java.nio.charset.StandardCharsets.UTF_8;

/** Synchronous SMS client. Each call performs at most one gateway request. */
public final class Client implements AutoCloseable {
    public static final String DEFAULT_BASE_URL = "https://api.simps.io/v1";
    private static final Gson JSON = new GsonBuilder().disableHtmlEscaping()
            .setStrictness(Strictness.STRICT).create();
    private final String spId;
    private final SecretKeySpec key;
    private final String baseUrl;
    private final GatewayAuth gatewayAuth;
    private final CloseableHttpClient http;

    /** Optional gateway authentication. The target includes the query and GET bodies are empty. */
    @FunctionalInterface
    public interface GatewayAuth {
        Map<String, String> headers(String method, String target, String body) throws Exception;
    }

    public Client(String spId, String password) {
        this(spId, password, DEFAULT_BASE_URL);
    }

    public Client(String spId, String password, String baseUrl) {
        this(spId, password, baseUrl, 10000, null);
    }

    /** Creates a client with per-operation timeouts in milliseconds. Close it after use. */
    public Client(String spId, String password, String baseUrl, int timeoutMs, GatewayAuth gatewayAuth) {
        this.spId = checked(spId, "sp_id");
        key = new SecretKeySpec(checked(password, "password").getBytes(UTF_8), "HmacSHA1");
        URI uri;
        try {
            uri = URI.create(checked(baseUrl, "baseUrl"));
        } catch (IllegalArgumentException e) {
            throw new SmsException("validation", "Invalid baseUrl");
        }
        if (!("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()))
                || uri.getHost() == null || uri.getRawUserInfo() != null || uri.getRawQuery() != null
                || uri.getRawFragment() != null || uri.getPort() > 65535 || uri.getPort() == 0) {
            throw new SmsException("validation", "Invalid baseUrl");
        }
        this.baseUrl = uri.toASCIIString().replaceAll("/+$", "");
        this.gatewayAuth = gatewayAuth;
        if (timeoutMs <= 0) throw new SmsException("validation", "Invalid timeout");
        Timeout timeout = Timeout.ofMilliseconds(timeoutMs);
        ConnectionConfig connection = ConnectionConfig.custom().setConnectTimeout(timeout)
                .setSocketTimeout(timeout).build();
        RequestConfig request = RequestConfig.custom().setConnectionRequestTimeout(timeout)
                .setResponseTimeout(timeout).setAuthenticationEnabled(false).build();
        http = HttpClients.custom().disableAutomaticRetries().disableRedirectHandling()
                .disableCookieManagement().setDefaultRequestConfig(request)
                .setConnectionManager(PoolingHttpClientConnectionManagerBuilder.create()
                        .setDefaultConnectionConfig(connection).build()).build();
    }

    @Override public void close() throws IOException { http.close(); }

    /** Parses delivery reports from a push payload or the raw data field. */
    public static JsonArray parseReports(String text) { return Records.parse(text, true); }

    /** Parses inbound messages and decodes each content field exactly once. */
    public static JsonArray parseReplies(String text) { return Records.parse(text, false); }

    public JsonObject getBalance() { return request("balance", null); }
    public JsonObject getReports() { return request("report", null); }
    public JsonObject getReplies() { return request("get-reply", null); }

    public JsonObject sendSingle(String mobile, String content) {
        return sendSingle(mobile, content, null, null, null);
    }

    /** Null and empty optional arguments are omitted. */
    public JsonObject sendSingle(String mobile, String content, String ext, String uuid, String replyId) {
        Map<String, String> params = message(content, ext);
        params.put("mobile", mobile(mobile));
        optional(params, "uuid", uuid);
        optional(params, "reply_id", replyId);
        return request("send-sms-single", params);
    }

    public JsonObject sendBatch(List<String> mobiles, String content) {
        return sendBatch(mobiles, content, null);
    }

    /** Sends to 1–10,000 recipients. Partial failures throw a batch exception with failed_data. */
    public JsonObject sendBatch(List<String> mobiles, String content, String ext) {
        if (mobiles == null || mobiles.isEmpty() || mobiles.size() > 10000) {
            throw new SmsException("validation", "Expected 1 to 10000 mobiles");
        }
        Map<String, String> params = message(content, ext);
        StringJoiner joined = new StringJoiner(",");
        for (String value : mobiles) joined.add(mobile(value));
        params.put("mobiles", joined.toString());
        return request("send-sms-batch", params);
    }

    private static String mobile(String value) {
        if (checked(value, "mobile").contains(",")) {
            throw new SmsException("validation", "Expected one mobile per entry");
        }
        return value;
    }

    private static String checked(String value, String name) {
        if (value == null || value.trim().isEmpty() || !UTF_8.newEncoder().canEncode(value)) {
            throw new SmsException("validation", "Invalid " + name);
        }
        return value;
    }

    private static Map<String, String> message(String content, String ext) {
        Map<String, String> params = new TreeMap<>();
        String trimmed = checked(content, "content")
                .replaceAll("^[ \\t\\n\\r\\x00\\x0B]+|[ \\t\\n\\r\\x00\\x0B]+\\z", "");
        params.put("content", checked(trimmed, "content"));
        optional(params, "ext", ext);
        return params;
    }

    private static void optional(Map<String, String> params, String name, String value) {
        if (value != null && !value.isEmpty()) params.put(name, checked(value, name));
    }

    private static String query(Map<String, String> params) {
        StringJoiner pairs = new StringJoiner("&");
        try {
            for (Map.Entry<String, String> entry : params.entrySet()) {
                String encoded = URLEncoder.encode(entry.getValue(), "UTF-8")
                        .replace("+", "%20").replace("*", "%2A").replace("%7E", "~");
                pairs.add(entry.getKey() + "=" + encoded);
            }
        } catch (UnsupportedEncodingException impossible) {
            throw new AssertionError(impossible);
        }
        return pairs.toString();
    }

    private String signature(String method, Map<String, String> params) {
        try {
            Mac mac = Mac.getInstance("HmacSHA1");
            mac.init(key);
            byte[] digest = mac.doFinal((method + "&%2F&" + query(params)).getBytes(UTF_8));
            // The gateway expects Base64 of the lowercase hex text.
            StringBuilder hex = new StringBuilder(40);
            for (byte b : digest) {
                hex.append(Character.forDigit((b & 255) >>> 4, 16));
                hex.append(Character.forDigit(b & 15, 16));
            }
            return Base64.getEncoder().encodeToString(hex.toString().getBytes(UTF_8));
        } catch (GeneralSecurityException e) {
            throw new SmsException("auth", "Cannot sign SMS request");
        }
    }

    private JsonObject request(String endpoint, Map<String, String> message) {
        boolean post = message != null;
        String method = post ? "POST" : "GET";
        Map<String, String> params = post ? message : new TreeMap<>();
        params.put("sp_id", spId);
        params.put("signature", signature(method, params));
        URI uri = URI.create(baseUrl + "/" + endpoint + (post ? "" : "?" + query(params)));
        String body = post ? JSON.toJson(params) : "";
        HttpUriRequestBase request = new HttpUriRequestBase(method, uri);
        request.setHeader("Accept", "application/json");
        if (post) request.setEntity(new StringEntity(body, ContentType.APPLICATION_JSON));
        if (gatewayAuth != null) {
            String target = uri.getRawPath() + (post ? "" : "?" + uri.getRawQuery());
            try {
                gatewayAuth.headers(method, target, body).forEach(request::setHeader);
            } catch (Exception e) {
                throw new SmsException("auth", "Gateway authentication failed");
            }
        }
        try {
            return http.execute(request, result -> {
                byte[] raw = result.getEntity() == null ? new byte[0] : EntityUtils.toByteArray(result.getEntity());
                return Responses.parse(endpoint, result.getCode(), new String(raw, UTF_8), JSON);
            });
        } catch (IOException e) {
            throw new SmsException("transport", "SMS request failed");
        }
    }
}
