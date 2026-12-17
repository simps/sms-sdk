package io.simps.sms;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/** SDK failure. Response bodies may contain sensitive data and are excluded from messages. */
public final class SmsException extends RuntimeException {
    private static final long serialVersionUID = 1L;
    private final String kind;
    private final int status;
    private final JsonObject response;
    private final String body;

    SmsException(String kind, String message) {
        this(kind, message, 0, null, "");
    }

    SmsException(String kind, String message, int status, JsonObject response, String body) {
        super(message);
        this.kind = kind;
        this.status = status;
        this.response = response;
        this.body = body;
    }

    public String getKind() { return kind; }
    public int getStatus() { return status; }
    public JsonObject getResponse() { return response; }
    public String getBody() { return body; }

    /** Returns the gateway business code, or null if unavailable. */
    public String getCode() {
        JsonElement code = response == null ? null : response.get("code");
        return code != null && code.isJsonPrimitive() ? code.getAsString() : null;
    }
}
