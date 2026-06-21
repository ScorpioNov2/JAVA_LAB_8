package main.java.client.gui.integration;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * LLMGatewayStream
 * <p>
 * Streams token-by-token from the Python FastAPI SSE endpoint.
 * <p>
 * Python endpoint must respond with Content-Type: text/event-stream
 * and send chunks in this format:
 * <p>
 * data: {"token": "{"}\n\n
 * data: {"token": "\"type\""}\n\n
 * data: {"token": ":\"alert\""}\n\n
 * ...
 * data: [DONE]\n\n
 * <p>
 * Or simpler — raw token text per line:
 * data: {\n\n
 * data: "type"\n\n
 * data: [DONE]\n\n
 * <p>
 * This class:
 * 1. Opens an HTTP connection to the SSE endpoint.
 * 2. Calls onToken(chunk) for every token received — use this to update UI live.
 * 3. Accumulates all tokens into a full string.
 * 4. On [DONE], strips markdown fences, validates JSON, calls onComplete(json).
 * 5. On error, calls onError(message).
 * <p>
 * Usage (from Controller, always on a background thread):
 * <p>
 * LLMGatewayStream stream = new LLMGatewayStream();
 * stream.sendQuery(
 * query,
 * token  -> Platform.runLater(() -> appendToStreamingLabel(token)),
 * json   -> Platform.runLater(() -> renderComponent(json)),
 * error  -> Platform.runLater(() -> showError(error))
 * );
 */
public class LLMGatewayStream {

    private static final Logger logger = Logger.getLogger(LLMGatewayStream.class.getName());

    private static final String STREAM_URL = "http://127.0.0.1:8000/api/stream";
    private static final int CONNECT_TIMEOUT_MS = 10_000;
    private static final int READ_TIMEOUT_MS = 60_000;
    private static final String DONE_SIGNAL = "[DONE]";

    // ─────────────────────────────────────────────────────────────────────────
    // Public API
    // ─────────────────────────────────────────────────────────────────────────

    /**
     * Sends a query and streams the response token-by-token.
     * This method BLOCKS until the stream is complete or an error occurs.
     * Always call it from a background thread (e.g. ExecutorService).
     *
     * @param query      User's input text
     * @param onToken    Called for each token chunk as it arrives (for live preview)
     * @param onComplete Called once with the full assembled JSON when stream ends
     * @param onError    Called with a human-readable error message on failure
     */
    public void sendQuery(
            String query,
            Consumer<String> onToken,
            Consumer<String> onComplete,
            Consumer<String> onError
    ) {
        HttpURLConnection conn = null;
        try {
            // 1. Build connection
            URL url = URI.create(STREAM_URL).toURL();
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("POST");
            conn.setDoOutput(true);
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setRequestProperty("Content-Type", "application/json");
            conn.setRequestProperty("Accept", "text/event-stream");
            conn.setRequestProperty("Cache-Control", "no-cache");

            // 2. Write body
            String body = "{\"query\":\"" + escapeJson(query) + "\"}";
            conn.getOutputStream().write(body.getBytes(StandardCharsets.UTF_8));
            conn.getOutputStream().flush();

            // 3. Check HTTP status
            int status = conn.getResponseCode();
            if (status != 200) {
                onError.accept("Server returned HTTP " + status);
                return;
            }

            // 4. Read SSE stream line by line
            StringBuilder fullResponse = new StringBuilder();

            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {

                String line;
                while ((line = reader.readLine()) != null) {

                    // SSE lines start with "data: "
                    if (!line.startsWith("data:")) continue;

                    String payload = line.substring(5).trim(); // strip "data: "

                    // Stream finished
                    if (DONE_SIGNAL.equals(payload)) break;

                    // Extract token from payload
                    // Supports two formats from Python:
                    //   Format A (JSON):  {"token": "..."}
                    //   Format B (plain): the raw token text directly
                    String token = extractToken(payload);
                    if (token.isEmpty()) continue;

                    fullResponse.append(token);

                    // Notify caller for live preview
                    if (onToken != null) {
                        onToken.accept(token);
                    }
                }
            }

            // 5. Sanitize and deliver complete JSON
            String json = sanitizeResponse(fullResponse.toString());
            onComplete.accept(json);

        } catch (Exception e) {
            logger.log(Level.SEVERE, "Stream error", e);
            onError.accept("Stream failed: " + e.getMessage());
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Token extraction
    // ─────────────────────────────────────────────────────────────────────────

    /**
     * Extracts the token string from an SSE data payload.
     * <p>
     * Handles two formats:
     * {"token": "hello"}   → returns "hello"
     * hello                → returns "hello" as-is
     */
    private String extractToken(String payload) {
        if (payload.startsWith("{") && payload.contains("\"token\"")) {
            // Format A: {"token": "..."}
            int start = payload.indexOf("\"token\"");
            int colon = payload.indexOf(":", start);
            int q1 = payload.indexOf("\"", colon + 1);
            if (q1 == -1) return "";
            int q2 = q1 + 1;
            StringBuilder sb = new StringBuilder();
            while (q2 < payload.length()) {
                char c = payload.charAt(q2);
                if (c == '\\' && q2 + 1 < payload.length()) {
                    char next = payload.charAt(q2 + 1);
                    sb.append(switch (next) {
                        case '"' -> '"';
                        case '\\' -> '\\';
                        case 'n' -> '\n';
                        case 'r' -> '\r';
                        case 't' -> '\t';
                        default -> next;
                    });
                    q2 += 2;
                } else if (c == '"') {
                    break;
                } else {
                    sb.append(c);
                    q2++;
                }
            }
            return sb.toString();
        }

        // Format B: raw token text
        return payload;
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Sanitize (same logic as LLMGateWay)
    // ─────────────────────────────────────────────────────────────────────────

    //    private String sanitize(String raw) {
//        if (raw == null || raw.isBlank()) {
//            return buildAlert("Empty Response", "The server returned an empty response.", "WARNING");
//        }
//
//        String cleaned = raw.trim()
//                .replaceAll("(?s)^```json\\s*", "")
//                .replaceAll("(?s)^```\\s*",     "")
//                .replaceAll("```\\s*$",          "")
//                .trim();
//
//        if (cleaned.startsWith("{") && cleaned.endsWith("}") && cleaned.contains("\"type\"")) {
//            return cleaned;
//        }
//
//        logger.warning("Unexpected stream response format, wrapping in alert");
//        return buildAlert("AI Response", cleaned.replaceAll("[`*#]", "").trim(), "INFO");
//    }
    private String sanitizeResponse(String rawBody) {
        if (rawBody == null || rawBody.isBlank()) {
            return buildAlert("Empty Response", "The server returned an empty response.", "WARNING");
        }

        // Strip markdown code fences the model sometimes adds despite instructions
        String cleaned = rawBody.trim()
                .replaceAll("(?s)^```json\\s*", "")
                .replaceAll("(?s)^```\\s*", "")
                .replaceAll("```\\s*$", "")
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

    private String buildAlert(String title, String message, String variant) {
        return String.format(
                "{\"type\":\"alert\",\"props\":{\"title\":\"%s\",\"message\":\"%s\",\"variant\":\"%s\"}}",
                escapeJson(title), escapeJson(message), escapeJson(variant)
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
