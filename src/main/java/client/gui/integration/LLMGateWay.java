package main.java.client.gui.integration;

import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.URI;
import java.time.Duration;
import java.util.logging.Level;
import java.util.logging.Logger;

public class LLMGateWay {
    private static final Logger logger = Logger.getLogger(LLMGateWay.class.getName());

    private static final String PYTHON_SERVER_URL = "http://127.0.0.1:8000/api/search/stream";
    private final HttpClient httpClient;

    public LLMGateWay() {
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .build();
    }

    /**
     * Sends a query to the Python server and returns a raw JSON string
     * matching the full UI component schema: { "type": "...", "props": { ... } }
     * The caller (Controller) passes this directly to UiComponentFactory.create().
     */
    public String sendQuery(String query) throws Exception {
        String safeQuery = escapeJson(query);
        String jsonPayload = "{\"query\":\"" + safeQuery + "\"}";

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(PYTHON_SERVER_URL))
                .version(HttpClient.Version.HTTP_1_1)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(jsonPayload))
                .build();

        try {
            HttpResponse<String> response = httpClient.send(request,
                    HttpResponse.BodyHandlers.ofString());

//            DEBUG
//            System.out.println("=== RAW JSON TO FACTORY ===");
//            System.out.println(response.body());
//            System.out.println("===========================");

            if (response.statusCode() == 200) {
                return sanitizeResponse(response.body());
            } else {
                logger.log(Level.WARNING, "FastAPI returned non-200 status: {0}",
                        response.statusCode());
                return buildAlert("Server Error",
                        "FastAPI returned HTTP code: " + response.statusCode(), "ERROR");
            }
        } catch (Exception e) {
            return buildAlert("Connection Error",
                    "Cannot connect to LLM gateway. Error: " + e.getMessage(), "ERROR");
        }
    }

    /**
     * Sanitizes the raw response body from FastAPI.
     *
     * The model should always return a JSON object like:
     *   { "type": "alert",  "props": { ... } }
     *   { "type": "tabs",   "props": { ... } }
     *   { "type": "table",  "props": { ... } }
     *   etc.
     *
     * This method strips any accidental markdown fences the model may have
     * added, then returns the clean JSON string as-is for UiComponentFactory.
     *
     * It does NOT re-wrap or re-parse the JSON — doing so was the bug
     * that caused only "alert" components to ever render.
     */
    private String sanitizeResponse(String rawBody) {
        if (rawBody == null || rawBody.isBlank()) {
            return buildAlert("Empty Response", "The server returned an empty response.", "WARNING");
        }

        // Strip markdown code fences the model sometimes adds despite instructions
        String cleaned = rawBody.trim()
                .replaceAll("(?s)^```json\\s*", "")
                .replaceAll("(?s)^```\\s*",     "")
                .replaceAll("```\\s*$",          "")
                .trim();

        // Validate it looks like a JSON object before returning
        if (cleaned.startsWith("{") && cleaned.endsWith("}")) {
            // Check it has a "type" field — if not, it's not a component JSON
            if (cleaned.contains("\"type\"")) {
                return cleaned; // Pass through directly to UiComponentFactory
            }
        }

        // Fallback: something unexpected came back — wrap it in an alert
        logger.log(Level.WARNING, "Unexpected response format, wrapping in alert: {0}", cleaned);
        return buildAlert("AI Response", stripMarkdown(cleaned), "INFO");
    }

    // ── Helpers ──────────────────────────────────────────────────────────────

    /**
     * Builds a minimal alert JSON as a safe fallback.
     * Only used for error/connection cases — not for normal model responses.
     */
    private String buildAlert(String title, String message, String variant) {
        return String.format(
                "{\"type\":\"alert\",\"props\":{\"title\":\"%s\",\"message\":\"%s\",\"variant\":\"%s\"}}",
                escapeJson(title),
                escapeJson(message),
                escapeJson(variant)
        );
    }

    /**
     * Strips markdown from plain-text fallback messages only.
     * NOT applied to structured JSON responses.
     */
    private String stripMarkdown(String text) {
        return text
                .replaceAll("```[\\s\\S]*?```", "")
                .replaceAll("`([^`]*)`", "$1")
                .replaceAll("(?m)^#{1,6}\\s*", "")
                .replaceAll("\\*\\*([^*]*)\\*\\*", "$1")
                .replaceAll("\\*([^*]*)\\*", "$1")
                .replaceAll("(?m)^[*-]\\s+", "• ")
                .replaceAll("\\n{3,}", "\n\n")
                .trim();
    }

    /** Escapes special characters for embedding inside a JSON string value. */
    private String escapeJson(String value) {
        if (value == null) return "";
        return value
                .replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\n", "\\n")
                .replace("\r", "\\r")
                .replace("\t", "\\t");
    }
}

