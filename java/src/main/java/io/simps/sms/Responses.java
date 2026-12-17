package io.simps.sms;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;

final class Responses {
    private Responses() {}

    static JsonObject parse(String endpoint, int status, String body, Gson gson) {
        JsonObject response = null;
        try {
            response = gson.fromJson(body, JsonObject.class);
        } catch (JsonParseException ignored) {
            // HTTP errors take precedence over malformed JSON.
        }
        if (status < 200 || status >= 300) {
            throw new SmsException("http", "HTTP " + status, status, response, body);
        }
        JsonElement code = response == null ? null : response.get("code");
        if (code == null || !code.isJsonPrimitive() || !code.getAsString().matches("0|-?[1-9][0-9]*")) {
            throw new SmsException("protocol", "Invalid SMS response code", status, response, body);
        }
        if (!"0".equals(code.getAsString())) {
            JsonElement message = response.get("msg");
            throw new SmsException("business", string(message) ? message.getAsString() : "SMS error " + code,
                    status, response, body);
        }
        JsonElement data = response.get("data");
        switch (endpoint) {
            case "send-sms-single":
            case "send-sms-batch":
                JsonElement id = response.get("msg_id");
                if (!string(id) && !(id != null && id.isJsonPrimitive() && id.getAsJsonPrimitive().isNumber()
                        && id.getAsString().matches("-?[0-9]+"))) break;
                response.addProperty("msg_id", id.getAsString());
                if ("send-sms-single".equals(endpoint)) return response;
                JsonElement failures = response.get("failed_data");
                if (failures == null) break;
                if (failures.isJsonArray() && failures.getAsJsonArray().size() == 0) {
                    response.add("failed_data", new JsonObject());
                } else if (!failures.isJsonObject()) {
                    break;
                } else if (failures.getAsJsonObject().size() > 0) {
                    throw new SmsException("batch", "One or more recipients failed", status, response, body);
                }
                return response;
            case "balance":
                if (data != null && data.isJsonObject() && string(data.getAsJsonObject().get("balance"))) {
                    return response;
                }
                break;
            case "report":
            case "get-reply":
                if (data == null || !data.isJsonPrimitive() || !data.getAsJsonPrimitive().isString()) break;
                try {
                    response.add("records", Records.parse(data.getAsString(), "report".equals(endpoint)));
                } catch (SmsException e) {
                    throw new SmsException("protocol", e.getMessage(), status, response, body);
                }
                return response;
            default:
                throw new AssertionError(endpoint);
        }
        throw new SmsException("protocol", "Invalid SMS response data", status, response, body);
    }

    private static boolean string(JsonElement value) {
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isString()
                && !value.getAsString().isEmpty();
    }
}
