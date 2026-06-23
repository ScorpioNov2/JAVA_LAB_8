package main.java.client.gui.factory;

import javafx.application.Platform;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.stage.Window;
import main.java.client.gui.components.alert.AlertVariant;
import main.java.client.gui.components.alert.UiAlert;
import main.java.client.gui.components.alert_dialog.UiAlertDialog;
import main.java.client.gui.components.button.ButtonVariant;
import main.java.client.gui.components.button.UiButton;
import main.java.client.gui.components.card.UiCard;
import main.java.client.gui.components.checkbox.UiCheckbox;
import main.java.client.gui.components.input.UiInputGroup;
import main.java.client.gui.components.progress.UiProgress;
import main.java.client.gui.components.radio_group.UiRadioGroup;
import main.java.client.gui.components.select.UiSelect;
import main.java.client.gui.components.slider.UiSlider;
import main.java.client.gui.components.table.UiTable;
import main.java.client.gui.components.tabs.UiTabs;
import main.java.client.gui.components.textarea.UiTextarea;
import main.java.client.gui.components.toast.ToastVariant;
import main.java.client.gui.components.toast.UiToast;

import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.*;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * UiComponentFactory
 *
 * Parses the JSON response from the Python LLM gateway and builds
 * the corresponding JavaFX component for rendering in the UI.
 *
 * Supported component types:
 *   alert, diff, checkbox_group, input_form, alert_dialog,
 *   toast, progress, table, tabs, radio_group, select, slider, file_action
 *
 * Expected JSON envelope from Python:
 * {
 *   "type": "<component_type>",
 *   "props": { ... }
 * }
 */
public class UiComponentFactory {

    private static final Logger logger = Logger.getLogger(UiComponentFactory.class.getName());

    // Allowed base directories for file I/O operations (security whitelist)
    private static final List<String> ALLOWED_FILE_ROOTS = List.of(
            System.getProperty("user.home")
    );

    public UiComponentFactory() {}

    // ─────────────────────────────────────────────────────────────────────────
    // Public entry point
    // ─────────────────────────────────────────────────────────────────────────

