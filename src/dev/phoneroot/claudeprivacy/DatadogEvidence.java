package dev.phoneroot.claudeprivacy;

import android.util.JsonReader;
import android.util.JsonToken;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashSet;
import java.util.Set;

/** Fixed field names from verified Datadog uploads. Values are never returned or stored. */
final class DatadogEvidence {
    private static final int MAX_BYTES = 512 * 1024;
    private static final int MAX_RECORDS = 128;

    private DatadogEvidence() {}

    static Set<String> categories(byte[] bytes, boolean rum) {
        Set<String> result = new LinkedHashSet<>();
        int limit = Math.min(bytes.length, MAX_BYTES);
        int start = 0;
        int records = 0;
        int end = 0;
        for (; end <= limit && records < MAX_RECORDS; end++) {
            if (end != limit && bytes[end] != '\n') continue;
            if (end == limit && limit != bytes.length) break;
            if (end > start) {
                records++;
                try (JsonReader reader = new JsonReader(new InputStreamReader(
                        new ByteArrayInputStream(bytes, start, end - start), StandardCharsets.UTF_8))) {
                    Set<String> record = new LinkedHashSet<>();
                    readRecord(reader, rum, record, true);
                    if (reader.peek() == JsonToken.END_DOCUMENT) result.addAll(record);
                    else result.add("DD_SCAN_INCOMPLETE");
                } catch (IOException | IllegalStateException malformed) {
                    result.add("DD_SCAN_INCOMPLETE");
                }
            }
            start = end + 1;
        }
        if (start < bytes.length) result.add("DD_SCAN_INCOMPLETE");
        return result;
    }

    private static void readRecord(JsonReader reader, boolean rum, Set<String> found,
                                   boolean outer) throws IOException {
        if (reader.peek() != JsonToken.BEGIN_OBJECT) {
            reader.skipValue();
            return;
        }
        reader.beginObject();
        while (reader.hasNext()) {
            String key = reader.nextName();
            if (rum) {
                switch (key) {
                    case "session": fields(reader, "DD_SESSION", found); break;
                    case "view": fields(reader, "DD_VIEW", found); break;
                    case "action": fields(reader, "DD_ACTION", found); break;
                    case "usr": fields(reader, "DD_USER", found); break;
                    case "account": fields(reader, "DD_ACCOUNT", found); break;
                    case "type": rumType(reader, found); break;
                    default: reader.skipValue();
                }
            } else {
                switch (key) {
                    case "trace_id": recordId(reader, "DD_TRACE", found); break;
                    case "span_id": recordId(reader, "DD_SPAN", found); break;
                    case "parent_id": recordId(reader, "DD_PARENT", found); break;
                    case "spans":
                        if (outer && reader.peek() == JsonToken.BEGIN_ARRAY) {
                            reader.beginArray();
                            int count = 0;
                            while (reader.hasNext()) {
                                if (++count <= MAX_RECORDS) readRecord(reader, false, found, false);
                                else { reader.skipValue(); found.add("DD_SCAN_INCOMPLETE"); }
                            }
                            reader.endArray();
                        } else reader.skipValue();
                        break;
                    default: reader.skipValue();
                }
            }
        }
        reader.endObject();
    }

    private static void fields(JsonReader reader, String result, Set<String> found) throws IOException {
        if (reader.peek() != JsonToken.BEGIN_OBJECT) {
            reader.skipValue();
            return;
        }
        reader.beginObject();
        while (reader.hasNext()) {
            if ("id".equals(reader.nextName())) recordId(reader, result, found);
            else reader.skipValue();
        }
        reader.endObject();
    }

    private static void recordId(JsonReader reader, String result, Set<String> found) throws IOException {
        JsonToken type = reader.peek();
        if ("DD_ACTION".equals(result) && type == JsonToken.BEGIN_ARRAY) {
            reader.beginArray();
            while (reader.hasNext()) {
                JsonToken entry = reader.peek();
                if (entry == JsonToken.STRING || entry == JsonToken.NUMBER) found.add(result);
                reader.skipValue();
            }
            reader.endArray();
            return;
        }
        if (type == JsonToken.STRING || type == JsonToken.NUMBER) found.add(result);
        reader.skipValue();
    }

    private static void rumType(JsonReader reader, Set<String> found) throws IOException {
        if (reader.peek() != JsonToken.STRING) {
            reader.skipValue();
            return;
        }
        switch (reader.nextString()) {
            case "view": found.add("DD_VIEW_EVENT"); break;
            case "action": found.add("DD_ACTION_EVENT"); break;
            case "resource": found.add("DD_RESOURCE_EVENT"); break;
            case "error": found.add("DD_ERROR_EVENT"); break;
            default: break;
        }
    }
}
