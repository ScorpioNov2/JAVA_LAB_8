package main.java.client.gui.integration;

import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.stage.Window;
import main.java.client.gui.components.alert.AlertVariant;
import main.java.client.gui.components.alert.UiAlert;
import main.java.client.gui.factory.UiComponentFactory;

import java.util.function.Consumer;

/**
 * StreamingPreviewManager v2 — incremental rendering
 *
 * Uses IncrementalJsonParser to:
 *   1. Detect component type from first ~16 chars → show skeleton immediately
 *   2. Fire onItem() each time a sub-object completes → fill content progressively
 *   3. On [DONE] → replace skeleton with final component from full JSON
 *
 * Per-type incremental behavior:
 *   table        → columns appear as headers, rows fill in one by one
 *   tabs         → tab labels appear as tabs complete
 *   input_form   → fields appear one by one inside card
 *   diff         → lines appear as they stream
 *   checkbox_group / radio_group → options appear one by one
 *   alert        → fills title + message as strings complete (via onComplete)
 *   slider/select/progress → skeleton only (content arrives all at once anyway)
 */
public class StreamingPreviewManager {

    private final IResultContainer view;
    private final Window owner;
    private final IncrementalJsonParser parser = new IncrementalJsonParser();

    // The live skeleton node shown during streaming
    private Region skeletonNode = null;

    // Inner containers filled incrementally (type-specific)
    private TableView<String[]> liveTable;
    private javafx.scene.control.TabPane liveTabPane;
    private VBox liveFormFields;
    private VBox liveDiffLines;
    private VBox liveOptions;
    private java.util.List<String> columnIds = new java.util.ArrayList<>();

    // ── Constructor ───────────────────────────────────────────────────────────

    public StreamingPreviewManager(IResultContainer view, Window owner) {
        this.view  = view;
        this.owner = owner;
        wireParser();
    }

    // ── Callbacks for LLMGatewayStream ────────────────────────────────────────

    public Consumer<String> onToken()    { return parser::feed; }
    public Consumer<String> onComplete() { return parser::complete; }
    public Consumer<String> onError()    { return parser::error; }

    // ── Wire parser callbacks ─────────────────────────────────────────────────

    private void wireParser() {

        // 1. Type detected → show skeleton
        parser.onTypeDetected(type ->
                Platform.runLater(() -> showSkeleton(type))
        );

        // 2. Sub-item complete → fill content
        parser.onItem((category, itemJson) ->
                Platform.runLater(() -> fillItem(category, itemJson))
        );

        // 3. Stream done → swap skeleton for final component
        parser.onComplete(fullJson ->
                Platform.runLater(() -> {
                    if (skeletonNode != null) {
                        view.removeResultComponent(skeletonNode);
                        skeletonNode = null;
                    }
                    Region component = UiComponentFactory.create(fullJson, owner);
                    view.addResultComponent(component);
                })
        );

        // 4. Error → remove skeleton, show error
        parser.onError(error ->
                Platform.runLater(() -> {
                    if (skeletonNode != null) {
                        view.removeResultComponent(skeletonNode);
                        skeletonNode = null;
                    }
                    view.addResultComponent(new UiAlert(
                            "Connection Error",
                            "Cannot connect to Python server. Is it running?",
                            AlertVariant.ERROR
                    ));
                })
        );
    }

    // ── Skeleton builders ─────────────────────────────────────────────────────

    private void showSkeleton(String type) {
        skeletonNode = switch (type) {
            case "table"                    -> buildTableSkeleton();
            case "tabs"                     -> buildTabsSkeleton();
            case "input_form"               -> buildFormSkeleton();
            case "diff"                     -> buildDiffSkeleton();
            case "checkbox_group",
                 "radio_group"              -> buildOptionsSkeleton();
            default                         -> buildGenericSkeleton(type);
        };
        view.addResultComponent(skeletonNode);
    }