    /**
     * Parse a JSON string from the Python LLM and return the matching JavaFX node.
     * Falls back to an ERROR alert if parsing fails or the type is unknown.
     *
     * @param json   Raw JSON string from LLM gateway
     * @param owner  Owner window (needed for dialogs and toasts)
     * @return       A JavaFX Region ready to add to the scene
     */
//    public static Region create(String json, Window owner) {
//        if (json == null || json.isBlank()) {
//            return errorAlert("Empty Response", "Received no data from the AI gateway.");
//        }
//
//        try {
//            String type  = extractField(json, "type");
//            String props = extractObject(json, "props");
//
//            return switch (type.toLowerCase()) {
//                case "alert"          -> buildAlert(props);
//                case "diff"           -> buildDiff(props);
//                case "checkbox_group" -> buildCheckboxGroup(props);
//                case "input_form"     -> buildInputForm(props, owner);
//                case "alert_dialog"   -> buildAlertDialog(props, owner);
//                case "toast"          -> buildToast(props, owner);
//                case "progress"       -> buildProgress(props);
//                case "table"          -> buildTable(props);
//                case "tabs"           -> buildTabs(props, owner);
//                case "radio_group"    -> buildRadioGroup(props);
//                case "select"         -> buildSelect(props);
//                case "slider"         -> buildSlider(props);
//                case "file_action"    -> buildFileAction(props);
//                default               -> errorAlert("Unknown Component",
//                        "Unsupported component type: \"" + type + "\"");
//            };
//
//        } catch (Exception e) {
//            logger.log(Level.SEVERE, "Failed to parse component JSON", e);
//            return errorAlert("Parse Error", "Could not render AI response: " + e.getMessage());
//        }
//    }
    public static Region create(String json, Window owner) {
        // ...
        try {
            String type  = extractField(json, "type");
            String props = extractObject(json, "props");

            // DEBUG
//            System.out.println("TYPE  = [" + type  + "]");
//            System.out.println("PROPS = [" + props.substring(0, Math.min(100, props.length())) + "]");

            return switch (type.toLowerCase()) {
                case "alert"          -> buildAlert(props);
                case "diff"           -> buildDiff(props);
                case "checkbox_group" -> buildCheckboxGroup(props);
                case "input_form"     -> buildInputForm(props, owner);
                case "alert_dialog"   -> buildAlertDialog(props, owner);
                case "toast"          -> buildToast(props, owner);
                case "progress"       -> buildProgress(props);
                case "table"          -> buildTable(props);
                case "tabs"           -> buildTabs(props, owner);
                case "radio_group"    -> buildRadioGroup(props);
                case "select"         -> buildSelect(props);
                case "slider"         -> buildSlider(props);
                case "file_action"    -> buildFileAction(props);
                default               -> errorAlert("Unknown Component",
                        "Unsupported component type: \"" + type + "\"");
            };

        } catch (Exception e) {
            // Print full stack trace instead of getMessage()
//            System.err.println("=== FACTORY EXCEPTION ===");
            e.printStackTrace();
//            System.err.println("=========================");
            return errorAlert("Parse Error", "Could not render AI response: " + e.getMessage());
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 1. Alert
    // ─────────────────────────────────────────────────────────────────────────

    /**
     * Builds a UiAlert from props.
     *
     * Expected props:
     * { "title": "...", "message": "...", "variant": "INFO|SUCCESS|WARNING|ERROR" }
     */
    private static Region buildAlert(String props) {
        String title   = extractField(props, "title");
        String message = extractField(props, "message");
        String variant = extractField(props, "variant");

        AlertVariant av = parseEnum(AlertVariant.class, variant, AlertVariant.INFO);
        return new UiAlert(title, message, av);
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 2. Diff Viewer
    // ─────────────────────────────────────────────────────────────────────────

    /**
     * Builds a code diff view with colored lines (green = added, red = removed).
     *
     * Expected props:
     * { "title": "...", "lines": [{ "type": "added|removed|context", "content": "..." }] }
     */
    private static Region buildDiff(String props) {
        String title = extractField(props, "title");
        List<String> lineObjects = extractArray(props, "lines");

        UiCard card = new UiCard(title, "");

        VBox diffBox = new VBox();
        diffBox.setStyle("-fx-font-family: monospace; -fx-font-size: 13px;");

        for (String lineJson : lineObjects) {
            String type    = extractField(lineJson, "type");
            String content = extractField(lineJson, "content");

            HBox row   = new HBox();
            Label prefix = new Label();
            Label text   = new Label(content);
            text.setWrapText(false);
            text.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(text, Priority.ALWAYS);

            switch (type.toLowerCase()) {
                case "added" -> {
                    prefix.setText("+ ");
                    row.setStyle("-fx-background-color: #1a3a1a; -fx-padding: 1 6 1 6;");
                    prefix.setTextFill(Color.web("#4ade80"));
                    text.setTextFill(Color.web("#4ade80"));
                }
                case "removed" -> {
                    prefix.setText("- ");
                    row.setStyle("-fx-background-color: #3a1a1a; -fx-padding: 1 6 1 6;");
                    prefix.setTextFill(Color.web("#f87171"));
                    text.setTextFill(Color.web("#f87171"));
                }
                default -> {
                    prefix.setText("  ");
                    row.setStyle("-fx-padding: 1 6 1 6;");
                }
            }

            row.getChildren().addAll(prefix, text);
            diffBox.getChildren().add(row);
        }

        ScrollPane scroll = new ScrollPane(diffBox);
        scroll.setFitToWidth(true);
        scroll.setPrefHeight(300);
        scroll.setStyle("-fx-background-color: #0d1117;");

        card.content().getChildren().add(scroll);
        return card;
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 3. Checkbox Group (Survey)
    // ─────────────────────────────────────────────────────────────────────────

    /**
     * Builds a multi-select checkbox survey inside a card.
     *
     * Expected props:
     * { "title": "...", "submit_label": "...",
     *   "options": [{ "id": "...", "label": "...", "checked": false }] }
     */
    private static Region buildCheckboxGroup(String props) {
        String title       = extractField(props, "title");
        String submitLabel = extractField(props, "submit_label");
        List<String> options = extractArray(props, "options");

        UiCard card = new UiCard(title, "");
        VBox group  = new VBox(8);
        List<UiCheckbox> boxes = new ArrayList<>();

        for (String optJson : options) {
            String id      = extractField(optJson, "id");
            String label   = extractField(optJson, "label");
            boolean checked = "true".equalsIgnoreCase(extractField(optJson, "checked"));

            UiCheckbox cb = new UiCheckbox(label);
            cb.setSelected(checked);
            cb.setUserData(id);
            boxes.add(cb);
            group.getChildren().add(cb);
        }

        UiButton submit = new UiButton(submitLabel.isEmpty() ? "Submit" : submitLabel,
                ButtonVariant.DEFAULT);

        // On submit: collect selected IDs and display as alert
        submit.setOnAction(e -> {
            List<String> selected = boxes.stream()
                    .filter(UiCheckbox::isSelected)
                    .map(cb -> (String) cb.getUserData())
                    .toList();
            String result = selected.isEmpty() ? "No options selected." : "Selected: " + String.join(", ", selected);
            UiAlertDialog.info("Survey Result", result);
        });

        card.content().getChildren().addAll(group, submit);
        return card;
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 4. Input Form
    // ─────────────────────────────────────────────────────────────────────────

    /**
     * Builds a dynamic input form with text, textarea, or password fields.
     *
     * Expected props:
     * { "title": "...", "submit_label": "...",
     *   "fields": [{ "id": "...", "label": "...", "placeholder": "...", "type": "text|textarea|password" }] }
     *
     */
    public static Region buildInputForm(String props, Window owner) {
        return buildInputForm(props, owner, null);
    }

    /**
     * Builds a dynamic input form with text, textarea, or password fields.
     *
     * @param onSubmit Optional callback receiving field values as Map<id, value>.
     *                 Pass null to use default dialog display.
     */
    public static Region buildInputForm(String props, Window owner, Consumer<Map<String, String>> onSubmit) {
        String title       = extractField(props, "title");
        String submitLabel = extractField(props, "submit_label");
        List<String> fields = extractArray(props, "fields");

        UiCard card = new UiCard(title, "");
        VBox form   = new VBox(10);
        Map<String, Control> fieldMap = new LinkedHashMap<>();

        for (String fieldJson : fields) {
            String id          = extractField(fieldJson, "id");
            String label       = extractField(fieldJson, "label");
            String placeholder = extractField(fieldJson, "placeholder");
            String type        = extractField(fieldJson, "type");

            Label lbl = new Label(label);
            Control input = switch (type.toLowerCase()) {
                case "textarea" -> new UiTextarea(placeholder);
                case "password" -> {
                    PasswordField pf = new PasswordField();
                    pf.setPromptText(placeholder);
                    yield pf;
                }
                default -> {
                    UiInputGroup inputGroup = new UiInputGroup(placeholder);
                    yield inputGroup.input();
                }
            };

            fieldMap.put(id, input);
            form.getChildren().addAll(lbl, input);
        }

        UiButton submit = new UiButton(submitLabel.isEmpty() ? "Submit" : submitLabel,
                ButtonVariant.DEFAULT);

        submit.setOnAction(e -> {
            Map<String, String> values = new LinkedHashMap<>();
            fieldMap.forEach((id, control) -> {
                String value = switch (control) {
                    case PasswordField pf -> pf.getText();
                    case TextField ig -> ig.getText();
                    case TextArea ta     -> ta.getText();
                    default              -> "";
                };
                values.put(id, value);
            });

            if (onSubmit != null) {
                onSubmit.accept(values);
            } else {
                // Default: show result summary in a dialog
                StringBuilder sb = new StringBuilder();
                values.forEach((k, v) -> sb.append(k).append(": ").append(v).append("\n"));
                UiAlertDialog.info("Form Submitted", sb.toString().trim());
            }
        });

        card.content().getChildren().addAll(form, submit);
        return card;
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 5. Alert Dialog
    // ─────────────────────────────────────────────────────────────────────────

    /**
     * Shows a blocking confirm/cancel modal and returns a placeholder card.
     *
     * Expected props:
     * { "title": "...", "message": "...", "confirm_label": "...", "cancel_label": "...", "variant": "..." }
     */
    private static Region buildAlertDialog(String props, Window owner) {
        String title        = extractField(props, "title");
        String message      = extractField(props, "message");
        String confirmLabel = extractField(props, "confirm_label");

        // Show dialog on FX thread; return a card placeholder immediately
        UiCard card = new UiCard(title, message);
        UiButton trigger = new UiButton(confirmLabel.isEmpty() ? "Confirm" : confirmLabel,
                ButtonVariant.DESTRUCTIVE);

        trigger.setOnAction(e ->
                UiAlertDialog.confirm(title, message, () ->
                        logger.info("Alert dialog confirmed: " + title))
        );

        card.footer().getChildren().add(trigger);
        return card;
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 6. Toast
    // ─────────────────────────────────────────────────────────────────────────

    /**
     * Shows a transient toast notification and returns a minimal placeholder card.
     *
     * Expected props:
     * { "title": "...", "message": "...", "variant": "DEFAULT|SUCCESS|WARNING|ERROR|INFO", "duration_ms": 3000 }
     */
    private static Region buildToast(String props, Window owner) {
        String title   = extractField(props, "title");
        String message = extractField(props, "message");
        String variant = extractField(props, "variant");
        String durStr  = extractField(props, "duration_ms");

        long duration = durStr.isEmpty() ? 3000 : parseLong(durStr, 3000);
        ToastVariant tv = parseEnum(ToastVariant.class, variant, ToastVariant.DEFAULT);

        // Fire toast on FX thread
        if (owner != null) {
            Platform.runLater(() -> UiToast.show(owner, title, message, tv, duration));
        }

        // Return a small info card so the result area isn't blank
        return new UiAlert(title, message,
                parseEnum(AlertVariant.class, variant, AlertVariant.INFO));
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 7. Progress Bar
    // ─────────────────────────────────────────────────────────────────────────

    /**
     * Builds a labeled progress bar.
     *
     * Expected props:
     * { "label": "...", "value": 0.0–1.0, "indeterminate": false }
     */
    private static Region buildProgress(String props) {
        String label         = extractField(props, "label");
        String valueStr      = extractField(props, "value");
        String indetermStr   = extractField(props, "indeterminate");
        boolean indeterminate = "true".equalsIgnoreCase(indetermStr);

        UiProgress progress = new UiProgress();
        progress.setLabel(label);

        if (indeterminate) {
            progress.setIndeterminate();
        } else {
            double value = parseDouble(valueStr, 0.0);
            progress.setProgress(value);
        }

        return progress;
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 8. Data Table
    // ─────────────────────────────────────────────────────────────────────────

    /**
     * Builds a UiTable from column definitions and row data.
     *
     * Expected props:
     * { "columns": [{ "id": "...", "label": "...", "width": 120 }],
     *   "rows":    [{ "<col_id>": "<value>", ... }] }
     */
    private static Region buildTable(String props) {
        List<String> columnDefs = extractArray(props, "columns");
        List<String> rowDefs    = extractArray(props, "rows");

        // Parse column metadata
        record ColMeta(String id, String label, double width) {}
        List<ColMeta> columns = columnDefs.stream().map(col -> new ColMeta(
                extractField(col, "id"),
                extractField(col, "label"),
                parseDouble(extractField(col, "width"), 120)
        )).toList();

        // Parse rows as Map<colId, value>
        List<Map<String, String>> rows = rowDefs.stream().map(row -> {
            Map<String, String> map = new LinkedHashMap<>();
            for (ColMeta col : columns) {
                map.put(col.id(), extractField(row, col.id()));
            }
            return map;
        }).toList();

        UiTable<Map<String, String>> table = new UiTable<>();
        for (ColMeta col : columns) {
            table.addColumn(col.label(), r -> r.getOrDefault(col.id(), ""), col.width());
        }
        table.setItems(rows);
        table.setPrefHeight(Math.min(400, 40 + rows.size() * 35.0));

        return table;
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 9. Tabs
    // ─────────────────────────────────────────────────────────────────────────

    /**
     * Builds a UiTabs layout where each tab's content is another component.
     *
     * Expected props:
     * { "tabs": [{ "label": "...", "content_type": "...", "content": { ... } }] }
     */
    private static Region buildTabs(String props, Window owner) {
        List<String> tabDefs = extractArray(props, "tabs");
        UiTabs tabs = new UiTabs();

        for (String tabJson : tabDefs) {
            String label       = extractField(tabJson, "label");
            String contentType = extractField(tabJson, "content_type");
            String contentObj  = extractObject(tabJson, "content");

            // Recursively build inner component
            String innerJson = "{\"type\":\"" + contentType + "\",\"props\":" + contentObj + "}";
            Region inner = create(innerJson, owner);
            tabs.addTab(label, inner);
        }

        return tabs;
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 10. Radio Group
    // ─────────────────────────────────────────────────────────────────────────

    /**
     * Builds a single-select radio button survey.
     *
     * Expected props:
     * { "title": "...", "options": ["Option A", "Option B"], "submit_label": "..." }
     */
    private static Region buildRadioGroup(String props) {
        String title       = extractField(props, "title");
        String submitLabel = extractField(props, "submit_label");
        List<String> options = extractArrayStrings(props, "options");

        UiCard card = new UiCard(title, "");
        UiRadioGroup<String> rg = new UiRadioGroup<>(options);
        rg.selectFirst();

        UiButton submit = new UiButton(submitLabel.isEmpty() ? "Submit" : submitLabel,
                ButtonVariant.DEFAULT);
        submit.setOnAction(e -> {
            String selected = rg.selected();
            UiAlertDialog.info("Response Recorded",
                    selected == null ? "No option selected." : "You selected: " + selected);
        });

        card.content().getChildren().addAll(rg, submit);
        return card;
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 11. Select Dropdown
    // ─────────────────────────────────────────────────────────────────────────

    /**
     * Builds a labeled dropdown selector.
     *
     * Expected props:
     * { "label": "...", "options": ["A", "B"], "default": "A", "submit_label": "..." }
     */
    private static Region buildSelect(String props) {
        String label       = extractField(props, "label");
        String defaultVal  = extractField(props, "default");
        String submitLabel = extractField(props, "submit_label");
        List<String> options = extractArrayStrings(props, "options");

        UiCard card   = new UiCard(label, "");
        UiSelect<String> select = new UiSelect<>(options);
        if (!defaultVal.isEmpty()) {
            select.getSelectionModel().select(defaultVal);
        } else {
            select.selectFirstIfAny();
        }

        UiButton submit = new UiButton(submitLabel.isEmpty() ? "Confirm" : submitLabel,
                ButtonVariant.DEFAULT);
        submit.setOnAction(e -> {
            String chosen = select.selected();
            UiAlertDialog.info("Selected", chosen == null ? "Nothing selected." : "You chose: " + chosen);
        });

        card.content().getChildren().addAll(select, submit);
        return card;
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 12. Slider
    // ─────────────────────────────────────────────────────────────────────────

    /**
     * Builds a labeled numeric slider.
     *
     * Expected props:
     * { "label": "...", "min": 0, "max": 100, "value": 50, "submit_label": "..." }
     */
    private static Region buildSlider(String props) {
        String label       = extractField(props, "label");
        String submitLabel = extractField(props, "submit_label");
        double min   = parseDouble(extractField(props, "min"),   0);
        double max   = parseDouble(extractField(props, "max"),   100);
        double value = parseDouble(extractField(props, "value"), 50);

        UiCard card   = new UiCard(label, "");
        UiSlider slider = new UiSlider(min, max, value, label);

        UiButton apply = new UiButton(submitLabel.isEmpty() ? "Apply" : submitLabel,
                ButtonVariant.DEFAULT);
        apply.setOnAction(e ->
                UiAlertDialog.info("Value Applied", label + ": " + (int) slider.getValue())
        );

        card.content().getChildren().addAll(slider, apply);
        return card;
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 13. File Read / Write
    // ─────────────────────────────────────────────────────────────────────────

    /**
     * Reads or writes a local file and displays the result as an alert.
     *
     * Expected props (read):
     * { "action": "read", "path": "...", "encoding": "UTF-8" }
     *
     * Expected props (write):
     * { "action": "write", "path": "...", "content": "...", "encoding": "UTF-8", "append": false }
     */
    private static Region buildFileAction(String props) {
        String action   = extractField(props, "action");
        String path     = extractField(props, "path");
        String encoding = extractField(props, "encoding");
        if (encoding.isEmpty()) encoding = "UTF-8";

        if (!isPathAllowed(path)) {
            return errorAlert("Access Denied",
                    "File path is outside the allowed directory: " + path);
        }

        try {
            if ("read".equalsIgnoreCase(action)) {
                String content = Files.readString(Path.of(path), Charset.forName(encoding));
                return new UiAlert("File: " + Path.of(path).getFileName(), content, AlertVariant.INFO);

            } else if ("write".equalsIgnoreCase(action)) {
                String content = extractField(props, "content");
                boolean append = "true".equalsIgnoreCase(extractField(props, "append"));

                if (append) {
                    Files.writeString(Path.of(path), content,
                            Charset.forName(encoding), StandardOpenOption.APPEND, StandardOpenOption.CREATE);
                } else {
                    Files.writeString(Path.of(path), content,
                            Charset.forName(encoding), StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
                }
                return new UiAlert("File Saved",
                        "Written to: " + path, AlertVariant.SUCCESS);

            } else {
                return errorAlert("Unknown Action", "Unsupported file action: " + action);
            }

        } catch (IOException e) {
            logger.log(Level.WARNING, "File I/O error", e);
            return errorAlert("File Error", e.getMessage());
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Security helpers
    // ─────────────────────────────────────────────────────────────────────────

    /**
     * Checks whether a file path is under an allowed root directory.
     * Prevents the LLM from reading/writing arbitrary system files.
     */
    private static boolean isPathAllowed(String path) {
        try {
            Path normalized = Path.of(path).toAbsolutePath().normalize();
            return ALLOWED_FILE_ROOTS.stream().anyMatch(root ->
                    normalized.startsWith(Path.of(root).toAbsolutePath().normalize()));
        } catch (Exception e) {
            return false;
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Convenience builders
    // ─────────────────────────────────────────────────────────────────────────

    /** Shortcut to build an ERROR alert for internal factory failures. */
    private static UiAlert errorAlert(String title, String message) {
        return new UiAlert(title, message, AlertVariant.ERROR);
    }

    // ─────────────────────────────────────────────────────────────────────────
    // JSON parsing helpers (no external library required)
    // ─────────────────────────────────────────────────────────────────────────

    /**
     * Extracts a string field value from a flat JSON object.
     * Returns empty string if the field is missing or null.
     */
    public static String extractField(String json, String field) {
        if (json == null || json.isBlank()) return "";
        String key = "\"" + field + "\"";
        int keyIdx = json.indexOf(key);
        if (keyIdx == -1) return "";

        int colon = json.indexOf(":", keyIdx + key.length());
        if (colon == -1) return "";

        // Skip whitespace after colon
        int pos = colon + 1;
        while (pos < json.length() && Character.isWhitespace(json.charAt(pos))) pos++;

        if (pos >= json.length()) return "";

        char first = json.charAt(pos);

        // String value
        if (first == '"') {
            StringBuilder sb = new StringBuilder();
            pos++; // skip opening quote
            while (pos < json.length()) {
                char c = json.charAt(pos);
                if (c == '\\' && pos + 1 < json.length()) {
                    char next = json.charAt(pos + 1);
                    sb.append(switch (next) {
                        case '"'  -> '"';
                        case '\\' -> '\\';
                        case 'n'  -> '\n';
                        case 'r'  -> '\r';
                        case 't'  -> '\t';
                        default   -> next;
                    });
                    pos += 2;
                } else if (c == '"') {
                    break; // closing quote
                } else {
                    sb.append(c);
                    pos++;
                }
            }
            return sb.toString();
        }

        // Boolean / number value
        int end = pos;
        while (end < json.length() && json.charAt(end) != ',' && json.charAt(end) != '}') end++;
        return json.substring(pos, end).trim();
    }

//    /**
//     * Extracts a nested JSON object (the value of a key whose value is { ... }).
//     * Returns "{}" if not found.
//     */
//    static String extractObject(String json, String field) {
//        if (json == null) return "{}";
//        String key = "\"" + field + "\"";
//        int keyIdx = json.indexOf(key);
//        if (keyIdx == -1) return "{}";
//
//        int colon = json.indexOf(":", keyIdx + key.length());
//        if (colon == -1) return "{}";
//
//        int start = json.indexOf("{", colon);
//        if (start == -1) return "{}";
//
//        int depth = 0, pos = start;
//        while (pos < json.length()) {
//            char c = json.charAt(pos);
//            if (c == '{') depth++;
//            else if (c == '}') { depth--; if (depth == 0) return json.substring(start, pos + 1); }
//            pos++;
//        }
//        return "{}";
//    }
//
//    /**
//     * Extracts a JSON array of objects ([ {...}, {...} ]) as a list of raw JSON strings.
//     * Returns an empty list if the field is missing.
//     */
//    static List<String> extractArray(String json, String field) {
//        if (json == null) return List.of();
//        String key = "\"" + field + "\"";
//        int keyIdx = json.indexOf(key);
//        if (keyIdx == -1) return List.of();
//
//        int colon = json.indexOf(":", keyIdx + key.length());
//        if (colon == -1) return List.of();
//
//        int arrStart = json.indexOf("[", colon);
//        if (arrStart == -1) return List.of();
//
//        List<String> result = new ArrayList<>();
//        int pos   = arrStart + 1;
//        int depth = 0;
//        int itemStart = -1;
//
//        while (pos < json.length()) {
//            char c = json.charAt(pos);
//            if ((c == '{' || c == '[') ) {
//                if (depth == 0) itemStart = pos;
//                depth++;
//            } else if (c == '}' || c == ']') {
//                depth--;
//                if (depth == 0 && itemStart != -1) {
//                    result.add(json.substring(itemStart, pos + 1));
//                    itemStart = -1;
//                }
//                if (c == ']' && depth < 0) break; // end of outer array
//            }
//            pos++;
//        }
//        return result;
//    }
//
//    /**
//     * Extracts a JSON array of plain strings (["a", "b", "c"]) as a List<String>.
//     */
//    static List<String> extractArrayStrings(String json, String field) {
//        if (json == null) return List.of();
//        String key = "\"" + field + "\"";
//        int keyIdx = json.indexOf(key);
//        if (keyIdx == -1) return List.of();
//
//        int colon    = json.indexOf(":", keyIdx + key.length());
//        int arrStart = json.indexOf("[", colon);
//        int arrEnd   = json.indexOf("]", arrStart);
//        if (arrStart == -1 || arrEnd == -1) return List.of();
//
//        String inner = json.substring(arrStart + 1, arrEnd);
//        List<String> result = new ArrayList<>();
//        for (String token : inner.split(",")) {
//            String s = token.trim().replaceAll("^\"|\"$", "");
//            if (!s.isEmpty()) result.add(s);
//        }
//        return result;
//    }
    // ─────────────────────────────────────────────────────────────────────────
    // FIXED JSON parsing helpers
    // ─────────────────────────────────────────────────────────────────────────

    /**
     * Extracts a nested JSON object value for a given key.
     *
     * BUG FIXED: old version called json.indexOf("{", colon) which found the
     * opening brace of the PARENT object instead of the value's brace when the
     * key appeared early in the string (e.g. parsing "content" inside a tab object
     * that itself starts with "{").
     *
     * Fix: scan character-by-character from the colon, skipping whitespace,
     * and only accept '{' that appears AFTER the colon — not before it.
     */
    static String extractObject(String json, String field) {
        if (json == null) return "{}";
        String key = "\"" + field + "\"";
        int keyIdx = json.indexOf(key);
        if (keyIdx == -1) return "{}";

        int colon = json.indexOf(":", keyIdx + key.length());
        if (colon == -1) return "{}";

        // FIX: scan FORWARD from colon to find the opening brace
        int pos = colon + 1;
        while (pos < json.length() && Character.isWhitespace(json.charAt(pos))) pos++;

        if (pos >= json.length() || json.charAt(pos) != '{') return "{}";

        // Brace-match from here
        int start = pos;
        int depth = 0;
        while (pos < json.length()) {
            char c = json.charAt(pos);
            if      (c == '{') depth++;
            else if (c == '}') {
                depth--;
                if (depth == 0) return json.substring(start, pos + 1);
            }
            pos++;
        }
        return "{}";
    }

    /**
     * Extracts a JSON array of objects or primitives as raw JSON strings.
     *
     * BUG FIXED: old version's depth tracking was broken for nested arrays
     * (e.g. "options" array inside a "content" object inside a "tabs" array).
     * The outer-array termination check `if (c == ']' && depth < 0)` was never
     * reached because depth went negative one step too late.
     *
     * Fix: locate the array start by scanning FORWARD from the colon (same
     * pattern as extractObject), then use a clean depth counter that also
     * handles string literals so braces/brackets inside quoted values are ignored.
     */
    static List<String> extractArray(String json, String field) {
        if (json == null) return List.of();
        String key = "\"" + field + "\"";
        int keyIdx = json.indexOf(key);
        if (keyIdx == -1) return List.of();

        int colon = json.indexOf(":", keyIdx + key.length());
        if (colon == -1) return List.of();

        // FIX: scan forward from colon to find '['
        int pos = colon + 1;
        while (pos < json.length() && Character.isWhitespace(json.charAt(pos))) pos++;
        if (pos >= json.length() || json.charAt(pos) != '[') return List.of();

        pos++; // skip opening '['
        List<String> result = new ArrayList<>();
        int depth     = 0;
        int itemStart = -1;
        boolean inString = false;

        while (pos < json.length()) {
            char c = json.charAt(pos);

            // FIX: track string literals so '{', '}', '[', ']' inside
            //         quoted values do not affect depth counting
            if (inString) {
                if (c == '\\') {
                    pos += 2; // skip escaped character
                    continue;
                }
                if (c == '"') inString = false;
                pos++;
                continue;
            }

            if (c == '"') {
                // Plain string element (e.g. ["Option A", "Option B"])
                if (depth == 0 && itemStart == -1) {
                    itemStart = pos;
                }
                inString = true;
                pos++;
                continue;
            }

            if (c == '{' || c == '[') {
                if (depth == 0) itemStart = pos;
                depth++;
            } else if (c == '}' || c == ']') {
                if (c == ']' && depth == 0) break; // end of our array

                depth--;
                if (depth == 0 && itemStart != -1) {
                    result.add(json.substring(itemStart, pos + 1));
                    itemStart = -1;
                }
            } else if (c == ',' && depth == 0) {
                // Comma between items — if itemStart was a plain string, close it
                if (itemStart != -1) {
                    result.add(json.substring(itemStart, pos).trim()
                            .replaceAll("^\"|\"$", ""));
                    itemStart = -1;
                }
            }

            pos++;
        }

        // Capture last plain-string item if array ended without trailing comma
        if (itemStart != -1 && itemStart < pos) {
            String last = json.substring(itemStart, pos).trim()
                    .replaceAll("^\"|\"$", "");
            if (!last.isEmpty()) result.add(last);
        }

        return result;
    }

    /**
     * Extracts a JSON array of plain strings (["a", "b"]) as List<String>.
     * Delegates to extractArray() so both share the same robust parser.
     */
    static List<String> extractArrayStrings(String json, String field) {
        // extractArray now handles plain-string arrays too
        return extractArray(json, field);
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Type conversion helpers
    // ─────────────────────────────────────────────────────────────────────────

    private static double parseDouble(String s, double fallback) {
        try { return Double.parseDouble(s.trim()); } catch (Exception e) { return fallback; }
    }

    private static long parseLong(String s, long fallback) {
        try { return Long.parseLong(s.trim()); } catch (Exception e) { return fallback; }
    }

    private static <E extends Enum<E>> E parseEnum(Class<E> cls, String value, E fallback) {
        try { return Enum.valueOf(cls, value.trim().toUpperCase()); } catch (Exception e) { return fallback; }
    }
}
