package io.simps.sms;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.util.regex.Pattern;
import static java.nio.charset.StandardCharsets.UTF_8;

final class Records {
    private static final Pattern TIME = Pattern.compile(
            "[0-9]{14}|[0-9]{4}-[0-9]{2}-[0-9]{2} [0-9]{2}:[0-9]{2}:[0-9]{2}");
    private static final String[] REPORT = {"ext", "msg_id", "mobile", "status", "time", "price"};

    private Records() {}

    static JsonArray parse(String text, boolean reports) {
        if (text == null) throw new SmsException("protocol", "Expected SMS text");
        JsonArray result = new JsonArray();
        String stripped = text.replaceAll("^[\\r\\n]+|[\\r\\n]+\\z", "");
        if (stripped.isEmpty()) return result;
        int index = 0;
        for (String row : stripped.split("\\|", -1)) {
            index++;
            String[] fields = row.split(",", -1);
            try {
                result.add(reports ? report(fields) : reply(fields));
            } catch (IllegalArgumentException | CharacterCodingException e) {
                throw new SmsException("protocol", "Invalid SMS record " + index, 0, null, text);
            }
        }
        return result;
    }

    private static JsonObject report(String[] fields) {
        if (fields.length < 6 || !TIME.matcher(fields[4]).matches()) throw new IllegalArgumentException();
        JsonObject record = new JsonObject();
        for (int i = 0; i < REPORT.length; i++) {
            if (i > 0 && fields[i].isEmpty()) throw new IllegalArgumentException();
            record.addProperty(REPORT[i], fields[i]);
        }
        return record;
    }

    private static JsonObject reply(String[] fields) throws CharacterCodingException {
        if ((fields.length != 4 && fields.length != 5) || fields[1].isEmpty()) {
            throw new IllegalArgumentException();
        }
        // A timestamp in column five takes precedence over a numeric callback ID.
        boolean pulled = fields.length == 5 && TIME.matcher(fields[4]).matches();
        if (!pulled && !TIME.matcher(fields[3]).matches()) throw new IllegalArgumentException();
        JsonObject record = new JsonObject();
        record.addProperty("content", decode(fields[0]));
        record.addProperty("mobile", fields[1]);
        record.addProperty("msg_id", pulled ? fields[2] : "");
        record.addProperty("ext", fields[pulled ? 3 : 2]);
        record.addProperty("time", fields[pulled ? 4 : 3]);
        if (!pulled && fields.length == 5) {
            if (!fields[4].matches("[0-9]+")) throw new IllegalArgumentException();
            record.addProperty("reply_id", fields[4]);
        }
        return record;
    }

    // URLDecoder silently replaces invalid UTF-8. Reject it so callers can reconcile the raw payload.
    private static String decode(String content) throws CharacterCodingException {
        ByteBuffer input = UTF_8.newEncoder().encode(java.nio.CharBuffer.wrap(content));
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        while (input.hasRemaining()) {
            int b = input.get();
            if (b == '%') {
                if (input.remaining() < 2) throw new IllegalArgumentException();
                int hi = Character.digit((char) input.get(), 16);
                int lo = Character.digit((char) input.get(), 16);
                if (hi < 0 || lo < 0) throw new IllegalArgumentException();
                b = hi * 16 + lo;
            } else if (b == '+') {
                b = ' ';
            }
            bytes.write(b);
        }
        return UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes.toByteArray())).toString();
    }
}
