package main.java.client.gui.integration;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * IncrementalJsonParser
 *
 * Parses a JSON string CHARACTER BY CHARACTER as tokens stream in.
 * Fires callbacks the moment a meaningful sub-object is complete —
 * without waiting for the full JSON to arrive.
 *
 * ── What it tracks ────────────────────────────────────────────────────────
 *
 * Given this JSON arriving token by token:
 *
 *   {"type":"table","props":{"columns":[
 *     {"id":"name","label":"Name","width":160},   ← fires onColumn("name","Name",160)
 *     {"id":"role","label":"Role","width":130}    ← fires onColumn("role","Role",130)
 *   ],"rows":[
 *     {"name":"Alice","role":"Admin"},             ← fires onRow({name=Alice,role=Admin})
 *     {"name":"Bob",  "role":"Dev"}               ← fires onRow({name=Bob,  role=Dev})
 *   ]}}
 *
 * ── Supported component types ─────────────────────────────────────────────
 *
 *   table        → onColumn(id, label, width) + onRow(Map<col,value>)
 *   tabs         → onTab(label, contentType, contentJson)
 *   input_form   → onField(id, label, placeholder, type)
 *   diff         → onDiffLine(type, content)
 *   checkbox_group / radio_group / select → onOption(id, label, checked)
 *   alert        → onAlertReady(title, message, variant)
 *   slider       → onSliderReady(label, min, max, value)
 *
 * ── Usage ─────────────────────────────────────────────────────────────────
 *
 *   IncrementalJsonParser parser = new IncrementalJsonParser();
 *
 *   parser.onTypeDetected(type -> Platform.runLater(() -> showSkeleton(type)));
 *
 *   parser.onItem((itemType, json) -> Platform.runLater(() -> {
 *       switch (itemType) {
 *           case "column" -> tableView.addColumn(json);
 *           case "row"    -> tableView.addRow(json);
 *           case "tab"    -> tabPane.addTab(json);
 *           case "field"  -> form.addField(json);
 *           case "line"   -> diff.addLine(json);
 *           case "option" -> list.addOption(json);
 *       }
 *   }));
 *
 *   parser.onComplete(fullJson -> Platform.runLater(() -> finalizeComponent(fullJson)));
 *
 *   // Feed tokens as they arrive:
 *   streamGateway.sendQuery(query,
 *       token -> parser.feed(token),
 *       parser::complete,
 *       parser::error
 *   );
 */
public class IncrementalJsonParser {

    // ── Callbacks ─────────────────────────────────────────────────────────────

    /** Fired once when "type" value is determined (after ~16 chars). */
    private Consumer<String> onTypeDetected;

    /**
     * Fired each time a sub-item completes.
     * First arg = item category: "column", "row", "tab", "field", "line", "option"
     * Second arg = raw JSON string of that item: {"id":"name","label":"Name",...}
     */
    private BiConsumer<String, String> onItem;

    /** Fired when stream ends with the full assembled JSON. */
    private Consumer<String> onComplete;

    /** Fired on any error. */
    private Consumer<String> onError;

    // ── Internal state ────────────────────────────────────────────────────────

    private final StringBuilder fullResponse = new StringBuilder();
    private String detectedType = null;

    // Tracks which JSON array we are currently inside
    // e.g. "columns", "rows", "tabs", "fields", "lines", "options"
    private String currentArray = null;

    // Buffer for the current array item being assembled
    private final StringBuilder itemBuffer = new StringBuilder();
    private int itemDepth = 0;         // brace depth inside current item
    private boolean inItem = false;    // true when between { ... } of an item
    private boolean inString = false;  // true when inside a JSON string
    private boolean escaped = false;   // true after a backslash inside a string

    // ── Public API ────────────────────────────────────────────────────────────

    public IncrementalJsonParser onTypeDetected(Consumer<String> cb)        { this.onTypeDetected = cb; return this; }
    public IncrementalJsonParser onItem(BiConsumer<String, String> cb)      { this.onItem = cb;         return this; }
    public IncrementalJsonParser onComplete(Consumer<String> cb)            { this.onComplete = cb;     return this; }
    public IncrementalJsonParser onError(Consumer<String> errorCb)          { this.onError = errorCb;   return this; }

    /**
     * Feed a token (one or more characters) from the stream.
     * Called for each token as it arrives from LLMGatewayStream.
     */
    public void feed(String token) {
        fullResponse.append(token);

        // Step 1: detect type as early as possible
        if (detectedType == null && fullResponse.length() >= 16) {
            detectedType = extractTypeEarly(fullResponse.toString());
            if (detectedType != null && onTypeDetected != null) {
                onTypeDetected.accept(detectedType);
            }
        }

        // Step 2: parse token char by char for item boundaries
        if (detectedType != null) {
            for (char c : token.toCharArray()) {
                parseChar(c);
            }
        }
    }