    /** Table: empty TableView with shimmer header placeholder */
    private Region buildTableSkeleton() {
        VBox box = new VBox(0);
        box.setStyle("-fx-background-color: var(--color-background-secondary); -fx-background-radius: 8; -fx-padding: 12;");

        liveTable = new TableView<>();
        liveTable.setPlaceholder(new Label(""));
        liveTable.setPrefHeight(200);
        liveTable.setMaxWidth(Double.MAX_VALUE);
        columnIds.clear();

        box.getChildren().addAll(liveTable, spinner("Loading table..."));
        return box;
    }

    /** Tabs: empty TabPane — tabs appear as they stream */
    private Region buildTabsSkeleton() {
        VBox box = new VBox(8);
        box.setStyle("-fx-background-color: var(--color-background-secondary); -fx-background-radius: 8; -fx-padding: 12;");

        liveTabPane = new TabPane();
        liveTabPane.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        liveTabPane.setPrefHeight(300);

        box.getChildren().addAll(liveTabPane, spinner("Loading tabs..."));
        return box;
    }

    /** Form: VBox — fields appear one by one */
    private Region buildFormSkeleton() {
        VBox box = new VBox(10);
        box.setStyle("-fx-background-color: var(--color-background-secondary); -fx-background-radius: 8; -fx-padding: 12;");

        liveFormFields = new VBox(8);
        box.getChildren().addAll(liveFormFields, spinner("Loading form..."));
        return box;
    }

    /** Diff: VBox — lines appear as they stream */
    private Region buildDiffSkeleton() {
        VBox box = new VBox(0);
        box.setStyle("-fx-background-color: #0d1117; -fx-background-radius: 8; -fx-padding: 8;");

        liveDiffLines = new VBox(0);
        liveDiffLines.setStyle("-fx-font-family: monospace; -fx-font-size: 13px;");

        ScrollPane scroll = new ScrollPane(liveDiffLines);
        scroll.setFitToWidth(true);
        scroll.setPrefHeight(250);
        scroll.setStyle("-fx-background-color: transparent;");

        box.getChildren().addAll(scroll, spinner("Loading diff..."));
        return box;
    }

    /** Radio/checkbox: VBox — options appear one by one */
    private Region buildOptionsSkeleton() {
        VBox box = new VBox(10);
        box.setStyle("-fx-background-color: var(--color-background-secondary); -fx-background-radius: 8; -fx-padding: 12;");

        liveOptions = new VBox(8);
        box.getChildren().addAll(liveOptions, spinner("Loading options..."));
        return box;
    }

    /** Generic fallback skeleton */
    private Region buildGenericSkeleton(String type) {
        VBox box = new VBox(8);
        box.setStyle("-fx-background-color: var(--color-background-secondary); -fx-background-radius: 8; -fx-padding: 12;");
        box.getChildren().add(spinner("Generating " + type + "..."));
        return box;
    }

    // ── Incremental fill ──────────────────────────────────────────────────────

