package main.java.client.gui.components.terminal;

import javafx.animation.*;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.input.*;
import javafx.scene.layout.*;
import javafx.scene.text.*;
import javafx.util.Duration;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.Consumer;


public class UiTerminalPanel extends VBox {

    // ── Singleton ────────────────────────────────────────────────────────────
    private static UiTerminalPanel INSTANCE;

    public static UiTerminalPanel get() {
        return INSTANCE;
    }

    /**
     * Creates the terminal and attaches it to the Scene's root StackPane.
     * Call once in App.start() after creating the root.
     */
    public static UiTerminalPanel install(StackPane root, String tabName) {
        UiTerminalPanel panel = new UiTerminalPanel(tabName);
        root.getChildren().add(panel);

        // Alignment: always anchored to the bottom, full width
        StackPane.setAlignment(panel, Pos.BOTTOM_CENTER);

        // Ensure the terminal is always on top in the stack
        panel.toFront();

        // When root resizes → panel takes full width
        panel.prefWidthProperty().bind(root.widthProperty());
        panel.maxWidthProperty().bind(root.widthProperty());

        // ÉP CHIỀU CAO MẶC ĐỊNH LÊN 800PX TỪ CONTAINER GỐC ĐỂ KHÔNG BỊ TRÀN BÉ
        panel.setPrefHeight(800);
        panel.setMinHeight(800);

        return panel;
    }

    // ── Log level ────────────────────────────────────────────────────────────
    public enum LogLevel {
        DEFAULT, INFO, WARN, ERROR, SUCCESS, SYSTEM, DEBUG
    }

    public record LogEntry(String message, LogLevel level, String timestamp) {
    }

    // ── Constants ────────────────────────────────────────────────────────────
    private static final double TAB_BAR_H = 36;
    private static final double DEFAULT_H = 800; // Đổi mặc định lên hẳn 800px theo yêu cầu
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm:ss");

    // ── State (Giữ nguyên toàn bộ biến gốc của bạn) ──────────────────────────
    private boolean isExpanded = true;
    private boolean autoScroll = true;
    private boolean wrapText = false;
    private boolean showTimestamp = true;
    private double panelHeight = DEFAULT_H;

    // ── UI Components ────────────────────────────────────────────────────────
    private final TabPane tabPane = new TabPane();
    private final String baseTabName;

    // Các thành phần trỏ động để phục vụ tương thích với code cũ bên ngoài gọi đến
    private TextFlow logArea;
    private ScrollPane scrollPane;
    private TextField inputField;
    private VBox bodyBox;
    private final Label tabLabel = new Label();
    private final Label lineCount = new Label("0 lines");

    // ── Data (Giữ nguyên cấu trúc lưu trữ gốc của bạn) ────────────────────────
    private final List<LogEntry> history = new ArrayList<>();
    private final List<String> cmdHistory = new ArrayList<>();
    private final ConcurrentLinkedQueue<LogEntry> pending = new ConcurrentLinkedQueue<>();
    private int historyIdx = -1;
    private Consumer<String> commandHandler;

    // ═══════════════════════════════════════════════════════════════════════════
    //  Class Thẻ Tab độc lập (Mỗi thẻ Tab tự quản lý luồng ngầm của riêng mình)
    // ═══════════════════════════════════════════════════════════════════════════
    private static class TerminalTab extends Tab {
        final TextFlow logArea = new TextFlow();
        final ScrollPane scrollPane = new ScrollPane(logArea);
        final TextField inputField = new TextField();
        final VBox bodyBox = new VBox();
        final List<LogEntry> tabHistory = new ArrayList<>();
        final List<String> tabCmdHistory = new ArrayList<>();
        Thread activeThread = null;

        TerminalTab(String title) {
            super(title);
            bodyBox.getStyleClass().add("ui-terminal-body");
            VBox.setVgrow(bodyBox, Priority.ALWAYS);
            setContent(bodyBox);
        }
    }

    // ═══════════════════════════════════════════════════════════════════════════
    //  Constructor
    // ═══════════════════════════════════════════════════════════════════════════
    public UiTerminalPanel(String tabName) {
        INSTANCE = this;
        this.baseTabName = tabName;
        getStyleClass().add("ui-terminal-panel");
        setFillWidth(true);

        // Khóa chặt kích thước ban đầu cao lớn 800px để không bị layout cha ép nhỏ
        setPrefHeight(DEFAULT_H);
        setMinHeight(400);
        setMaxHeight(Double.MAX_VALUE);
        setPickOnBounds(false);

        // Cấu hình TabPane
        tabPane.getStyleClass().add("ui-terminal-tabpane");
        VBox.setVgrow(tabPane, Priority.ALWAYS);

        // Thanh điều hướng macOS bên trên
        HBox macHeader = buildMacHeader();

        // Tạo mặc định Tab đầu tiên
        createNewTerminalTab(tabName);

        // Lắng nghe sự kiện chuyển Tab
        tabPane.getSelectionModel().selectedItemProperty().addListener((obs, oldTab, newTab) -> {
            if (newTab instanceof TerminalTab tTab) {
                updateActiveInstance(tTab);
            }
        });

        getChildren().addAll(macHeader, tabPane);

        // Tự động dọn dẹp khi out khỏi Scene
        sceneProperty().addListener((obs, oldScene, newScene) -> {
            if (newScene == null) {
                autoDestroy();
                return;
            }

            // Dùng EventHandler để tránh nuốt phím Enter của ô Input
            newScene.addEventHandler(KeyEvent.KEY_PRESSED, e -> {
                if (e.isAltDown() && e.getCode() == KeyCode.F12) {
                    createNewTerminalTab(baseTabName);
                    e.consume();
                }
            });
        });
    }

    private void updateActiveInstance(TerminalTab activeTab) {
        this.logArea = activeTab.logArea;
        this.scrollPane = activeTab.scrollPane;
        this.inputField = activeTab.inputField;
        this.bodyBox = activeTab.bodyBox;
        this.tabLabel.setText(activeTab.getText());
        this.lineCount.setText(activeTab.tabHistory.size() + " lines");
    }

    private void createNewTerminalTab(String title) {
        TerminalTab newTab = new TerminalTab(title);

        newTab.logArea.getStyleClass().add("ui-terminal-log");
        newTab.logArea.setPadding(new Insets(8, 12, 8, 12));
        newTab.logArea.setLineSpacing(2);

        newTab.scrollPane.getStyleClass().add("ui-terminal-scroll");
        newTab.scrollPane.setFitToWidth(true);
        newTab.scrollPane.setHbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
        newTab.scrollPane.setVbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
        VBox.setVgrow(newTab.scrollPane, Priority.ALWAYS);

        Region resizeHandle = new Region();
        resizeHandle.getStyleClass().add("ui-terminal-resize-handle");
        resizeHandle.setPrefHeight(4);
        resizeHandle.setMaxWidth(Double.MAX_VALUE);
        installResizeDrag(resizeHandle);

        HBox inputRow = buildInputRowForTab(newTab);
        newTab.bodyBox.getChildren().addAll(resizeHandle, newTab.scrollPane, inputRow);

        // Cấu hình sự kiện đóng Tab để hủy luồng ngầm lập tức
        newTab.setOnCloseRequest(e -> {
            if (newTab.activeThread != null && newTab.activeThread.isAlive()) {
                newTab.activeThread.interrupt();
            }
            newTab.tabHistory.clear();
            newTab.tabCmdHistory.clear();
            newTab.logArea.getChildren().clear();
        });

        tabPane.getTabs().add(newTab);
        tabPane.getSelectionModel().select(newTab);

        // Ép cập nhật biến trỏ động ngay khoảnh khắc sinh Tab để tránh lỗi logArea bị null
        updateActiveInstance(newTab);

        Platform.runLater(() -> newTab.inputField.requestFocus());
    }

    private HBox buildMacHeader() {
        Region closeCircle = new Region();
        closeCircle.getStyleClass().addAll("mac-circle-btn", "mac-btn-close");
        Region minCircle = new Region();
        minCircle.getStyleClass().addAll("mac-circle-btn", "mac-btn-minimize");
        Region maxCircle = new Region();
        maxCircle.getStyleClass().addAll("mac-circle-btn", "mac-btn-maximize");
        HBox macButtons = new HBox(8, closeCircle, minCircle, maxCircle);
        macButtons.setAlignment(Pos.CENTER_LEFT);

        closeCircle.setOnMouseClicked(e -> {
            if (e.getButton() == MouseButton.PRIMARY) {
                for (Tab tab : tabPane.getTabs()) {
                    if (tab instanceof TerminalTab tTab && tTab.activeThread != null) {
                        tTab.activeThread.interrupt();
                    }
                }
                tabPane.getTabs().clear();
                setVisible(false);
                setManaged(false);
            }
        });

        Button addTabBtn = new Button("＋");
        addTabBtn.getStyleClass().add("ui-terminal-add-tab-btn");
        addTabBtn.setOnAction(e -> createNewTerminalTab(baseTabName));

        HBox leftContainer = new HBox(12, macButtons, addTabBtn);
        leftContainer.setAlignment(Pos.CENTER_LEFT);


        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        Button clearBtn = actionBtn("✕ Clear", () -> clear());
        Button wrapBtn = actionBtn("⊡ Wrap", null);
        Button timeBtn = actionBtn("⏱", null);
        Button closeBtn = new Button("✕");
        closeBtn.getStyleClass().add("ui-terminal-close-btn");
        closeBtn.setOnAction(e -> {
            Tab activeTab = tabPane.getSelectionModel().getSelectedItem();
            if (activeTab instanceof TerminalTab tTab) {
                if (tTab.activeThread != null && tTab.activeThread.isAlive()) {
                    tTab.activeThread.interrupt();
                }
                tTab.tabHistory.clear();
                tTab.tabCmdHistory.clear();
                tTab.logArea.getChildren().clear();
                tabPane.getTabs().remove(tTab);
            }
        });
        wrapBtn.setOnAction(e -> {
            toggleWrap();
            wrapBtn.setText(wrapText ? "⊡ Wrap ✓" : "⊡ Wrap");
        });
        timeBtn.setOnAction(e -> {
            toggleTimestamp();
            timeBtn.setText(showTimestamp ? "⏱ ✓" : "⏱");
        });
        lineCount.getStyleClass().add("ui-terminal-line-count");
        HBox right = new HBox(4, lineCount, clearBtn, wrapBtn, timeBtn, closeBtn);
        right.setAlignment(Pos.CENTER_RIGHT);
        right.setPadding(new Insets(0, 8, 0, 0));
        HBox bar = new HBox(leftContainer, spacer, right);
        bar.getStyleClass().add("ui-terminal-tabbar");
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.setPadding(new Insets(0, 16, 0, 16));
        bar.setMinHeight(TAB_BAR_H);
        bar.setMaxHeight(TAB_BAR_H);
        bar.setPrefHeight(TAB_BAR_H);
        return bar;
    }

    private HBox buildInputRowForTab(TerminalTab tTab) {
        Label prompt = new Label(">>>");
        prompt.getStyleClass().add("ui-terminal-prompt");
        prompt.setPadding(new Insets(0, 8, 0, 12));
        tTab.inputField.getStyleClass().add("ui-terminal-input");
        tTab.inputField.setPromptText("Enter command...");
        HBox.setHgrow(tTab.inputField, Priority.ALWAYS);
        tTab.inputField.setOnKeyPressed(e -> {
            updateActiveInstance(tTab);
            if (e.getCode() == KeyCode.ENTER) {
                submitCommand();
                e.consume();
            } else if (e.getCode() == KeyCode.UP) {
                navigateHistory(-1);
                e.consume();
            } else if (e.getCode() == KeyCode.DOWN) {
                navigateHistory(1);
                e.consume();
            } else if (e.getCode() == KeyCode.L && e.isControlDown()) {
                clear();
                e.consume();
            }
        });
        HBox row = new HBox(prompt, tTab.inputField);
        row.getStyleClass().add("ui-terminal-input-row");
        row.setAlignment(Pos.CENTER_LEFT);
        row.setPadding(new Insets(4, 8, 4, 0));
        row.setMinHeight(32);
        row.setMaxHeight(32);
        return row;
    }