//package main.java.client.gui.integration;
//
//import java.net.http.HttpClient;
//import java.net.http.HttpRequest;
//import java.net.http.HttpResponse;
//import java.net.URI;
//import java.time.Duration;
//import java.util.logging.Level;
//import java.util.logging.Logger;
//
//public class LLMGateWay {
//    private static final Logger logger = Logger.getLogger(LLMGateWay.class.getName());
//
//    // Python FastAPI server endpoint
//    private static final String PYTHON_SERVER_URL = "http://127.0.0.1:8000/api/search";
//    private final HttpClient httpClient;
//
//    public LLMGateWay() {
//        // Initialize Java HttpClient with connection timeout to prevent hanging requests
//        this.httpClient = HttpClient.newBuilder()
//                .connectTimeout(Duration.ofSeconds(10))
//                .build();
//    }
//
//    /**
//     * Sends a search query to the Python server and returns a JSON string for UiAlertFactory.
//     *
//     * @param query The search text entered by the user
//     * @return Raw JSON string containing title, message, and variant fields
//     */
//    public String sendQuery(String query) throws Exception {
//        // 1. Escape special characters to prevent JSON payload corruption
//        String safeQuery = query
//                .replace("\\", "\\\\")
//                .replace("\"", "\\\"")
//                .replace("\n", "\\n")
//                .replace("\r", "\\r")
//                .replace("\t", "\\t");
//
//        // 2. Build the JSON payload to send to FastAPI
//        String jsonPayload = "{\"query\":\"" + safeQuery + "\"}";
//
//        // 3. Configure and send the HTTP POST request
//        HttpRequest request = HttpRequest.newBuilder()
//                .uri(URI.create(PYTHON_SERVER_URL))
//                .version(HttpClient.Version.HTTP_1_1)
//                .header("Content-Type", "application/json")
//                .POST(HttpRequest.BodyPublishers.ofString(jsonPayload))
//                .build();
//
//        try {
//            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
//
//            if (response.statusCode() == 200) {
//                // 4. Strip markdown from the message field before returning to Controller
//                return sanitizeResponse(response.body());
//            } else {
//                logger.log(Level.WARNING, "FastAPI returned non-200 status: {0}", response.statusCode());
//                return buildAlert("Server Error",
//                        "FastAPI returned HTTP code: " + response.statusCode(), "ERROR");
//            }
//        } catch (Exception e ) {
//            return buildAlert("Connection Error",
//                    "Cant not connect to LLM gateway. Error: " + e.getMessage(), "ERROR");
//        }
//    }
//
////    /**
////     * Parses the JSON response from Python and strips any markdown
////     * from the message field so JavaFX renders plain readable text.
////     *
////     * @param rawBody Raw JSON string from FastAPI
////     * @return Sanitized JSON string safe for UiAlertFactory
////     */
////    private String sanitizeResponse(String rawBody) {
////        try {
////            // Extract the "message" value using simple string parsing (no external lib needed)
////            String message = extractJsonField(rawBody, "message");
////            String title   = extractJsonField(rawBody, "title");
////            String variant = extractJsonField(rawBody, "variant");
////
////            // Strip markdown syntax from the message
////            String cleanMessage = stripMarkdown(message);
////
////            // Rebuild a clean JSON string
////            return buildAlert(title, cleanMessage, variant);
////        } catch (Exception e) {
////            // Fallback: strip markdown from the entire raw body and wrap it
////            logger.log(Level.WARNING, "Failed to parse JSON response, falling back to raw body", e);
////            return buildAlert("AI Response", stripMarkdown(rawBody), "INFO");
////        }
////    }
//    private String sanitizeResponse(String rawBody) {
//        try {
//            String message = extractJsonField(rawBody, "message");
//            String title   = extractJsonField(rawBody, "title");
//            String variant = extractJsonField(rawBody, "variant");
//
//            // Unescape JSON escape sequences FIRST, then strip markdown
//            String unescapedMessage = unescapeJson(message);
//            String cleanMessage     = stripMarkdown(unescapedMessage);
//
//            return buildAlert(title, cleanMessage, variant);
//        } catch (Exception e) {
//            logger.log(Level.WARNING, "Failed to parse JSON response, falling back to raw body", e);
//            return buildAlert("AI Response", stripMarkdown(unescapeJson(rawBody)), "INFO");
//        }
//    }
//
//    /**
//     * Converts JSON escape sequences back to real characters
//     * so markdown regex patterns can match correctly.
//     *
//     * @param text JSON-escaped string
//     * @return Human-readable unescaped string
//     */
//    private String unescapeJson(String text) {
//        return text
//                .replace("\\n", "\n")   // Newline
//                .replace("\\r", "\r")   // Carriage return
//                .replace("\\t", "\t")   // Tab
//                .replace("\\\"", "\"")  // Quote
//                .replace("\\\\", "\\"); // Backslash (must be last)
//    }
//
//    /**
//     * Removes common markdown syntax so text renders cleanly in plain JavaFX labels.
//     *
//     * @param text Raw text possibly containing markdown
//     * @return Plain text with markdown stripped
//     */
//    private String stripMarkdown(String text) {
//        return text
//                .replaceAll("```[\\s\\S]*?```", "")      // Remove fenced code blocks
//                .replaceAll("`([^`]*)`", "$1")            // Remove inline code
//                .replaceAll("(?m)^#{1,6}\\s*", "")       // Remove # headers
//                .replaceAll("\\*\\*([^*]*)\\*\\*", "$1") // Remove **bold**
//                .replaceAll("\\*([^*]*)\\*", "$1")        // Remove *italic*
//                .replaceAll("(?m)^[*-]\\s+", "• ")       // Convert bullet points to •
//                .replaceAll("\\n{3,}", "\n\n")            // Collapse excessive blank lines
//                .trim();
//    }
//
//    /**
//     * Extracts a string field value from a flat JSON object without external libraries.
//     *
//     * @param json  Raw JSON string
//     * @param field Field name to extract
//     * @return Field value, or empty string if not found
//     */
//    private String extractJsonField(String json, String field) {
//        String key = "\"" + field + "\"";
//        int keyIndex = json.indexOf(key);
//        if (keyIndex == -1) return "";
//
//        int colonIndex = json.indexOf(":", keyIndex);
//        int quoteStart = json.indexOf("\"", colonIndex + 1);
//        int quoteEnd   = json.indexOf("\"", quoteStart + 1);
//
//        // Handle escaped quotes inside the value
//        while (quoteEnd > 0 && json.charAt(quoteEnd - 1) == '\\') {
//            quoteEnd = json.indexOf("\"", quoteEnd + 1);
//        }
//
//        return quoteEnd > quoteStart
//                ? json.substring(quoteStart + 1, quoteEnd)
//                : "";
//    }
//
//    /**
//     * Builds a safe JSON alert string compatible with UiAlertFactory.
//     *
//     * @param title   Alert title
//     * @param message Alert body text
//     * @param variant Alert type: INFO | SUCCESS | WARNING | ERROR
//     * @return JSON string ready for UiAlertFactory.create()
//     */
//    private String buildAlert(String title, String message, String variant) {
//        return String.format(
//                "{\"title\":\"%s\",\"message\":\"%s\",\"variant\":\"%s\"}",
//                escapeJson(title),
//                escapeJson(message),
//                escapeJson(variant)
//        );
//    }
//
//    /**
//     * Escapes special characters in a string to keep JSON valid.
//     *
//     * @param value Raw string value
//     * @return JSON-safe escaped string
//     */
//    private String escapeJson(String value) {
//        return value
//                .replace("\\", "\\\\")
//                .replace("\"", "\\\"")
//                .replace("\n", "\\n")
//                .replace("\r", "\\r")
//                .replace("\t", "\\t");
//    }
//}