    /**
     * Called each time a sub-object completes in the stream.
     * Fills the live skeleton with real content progressively.
     */
    private void fillItem(String category, String itemJson) {
        switch (category) {

            case "column" -> {
                if (liveTable == null) return;
                String id    = UiComponentFactory.extractField(itemJson, "id");
                String label = UiComponentFactory.extractField(itemJson, "label");
                String wStr  = UiComponentFactory.extractField(itemJson, "width");
                double width = wStr.isEmpty() ? 120 : Double.parseDouble(wStr);

                columnIds.add(id);
                int colIndex = columnIds.size() - 1;

                TableColumn<String[], String> col = new TableColumn<>(label);
                col.setPrefWidth(width);
                final int idx = colIndex;
                col.setCellValueFactory(data ->
                        new javafx.beans.property.SimpleStringProperty(
                                idx < data.getValue().length ? data.getValue()[idx] : ""
                        )
                );
                liveTable.getColumns().add(col);
            }

            case "row" -> {
                if (liveTable == null || columnIds.isEmpty()) return;
                String[] row = new String[columnIds.size()];
                for (int i = 0; i < columnIds.size(); i++) {
                    row[i] = UiComponentFactory.extractField(itemJson, columnIds.get(i));
                }
                liveTable.getItems().add(row);
            }

            case "tab" -> {
                if (liveTabPane == null) return;
                String label = UiComponentFactory.extractField(itemJson, "label");
                Tab tab = new Tab(label);
                tab.setClosable(false);
                // Content placeholder — will be replaced by final render
                Label placeholder = new Label("Loading...");
                placeholder.setStyle("-fx-opacity: 0.4; -fx-padding: 16;");
                tab.setContent(placeholder);
                liveTabPane.getTabs().add(tab);
            }

            case "field" -> {
                if (liveFormFields == null) return;
                String label       = UiComponentFactory.extractField(itemJson, "label");
                String placeholder = UiComponentFactory.extractField(itemJson, "placeholder");
                String type        = UiComponentFactory.extractField(itemJson, "type");

                Label lbl   = new Label(label);
                lbl.setStyle("-fx-font-size: 13px;");
                Control input = "textarea".equals(type)
                        ? new TextArea() {{ setPromptText(placeholder); setPrefHeight(80); }}
                        : "password".equals(type)
                        ? new PasswordField() {{ setPromptText(placeholder); }}
                        : new TextField() {{ setPromptText(placeholder); }};
                input.setMaxWidth(Double.MAX_VALUE);

                liveFormFields.getChildren().addAll(lbl, input);
            }

            case "line" -> {
                if (liveDiffLines == null) return;
                String lineType = UiComponentFactory.extractField(itemJson, "type");
                String content  = UiComponentFactory.extractField(itemJson, "content");

                HBox row = new HBox();
                Label prefix = new Label();
                Label text   = new Label(content);
                text.setMaxWidth(Double.MAX_VALUE);
                HBox.setHgrow(text, Priority.ALWAYS);

                switch (lineType) {
                    case "added"   -> {
                        prefix.setText("+ "); prefix.setStyle("-fx-text-fill: #4ade80;");
                        text.setStyle("-fx-text-fill: #4ade80;");
                        row.setStyle("-fx-background-color: #1a3a1a; -fx-padding: 1 6 1 6;");
                    }
                    case "removed" -> {
                        prefix.setText("- "); prefix.setStyle("-fx-text-fill: #f87171;");
                        text.setStyle("-fx-text-fill: #f87171;");
                        row.setStyle("-fx-background-color: #3a1a1a; -fx-padding: 1 6 1 6;");
                    }
                    default        -> {
                        prefix.setText("  ");
                        row.setStyle("-fx-padding: 1 6 1 6;");
                    }
                }
                row.getChildren().addAll(prefix, text);
                liveDiffLines.getChildren().add(row);
            }

            case "option" -> {
                if (liveOptions == null) return;
                String label   = UiComponentFactory.extractField(itemJson, "label");
                String checked = UiComponentFactory.extractField(itemJson, "checked");

                HBox row = new HBox(8);
                row.setAlignment(Pos.CENTER_LEFT);
                CheckBox cb = new CheckBox(label);
                cb.setSelected("true".equalsIgnoreCase(checked));
                cb.setDisable(true); // preview only — real interaction via final component
                row.getChildren().add(cb);
                liveOptions.getChildren().add(row);
            }
        }
    }

    // ── Spinner helper ────────────────────────────────────────────────────────

    private HBox spinner(String message) {
        HBox row = new HBox(8);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setPadding(new javafx.geometry.Insets(8, 0, 0, 0));

        ProgressIndicator pi = new ProgressIndicator(-1);
        pi.setPrefSize(14, 14);

        Label lbl = new Label(message);
        lbl.setStyle("-fx-font-size: 12px; -fx-opacity: 0.45;");

        row.getChildren().addAll(pi, lbl);
        return row;
    }

    // ── Interface ─────────────────────────────────────────────────────────────

    public interface IResultContainer {
        void addResultComponent(Node node);
        void removeResultComponent(Node node);
    }
}