    private void installResizeDrag(Region handle) {
        final double[] startY = {0};
        final double[] startH = {0};
        handle.setOnMousePressed(e -> {
            startY[0] = e.getScreenY();
            startH[0] = panelHeight;
            e.consume();
        });
        handle.setOnMouseDragged(e -> {
            double delta = startY[0] - e.getScreenY();
            panelHeight = Math.max(200, Math.min(1000, startH[0] + delta));
            setPrefHeight(panelHeight);
            e.consume();
        });
        handle.setCursor(javafx.scene.Cursor.N_RESIZE);
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // Logging (Sửa lỗi dứt điểm: Tìm đích danh LogArea của Tab đang mở để vẽ)
    // ═══════════════════════════════════════════════════════════════════════════
    public void appendLog(String message, LogLevel level) {
        String ts = LocalTime.now().format(TIME_FMT);
        LogEntry entry = new LogEntry(message, level, ts);
        history.add(entry);
        if (tabPane.getSelectionModel().getSelectedItem() instanceof TerminalTab activeTab) {
            activeTab.tabHistory.add(entry);
        }
        pending.add(entry);
        if (Platform.isFxApplicationThread()) {
            flushPending();
        } else {
            Platform.runLater(this::flushPending);
        }
    }

    private void flushPending() {
        LogEntry entry;
        int count = 0;
        while ((entry = pending.poll()) != null) {
            renderEntry(entry);
            count++;
        }
        if (count > 0 && tabPane.getSelectionModel().getSelectedItem() instanceof TerminalTab activeTab) {
            lineCount.setText(activeTab.tabHistory.size() + " lines");
            if (autoScroll) scrollToBottom();
        }
    }

    // ═══════════════════════════════════════════════════════════════════════════
    //  Logging (Đồng bộ hóa an toàn cho tất cả các luồng Log từ commandHandler đổ về)
    // ═══════════════════════════════════════════════════════════════════════════
    private void renderEntry(LogEntry entry) {
        // Lấy Tab đang hoạt động tại thời điểm hàm render được kích hoạt
        javafx.scene.control.Tab currentTab = tabPane.getSelectionModel().getSelectedItem();
        if (!(currentTab instanceof TerminalTab activeTab)) return;

        TextFlow targetLogArea = activeTab.logArea;
        if (targetLogArea == null) return;

        // Luôn luôn bọc trong Platform.runLater để an toàn đồ họa JavaFX
        Platform.runLater(() -> {
            if (showTimestamp) {
                Text ts = new Text("[" + entry.timestamp() + "] ");
                ts.getStyleClass().addAll("ui-terminal-text", "ui-terminal-ts");
                targetLogArea.getChildren().add(ts);
            }
            Text msg = new Text(entry.message() + "\n");
            msg.getStyleClass().add("ui-terminal-text");
            msg.getStyleClass().add(switch (entry.level()) {
                case INFO    -> "ui-terminal-info";
                case WARN    -> "ui-terminal-warn";
                case ERROR   -> "ui-terminal-error";
                case SUCCESS -> "ui-terminal-success";
                case SYSTEM  -> "ui-terminal-system";
                case DEBUG   -> "ui-terminal-debug";
                default      -> "ui-terminal-default";
            });
            if (wrapText) msg.wrappingWidthProperty().bind(targetLogArea.widthProperty().subtract(20));
            targetLogArea.getChildren().add(msg);
        });
    }

    private void scrollToBottom() {
        if (scrollPane != null) {
            Platform.runLater(() -> scrollPane.setVvalue(1.0));
        }
    }

    // ── Các hàm Controls ──────────────────────────────────────────────────────
    public void toggle() {
    }

    public void expand() {
    }

    public void collapse() {
    }

    public void clear() {
        if (tabPane.getSelectionModel().getSelectedItem() instanceof TerminalTab activeTab) {
            activeTab.tabHistory.clear();
            activeTab.logArea.getChildren().clear();
        }
        lineCount.setText("0 lines");
    }

    public void toggleWrap() {
        wrapText = !wrapText;
        if (logArea == null) return;
        for (Node n : logArea.getChildren()) {
            if (n instanceof Text t) {
                if (wrapText) t.wrappingWidthProperty().bind(logArea.widthProperty().subtract(20));
                else t.wrappingWidthProperty().unbind();
            }
        }
    }

    public void toggleAutoScroll() {
        autoScroll = !autoScroll;
    }

    public void toggleTimestamp() {
        showTimestamp = !showTimestamp;
        if (logArea == null) return;
        logArea.getChildren().clear();
        if (tabPane.getSelectionModel().getSelectedItem() instanceof TerminalTab activeTab) {
            activeTab.tabHistory.forEach(this::renderEntry);
        }
        if (autoScroll) scrollToBottom();
    }

    public void setCommandHandler(Consumer handler) {
        this.commandHandler = handler;
    }

    public void showCommandInput(boolean show) {
        if (bodyBox != null && !bodyBox.getChildren().isEmpty()) {
            Node last = bodyBox.getChildren().getLast();
            last.setVisible(show);
            last.setManaged(show);
        }
    }

    public void redirectSystemOut() {
        java.io.PrintStream original = System.out;
        System.setOut(new java.io.PrintStream(original) {
            @Override
            public void println(String x) {
                super.println(x);
                appendLog(x == null ? "null" : x, LogLevel.DEFAULT);
            }

            @Override
            public void println(Object x) {
                super.println(x);
                appendLog(String.valueOf(x), LogLevel.DEFAULT);
            }
        });
    }

    public boolean isExpanded() {
        return isExpanded;
    }

    public List getHistory() {
        return java.util.Collections.unmodifiableList(history);
    }

    public void setDefaultHeight(double h) {
        this.panelHeight = Math.max(150, h);
    }

    // ── Command Input Handling ───────────────────────────────────────────────
    private void submitCommand() {
        if (inputField == null) return;
        String cmd = inputField.getText().trim();
        if (cmd.isBlank()) return;

        if (tabPane.getSelectionModel().getSelectedItem() instanceof TerminalTab activeTab) {
            activeTab.tabCmdHistory.add(0, cmd);
            cmdHistory.add(0, cmd);
            inputField.clear();

            // 1. In chữ trắng câu lệnh người dùng nhập
            appendLog(">>> " + cmd, LogLevel.DEFAULT);

            if (commandHandler != null) {
                if (activeTab.activeThread != null && activeTab.activeThread.isAlive()) {
                    activeTab.activeThread.interrupt();
                }

                final String targetThreadName = "TerminalThread-" + activeTab.getText();

                // 2. ÉP IN CHỮ TÍM HỆ THỐNG VÀO ĐÚNG LOGAREA CỦA TAB HIỆN TẠI TRƯỚC KHI CHẠY LUỒNG
                Platform.runLater(() -> {
                    Text ts = new Text("[" + LocalTime.now().format(TIME_FMT) + "] ");
                    ts.getStyleClass().addAll("ui-terminal-text", "ui-terminal-ts");

                    Text msg = new Text("[System] " + targetThreadName + " was activated.\n");
                    msg.getStyleClass().addAll("ui-terminal-text", "ui-terminal-system"); // Ăn theo màu tím system

                    if (wrapText) msg.wrappingWidthProperty().bind(activeTab.logArea.widthProperty().subtract(20));

                    // Thêm trực tiếp vào logArea của tab đang hoạt động, không sợ bị null hay chậm luồng
                    activeTab.logArea.getChildren().addAll(ts, msg);
                    if (autoScroll) scrollToBottom();
                });

                // Khởi chạy luồng ngầm thực thi lệnh
                activeTab.activeThread = new Thread(() -> {
                    try {
                        commandHandler.accept(cmd);
                    } catch (Exception ex) {
                        Platform.runLater(() -> {
                            if (Thread.currentThread().isInterrupted()) {
                                appendLog("[System] Command process was terminated.", LogLevel.WARN);
                            } else {
                                appendLog("[Error] " + ex.getMessage(), LogLevel.ERROR);
                            }
                        });
                    }
                });
                activeTab.activeThread.setName(targetThreadName);
                activeTab.activeThread.start();
            }
        }
    }

    private void navigateHistory(int dir) {
        if (tabPane.getSelectionModel().getSelectedItem() instanceof TerminalTab activeTab) {
            if (activeTab.tabCmdHistory.isEmpty()) return;
            historyIdx = Math.max(-1, Math.min(activeTab.tabCmdHistory.size() - 1, historyIdx + dir));
            inputField.setText(historyIdx < 0 ? "" : activeTab.tabCmdHistory.get(historyIdx));
            inputField.end();
        }
    }

    private Button actionBtn(String text, Runnable action) {
        Button btn = new Button(text);
        if (action != null) btn.setOnAction(e -> action.run());
        return btn;
    }

    private void autoDestroy() {
        history.clear();
        cmdHistory.clear();
        pending.clear();
        commandHandler = null;
        if (tabPane != null) {
            for (Tab tab : tabPane.getTabs()) {
                if (tab instanceof TerminalTab tTab) {
                    if (tTab.activeThread != null) tTab.activeThread.interrupt();
                    tTab.tabHistory.clear();
                    tTab.tabCmdHistory.clear();
                    tTab.logArea.getChildren().clear();
                }
            }
            tabPane.getTabs().clear();
        }
        getChildren().clear();
        if (INSTANCE == this) INSTANCE = null;
    }

    //     ═══════════════════════════════════════════════════════════════════════════
    //  Static API
    // ═══════════════════════════════════════════════════════════════════════════

    public static void log(String msg) {
        dispatch(msg, LogLevel.DEFAULT);
    }

    public static void log(String msg, LogLevel level) {
        dispatch(msg, level);
    }

    public static void info(String msg) {
        dispatch(msg, LogLevel.INFO);
    }

    public static void warn(String msg) {
        dispatch(msg, LogLevel.WARN);
    }

    public static void error(String msg) {
        dispatch(msg, LogLevel.ERROR);
    }

    public static void success(String msg) {
        dispatch(msg, LogLevel.SUCCESS);
    }

    public static void system(String msg) {
        dispatch(msg, LogLevel.SYSTEM);
    }

    public static void debug(String msg) {
        dispatch(msg, LogLevel.DEBUG);
    }

    public static void error(String msg, Throwable t) {
        error(msg + ": " + t.getMessage());
        for (var el : t.getStackTrace()) debug("  at " + el);
    }

    private static void dispatch(String msg, LogLevel level) {
        if (INSTANCE != null) {
            INSTANCE.appendLog(msg, level);
        } else {
            System.out.println("[" + level + "] " + msg);
        }
    }
}

//public class UiTerminalPanel extends VBox {
//
//    // ── Singleton ────────────────────────────────────────────────────────────
//    private static UiTerminalPanel INSTANCE;
//
//    public static UiTerminalPanel get() {
//        return INSTANCE;
//    }
//
//    /**
//     * Creates the terminal and attaches it to the Scene's root StackPane.
//     * Call once in App.start() after creating the root.
//     */
//    public static UiTerminalPanel install(StackPane root, String tabName) {
//        UiTerminalPanel panel = new UiTerminalPanel(tabName);
//        root.getChildren().add(panel);
//
//        // Alignment: always anchored to the bottom, full width
//        StackPane.setAlignment(panel, Pos.BOTTOM_CENTER);
//
//        // Ensure the terminal is always on top in the stack
//        panel.toFront();
//
//        // When root resizes → panel takes full width
//        panel.prefWidthProperty().bind(root.widthProperty());
//        panel.maxWidthProperty().bind(root.widthProperty());
//
//        return panel;
//    }
//
//    // ── Log level ────────────────────────────────────────────────────────────
//    public enum LogLevel {
//        DEFAULT, INFO, WARN, ERROR, SUCCESS, SYSTEM, DEBUG
//    }
//
//    public record LogEntry(String message, LogLevel level, String timestamp) {
//    }
//
//    // ── Constants ────────────────────────────────────────────────────────────
//    private static final double TAB_BAR_H = 36; // Chiều cao chuẩn cho thanh Tab của macOS
//    private static final double DEFAULT_H = 900;
//    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm:ss");
//
//    // ── State (Giữ nguyên toàn bộ biến gốc của bạn) ──────────────────────────
//    private boolean isExpanded = true; // Luôn luôn mở rộng, không gập nữa
//    private boolean autoScroll = true;
//    private boolean wrapText = false;
//    private boolean showTimestamp = true;
//    private double panelHeight = DEFAULT_H;
//
//    // ── UI Components chính cho kiến trúc đa tab ─────────────────────────────
//    private final TabPane tabPane = new TabPane();
//    private String baseTabName;
//
//    // ── Các UI components của Tab đang hoạt động hiện tại (Trỏ động) ──────────
//    private TextFlow logArea;
//    private ScrollPane scrollPane;
//    private TextField inputField;
//    private VBox bodyBox;
//    private final Label tabLabel = new Label(); // Giữ lại để tránh lỗi code ngoài gọi đến
//    private final Label lineCount = new Label("0 lines");
//
//    // ── Data (Giữ nguyên cấu trúc lưu trữ gốc của bạn) ────────────────────────
//    private final List<LogEntry> history = new ArrayList<>();
//    private final List<String> cmdHistory = new ArrayList<>();
//    private final ConcurrentLinkedQueue<LogEntry> pending = new ConcurrentLinkedQueue<>();
//    private int historyIdx = -1;
//    private Consumer<String> commandHandler;
//
//    // ═══════════════════════════════════════════════════════════════════════════
//    //  Constructor
//    // ═══════════════════════════════════════════════════════════════════════════
//
//    public UiTerminalPanel(String tabName) {
//        INSTANCE = this;
//        this.baseTabName = tabName;
//        getStyleClass().add("ui-terminal-panel");
//        setFillWidth(true);
//
//        // Đặt cứng chiều cao ưu tiên và ép chiều cao tối thiểu ngay lập tức
//        setPrefHeight(panelHeight); // panelHeight đã gán = DEFAULT_H (800) ở trên
//        setMinHeight(300);          // Tăng minHeight lên để không bị các layout cha ép nhỏ lại
//        setMaxHeight(Double.MAX_VALUE);
//        setPickOnBounds(false);
//
//        // Cấu hình TabPane
//        tabPane.getStyleClass().add("ui-terminal-tabpane");
//        VBox.setVgrow(tabPane, Priority.ALWAYS);
//
//        // Thanh tiêu đề macOS
//        HBox macHeader = buildMacHeader();
//
//        // Tạo mặc định Tab đầu tiên
//        createNewTerminalTab(tabName);
//
//        // Lắng nghe sự kiện chuyển Tab để trỏ các biến vùng hiển thị về Tab hiện tại
//        tabPane.getSelectionModel().selectedItemProperty().addListener((obs, oldTab, newTab) -> {
//            if (newTab instanceof TerminalTab tTab) {
//                updateActiveInstance(tTab);
//            }
//        });
//
//        // Đưa cấu trúc Header Mac và hệ thống Tab vào VBox cha
//        getChildren().addAll(macHeader, tabPane);
//
//        // ── Tự động dọn dẹp bộ nhớ (GC) khi out khỏi Scene ──────────────────
//        sceneProperty().addListener((obs, oldScene, newScene) -> {
//            if (newScene == null) {
//                autoDestroy();
//                return;
//            }
//
//            // SỬ DỤNG EventHandler THAY VÌ EventFilter ĐỂ TRÁNH NUỐT PHÍM ENTER
//            newScene.addEventHandler(KeyEvent.KEY_PRESSED, e -> {
//                if (e.isAltDown() && e.getCode() == KeyCode.F12) {
//                    createNewTerminalTab(baseTabName);
//                    e.consume();
//                }
//            });
//        });
//    }
//
//    /**
//     * Lớp Tab mở rộng chứa riêng biệt các instance giao diện để chạy song song đa luồng log
//     */
//    private static class TerminalTab extends Tab {
//        final TextFlow logArea = new TextFlow();
//        final ScrollPane scrollPane = new ScrollPane(logArea);
//        final TextField inputField = new TextField();
//        final VBox bodyBox = new VBox();
//        final List<LogEntry> tabHistory = new ArrayList<>();
//        final List<String> tabCmdHistory = new ArrayList<>();
//        Thread activeThread = null;
//
//        TerminalTab(String title) {
//            super(title);
//            bodyBox.getStyleClass().add("ui-terminal-body");
//            VBox.setVgrow(bodyBox, Priority.ALWAYS);
//            setContent(bodyBox);
//        }
//    }
//
//    private void updateActiveInstance(TerminalTab activeTab) {
//        this.logArea = activeTab.logArea;
//        this.scrollPane = activeTab.scrollPane;
//        this.inputField = activeTab.inputField;
//        this.bodyBox = activeTab.bodyBox;
//        this.tabLabel.setText(activeTab.getText());
//        this.lineCount.setText(activeTab.tabHistory.size() + " lines");
//    }
//
//    private void createNewTerminalTab(String title) {
//        TerminalTab newTab = new TerminalTab(title);
//
//        // Build chi tiết từng phần bên trong Tab giống hàm buildBody gốc của bạn [1]
//        newTab.logArea.getStyleClass().add("ui-terminal-log");
//        newTab.logArea.setPadding(new Insets(8, 12, 8, 12));
//        newTab.logArea.setLineSpacing(2);
//
//        newTab.scrollPane.getStyleClass().add("ui-terminal-scroll");
//        newTab.scrollPane.setFitToWidth(true);
//        newTab.scrollPane.setHbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
//        newTab.scrollPane.setVbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
//        VBox.setVgrow(newTab.scrollPane, Priority.ALWAYS);
//
//        // Hàng kéo giãn thủ công đặt ở đầu body từng Tab
//        Region resizeHandle = new Region();
//        resizeHandle.getStyleClass().add("ui-terminal-resize-handle");
//        resizeHandle.setPrefHeight(4);
//        resizeHandle.setMaxWidth(Double.MAX_VALUE);
//        installResizeDrag(resizeHandle);
//
//        // Hàng gõ câu lệnh
//        HBox inputRow = buildInputRowForTab(newTab);
//
//        newTab.bodyBox.getChildren().addAll(resizeHandle, newTab.scrollPane, inputRow);
//
////        CLOSE assigned THREAD when closing tab
//        newTab.setOnCloseRequest(e -> {
//            if (newTab.activeThread != null && newTab.activeThread.isAlive()) {
//                // Gửi tín hiệu ngắt luồng (Interrupt) đến câu lệnh đang chạy
//                newTab.activeThread.interrupt();
//            }
//
//            // Xóa sạch bộ nhớ cục bộ của Tab này để hỗ trợ GC dọn dẹp tốt hơn
//            newTab.tabHistory.clear();
//            newTab.tabCmdHistory.clear();
//            newTab.logArea.getChildren().clear();
//        });
//
//        // Thêm vào TabPane và tự động nhảy Focus vào Tab mới tạo
//        tabPane.getTabs().add(newTab);
//        tabPane.getSelectionModel().select(newTab);
//
//        Platform.runLater(() -> newTab.inputField.requestFocus());
//    }
//
//    // ═══════════════════════════════════════════════════════════════════════════
//    //  Build Mac Header Bar (Chứa nút Mac bên trái và Menu nút lệnh bên phải)
//    // ═══════════════════════════════════════════════════════════════════════════
//
//    private HBox buildMacHeader() {
//        Region closeCircle = new Region(); closeCircle.getStyleClass().addAll("mac-circle-btn", "mac-btn-close");
//        Region minCircle = new Region();   minCircle.getStyleClass().addAll("mac-circle-btn", "mac-btn-minimize");
//        Region maxCircle = new Region();   maxCircle.getStyleClass().addAll("mac-circle-btn", "mac-btn-maximize");
//        HBox macButtons = new HBox(8, closeCircle, minCircle, maxCircle);
//        macButtons.setAlignment(Pos.CENTER_LEFT);
//
//        // Nút bấm đóng toàn bộ Panel Terminal (Nút đỏ Mac)
//        closeCircle.setOnMouseClicked(e -> {
//            if (e.getButton() == MouseButton.PRIMARY) {
//                // Đóng tất cả các tab và hủy toàn bộ luồng trước khi ẩn panel khỏi giao diện
//                for (javafx.scene.control.Tab tab : tabPane.getTabs()) {
//                    if (tab instanceof TerminalTab tTab && tTab.activeThread != null) {
//                        tTab.activeThread.interrupt();
//                    }
//                }
//                tabPane.getTabs().clear();
//                setVisible(false);
//                setManaged(false);
//            }
//        });
//
//        Button addTabBtn = new Button("＋");
//        addTabBtn.getStyleClass().add("ui-terminal-add-tab-btn");
//        addTabBtn.setOnAction(e -> createNewTerminalTab(baseTabName));
//
//        HBox leftContainer = new HBox(12, macButtons, addTabBtn);
//        leftContainer.setAlignment(Pos.CENTER_LEFT);
//
//        Region spacer = new Region();
//        HBox.setHgrow(spacer, Priority.ALWAYS);
//
//        Button clearBtn = actionBtn("✕ Clear", () -> clear());
//        Button wrapBtn  = actionBtn("⊡ Wrap",  null);
//        Button timeBtn  = actionBtn("⏱",       null);
//
//        // SỬA LẠI NÚT NÀY: Nút X ở góc phải bây giờ sẽ đóng đúng Tab đang hiển thị hiện tại
//        Button closeBtn = new Button("✕");
//        closeBtn.getStyleClass().add("ui-terminal-close-btn");
//        closeBtn.setOnAction(e -> {
//            javafx.scene.control.Tab activeTab = tabPane.getSelectionModel().getSelectedItem();
//            if (activeTab instanceof TerminalTab tTab) {
//                // Kích hoạt logic huỷ luồng ngầm của Tab hiện tại
//                if (tTab.activeThread != null && tTab.activeThread.isAlive()) {
//                    tTab.activeThread.interrupt();
//                }
//                tTab.tabHistory.clear();
//                tTab.tabCmdHistory.clear();
//                tTab.logArea.getChildren().clear();
//
//                // Xoá Tab khỏi TabPane
//                tabPane.getTabs().remove(tTab);
//            }
//        });
//
//        wrapBtn.setOnAction(e -> {
//            toggleWrap();
//            wrapBtn.setText(wrapText ? "⊡ Wrap ✓" : "⊡ Wrap");
//        });
//        timeBtn.setOnAction(e -> {
//            toggleTimestamp();
//            timeBtn.setText(showTimestamp ? "⏱ ✓" : "⏱");
//        });
//
//        lineCount.getStyleClass().add("ui-terminal-line-count");
//
//        HBox right = new HBox(4, lineCount, clearBtn, wrapBtn, timeBtn, closeBtn);
//        right.setAlignment(Pos.CENTER_RIGHT);
//        right.setPadding(new Insets(0, 8, 0, 0));
//
//        HBox bar = new HBox(leftContainer, spacer, right);
//        bar.getStyleClass().add("ui-terminal-tabbar");
//        bar.setAlignment(Pos.CENTER_LEFT);
//        bar.setPadding(new Insets(0, 16, 0, 16));
//        bar.setMinHeight(TAB_BAR_H);
//        bar.setMaxHeight(TAB_BAR_H);
//        bar.setPrefHeight(TAB_BAR_H);
//
//        return bar;
//    }
//
//
//    private HBox buildInputRowForTab(TerminalTab tTab) {
//        Label prompt = new Label(">>>");
//        prompt.getStyleClass().add("ui-terminal-prompt");
//        prompt.setPadding(new Insets(0, 8, 0, 12));
//
//        tTab.inputField.getStyleClass().add("ui-terminal-input");
//        tTab.inputField.setPromptText("Enter command...");
//        HBox.setHgrow(tTab.inputField, Priority.ALWAYS);
//
//        // Cập nhật sự kiện lắng nghe trực tiếp trên Input Field của chính Tab đó
//        tTab.inputField.setOnKeyPressed(e -> {
//            // Mẹo nhỏ: Ép hệ thống cập nhật con trỏ động về đúng Tab này trước khi xử lý lệnh
//            updateActiveInstance(tTab);
//
//            switch (e.getCode()) {
//                case ENTER -> {
//                    submitCommand();
//                    e.consume(); // Chặn sự kiện lan truyền lung tung
//                }
//                case UP    -> { navigateHistory(-1); e.consume(); }
//                case DOWN  -> { navigateHistory(1);  e.consume(); }
//                case L     -> { if (e.isControlDown()) { clear(); e.consume(); } }
//                default    -> {}
//            }
//        });
//
//        HBox row = new HBox(prompt, tTab.inputField);
//        row.getStyleClass().add("ui-terminal-input-row");
//        row.setAlignment(Pos.CENTER_LEFT);
//        row.setPadding(new Insets(4, 8, 4, 0));
//        row.setMinHeight(32);
//        row.setMaxHeight(32);
//        return row;
//    }
//
//    // ═══════════════════════════════════════════════════════════════════════════
//    // Resize drag (Giữ nguyên gốc phục vụ kéo giãn chiều cao) [1]
//    // ═══════════════════════════════════════════════════════════════════════════
//    private void installResizeDrag(Region handle) {
//        final double[] startY = {0};
//        final double[] startH = {0};
//        handle.setOnMousePressed(e -> {
//            startY[0] = e.getScreenY();
//            startH[0] = panelHeight;
//            e.consume();
//        });
//        handle.setOnMouseDragged(e -> {
//            double delta = startY[0] - e.getScreenY();
//            panelHeight = Math.max(150, Math.min(800, startH[0] + delta));
//            setPrefHeight(panelHeight);
//            e.consume();
//        });
//        handle.setCursor(javafx.scene.Cursor.N_RESIZE);
//    }
//
//    // ═══════════════════════════════════════════════════════════════════════════
//    // Logging (Chuyển hướng trỏ trực tiếp ghi log vào Tab đang Active) [1]
//    // ═══════════════════════════════════════════════════════════════════════════
//    public void appendLog(String message, LogLevel level) {
//        String ts = LocalTime.now().format(TIME_FMT);
//        LogEntry entry = new LogEntry(message, level, ts);
//        history.add(entry);
//        if (tabPane.getSelectionModel().getSelectedItem() instanceof TerminalTab activeTab) {
//            activeTab.tabHistory.add(entry);
//        }
//        pending.add(entry);
//        if (Platform.isFxApplicationThread()) {
//            flushPending();
//        } else {
//            Platform.runLater(this::flushPending);
//        }
//    }
//
//    private void flushPending() {
//        LogEntry entry;
//        int count = 0;
//        while ((entry = pending.poll()) != null) {
//            renderEntry(entry);
//            count++;
//        }
//        if (count > 0 && tabPane.getSelectionModel().getSelectedItem() instanceof TerminalTab activeTab) {
//            lineCount.setText(activeTab.tabHistory.size() + " lines");
//            if (autoScroll) scrollToBottom();
//        }
//    }
//
//    private void renderEntry(LogEntry entry) {
//        // Tìm Tab đang được chọn hiển thị trên màn hình hiện tại
//        javafx.scene.control.Tab currentTab = tabPane.getSelectionModel().getSelectedItem();
//
//        // Nếu không tìm thấy Tab nào đang mở, bỏ qua không render để tránh lỗi
//        if (!(currentTab instanceof TerminalTab activeTab)) return;
//
//        // Lấy chính xác TextFlow logArea cục bộ nằm bên trong Tab đó
//        TextFlow targetLogArea = activeTab.logArea;
//        if (targetLogArea == null) return;
//
//        // Ép JavaFX vẽ chữ lên đúng vị trí của Tab hiện tại
//        Platform.runLater(() -> {
//            if (showTimestamp) {
//                Text ts = new Text("[" + entry.timestamp() + "] ");
//                ts.getStyleClass().addAll("ui-terminal-text", "ui-terminal-ts");
//                targetLogArea.getChildren().add(ts);
//            }
//            Text msg = new Text(entry.message() + "\n");
//            msg.getStyleClass().add("ui-terminal-text");
//            msg.getStyleClass().add(switch (entry.level()) {
//                case INFO    -> "ui-terminal-info";
//                case WARN    -> "ui-terminal-warn";
//                case ERROR   -> "ui-terminal-error";
//                case SUCCESS -> "ui-terminal-success";
//                case SYSTEM  -> "ui-terminal-system";
//                case DEBUG   -> "ui-terminal-debug";
//                default      -> "ui-terminal-default";
//            });
//            if (wrapText) msg.wrappingWidthProperty().bind(targetLogArea.widthProperty().subtract(20));
//            targetLogArea.getChildren().add(msg);
//        });
//    }
//
//
//    private void scrollToBottom() {
//        if (scrollPane != null) {
//            Platform.runLater(() -> scrollPane.setVvalue(1.0));
//        }
//    }
//
//    // ═══════════════════════════════════════════════════════════════════════════
//    // Các hàm điều khiển gốc (Đã gỡ bỏ tính năng collapse lỗi) [1]
//    // ═══════════════════════════════════════════════════════════════════════════
//    public void toggle() { /* Bỏ tính năng collapse lỗi / }
//public void expand() { / Luôn mặc định là expand / }
//public void collapse() { / Khóa chức năng co sập */
//    }
//
//    public void clear() {
//        if (tabPane.getSelectionModel().getSelectedItem() instanceof TerminalTab activeTab) {
//            activeTab.tabHistory.clear();
//        }
//        if (logArea != null) logArea.getChildren().clear();
//        lineCount.setText("0 lines");
//    }
//
//    public void toggleWrap() {
//        wrapText = !wrapText;
//        if (logArea == null) return;
//        for (Node n : logArea.getChildren()) {
//            if (n instanceof Text t) {
//                if (wrapText) t.wrappingWidthProperty().bind(logArea.widthProperty().subtract(20));
//                else t.wrappingWidthProperty().unbind();
//            }
//        }
//    }
//
//    public void toggleAutoScroll() {
//        autoScroll = !autoScroll;
//    }
//
//    public void toggleTimestamp() {
//        showTimestamp = !showTimestamp;
//        if (logArea == null) return;
//        logArea.getChildren().clear();
//        if (tabPane.getSelectionModel().getSelectedItem() instanceof TerminalTab activeTab) {
//            activeTab.tabHistory.forEach(this::renderEntry);
//        }
//        if (autoScroll) scrollToBottom();
//    }
//
//    public void setCommandHandler(Consumer handler) {
//        this.commandHandler = handler;
//    }
//
//    public void showCommandInput(boolean show) {
//        if (bodyBox != null && !bodyBox.getChildren().isEmpty()) {
//            Node last = bodyBox.getChildren().getLast();
//            last.setVisible(show);
//            last.setManaged(show);
//        }
//    }
//
//    public void redirectSystemOut() {
//        java.io.PrintStream original = System.out;
//        System.setOut(new java.io.PrintStream(original) {
//            @Override
//            public void println(String x) {
//                super.println(x);
//                appendLog(x == null ? "null" : x, LogLevel.DEFAULT);
//            }
//
//            @Override
//            public void println(Object x) {
//                super.println(x);
//                appendLog(String.valueOf(x), LogLevel.DEFAULT);
//            }
//        });
//    }
//
//    public boolean isExpanded() {
//        return isExpanded;
//    }
//
//    public List getHistory() {
//        return Collections.unmodifiableList(history);
//    }
//
//    public void setDefaultHeight(double h) {
//        this.panelHeight = Math.max(150, h);
//    }
//
//    // ═══════════════════════════════════════════════════════════════════════════
//    // Command Input Handling (Tương tác động theo từng Tab độc lập) [1]
//    // ═══════════════════════════════════════════════════════════════════════════
//    private void submitCommand() {
//        if (inputField == null) return;
//        String cmd = inputField.getText().trim();
//        if (cmd.isBlank()) return;
//
//        if (tabPane.getSelectionModel().getSelectedItem() instanceof TerminalTab activeTab) {
//            activeTab.tabCmdHistory.add(0, cmd);
//            cmdHistory.add(0, cmd);
//            inputField.clear();
//
//            appendLog(">>> " + cmd, LogLevel.DEFAULT);
//
//            if (commandHandler != null) {
//                if (activeTab.activeThread != null && activeTab.activeThread.isAlive()) {
//                    activeTab.activeThread.interrupt();
//                }
//
//                // 1. TÍNH TOÁN VÀ ĐỊNH NGHĨA TÊN LUỒNG TRƯỚC (Đảm bảo luôn luôn có dữ liệu)
//                final String targetThreadName = "TerminalThread-" + activeTab.getText();
//
//                activeTab.activeThread = new Thread(() -> {
//                    try {
//                        // 2. DÙNG LUÔN BIẾN CHUỖI ĐÃ TÍNH TRƯỚC, KHÔNG SỢ TRANH CHẤP THỜI GIAN
//                        appendLog("[System] " + targetThreadName + " was activated.", LogLevel.SYSTEM);
//
//                        commandHandler.accept(cmd);
//
//                    } catch (Exception ex) {
//                        if (Thread.currentThread().isInterrupted()) {
//                            appendLog("[System] Command process was terminated by closing the tab.", LogLevel.WARN);
//                        }
//                    }
//                });
//
//                // 3. GÁN TÊN VÀ KHỞI CHẠY NHƯ BÌNH THƯỜNG
//                activeTab.activeThread.setName(targetThreadName);
//                activeTab.activeThread.start();
//            }
//        }
//    }
//
//
//    private void navigateHistory(int dir) {
//        if (tabPane.getSelectionModel().getSelectedItem() instanceof TerminalTab activeTab) {
//            if (activeTab.tabCmdHistory.isEmpty()) return;
//            historyIdx = Math.max(-1, Math.min(activeTab.tabCmdHistory.size() - 1, historyIdx + dir));
//            inputField.setText(historyIdx < 0 ? "" : activeTab.tabCmdHistory.get(historyIdx));
//            inputField.end();
//        }
//    }
//
//    private Button actionBtn(String text, Runnable action) {
//        Button btn = new Button(text);
//        if (action != null) btn.setOnAction(e -> action.run());
//        return btn;
//    }
//    // ═══════════════════════════════════════════════════════════════════════════
//    //  Static API
//    // ═══════════════════════════════════════════════════════════════════════════
//
//    public static void log(String msg) {
//        dispatch(msg, LogLevel.DEFAULT);
//    }
//
//    public static void log(String msg, LogLevel level) {
//        dispatch(msg, level);
//    }
//
//    public static void info(String msg) {
//        dispatch(msg, LogLevel.INFO);
//    }
//
//    public static void warn(String msg) {
//        dispatch(msg, LogLevel.WARN);
//    }
//
//    public static void error(String msg) {
//        dispatch(msg, LogLevel.ERROR);
//    }
//
//    public static void success(String msg) {
//        dispatch(msg, LogLevel.SUCCESS);
//    }
//
//    public static void system(String msg) {
//        dispatch(msg, LogLevel.SYSTEM);
//    }
//
//    public static void debug(String msg) {
//        dispatch(msg, LogLevel.DEBUG);
//    }
//
//    public static void error(String msg, Throwable t) {
//        error(msg + ": " + t.getMessage());
//        for (var el : t.getStackTrace()) debug("  at " + el);
//    }
//
//    private static void dispatch(String msg, LogLevel level) {
//        if (INSTANCE != null) {
//            INSTANCE.appendLog(msg, level);
//        } else {
//            System.out.println("[" + level + "] " + msg);
//        }
//    }
//
//    /**
//     * Gọi hàm này khi bạn chuyển sang Page khác để tháo xích tham chiếu,
//     * cho phép Garbage Collector (GC) dọn dẹp sạch sẽ toàn bộ log cũ trong bộ nhớ.
//     */
//    public static void destroy() {
//        if (INSTANCE != null) {
//            // 1. Clear sạch dữ liệu mảng ngốn bộ nhớ
//            INSTANCE.history.clear();
//            INSTANCE.cmdHistory.clear();
//            INSTANCE.pending.clear();
//
//            // 2. Gỡ bỏ Listener và Handler để tránh dính kết luồng (Memory Leak)
//            INSTANCE.commandHandler = null;
//            if (INSTANCE.tabPane != null) {
//                INSTANCE.tabPane.getTabs().clear();
//            }
//
//            // 3. Đưa Singleton tĩnh về null để GC giải phóng vùng nhớ hoàn toàn
//            INSTANCE = null;
//        }
//    }
//
//    /**
//     * Hàm tự động kích hoạt giải phóng tài nguyên khi component bị xóa khỏi giao diện.
//     * Tháo bỏ toàn bộ liên kết cứng để GC dọn sạch 100% bộ nhớ.
//     */
//    private void autoDestroy() {
//        // 1. Giải phóng sạch các mảng dữ liệu lớn ngốn RAM
//        history.clear();
//        cmdHistory.clear();
//        pending.clear();
//
//        // 2. Gỡ bỏ các Handler và xóa toàn bộ Node con trong TabPane
//        commandHandler = null;
//        if (tabPane != null) {
//            // Duyệt và xóa sạch dữ liệu nội bộ từng tab
//            for (Tab tab : tabPane.getTabs()) {
//                if (tab instanceof TerminalTab tTab) {
//                    tTab.tabHistory.clear();
//                    tTab.tabCmdHistory.clear();
//                    tTab.logArea.getChildren().clear();
//                }
//            }
//            tabPane.getTabs().clear();
//        }
//
//        // 3. Xóa sạch các node đồ họa của chính panel này
//        getChildren().clear();
//
//        // 4. Hủy liên kết Singleton tĩnh để đối tượng rơi vào trạng thái mồ côi
//        if (INSTANCE == this) {
//            INSTANCE = null;
//        }
//    }
//}

/**
 * UiTerminalPanel — overlay terminal panel, placed inside a StackPane.
 *
 * Overlay architecture (NOT using BorderPane.BOTTOM):
 *
 *   StackPane (Scene root)
 *   ├── MainShell (BorderPane) — full size, not constrained
 *   └── UiTerminalPanel       — floats at the bottom, overlays on top
 *         ├── [collapsed] only shows the 28px tab bar at the bottom
 *         └── [expanded]  log area slides up, overlays the content
 *
 * ── EMBEDDING in App.java ─────────────────────────────────────────────
 *
 *   // Replace the root StackPane with a wrapper containing the terminal
 *   StackPane root = new StackPane();
 *   Scene scene = new Scene(root, 1100, 720);
 *
 *   UiTerminalPanel terminal = UiTerminalPanel.install(root, "UI Main");
 *
 *   AppRouter router = new AppRouter(stage, gateway);
 *   router.showLogin();
 *
 * ── LOGGING from anywhere ─────────────────────────────────────────────
 *
 *   UiTerminalPanel.log("text");
 *   UiTerminalPanel.info("text");
 *   UiTerminalPanel.warn("text");
 *   UiTerminalPanel.error("text");
 *   UiTerminalPanel.success("text");
 *   UiTerminalPanel.system("text");
 *   UiTerminalPanel.debug("text");
 *   UiTerminalPanel.error("Failed", exception);  // + stack trace
 *
 * ── TOGGLE ────────────────────────────────────────────────────────────
 *
 *   UiTerminalPanel.get().toggle();   // from any button
 *   // or: Alt+F12 (scene-wide keyboard shortcut)
 *
 * ── COMMAND INPUT ─────────────────────────────────────────────────────
 *
 *   terminal.setCommandHandler(cmd -> {
 *       Response r = inputManager.handleCommand(cmd);
 *       UiTerminalPanel.log(r.getMessage());
 *   });
 */
//public class UiTerminalPanel extends VBox {
//
//    // ── Singleton ────────────────────────────────────────────────────────────
//    private static UiTerminalPanel INSTANCE;
//
//    public static UiTerminalPanel get() { return INSTANCE; }
//
//    /**
//     * Creates the terminal and attaches it to the Scene's root StackPane.
//     * Call once in App.start() after creating the root.
//     */
//    public static UiTerminalPanel install(StackPane root, String tabName) {
//        UiTerminalPanel panel = new UiTerminalPanel(tabName);
//        root.getChildren().add(panel);
//
//        // Alignment: always anchored to the bottom, full width
//        StackPane.setAlignment(panel, Pos.BOTTOM_CENTER);
//
//        // Ensure the terminal is always on top in the stack
//        panel.toFront();
//
//        // When root resizes → panel takes full width
//        panel.prefWidthProperty().bind(root.widthProperty());
//        panel.maxWidthProperty().bind(root.widthProperty());
//
//        return panel;
//    }
//
//    // ── Log level ────────────────────────────────────────────────────────────
//    public enum LogLevel {
//        DEFAULT, INFO, WARN, ERROR, SUCCESS, SYSTEM, DEBUG
//    }
//
//    public record LogEntry(String message, LogLevel level, String timestamp) {}
//
//    // ── Constants ────────────────────────────────────────────────────────────
//    private static final double TAB_BAR_H  = 28;
//    private static final double DEFAULT_H  = 800;
//    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm:ss");
//
//    // ── State ────────────────────────────────────────────────────────────────
//    private boolean isExpanded      = false;
//    private boolean autoScroll    = true;
//    private boolean wrapText      = false;
//    private boolean showTimestamp = true;
//    private double  panelHeight   = DEFAULT_H;
//
//    // ── UI ───────────────────────────────────────────────────────────────────
//    private final TextFlow  logArea     = new TextFlow();
//    private final ScrollPane scrollPane = new ScrollPane(logArea);
//    private final TextField inputField  = new TextField();
//    private final VBox      bodyBox     = new VBox();
//    private final Label     tabLabel    = new Label();
//    private final Label     lineCount   = new Label("0 lines");
//
//    // ── Data ─────────────────────────────────────────────────────────────────
//    private final List<LogEntry>              history        = new ArrayList<>();
//    private final List<String>                cmdHistory     = new ArrayList<>();
//    private final ConcurrentLinkedQueue<LogEntry> pending   = new ConcurrentLinkedQueue<>();
//    private int    historyIdx     = -1;
//    private Consumer<String> commandHandler;
//
//    // ═══════════════════════════════════════════════════════════════════════════
//    //  Constructor (private — use install())
//    // ═══════════════════════════════════════════════════════════════════════════
//
//    public UiTerminalPanel(String tabName) {
//        INSTANCE = this;
//        getStyleClass().add("ui-terminal-panel");
//        setFillWidth(true);
//
//        // Collapsed state: only show the tab bar
//        setPrefHeight(TAB_BAR_H);
//        setMaxHeight(TAB_BAR_H);
//        setMinHeight(TAB_BAR_H);
//
//        // IMPORTANT: only intercept mouse events in the area where the terminal actually has UI
//        // The transparent area (when collapsed) does not block clicks to the elements below
//        setPickOnBounds(false);
//
//        // ── Tab bar ─────────────────────────────────────────────────────────
//        HBox tabBar = buildTabBar(tabName);
//
//        // ── Body ─────────────────────────────────────────────────────────────
//        buildBody();
//
//        getChildren().addAll(bodyBox, tabBar);
//
//        // ── Alt+F12 shortcut ─────────────────────────────────────────────────
//        sceneProperty().addListener((obs, o, sc) -> {
//            if (sc == null) return;
//            sc.addEventFilter(KeyEvent.KEY_PRESSED, e -> {
//                if (e.isAltDown() && e.getCode() == KeyCode.F12) {
//                    toggle();
//                    e.consume();
//                }
//            });
//        });
//    }
//
//    // ═══════════════════════════════════════════════════════════════════════════
//    //  Build tab bar
//    // ═══════════════════════════════════════════════════════════════════════════
//
//    private HBox buildTabBar(String tabName) {
//        tabLabel.setText("▶  " + tabName);
//        tabLabel.getStyleClass().add("ui-terminal-tab-label");
//
//        HBox activeTab = new HBox(tabLabel);
//        activeTab.getStyleClass().addAll("ui-terminal-tab", "ui-terminal-tab-active");
//        activeTab.setAlignment(Pos.CENTER_LEFT);
//        activeTab.setPadding(new Insets(0, 14, 0, 10));
//        activeTab.setOnMouseClicked(e -> {
//            if (e.getButton() == MouseButton.PRIMARY) toggle();
//        });
//
//        // Spacer
//        Region spacer = new Region();
//        HBox.setHgrow(spacer, Priority.ALWAYS);
//
//        // Action buttons — only visible when expanded
//        Button clearBtn = actionBtn("✕ Clear", () -> clear());
//        Button wrapBtn  = actionBtn("⊡ Wrap",  null);
//        Button timeBtn  = actionBtn("⏱",       null);
//        Button closeBtn = new Button("✕");
//        closeBtn.getStyleClass().add("ui-terminal-close-btn");
//        closeBtn.setOnAction(e -> collapse());
//
//        wrapBtn.setOnAction(e -> {
//            toggleWrap();
//            wrapBtn.setText(wrapText ? "⊡ Wrap ✓" : "⊡ Wrap");
//        });
//        timeBtn.setOnAction(e -> {
//            toggleTimestamp();
//            timeBtn.setText(showTimestamp ? "⏱ ✓" : "⏱");
//        });
//
//        lineCount.getStyleClass().add("ui-terminal-line-count");
//        lineCount.setVisible(false);
//
//        HBox right = new HBox(4, lineCount, clearBtn, wrapBtn, timeBtn, closeBtn);
//        right.setAlignment(Pos.CENTER_RIGHT);
//        right.setPadding(new Insets(0, 8, 0, 0));
//
//        // Show action buttons only when expanded
//        clearBtn.visibleProperty().bind(bodyBox.visibleProperty());
//        clearBtn.managedProperty().bind(bodyBox.visibleProperty());
//        wrapBtn.visibleProperty().bind(bodyBox.visibleProperty());
//        wrapBtn.managedProperty().bind(bodyBox.visibleProperty());
//        timeBtn.visibleProperty().bind(bodyBox.visibleProperty());
//        timeBtn.managedProperty().bind(bodyBox.visibleProperty());
//        lineCount.visibleProperty().bind(bodyBox.visibleProperty());
//        lineCount.managedProperty().bind(bodyBox.visibleProperty());
//
//        HBox bar = new HBox(activeTab, spacer, right);
//        bar.getStyleClass().add("ui-terminal-tabbar");
//        bar.setAlignment(Pos.CENTER_LEFT);
//        bar.setMinHeight(TAB_BAR_H);
//        bar.setMaxHeight(TAB_BAR_H);
//        bar.setPrefHeight(TAB_BAR_H);
//
//        // Tab bar always receives clicks (pickOnBounds=true is default)
//        return bar;
//    }
//
//    // ═══════════════════════════════════════════════════════════════════════════
//    //  Build body (log area + input)
//    // ═══════════════════════════════════════════════════════════════════════════
//
//    private void buildBody() {
//        // Log area
//        logArea.getStyleClass().add("ui-terminal-log");
//        logArea.setPadding(new Insets(6, 10, 6, 10));
//        logArea.setLineSpacing(2);
//
//        scrollPane.getStyleClass().add("ui-terminal-scroll");
//        scrollPane.setFitToWidth(true);
//        scrollPane.setHbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
//        scrollPane.setVbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
//        VBox.setVgrow(scrollPane, Priority.ALWAYS);
//
//        // Resize handle (drag to change panel height)
//        Region resizeHandle = new Region();
//        resizeHandle.getStyleClass().add("ui-terminal-resize-handle");
//        resizeHandle.setPrefHeight(4);
//        resizeHandle.setMaxWidth(Double.MAX_VALUE);
//        installResizeDrag(resizeHandle);
//
//        // Input row
//        HBox inputRow = buildInputRow();
//
//        bodyBox.getChildren().addAll(resizeHandle, scrollPane, inputRow);
//        bodyBox.getStyleClass().add("ui-terminal-body");
//        bodyBox.setVisible(false);
//        bodyBox.setManaged(false);
//        VBox.setVgrow(bodyBox, Priority.ALWAYS);
//    }
//
//    private HBox buildInputRow() {
//        Label prompt = new Label(">>>");
//        prompt.getStyleClass().add("ui-terminal-prompt");
//        prompt.setPadding(new Insets(0, 8, 0, 10));
//
//        inputField.getStyleClass().add("ui-terminal-input");
//        inputField.setPromptText("Enter command...");
//        HBox.setHgrow(inputField, Priority.ALWAYS);
//
//        inputField.setOnKeyPressed(e -> {
//            switch (e.getCode()) {
//                case ENTER -> submitCommand();
//                case UP    -> navigateHistory(-1);
//                case DOWN  -> navigateHistory(1);
//                case L     -> { if (e.isControlDown()) clear(); }
//                default    -> {}
//            }
//        });
//
//        HBox row = new HBox(prompt, inputField);
//        row.getStyleClass().add("ui-terminal-input-row");
//        row.setAlignment(Pos.CENTER_LEFT);
//        row.setPadding(new Insets(2, 8, 2, 0));
//        row.setMinHeight(30);
//        row.setMaxHeight(30);
//        return row;
//    }
//
//    // ═══════════════════════════════════════════════════════════════════════════
//    //  Toggle expand / collapse
//    // ═══════════════════════════════════════════════════════════════════════════
//
//    public void toggle() {
//        if (isExpanded) collapse(); else expand();
//    }
//
//    public void expand() {
//        if (isExpanded) return;
//        isExpanded = true;
//        tabLabel.setText("▼  " + tabLabel.getText().replaceAll("^[▶▼]\\s+", ""));
//
//        // Prepare bodyBox for parallel animation (invisible but managed)
//        bodyBox.setVisible(true);
//        bodyBox.setManaged(true);
//        bodyBox.setOpacity(0.0);
//
//        // Allow the container to grow
//        setMinHeight(TAB_BAR_H);
//        setMaxHeight(Double.MAX_VALUE);
//
//        double targetHeight = TAB_BAR_H + panelHeight;
//
//        // Animate height and opacity simultaneously for smooth transition
//        Timeline timeline = new Timeline(
//                new KeyFrame(Duration.ZERO,
//                        new KeyValue(prefHeightProperty(), TAB_BAR_H),
//                        new KeyValue(bodyBox.opacityProperty(), 0.0)
//                ),
//                new KeyFrame(Duration.millis(200),
//                        new KeyValue(prefHeightProperty(), targetHeight, Interpolator.EASE_OUT),
//                        new KeyValue(bodyBox.opacityProperty(), 1.0, Interpolator.EASE_OUT)
//                )
//        );
//
//        timeline.setOnFinished(event -> {
//            if (autoScroll) scrollToBottom();
//            inputField.requestFocus();
//        });
//        timeline.play();
//    }
//
//    public void collapse() {
//        if (!isExpanded) return;
//        isExpanded = false;
//        tabLabel.setText("▶  " + tabLabel.getText().replaceAll("^[▶▼]\\s+", ""));
//
//        // Capture current dynamic height to avoid stuttering if interrupted
//        double currentHeight = getPrefHeight();
//
//        // Animate height reduction and fade-out simultaneously
//        Timeline timeline = new Timeline(
//                new KeyFrame(Duration.ZERO,
//                        new KeyValue(prefHeightProperty(), currentHeight),
//                        new KeyValue(bodyBox.opacityProperty(), bodyBox.getOpacity())
//                ),
//                new KeyFrame(Duration.millis(200),
//                        new KeyValue(prefHeightProperty(), TAB_BAR_H, Interpolator.EASE_IN),
//                        new KeyValue(bodyBox.opacityProperty(), 0.0, Interpolator.EASE_IN)
//                )
//        );
//
//        timeline.setOnFinished(event -> {
//            // Completely remove from layout calculations after animation ends
//            bodyBox.setVisible(false);
//            bodyBox.setManaged(false);
//
//            // Lock the component bounds to collapsed state
//            setMaxHeight(TAB_BAR_H);
//            setMinHeight(TAB_BAR_H);
//        });
//        timeline.play();
//    }
//
//
//    // ═══════════════════════════════════════════════════════════════════════════
//    //  Resize drag
//    // ═══════════════════════════════════════════════════════════════════════════
//
//    private void installResizeDrag(Region handle) {
//        final double[] startY = {0};
//        final double[] startH = {0};
//
//        handle.setOnMousePressed(e -> {
//            startY[0] = e.getScreenY();
//            startH[0] = panelHeight;
//            e.consume();
//        });
//        handle.setOnMouseDragged(e -> {
//            if (!isExpanded) return;
//            double delta = startY[0] - e.getScreenY(); // drag up → increase
//            panelHeight = Math.max(80, Math.min(600, startH[0] + delta));
//            setPrefHeight(TAB_BAR_H + panelHeight);
//            e.consume();
//        });
//        handle.setCursor(javafx.scene.Cursor.N_RESIZE);
//    }
//
//    // ═══════════════════════════════════════════════════════════════════════════
//    //  Logging
//    // ═══════════════════════════════════════════════════════════════════════════
//
//    public void appendLog(String message, LogLevel level) {
//        String ts = LocalTime.now().format(TIME_FMT);
//        LogEntry entry = new LogEntry(message, level, ts);
//        history.add(entry);
//        pending.add(entry);
//
//        if (Platform.isFxApplicationThread()) {
//            flushPending();
//        } else {
//            Platform.runLater(this::flushPending);
//        }
//    }
//
//    private void flushPending() {
//        LogEntry entry;
//        int count = 0;
//        while ((entry = pending.poll()) != null) {
//            renderEntry(entry);
//            count++;
//        }
//        if (count > 0) {
//            lineCount.setText(history.size() + " lines");
//            if (autoScroll) scrollToBottom();
//        }
//    }
//
//    private void renderEntry(LogEntry entry) {
//        if (showTimestamp) {
//            Text ts = new Text("[" + entry.timestamp() + "] ");
//            ts.getStyleClass().addAll("ui-terminal-text", "ui-terminal-ts");
//            logArea.getChildren().add(ts);
//        }
//        Text msg = new Text(entry.message() + "\n");
//        msg.getStyleClass().add("ui-terminal-text");
//        msg.getStyleClass().add(switch (entry.level()) {
//            case INFO    -> "ui-terminal-info";
//            case WARN    -> "ui-terminal-warn";
//            case ERROR   -> "ui-terminal-error";
//            case SUCCESS -> "ui-terminal-success";
//            case SYSTEM  -> "ui-terminal-system";
//            case DEBUG   -> "ui-terminal-debug";
//            default      -> "ui-terminal-default";
//        });
//        if (wrapText) msg.wrappingWidthProperty().bind(logArea.widthProperty().subtract(20));
//        logArea.getChildren().add(msg);
//    }
//
//    private void scrollToBottom() {
//        Platform.runLater(() -> scrollPane.setVvalue(1.0));
//    }
//
//    // ═══════════════════════════════════════════════════════════════════════════
//    //  Controls
//    // ═══════════════════════════════════════════════════════════════════════════
//
//    public void clear() {
//        history.clear();
//        logArea.getChildren().clear();
//        lineCount.setText("0 lines");
//    }
//
//    public void toggleWrap() {
//        wrapText = !wrapText;
//        for (Node n : logArea.getChildren()) {
//            if (n instanceof Text t) {
//                if (wrapText) t.wrappingWidthProperty().bind(logArea.widthProperty().subtract(20));
//                else          t.wrappingWidthProperty().unbind();
//            }
//        }
//    }
//
//    public void toggleAutoScroll() { autoScroll = !autoScroll; }
//
//    public void toggleTimestamp() {
//        showTimestamp = !showTimestamp;
//        logArea.getChildren().clear();
//        history.forEach(this::renderEntry);
//        if (autoScroll) scrollToBottom();
//    }
//
//    public void setCommandHandler(Consumer<String> handler) { this.commandHandler = handler; }
//
//    public void showCommandInput(boolean show) {
//        // inputRow is last child of bodyBox
//        if (!bodyBox.getChildren().isEmpty()) {
//            Node last = bodyBox.getChildren().getLast();
//            last.setVisible(show);
//            last.setManaged(show);
//        }
//    }
//
//    public void redirectSystemOut() {
//        java.io.PrintStream original = System.out;
//        System.setOut(new java.io.PrintStream(original) {
//            @Override public void println(String x)  { super.println(x);  appendLog(x == null ? "null" : x, LogLevel.DEFAULT); }
//            @Override public void println(Object x)  { super.println(x);  appendLog(String.valueOf(x), LogLevel.DEFAULT); }
//        });
//    }
//
//    public boolean isExpanded() { return isExpanded; }
//    public List<LogEntry> getHistory() { return Collections.unmodifiableList(history); }
//    public void setDefaultHeight(double h) { this.panelHeight = Math.max(80, h); }
//
//    // ═══════════════════════════════════════════════════════════════════════════
//    //  Command input
//    // ═══════════════════════════════════════════════════════════════════════════
//
//    private void submitCommand() {
//        String cmd = inputField.getText().trim();
//        if (cmd.isBlank()) return;
//        cmdHistory.add(0, cmd);
//        historyIdx = -1;
//        inputField.clear();
//        appendLog(">>> " + cmd, LogLevel.DEFAULT);
//        if (commandHandler != null) {
//            new Thread(() -> commandHandler.accept(cmd)).start();
//        }
//    }
//
//    private void navigateHistory(int dir) {
//        if (cmdHistory.isEmpty()) return;
//        historyIdx = Math.max(-1, Math.min(cmdHistory.size() - 1, historyIdx + dir));
//        inputField.setText(historyIdx < 0 ? "" : cmdHistory.get(historyIdx));
//        inputField.end();
//    }
//
//    // ═══════════════════════════════════════════════════════════════════════════
//    //  Static API
//    // ═══════════════════════════════════════════════════════════════════════════
//
//    public static void log(String msg)                       { dispatch(msg, LogLevel.DEFAULT); }
//    public static void log(String msg, LogLevel level)       { dispatch(msg, level);            }
//    public static void info(String msg)                      { dispatch(msg, LogLevel.INFO);    }
//    public static void warn(String msg)                      { dispatch(msg, LogLevel.WARN);    }
//    public static void error(String msg)                     { dispatch(msg, LogLevel.ERROR);   }
//    public static void success(String msg)                   { dispatch(msg, LogLevel.SUCCESS); }
//    public static void system(String msg)                    { dispatch(msg, LogLevel.SYSTEM);  }
//    public static void debug(String msg)                     { dispatch(msg, LogLevel.DEBUG);   }
//    public static void error(String msg, Throwable t) {
//        error(msg + ": " + t.getMessage());
//        for (var el : t.getStackTrace()) debug("  at " + el);
//    }
//
//    private static void dispatch(String msg, LogLevel level) {
//        if (INSTANCE != null) {
//            INSTANCE.appendLog(msg, level);
//        } else {
//            System.out.println("[" + level + "] " + msg);
//        }
//    }
//
//    // ── Helper ───────────────────────────────────────────────────────────────
//    private Button actionBtn(String text, Runnable action) {
//        Button btn = new Button(text);
//        btn.getStyleClass().add("ui-terminal-action-btn");
//        if (action != null) btn.setOnAction(e -> action.run());
//        return btn;
//    }
//}


//=======================================================================================
//================================== MACOS COLlAPSABLE ==================================
//=======================================================================================
//import javafx.animation.KeyValue;
//import javafx.animation.Timeline;
//import javafx.application.Platform;
//import javafx.geometry.Insets;
//import javafx.geometry.Pos;
//import javafx.scene.Node;
//import javafx.scene.control.Button;
//import javafx.scene.control.Label;
//import javafx.scene.control.ScrollPane;
//import javafx.scene.control.TextField;
//import javafx.scene.input.KeyCode;
//import javafx.scene.input.KeyEvent;
//import javafx.scene.input.MouseButton;
//import javafx.scene.layout.HBox;
//import javafx.scene.layout.Priority;
//import javafx.scene.layout.Region;
//import javafx.scene.layout.StackPane;
//import javafx.scene.layout.VBox;
//import javafx.scene.text.Text;
//import javafx.scene.text.TextFlow;
//import javafx.util.Duration;
//
//import java.time.LocalTime;
//import java.time.format.DateTimeFormatter;
//import java.util.ArrayList;
//import java.util.Collections;
//import java.util.List;
//import java.util.concurrent.ConcurrentLinkedQueue;
//import java.util.function.Consumer;
//
//public class UiTerminalPanel extends VBox {
//
//    // ── Singleton ────────────────────────────────────────────────────────────
//    private static UiTerminalPanel INSTANCE;
//
//    public static UiTerminalPanel get() {
//        return INSTANCE;
//    }
//
//    /**
//     * Creates the terminal and attaches it to the Scene's root StackPane.
//     * Call once in App.start() after creating the root.
//     */
//    public static UiTerminalPanel install(StackPane root, String tabName) {
//        UiTerminalPanel panel = new UiTerminalPanel(tabName);
//        root.getChildren().add(panel);
//
//        // Alignment: always anchored to the bottom, full width
//        StackPane.setAlignment(panel, Pos.BOTTOM_CENTER);
//
//        // Ensure the terminal is always on top in the stack
//        panel.toFront();
//
//        // When root resizes → panel takes full width
//        panel.prefWidthProperty().bind(root.widthProperty());
//        panel.maxWidthProperty().bind(root.widthProperty());
//
//        return panel;
//    }
//
//    // ── Log level ────────────────────────────────────────────────────────────
//    public enum LogLevel {
//        DEFAULT, INFO, WARN, ERROR, SUCCESS, SYSTEM, DEBUG
//    }
//
//    public record LogEntry(String message, LogLevel level, String timestamp) {
//    }
//
//    // ── Constants ────────────────────────────────────────────────────────────
//    private static final double TAB_BAR_H = 32; // Tăng nhẹ 4px để cụm nút tròn Mac hiển thị cân đối
//    private static final double DEFAULT_H = 800; // Đặt 400px để giao diện mở ra vừa vặn tầm mắt lúc ban đầu
//    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm:ss");
//
//    // ── State ────────────────────────────────────────────────────────────────
//    private boolean isExpanded = true; // ĐỔI THÀNH TRUE để mặc định khởi chạy sẽ mở rộng ngay lập tức
//    private boolean autoScroll = true;
//    private boolean wrapText = false;
//    private boolean showTimestamp = true;
//    private double panelHeight = DEFAULT_H;
//
//    // ── UI ───────────────────────────────────────────────────────────────────
//    private final TextFlow logArea = new TextFlow();
//    private final ScrollPane scrollPane = new ScrollPane(logArea);
//    private final TextField inputField = new TextField();
//    private final VBox bodyBox = new VBox();
//    private final Label tabLabel = new Label();
//    private final Label lineCount = new Label("0 lines");
//
//    // ── Data ─────────────────────────────────────────────────────────────────
//    private final List<LogEntry> history = new ArrayList<>();
//    private final List<String> cmdHistory = new ArrayList<>();
//    private final ConcurrentLinkedQueue<LogEntry> pending = new ConcurrentLinkedQueue<>();
//    private int historyIdx = -1;
//    private Consumer<String> commandHandler;
//
//    // ═══════════════════════════════════════════════════════════════════════════
//    //  Constructor
//    // ═══════════════════════════════════════════════════════════════════════════
//
//    public UiTerminalPanel(String tabName) {
//        INSTANCE = this;
//        getStyleClass().add("ui-terminal-panel");
//        setFillWidth(true);
//
//        // Khởi tạo kích thước ban đầu ở trạng thái mở rộng (Expanded) theo mong muốn của bạn
//        setPrefHeight(panelHeight);
//        setMinHeight(150);
//        setMaxHeight(Double.MAX_VALUE);
//
//        // IMPORTANT: only intercept mouse events in the area where the terminal actually has UI
//        setPickOnBounds(false);
//
//        // ── Thân terminal ─────────────────────────────────────────────────────
//        buildBody();
//
//        // ── Thanh tiêu đề macOS ───────────────────────────────────────────────
//        HBox tabBar = buildTabBar(tabName);
//
//        // THỨ TỰ SẮP XẾP: Đưa thanh tiêu đề Mac lên TRÊN, Thân log/input xuống DƯỚI
//        getChildren().addAll(tabBar, bodyBox);
//
//        // ── Alt+F12 shortcut ─────────────────────────────────────────────────
//        sceneProperty().addListener((obs, o, sc) -> {
//            if (sc == null) return;
//            sc.addEventFilter(KeyEvent.KEY_PRESSED, e -> {
//                if (e.isAltDown() && e.getCode() == KeyCode.F12) {
//                    toggle();
//                    e.consume();
//                }
//            });
//        });
//    }
//
//    // ═══════════════════════════════════════════════════════════════════════════
//    //  Build tab bar (Window Title Bar kiểu macOS)
//    // ═══════════════════════════════════════════════════════════════════════════
//
//    private HBox buildTabBar(String tabName) {
//        // Cụm 3 nút chấm tròn Mac đặt bên góc trái thanh tiêu đề
//        Region closeCircle = new Region();
//        closeCircle.getStyleClass().addAll("mac-circle-btn", "mac-btn-close");
//        Region minCircle = new Region();
//        minCircle.getStyleClass().addAll("mac-circle-btn", "mac-btn-minimize");
//        Region maxCircle = new Region();
//        maxCircle.getStyleClass().addAll("mac-circle-btn", "mac-btn-maximize");
//
//        HBox macButtons = new HBox(8, closeCircle, minCircle, maxCircle);
//        macButtons.setAlignment(Pos.CENTER_LEFT);
//
//        // Nhấn nút đỏ để ẩn/gập terminal nhanh
//        closeCircle.setOnMouseClicked(e -> {
//            if (e.getButton() == MouseButton.PRIMARY) collapse();
//        });
//
//        // Tiêu đề chữ thuần túy nằm ở giữa (Bỏ dấu mũi tên ▶/▼ thô sơ để giống Mac thật)
//        tabLabel.setText(tabName);
//        tabLabel.getStyleClass().add("ui-terminal-tab-label");
//
//        // Click đúp vào tiêu đề để đóng/mở nhanh
//        HBox titleContainer = new HBox(tabLabel);
//        titleContainer.setAlignment(Pos.CENTER);
//        titleContainer.setOnMouseClicked(e -> {
//            if (e.getButton() == MouseButton.PRIMARY && e.getClickCount() == 2) toggle();
//        });
//
//        // Thanh đệm co giãn để căn giữa tuyệt đối cho tiêu đề chữ
//        Region spacer = new Region(); // Giữ nguyên biến spacer gốc
//        HBox.setHgrow(spacer, Priority.ALWAYS);
//        Region rightSpacer = new Region();
//        HBox.setHgrow(rightSpacer, Priority.ALWAYS);
//
//        // Action buttons — dồn hết về phía góc phải
//        Button clearBtn = actionBtn("✕ Clear", () -> clear());
//        Button wrapBtn = actionBtn("⊡ Wrap", null);
//        Button timeBtn = actionBtn("⏱", null);
//        Button closeBtn = new Button("✕");
//        closeBtn.getStyleClass().add("ui-terminal-close-btn");
//        closeBtn.setOnAction(e -> collapse());
//
//        wrapBtn.setOnAction(e -> {
//            toggleWrap();
//            wrapBtn.setText(wrapText ? "⊡ Wrap ✓" : "⊡ Wrap");
//        });
//        timeBtn.setOnAction(e -> {
//            toggleTimestamp();
//            timeBtn.setText(showTimestamp ? "⏱ ✓" : "⏱");
//        });
//
//        lineCount.getStyleClass().add("ui-terminal-line-count");
//
//        HBox right = new HBox(4, lineCount, clearBtn, wrapBtn, timeBtn, closeBtn);
//        right.setAlignment(Pos.CENTER_RIGHT);
//        right.setPadding(new Insets(0, 8, 0, 0));
//
//        // Show action buttons only when expanded
//        clearBtn.visibleProperty().bind(bodyBox.visibleProperty());
//        clearBtn.managedProperty().bind(bodyBox.visibleProperty());
//        wrapBtn.visibleProperty().bind(bodyBox.visibleProperty());
//        wrapBtn.managedProperty().bind(bodyBox.visibleProperty());
//        timeBtn.visibleProperty().bind(bodyBox.visibleProperty());
//        timeBtn.managedProperty().bind(bodyBox.visibleProperty());
//        lineCount.visibleProperty().bind(bodyBox.visibleProperty());
//        lineCount.managedProperty().bind(bodyBox.visibleProperty());
//
//        // Gộp tất cả theo cấu trúc Mac: [Nút Mac] -> [Đệm trái] -> [Tiêu đề giữa] -> [Đệm phải] -> [Nút chức năng]
//        HBox bar = new HBox(macButtons, spacer, titleContainer, rightSpacer, right);
//        bar.getStyleClass().add("ui-terminal-tabbar");
//        bar.setAlignment(Pos.CENTER_LEFT);
//        bar.setPadding(new Insets(0, 16, 0, 16));
//        bar.setMinHeight(TAB_BAR_H);
//        bar.setMaxHeight(TAB_BAR_H);
//        bar.setPrefHeight(TAB_BAR_H);
//
//        return bar;
//    }
//
//    // ═══════════════════════════════════════════════════════════════════════════
//    //  Build body (log area + input)
//    // ═══════════════════════════════════════════════════════════════════════════
//
//    private void buildBody() {
//        // Log area
//        logArea.getStyleClass().add("ui-terminal-log");
//        logArea.setPadding(new Insets(8, 12, 8, 12));
//        logArea.setLineSpacing(2);
//
//        scrollPane.getStyleClass().add("ui-terminal-scroll");
//        scrollPane.setFitToWidth(true);
//        scrollPane.setHbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
//        scrollPane.setVbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
//        VBox.setVgrow(scrollPane, Priority.ALWAYS);
//
//        // Resize handle (drag to change panel height)
//        Region resizeHandle = new Region();
//        resizeHandle.getStyleClass().add("ui-terminal-resize-handle");
//
//        resizeHandle.setPrefHeight(4);
//        resizeHandle.setMaxWidth(Double.MAX_VALUE);
//        installResizeDrag(resizeHandle);
//// Input row
//        HBox inputRow = buildInputRow();
//        bodyBox.getChildren().addAll(resizeHandle, scrollPane, inputRow);
//        bodyBox.getStyleClass().add("ui-terminal-body");
//// MẶC ĐỊNH MỞ RỘNG: Đặt hiển thị ngay từ đầu
//        bodyBox.setVisible(true);
//        bodyBox.setManaged(true);
//        VBox.setVgrow(bodyBox, Priority.ALWAYS);
//    }
//
//    private HBox buildInputRow() {
//        Label prompt = new Label(">>>");
//        prompt.getStyleClass().add("ui-terminal-prompt");
//        prompt.setPadding(new Insets(0, 8, 0, 12));
//        inputField.getStyleClass().add("ui-terminal-input");
//        inputField.setPromptText("Enter command...");
//        HBox.setHgrow(inputField, Priority.ALWAYS);
//        inputField.setOnKeyPressed(e -> {
//            switch (e.getCode()) {
//                case ENTER -> submitCommand();
//                case UP -> navigateHistory(-1);
//                case DOWN -> navigateHistory(1);
//                case L -> {
//                    if (e.isControlDown()) clear();
//                }
//                default -> {
//                }
//            }
//        });
//        HBox row = new HBox(prompt, inputField);
//        row.getStyleClass().add("ui-terminal-input-row");
//        row.setAlignment(Pos.CENTER_LEFT);
//        row.setPadding(new Insets(4, 8, 4, 0));
//        row.setMinHeight(32);
//        row.setMaxHeight(32);
//        return row;
//    }
//
//    // ═══════════════════════════════════════════════════════════════════════════
//    // Toggle expand / collapse (Animation chuyển động mượt mà)
//    // ═══════════════════════════════════════════════════════════════════════════
//    public void toggle() {
//        if (isExpanded) collapse();
//        else expand();
//    }
//
//    public void expand() {
//        if (isExpanded) return;
//        isExpanded = true;
//
//        // 1. QUAN TRỌNG: Phải giải phóng xích maxHeight và minHeight TRƯỚC khi chạy Timeline
//        setMaxHeight(Double.MAX_VALUE);
//        setMinHeight(150); // Cho phép nó có chiều cao tối thiểu để bung ra
//
//        bodyBox.setVisible(true);
//        bodyBox.setManaged(true);
//        bodyBox.setOpacity(0.0);
//
//        double targetHeight = panelHeight;
//
//        Timeline timeline = new Timeline(
//                new KeyFrame(Duration.ZERO,
//                        new KeyValue(prefHeightProperty(), TAB_BAR_H),
//                        new KeyValue(bodyBox.opacityProperty(), 0.0)
//                ),
//                new KeyFrame(Duration.millis(200),
//                        new KeyValue(prefHeightProperty(), targetHeight, Interpolator.EASE_OUT),
//                        new KeyValue(bodyBox.opacityProperty(), 1.0, Interpolator.EASE_OUT)
//                )
//        );
//
//        timeline.setOnFinished(event -> {
//            if (autoScroll) scrollToBottom();
//            inputField.requestFocus();
//        });
//        timeline.play();
//    }
//
//    public void collapse() {
//        if (!isExpanded) return;
//        isExpanded = false;
//
//        if (getHeight() > TAB_BAR_H) {
//            panelHeight = getHeight();
//        }
//
//        double currentHeight = getPrefHeight();
//
//        // 2. QUAN TRỌNG: Trước khi thu nhỏ, phải thả xích minHeight ra để Timeline ép prefHeight xuống được
//        setMinHeight(TAB_BAR_H);
//
//        Timeline timeline = new Timeline(
//                new KeyFrame(Duration.ZERO,
//                        new KeyValue(prefHeightProperty(), currentHeight),
//                        new KeyValue(bodyBox.opacityProperty(), bodyBox.getOpacity())
//                ),
//                new KeyFrame(Duration.millis(200),
//                        new KeyValue(prefHeightProperty(), TAB_BAR_H, Interpolator.EASE_IN),
//                        new KeyValue(bodyBox.opacityProperty(), 0.0, Interpolator.EASE_IN)
//                )
//        );
//
//        timeline.setOnFinished(event -> {
//            bodyBox.setVisible(false);
//            bodyBox.setManaged(false);
//
//            // Chỉ khóa cứng các thông số SAU KHI hiệu ứng thu nhỏ đã chạy xong hoàn toàn
//            setMaxHeight(TAB_BAR_H);
//            setMinHeight(TAB_BAR_H);
//            setPrefHeight(TAB_BAR_H);
//        });
//        timeline.play();
//    }
//
//    // ═══════════════════════════════════════════════════════════════════════════
//    // Resize drag
//    // ═══════════════════════════════════════════════════════════════════════════
//    private void installResizeDrag(Region handle) {
//        final double[] startY = {0};
//        final double[] startH = {0};
//        handle.setOnMousePressed(e -> {
//            startY[0] = e.getScreenY();
//            startH[0] = panelHeight;
//            e.consume();
//        });
//        handle.setOnMouseDragged(e -> {
//            if (!isExpanded) return;
//            double delta = startY[0] - e.getScreenY(); // kéo chuột lên -> tăng chiều cao
//            panelHeight = Math.max(150, Math.min(800, startH[0] + delta));
//            setPrefHeight(panelHeight);
//            e.consume();
//        });
//        handle.setCursor(javafx.scene.Cursor.N_RESIZE);
//    }
//
//    // ═══════════════════════════════════════════════════════════════════════════
//    // Logging
//    // ═══════════════════════════════════════════════════════════════════════════
//    public void appendLog(String message, LogLevel level) {
//        String ts = LocalTime.now().format(TIME_FMT);
//        LogEntry entry = new LogEntry(message, level, ts);
//        history.add(entry);
//        pending.add(entry);
//        if (Platform.isFxApplicationThread()) {
//            flushPending();
//        } else {
//            Platform.runLater(this::flushPending);
//        }
//    }
//
//    private void flushPending() {
//        LogEntry entry;
//        int count = 0;
//        while ((entry = pending.poll()) != null) {
//            renderEntry(entry);
//            count++;
//        }
//        if (count > 0) {
//            lineCount.setText(history.size() + " lines");
//            if (autoScroll) scrollToBottom();
//        }
//    }
//
//    private void renderEntry(LogEntry entry) {
//        if (showTimestamp) {
//            Text ts = new Text("[" + entry.timestamp() + "] ");
//            ts.getStyleClass().addAll("ui-terminal-text", "ui-terminal-ts");
//            logArea.getChildren().add(ts);
//        }
//        Text msg = new Text(entry.message() + "\n");
//        msg.getStyleClass().add("ui-terminal-text");
//        msg.getStyleClass().add(switch (entry.level()) {
//            case INFO -> "ui-terminal-info";
//            case WARN -> "ui-terminal-warn";
//            case ERROR -> "ui-terminal-error";
//            case SUCCESS -> "ui-terminal-success";
//            case SYSTEM -> "ui-terminal-system";
//            case DEBUG -> "ui-terminal-debug";
//            default -> "ui-terminal-default";
//        });
//        if (wrapText) msg.wrappingWidthProperty().bind(logArea.widthProperty().subtract(20));
//        logArea.getChildren().add(msg);
//    }
//
//    private void scrollToBottom() {
//        Platform.runLater(() -> scrollPane.setVvalue(1.0));
//    }
//
//    // ═══════════════════════════════════════════════════════════════════════════
//    // Controls
//    // ═══════════════════════════════════════════════════════════════════════════
//    public void clear() {
//        history.clear();
//        logArea.getChildren().clear();
//        lineCount.setText("0 lines");
//    }
//
//    public void toggleWrap() {
//        wrapText = !wrapText;
//        for (Node n : logArea.getChildren()) {
//            if (n instanceof Text t) {
//                if (wrapText) t.wrappingWidthProperty().bind(logArea.widthProperty().subtract(20));
//                else t.wrappingWidthProperty().unbind();
//            }
//        }
//    }
//
//    public void toggleAutoScroll() {
//        autoScroll = !autoScroll;
//    }
//
//    public void toggleTimestamp() {
//        showTimestamp = !showTimestamp;
//        logArea.getChildren().clear();
//        history.forEach(this::renderEntry);
//        if (autoScroll) scrollToBottom();
//    }
//
//    public void setCommandHandler(Consumer handler) {
//        this.commandHandler = handler;
//    }
//
//    public void showCommandInput(boolean show) {
//        if (!bodyBox.getChildren().isEmpty()) {
//            Node last = bodyBox.getChildren().getLast();
//            last.setVisible(show);
//            last.setManaged(show);
//        }
//    }
//
//    public void redirectSystemOut() {
//        java.io.PrintStream original = System.out;
//        System.setOut(new java.io.PrintStream(original) {
//            @Override
//            public void println(String x) {
//                super.println(x);
//                appendLog(x == null ? "null" : x, LogLevel.DEFAULT);
//            }
//
//            @Override
//            public void println(Object x) {
//                super.println(x);
//                appendLog(String.valueOf(x), LogLevel.DEFAULT);
//            }
//        });
//    }
//
//    public boolean isExpanded() {
//        return isExpanded;
//    }
//
//    public List getHistory() {
//        return Collections.unmodifiableList(history);
//    }
//
//    public void setDefaultHeight(double h) {
//        this.panelHeight = Math.max(150, h);
//    }
//
//    // ═══════════════════════════════════════════════════════════════════════════
//    // Command input
//    // ═══════════════════════════════════════════════════════════════════════════
//    private void submitCommand() {
//        String cmd = inputField.getText().trim();
//        if (cmd.isBlank()) return;
//        cmdHistory.add(0, cmd);
//        historyIdx = -1;
//        inputField.clear();
//        appendLog(">>> " + cmd, LogLevel.DEFAULT);
//        if (commandHandler != null) {
//            new Thread(() -> commandHandler.accept(cmd)).start();
//        }
//    }
//
//    private void navigateHistory(int dir) {
//        if (cmdHistory.isEmpty()) return;
//        historyIdx = Math.max(-1, Math.min(cmdHistory.size() - 1, historyIdx + dir));
//        inputField.setText(historyIdx < 0 ? "" : cmdHistory.get(historyIdx));
//        inputField.end();
//    }
//
//    private Button actionBtn(String text, Runnable action) {
//        Button btn = new Button(text);
//        if (action != null) btn.setOnAction(e -> action.run());
//        return btn;
//    }
//
//    ═══════════════════════════════════════════════════════════════════════════
//    Static API
//    ═══════════════════════════════════════════════════════════════════════════
////
//    public static void log(String msg) {
//        dispatch(msg, LogLevel.DEFAULT);
//    }
//
//    public static void log(String msg, LogLevel level) {
//        dispatch(msg, level);
//    }
//
//    public static void info(String msg) {
//        dispatch(msg, LogLevel.INFO);
//    }
//
//    public static void warn(String msg) {
//        dispatch(msg, LogLevel.WARN);
//    }
//
//    public static void error(String msg) {
//        dispatch(msg, LogLevel.ERROR);
//    }
//
//    public static void success(String msg) {
//        dispatch(msg, LogLevel.SUCCESS);
//    }
//
//    public static void system(String msg) {
//        dispatch(msg, LogLevel.SYSTEM);
//    }
//
//    public static void debug(String msg) {
//        dispatch(msg, LogLevel.DEBUG);
//    }
//
//    public static void error(String msg, Throwable t) {
//        error(msg + ": " + t.getMessage());
//        for (var el : t.getStackTrace()) debug("  at " + el);
//    }
//
//    private static void dispatch(String msg, LogLevel level) {
//        if (INSTANCE != null) {
//            INSTANCE.appendLog(msg, level);
//        } else {
//            System.out.println("[" + level + "] " + msg);
//        }
//    }
//
//}