    /**
     * Called by LLMGatewayStream.onComplete — delivers the sanitized full JSON.
     */
    public void complete(String fullJson) {
        if (onComplete != null) {
            onComplete.accept(fullJson);
        }
    }

    /**
     * Called by LLMGatewayStream.onError.
     */
    public void error(String message) {
        if (onError != null) {
            onError.accept(message);
        }
    }

    // ── Core char-by-char parser ──────────────────────────────────────────────

    /**
     * State machine that tracks:
     *   - which array key we are inside (columns / rows / tabs / fields / lines / options)
     *   - when an item object { ... } starts and ends
     *   - string literal boundaries (to ignore structural chars inside strings)
     */
    private void parseChar(char c) {

        // ── String tracking ───────────────────────────────────────────────────
        if (escaped) {
            escaped = false;
            if (inItem) itemBuffer.append(c);
            return;
        }
        if (c == '\\' && inString) {
            escaped = true;
            if (inItem) itemBuffer.append(c);
            return;
        }
        if (c == '"') {
            inString = !inString;
            if (inItem) itemBuffer.append(c);
            return;
        }
        if (inString) {
            if (inItem) itemBuffer.append(c);
            // Also scan string content to detect array key names like "columns":
            // This is handled by the full string scan below in detectArrayContext()
            return;
        }

        // ── Array context detection ───────────────────────────────────────────
        // We re-scan the last ~30 chars of fullResponse for array key patterns
        // This is cheap and avoids complex key-tracking state
        if (c == '[' && !inItem) {
            currentArray = detectArrayContext(fullResponse.toString());
        }
        if (c == ']' && !inItem) {
            currentArray = null;
        }

        // ── Item boundary tracking ────────────────────────────────────────────
        if (c == '{') {
            if (currentArray != null && !inItem) {
                // Starting a new item inside a known array
                inItem = true;
                itemDepth = 1;
                itemBuffer.setLength(0);
                itemBuffer.append(c);
            } else if (inItem) {
                itemDepth++;
                itemBuffer.append(c);
            }
            return;
        }

        if (c == '}') {
            if (inItem) {
                itemDepth--;
                itemBuffer.append(c);
                if (itemDepth == 0) {
                    // Item complete — fire callback
                    String itemJson = itemBuffer.toString();
                    String category = arrayToCategory(currentArray);
                    if (onItem != null && category != null) {
                        onItem.accept(category, itemJson);
                    }
                    inItem = false;
                    itemBuffer.setLength(0);
                }
            }
            return;
        }

        if (inItem) {
            itemBuffer.append(c);
        }
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    /**
     * Scans the last 40 chars of accumulated JSON to find the most recent
     * array key. Called when '[' is encountered outside an item.
     *
     * Patterns matched:
     *   "columns":[   "rows":[   "tabs":[   "fields":[
     *   "lines":[     "options":[ "tabs":[
     */
    private String detectArrayContext(String so_far) {
        // Look at last 40 chars for a known array key followed by [
        int len = so_far.length();
        String tail = so_far.substring(Math.max(0, len - 40));

        if (tail.contains("\"columns\""))  return "columns";
        if (tail.contains("\"rows\""))     return "rows";
        if (tail.contains("\"tabs\""))     return "tabs";
        if (tail.contains("\"fields\""))   return "fields";
        if (tail.contains("\"lines\""))    return "lines";
        if (tail.contains("\"options\""))  return "options";

        return null; // unknown array — don't track items
    }

    /**
     * Maps array key name → item category string passed to onItem callback.
     */
    private String arrayToCategory(String arrayKey) {
        if (arrayKey == null) return null;
        return switch (arrayKey) {
            case "columns"  -> "column";
            case "rows"     -> "row";
            case "tabs"     -> "tab";
            case "fields"   -> "field";
            case "lines"    -> "line";
            case "options"  -> "option";
            default         -> null;
        };
    }

    /**
     * Extracts the "type" value from the first ~30 chars of accumulated JSON.
     * Returns null if not yet determinable.
     */
    private String extractTypeEarly(String partial) {
        int typeIdx = partial.indexOf("\"type\"");
        if (typeIdx == -1) return null;
        int colon = partial.indexOf(":", typeIdx);
        if (colon == -1) return null;
        int q1 = partial.indexOf("\"", colon + 1);
        if (q1 == -1) return null;
        int q2 = partial.indexOf("\"", q1 + 1);
        if (q2 == -1) return null;
        return partial.substring(q1 + 1, q2).toLowerCase();
    }
}
