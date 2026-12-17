package io.simps.sms;

import com.google.gson.*;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.util.*;
import java.util.function.Function;
import org.junit.Test;
import org.junit.Assume;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.Assert.*;

public class ClientTest {
    @Test public void parsers() throws Exception {
        try (Reader reader = Files.newBufferedReader(Paths.get("../go/testdata/parsers.json"), UTF_8)) {
            for (JsonElement item : JsonParser.parseReader(reader).getAsJsonArray()) {
                JsonObject fixture = item.getAsJsonObject();
                String text = fixture.get("text").getAsString();
                Function<String, JsonArray> parse = "reports".equals(fixture.get("type").getAsString())
                        ? Client::parseReports : Client::parseReplies;
                if (fixture.has("error")) {
                    SmsException e = assertThrows(SmsException.class, () -> parse.apply(text));
                    assertEquals("protocol", e.getKind());
                    assertEquals(text, e.getBody());
                    assertTrue(e.getMessage().endsWith(fixture.get("error").getAsString()));
                } else {
                    assertEquals(fixture.get("records"), parse.apply(text));
                }
            }
        }
    }

    @Test public void validation() throws Exception {
        for (String url : Arrays.asList("invalid", "https://x/?q=a", "ftp://x", "https://a:b@x")) {
            assertEquals("validation", assertThrows(SmsException.class,
                    () -> new Client("1", "test", url)).getKind());
        }
        try (Client c = new Client("1", "test", "http://127.0.0.1:1")) {
            for (List<String> numbers : Arrays.asList(Collections.<String>emptyList(),
                    Arrays.asList("1,2"), Collections.nCopies(10001, "1"), Arrays.asList(""))) {
                assertEquals("validation", assertThrows(SmsException.class,
                        () -> c.sendBatch(numbers, "hello")).getKind());
            }
            assertThrows(SmsException.class, () -> c.sendSingle("123", " \t "));
            assertThrows(SmsException.class, () -> c.sendSingle("123", "\ud800"));
        }
    }

    private static final String URL = System.getenv("SMS_TEST_URL");

    private static JsonObject call(String name, Function<Client, JsonObject> operation) throws Exception {
        try (Client c = new Client("001234", "test-password", URL, name.equals("timeout") ? 200 : 5000,
                (method, target, body) -> {
                    if (name.equals("auth")) throw new Exception("secret");
                    String input = String.join("\n", method, target, body);
                    StringBuilder hex = new StringBuilder();
                    for (byte b : MessageDigest.getInstance("SHA-256").digest(input.getBytes(UTF_8))) {
                        hex.append(String.format("%02x", b));
                    }
                    Map<String, String> headers = new HashMap<>();
                    headers.put("X-Test-Case", name);
                    headers.put("X-Test-Signature", hex.toString());
                    return headers;
                })) {
            return operation.apply(c);
        }
    }

    private static JsonObject single(Client c) {
        return c.sendSingle("15500000001", " 验证码 123 +&/?!'()*~% ", "001", "u-1", "007");
    }

    private static JsonObject batch(Client c) {
        return c.sendBatch(Arrays.asList("15500000001", "15500000002"), "hello", "0");
    }

    private static SmsException fails(String kind, String name, Function<Client, JsonObject> operation) {
        SmsException e = assertThrows(SmsException.class, () -> call(name, operation));
        assertEquals(kind, e.getKind());
        assertFalse(e.getMessage().contains("secret"));
        return e;
    }

    @Test public void gateway() throws Exception {
        Assume.assumeNotNull(URL);
        assertTrue(URL.matches("http://127\\.0\\.0\\.1:[0-9]+/v1/"));
        assertEquals(new JsonPrimitive("17"), call("single", ClientTest::single).get("msg_id"));
        assertEquals("018", call("batch", ClientTest::batch).get("msg_id").getAsString());
        assertEquals(new JsonObject(), call("batch-array", ClientTest::batch).get("failed_data"));
        try (Client c = new Client("001234", "test-password", URL)) {
            JsonObject response = c.sendBatch(Collections.nCopies(10000, "15500000001"), "hello");
            assertEquals("9007199254740993", response.get("msg_id").getAsString());
        }
        JsonObject reports = call("reports", Client::getReports);
        assertEquals("abc", reports.get("hash").getAsString());
        assertTrue(reports.get("data").getAsString().endsWith(",extra"));
        JsonArray rows = reports.getAsJsonArray("records");
        assertEquals("0.20", rows.get(0).getAsJsonObject().get("price").getAsString());
        assertEquals("FAILED", rows.get(1).getAsJsonObject().get("status").getAsString());
        rows = call("replies", Client::getReplies).getAsJsonArray("records");
        assertEquals("退订 +,|", rows.get(0).getAsJsonObject().get("content").getAsString());
        assertEquals("18", rows.get(1).getAsJsonObject().get("msg_id").getAsString());
        assertEquals(0, call("empty", Client::getReports).getAsJsonArray("records").size());
        assertEquals("99999.80", call("balance", Client::getBalance).getAsJsonObject("data").get("balance").getAsString());
        JsonObject partial = fails("batch", "partial", ClientTest::batch).getResponse();
        assertEquals("20", partial.get("msg_id").getAsString());
        assertEquals("WL:CWHM", partial.getAsJsonObject("failed_data").get("15500000002").getAsString());
        SmsException blocked = fails("business", "blocked", ClientTest::single);
        assertEquals("-1", blocked.getCode());
        assertEquals("WL:NMLJ", blocked.getResponse().get("data").getAsString());
        assertEquals(307, fails("http", "redirect", ClientTest::single).getStatus());
        assertEquals(503, fails("http", "http", Client::getBalance).getStatus());
        fails("protocol", "html", Client::getBalance);
        fails("protocol", "no-code", Client::getBalance);
        assertEquals("partial,row", fails("protocol", "bad-row", Client::getReplies)
                .getResponse().get("data").getAsString());
        fails("protocol", "bad-encoding", Client::getReplies);
        fails("transport", "disconnect", Client::getReports);
        fails("transport", "timeout", ClientTest::single);
        fails("auth", "auth", Client::getBalance);
    }
}
