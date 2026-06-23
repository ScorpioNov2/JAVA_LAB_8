package main.java.client.gui.controllers;

import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.image.ImageView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Window;
import main.java.client.gui.components.button.GatewaySubmitEvent;
import main.java.client.gui.factory.UiComponentFactory;
import main.java.client.gui.integration.LLMGateWay;
import main.java.client.gui.integration.LLMGatewayStream;
import main.java.client.gui.integration.StreamingPreviewManager;
import main.java.client.gui.pages.dashboard.BrowserPage;

import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.logging.Level;
import java.util.logging.Logger;

public class BrowserPageController {
    private static final Logger logger = Logger.getLogger(BrowserPageController.class.getName());

    private final BrowserPage view;
    private final LLMGateWay llmGateway;
    private final LLMGatewayStream streamGateway;
    private boolean isStreaming = true;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();

    public BrowserPageController(LLMGateWay llmGateway, LLMGatewayStream streamGateway) {
        this.llmGateway = llmGateway;
        this.streamGateway = streamGateway;
        this.view = new BrowserPage(llmGateway, streamGateway);
        this.initEventHandlers();
    }

    public BrowserPage getView() {
        return this.view;
    }

    private void initEventHandlers() {
        this.isStreaming = view.getStreamButton().isSelected();
        view.getStreamButton().setOnAction(e -> {
            isStreaming = view.getStreamButton().isSelected();
        });
        view.getSearchButton().setOnAction(event -> handleSearchAction(isStreaming));
        view.getSearchInput().setOnKeyPressed(event -> {
            if (event.getCode() == javafx.scene.input.KeyCode.ENTER) {
                handleSearchAction(isStreaming);
            }
        });
    }

//    private void handleSearchAction() {
//        String query = view.getSearchInputText().trim();
//        if (query.isEmpty()) return;
//
//        // Show the user's message immediately
//        view.addResultComponent(UiComponentFactory.create(
//                buildAlertJson("Message", query, "INFO"), null
//        ));
//        view.clearSearchInputText();
//
//        // Get the owner window once on the FX thread before going async
//        Window owner = view.getScene() != null ? view.getScene().getWindow() : null;
//
//        executor.submit(() -> {
//            try {
//                String json = llmGateway.sendQuery(query);
//

    /// /                Debug
    /// /                System.out.println("=== RAW JSON TO FACTORY ===");
    /// /                System.out.println(json);
    /// /                System.out.println("===========================");
//
//                // FIX: use UiComponentFactory (supports all component types)
//                // NOT UiAlertFactory (only supports alert)
//                Region component = UiComponentFactory.create(json, owner);
//
//                Platform.runLater(() -> {
//                    if (component != null) {
//                        view.addResultComponent(component);
//                    }
//                });
//
//            } catch (Exception e) {
//                logger.log(Level.SEVERE, "LLM Gateway error", e);
//                Platform.runLater(() -> view.addResultComponent(
//                        UiComponentFactory.create(
//                                buildAlertJson("Connection Error",
//                                        "Cannot reach Python LLM Gateway.", "ERROR"), null)
//                ));
//            }
//        });
//    }

    // Streaming ONLY
    private void handleSearchAction() {
        String query = view.getSearchInputText().trim();
        if (query.isEmpty()) return;

        view.addResultComponent(UiComponentFactory.create(
                buildAlertJson("Message", query, "INFO"), null
        ));
        view.clearSearchInputText();

        Window owner = view.getScene() != null ? view.getScene().getWindow() : null;

        // ── Live preview label ────────────────────────────────────────────────
        // TRƯỚC: CSS variable JavaFX không resolve được trong inline style
        //    -fx-text-fill: -fx-text-secondary     → WARNING: Could not resolve
        //    -fx-background-color: -fx-background-secondary → ClassCastException
        //
        // SAU: chỉ dùng properties JavaFX hiểu trực tiếp trong setStyle()
//        Label streamingLabel = new Label("●  Generating...");
//        streamingLabel.setWrapText(true);
//        streamingLabel.setOpacity(0.55);
//        streamingLabel.setStyle(
//                "-fx-font-size: 13px; -fx-padding: 8 12 8 12;"
//        );
//        streamingLabel.setMaxWidth(Double.MAX_VALUE);
//        streamingLabel.setMaxWidth(Double.MAX_VALUE);
        HBox streamingLabel = spinner("Generating...");
        view.addResultComponent(streamingLabel);

        // ── Background thread ─────────────────────────────────────────────────
        executor.submit(() -> streamGateway.sendQuery(
                query,

                // onToken — update label live with each chunk
                token -> Platform.runLater(() -> {
//                    String current = streamingLabel.getText();
//                    streamingLabel.setText(
//                            current.equals("●  Generating...") ? token : current + token
//                    );
//                    streamingLabel.setOpacity(1.0);
                    Label spinningLabel = (Label) streamingLabel.lookup(".spinning-label");
                    String current = spinningLabel.getText();
                    spinningLabel.setText(
                            current.equals("Generating...") ? token : current + token
                    );
                    streamingLabel.setOpacity(1.0);
                }),

                // onComplete — remove placeholder, render real component
                json -> Platform.runLater(() -> {
                    view.removeResultComponent(streamingLabel);
                    Region component = UiComponentFactory.create(json, owner);
                    view.addResultComponent(component);
                }),

                // onError — always remove label first, then show error
                // TRƯỚC: ConnectException xảy ra trước khi stream bắt đầu
                //           → label bị add nhưng không bao giờ được remove
                // SAU:   remove label trong mọi trường hợp lỗi
                error -> Platform.runLater(() -> {
                    view.removeResultComponent(streamingLabel);
                    view.addResultComponent(UiComponentFactory.create(
                            buildAlertJson("Connection Error",
                                    "Check connection to server!", "ERROR"),
                            null
                    ));
                })
        ));

//        Stream without rendering json
//        StreamingPreviewManager preview = new StreamingPreviewManager(view, owner);
//        executor.submit(() -> streamGateway.sendQuery(
//                query,
//                preview.onToken(),
//                preview.onComplete(),
//                preview.onError()));
    }

//    private void handleSearchAction(boolean isStreaming) {
//        String query = view.getSearchInputText().trim();
//        if (query.isEmpty()) return;
//
//        System.out.println(isStreaming);
//
//        // 1. Hiển thị tin nhắn của người dùng ngay lập tức
//        view.addResultComponent(UiComponentFactory.create(
//                buildAlertJson("Message", query, "INFO"), null
//        ));
//        view.clearSearchInputText();
//
//        // Lấy window owner một lần duy nhất trên FX thread trước khi chạy bất đồng bộ
//        Window owner = view.getScene() != null ? view.getScene().getWindow() : null;
//
//        if (isStreaming) {
//            // =================================================================
//            // STREAM
//            // =================================================================
//            HBox streamingLabel = spinner("Generating...");
//            view.addResultComponent(streamingLabel);
//
//            executor.submit(() -> streamGateway.sendQuery(
//                    query,
//                    // onToken — update token to chunk
//                    token -> Platform.runLater(() -> {
//                        Label spinningLabel = (Label) streamingLabel.lookup(".spinning-label");
//                        if (spinningLabel != null) {
//                            String current = spinningLabel.getText();
//                            spinningLabel.setText(
//                                    current.equals("Generating...") ? token : current + token
//                            );
//                        }
//                        streamingLabel.setOpacity(1.0);
//                    }),
//                    // onComplete
//                    json -> Platform.runLater(() -> {
//                        view.removeResultComponent(streamingLabel);
//                        Region component = UiComponentFactory.create(json, owner);
//                        if (component != null) {
//                            // Listen for the final submission event from the tab group workflow
//                            component.addEventHandler(GatewaySubmitEvent.GATEWAY_SUBMIT_TYPE, event -> {
//                                Map<String, Object> finalData = event.getFinalData();
//
//                                // 1. Serialize the form data map into a raw text payload
//                                StringBuilder sb = new StringBuilder("User Form Data Response:\n");
//                                finalData.forEach((k, v) -> sb.append(k).append(": ").append(v).append("\n"));
//                                String payload = sb.toString().trim();
//
//                                // 2. Re-trigger handleSearchAction to stream the payload to Python Proxy
//                                Platform.runLater(() -> {
//                                    // Execute helper method to re-activate the dynamic UI stream
//                                    triggerFormStreamAction(payload, isStreaming, owner);
//                                });
//                            });
//
//                            view.addResultComponent(component);
//                        }
//
//                    }),
//                    // onError — remove placeholder and display error
//                    error -> Platform.runLater(() -> {
//                        view.removeResultComponent(streamingLabel);
//                        view.addResultComponent(UiComponentFactory.create(
//                                buildAlertJson("Connection Error", "Check connection to server!", "ERROR"),
//                                null
//                        ));
//                    })
//            ));
//
//        } else {
//            // =================================================================
//            // NO STREAM
//            // =================================================================
//            HBox loadingLabel = spinner("Thinking...");
//            view.addResultComponent(loadingLabel);
//
//            executor.submit(() -> {
//                try {
//                    // call Gateway no stream
//                    String json = llmGateway.sendQuery(query);
//
//                    Region component = UiComponentFactory.create(json, owner);
//
//                    if (component != null) {
//                        // Register event handler for when the tab workflow completes
//                        component.addEventHandler(GatewaySubmitEvent.GATEWAY_SUBMIT_TYPE, event -> {
//                            Map<String, Object> finalData = event.getFinalData();
//
//                            // Data payload to be persisted via Python proxy memory
//                            System.out.println("Controller received final payload: " + finalData);
//
//                            // 1. Format Map into a newline-separated raw text string
//                            StringBuilder sb = new StringBuilder("User Form Data:\n");
//                            finalData.forEach((key, value) -> sb.append(key).append(": ").append(value).append("\n"));
//                            String textPayload = sb.toString().trim();
//
//                            // 2. Submit payload asynchronously to the llmGateway
//                            executor.submit(() -> {
//                                try {
//                                    String responseJson = llmGateway.sendQuery(textPayload);
//
//                                    // Render next UI component on the JavaFX application thread
//                                    Platform.runLater(() -> {
//                                        Region nextUi = UiComponentFactory.create(responseJson, owner);
//                                        view.addResultComponent(nextUi);
//                                    });
//                                } catch (Exception ex) {
//                                    ex.printStackTrace();
//                                }
//                            });
//                        });
//                    }
//
//                    Platform.runLater(() -> {
//                        view.removeResultComponent(loadingLabel); // Remove waiting label
//                        if (component != null) {
//                            view.addResultComponent(component);
//                        }
//                    });
//
//                } catch (Exception e) {
//                    logger.log(Level.SEVERE, "Non stream gateway error", e);
//                    Platform.runLater(() -> {
//                        view.removeResultComponent(loadingLabel);
//                        view.addResultComponent(UiComponentFactory.create(
//                                buildAlertJson("Connection Error", "Cannot reach non stream gateway.", "ERROR"),
//                                null
//                        ));
//                    });
//                }
//            });
//        }
//    }

    /**
     * Handles the search action initiated by the user, supporting both streaming and non-streaming modes.
     *
     * @param isStreaming True if the response should be streamed token by token, false otherwise.
     */
    private void handleSearchAction(boolean isStreaming) {
        String query = view.getSearchInputText().trim();
        if (query.isEmpty()) return;

        System.out.println(isStreaming);

        // 1. Immediately display the user's query message as an informational alert box
        view.addResultComponent(UiComponentFactory.create(
                buildAlertJson("Message", query, "INFO"), null
        ));
        view.clearSearchInputText();

        // Retrieve the window owner once on the JavaFX Application Thread before entering background execution
        Window owner = view.getScene() != null ? view.getScene().getWindow() : null;

        if (isStreaming) {
            // =================================================================
            // STREAMING MODE
            // =================================================================
            HBox streamingLabel = spinner("Generating...");
            view.addResultComponent(streamingLabel);

            executor.submit(() -> streamGateway.sendQuery(
                    query,
                    // onToken — Update the UI token by token
                    token -> Platform.runLater(() -> {
                        Label spinningLabel = (Label) streamingLabel.lookup(".spinning-label");
                        if (spinningLabel != null) {
                            String current = spinningLabel.getText();
                            spinningLabel.setText(
                                    current.equals("Generating...") ? token : current + token
                            );
                        }
                        streamingLabel.setOpacity(1.0);
                    }),
                    // onComplete — Render the component and bind submission event handlers
                    json -> Platform.runLater(() -> {
                        view.removeResultComponent(streamingLabel);
                        Region component = UiComponentFactory.create(json, owner);
                        if (component != null) {

                            // Single listener for both standalone forms and tabs workflows.
                            // The factory's create() already converts ComponentSubmitEvent →
                            // GatewaySubmitEvent for standalone components, so one listener here
                            // covers both cases with no risk of double-firing.
                            component.addEventHandler(GatewaySubmitEvent.GATEWAY_SUBMIT_TYPE, event -> {
                                Map<String, Object> finalData = (Map<String, Object>) (Map<?, ?>) event.getFinalData();
                                executeGatewaySubmission(finalData, isStreaming, owner);
                            });

                            view.addResultComponent(component);
                        }
                    }),
                    // onError — Remove placeholder animation and display the connection error
                    error -> Platform.runLater(() -> {
                        view.removeResultComponent(streamingLabel);
                        view.addResultComponent(UiComponentFactory.create(
                                buildAlertJson("Connection Error", "Check connection to server!", "ERROR"),
                                null
                        ));
                    })
            ));

        } else {
            // =================================================================
            // NON-STREAMING MODE
            // =================================================================
            HBox loadingLabel = spinner("Thinking...");
            view.addResultComponent(loadingLabel);

            executor.submit(() -> {
                try {
                    // Invoke the standard synchronous-response query via the non-streaming gateway
                    String json = llmGateway.sendQuery(query);

                    Region component = UiComponentFactory.create(json, owner);

                    if (component != null) {

                        // Single listener for both standalone forms and tabs workflows.
                        // The factory's create() already converts ComponentSubmitEvent →
                        // GatewaySubmitEvent for standalone components, so one listener here
                        // covers both cases with no risk of double-firing.
                        component.addEventHandler(GatewaySubmitEvent.GATEWAY_SUBMIT_TYPE, event -> {
                            Map<String, Object> finalData = (Map<String, Object>) (Map<?, ?>) event.getFinalData();
                            executeGatewaySubmission(finalData, isStreaming, owner);
                        });
                    }

                    Platform.runLater(() -> {
                        view.removeResultComponent(loadingLabel); // Remove waiting label
                        if (component != null) {
                            view.addResultComponent(component);
                        }
                    });

                } catch (Exception e) {
                    logger.log(Level.SEVERE, "Non stream gateway error", e);
                    Platform.runLater(() -> {
                        view.removeResultComponent(loadingLabel);
                        view.addResultComponent(UiComponentFactory.create(
                                buildAlertJson("Connection Error", "Cannot reach non stream gateway.", "ERROR"),
                                null
                        ));
                    });
                }
            });
        }
    }

    /**
     * Shared helper method: Receives Map data from Form/Tabs, formats the text payload string,
     * and forwards the asynchronous workflow execution to the appropriate Gateway.
     */
    private void executeGatewaySubmission(Map<String, Object> formData, boolean isStreaming, Window owner) {
        // 1. Format the Map into a newline-separated raw text payload string
        StringBuilder sb = new StringBuilder("User Form Data:\n");
        formData.forEach((key, value) -> sb.append(key).append(": ").append(value).append("\n"));
        String textPayload = sb.toString().trim();

        System.out.println("Executing submission to gateway, streaming=" + isStreaming);

        // 2. Route the workflow execution path based on the isStreaming configuration
        if (isStreaming) {
            // Forward the subsequent workflow execution to the real-time Stream processor
            Platform.runLater(() -> {
                triggerFormStreamAction(textPayload, isStreaming, owner);
            });
        } else {
            // Forward the subsequent workflow execution to the traditional non-streaming Gateway processor
            HBox loadingLabel = spinner("Thinking...");
            Platform.runLater(() -> view.addResultComponent(loadingLabel));

            executor.submit(() -> {
                try {
                    String responseJson = llmGateway.sendQuery(textPayload);

                    // Render the newly received result interface back on the JavaFX Application Thread
                    Platform.runLater(() -> {
                        view.removeResultComponent(loadingLabel);
                        Region nextUi = UiComponentFactory.create(responseJson, owner);
                        if (nextUi != null) {
                            // Same single-listener pattern — factory handles the ComponentSubmitEvent
                            // → GatewaySubmitEvent conversion, so no second listener needed here either.
                            nextUi.addEventHandler(GatewaySubmitEvent.GATEWAY_SUBMIT_TYPE, event -> {
                                Map<String, Object> finalData = (Map<String, Object>) (Map<?, ?>) event.getFinalData();
                                executeGatewaySubmission(finalData, isStreaming, owner);
                            });

                            view.addResultComponent(nextUi);
                        }
                    });
                } catch (Exception ex) {
                    Platform.runLater(() -> {
                        view.removeResultComponent(loadingLabel);
                        view.addResultComponent(UiComponentFactory.create(
                                buildAlertJson("Connection Error", "Cannot reach non stream gateway.", "ERROR"), null
                        ));
                    });
                    ex.printStackTrace();
                }
            });
        }
    }

    private HBox spinner(String message) {
        HBox row = new HBox(8);
        row.setAlignment(Pos.BOTTOM_LEFT);
        row.setPadding(new Insets(8, 0, 0, 0));

        ImageView duckView = new ImageView("/main/resources/static/icons/yellow-duck.png");
        duckView.setFitWidth(16);
        duckView.setFitHeight(16);
        duckView.setPreserveRatio(true);
//        row.setAlignment(Pos.CENTER_LEFT);

        ProgressIndicator pi = new ProgressIndicator(-1);
        pi.setPrefSize(10, 10);
        pi.setMinSize(10, 10);
        HBox.setHgrow(pi, Priority.NEVER);

        VBox iconWrapper = new VBox(2);
        iconWrapper.getChildren().addAll(pi, duckView);
        iconWrapper.setPrefSize(16, 16);
        iconWrapper.setMinSize(16, 16);
        iconWrapper.setAlignment(Pos.BOTTOM_LEFT);
        iconWrapper.setPadding(new Insets(0, 0, 4, 0));

        Label lbl = new Label(message);
        lbl.getStyleClass().add("spinning-label");
        lbl.setWrapText(true);
        lbl.setStyle("-fx-font-size: 12px; -fx-opacity: 0.45;");
        lbl.setPadding(new Insets(0, 16, 0, 0));
        HBox.setHgrow(lbl, Priority.ALWAYS);
        lbl.setMaxWidth(Double.MAX_VALUE);

        row.getChildren().addAll(iconWrapper, lbl);
        return row;
    }

    private String buildAlertJson(String title, String message, String variant) {
        return String.format(
                "{\"type\":\"alert\",\"props\":{\"title\":\"%s\",\"message\":\"%s\",\"variant\":\"%s\"}}",
                title.replace("\"", "\\\""),
                message.replace("\"", "\\\""),
                variant
        );
    }

    private void triggerFormStreamAction(String payload, boolean isStreaming, Window owner) {
        HBox nextStreamingLabel = spinner("Processing form data...");
        view.addResultComponent(nextStreamingLabel);

        executor.submit(() -> streamGateway.sendQuery(
                payload, // Push form data string to the Python Proxy
                // onToken
                token -> Platform.runLater(() -> {
                    Label spinningLabel = (Label) nextStreamingLabel.lookup(".spinning-label");
                    if (spinningLabel != null) {
                        String current = spinningLabel.getText();
                        spinningLabel.setText(current.equals("Processing form data...") ? token : current + token);
                    }
                }),
                // onComplete
                nextJson -> Platform.runLater(() -> {
                    view.removeResultComponent(nextStreamingLabel);
                    Region nextComponent = UiComponentFactory.create(nextJson, owner);
                    if (nextComponent != null) {
                        // Recursively wire the same handler so chained form/tabs workflows
                        // also get a spinner and reach the gateway on each submission.
                        nextComponent.addEventHandler(GatewaySubmitEvent.GATEWAY_SUBMIT_TYPE, e -> {
                            Map<String, Object> finalData = (Map<String, Object>) (Map<?, ?>) e.getFinalData();
                            executeGatewaySubmission(finalData, isStreaming, owner);
                        });
                        view.addResultComponent(nextComponent);
                    }
                }),
                // onError
                err -> Platform.runLater(() -> {
                    view.removeResultComponent(nextStreamingLabel);
                    // Display error message...
                })
        ));
    }

}


//package main.java.client.gui.controllers;
//
//import javafx.application.Platform;
//import javafx.scene.layout.Region;
//import javafx.stage.Window;
//import main.java.client.gui.factory.UiAlertFactory;
//import main.java.client.gui.factory.UiComponentFactory;
//import main.java.client.gui.integration.LLMGateWay;
//import main.java.client.gui.pages.dashboard.BrowserPage;
//
//import java.util.concurrent.ExecutorService;
//import java.util.concurrent.Executors;
//import java.util.logging.Level;
//import java.util.logging.Logger;
//
//public class BrowserPageController {
//    private static final Logger logger = Logger.getLogger(BrowserPageController.class.getName());
//
//    // Controller manages the lifecycle of its own View
//    private final BrowserPage view;
//    private final LLMGateWay llmGateway;
//    private final ExecutorService executor = Executors.newSingleThreadExecutor();
//
//    // Receives the required Gateway and initializes the View internally
//    public BrowserPageController(LLMGateWay llmGateway) {
//        this.llmGateway = llmGateway;
//
//        // Controller instantiates its own View
//        this.view = new BrowserPage(llmGateway);
//
//        // Bind event handlers after View is created
//        this.initEventHandlers();
//    }
//
//    /**
//     * Getter for the Dashboard/Main layer to retrieve and display the View
//     */
//    public BrowserPage getView() {
//        return this.view;
//    }
//
//    private void initEventHandlers() {
//        System.out.println("LOG in Class main.java.client.gui.controllers.BrowserPageController");
//        view.getSearchButton().setOnAction(event -> handleSearchAction());
//    }
//
//    private void handleSearchAction() {
/// /        this.testAddComponent();
//        String query = view.getSearchInputText().trim();
//        if (query.isEmpty()) {
//            return;
//        }
//
////        view.clearResults();
//        view.addResultComponent(UiAlertFactory.create(
//                buildAlert("Message", query, "INFO")
//        ));
//
////        view.getSearchInput().clear();
//        view.clearSearchInputText();
//
//        executor.submit(() -> {
//            try {
//                String jsonResponseFromPython = llmGateway.sendQuery(query);
//                Region alertComponent = UiAlertFactory.create(jsonResponseFromPython);
//
//                Platform.runLater(() -> {
////                    view.clearResults();
//                    if (alertComponent != null) {
//                        view.addResultComponent(alertComponent);
//                    }
//                });
//            } catch (Exception e) {
//                logger.log(Level.SEVERE, "LLM Gateway error", e);
//                Platform.runLater(() -> {
////                    view.clearResults();
//                    view.addResultComponent(UiAlertFactory.create(
//                            buildAlert("Connection Error", "Cannot reach Python LLM Gateway.", "ERROR")
//                    ));
//                });
//            }
//        });
//    }
//
//    /**
//     * Builds a safe JSON alert string, escaping special characters in title and message
//     */
//    private String buildAlert(String title, String message, String variant) {
//        return String.format(
//                "{\"title\":\"%s\",\"message\":\"%s\",\"variant\":\"%s\"}",
//                title.replace("\"", "\\\""),
//                message.replace("\"", "\\\""),
//                variant
//        );
//    }
//
//    private void testAddComponent() {
//        Window owner = view.getScene().getWindow();
//
//        // ── 1. Alert ─────────────────────────────────────────────────────────
//        Region alert = UiComponentFactory.create("""
//            {
//              "type": "alert",
//              "props": {
//                "title": "Cập nhật thành công",
//                "message": "Dữ liệu đã được lưu vào cơ sở dữ liệu.",
//                "variant": "SUCCESS"
//              }
//            }
//            """, owner);
//
//        // ── 2. Diff viewer ───────────────────────────────────────────────────
//        Region diff = UiComponentFactory.create("""
//            {
//              "type": "diff",
//              "props": {
//                "title": "Thay đổi: HelloWorld.java",
//                "lines": [
//                  { "type": "context",  "content": "public class HelloWorld {" },
//                  { "type": "removed",  "content": "    System.out.println(\\"Hello World\\");" },
//                  { "type": "added",    "content": "    System.out.println(\\"Xin chào, Thế Giới!\\");" },
//                  { "type": "context",  "content": "}" }
//                ]
//              }
//            }
//            """, owner);
//
//        // ── 3. Checkbox group ────────────────────────────────────────────────
//        Region checkbox = UiComponentFactory.create("""
//            {
//              "type": "checkbox_group",
//              "props": {
//                "title": "Chọn ngôn ngữ bạn biết",
//                "submit_label": "Xác nhận",
//                "options": [
//                  { "id": "java",   "label": "Java",       "checked": true  },
//                  { "id": "python", "label": "Python",     "checked": false },
//                  { "id": "kotlin", "label": "Kotlin",     "checked": false },
//                  { "id": "js",     "label": "JavaScript", "checked": true  }
//                ]
//              }
//            }
//            """, owner);
//
//        // ── 4. Input form ────────────────────────────────────────────────────
//        Region form = UiComponentFactory.create("""
//            {
//              "type": "input_form",
//              "props": {
//                "title": "Đăng ký tài khoản",
//                "submit_label": "Tạo tài khoản",
//                "fields": [
//                  { "id": "name",     "label": "Họ và tên",  "placeholder": "Nguyễn Văn A",  "type": "text"     },
//                  { "id": "email",    "label": "Email",       "placeholder": "a@example.com",  "type": "text"     },
//                  { "id": "password", "label": "Mật khẩu",   "placeholder": "••••••••",       "type": "password" },
//                  { "id": "bio",      "label": "Giới thiệu", "placeholder": "Vài dòng về bạn","type": "textarea" }
//                ]
//              }
//            }
//            """, owner);
//
//        // ── 5. Alert dialog ──────────────────────────────────────────────────
//        Region dialog = UiComponentFactory.create("""
//            {
//              "type": "alert_dialog",
//              "props": {
//                "title": "Xác nhận xóa",
//                "message": "Bạn có chắc muốn xóa mục này không? Hành động này không thể hoàn tác.",
//                "confirm_label": "Xóa ngay",
//                "cancel_label": "Hủy",
//                "variant": "DESTRUCTIVE"
//              }
//            }
//            """, owner);
//
//        // ── 6. Toast ─────────────────────────────────────────────────────────
//        Region toast = UiComponentFactory.create("""
//            {
//              "type": "toast",
//              "props": {
//                "title": "Đã sao chép",
//                "message": "Liên kết đã được sao chép vào clipboard.",
//                "variant": "SUCCESS",
//                "duration_ms": 3000
//              }
//            }
//            """, owner);
//
//        // ── 7. Progress bar ──────────────────────────────────────────────────
//        Region progress = UiComponentFactory.create("""
//            {
//              "type": "progress",
//              "props": {
//                "label": "Đang tải dữ liệu...",
//                "value": 0.65,
//                "indeterminate": false
//              }
//            }
//            """, owner);
//
//        // ── 8. Table ─────────────────────────────────────────────────────────
//        Region table = UiComponentFactory.create("""
//            {
//              "type": "table",
//              "props": {
//                "columns": [
//                  { "id": "name",   "label": "Tên",      "width": 160 },
//                  { "id": "role",   "label": "Vai trò",  "width": 130 },
//                  { "id": "status", "label": "Trạng thái","width": 120 }
//                ],
//                "rows": [
//                  { "name": "Nguyễn Văn A", "role": "Admin",     "status": "Active"   },
//                  { "name": "Trần Thị B",   "role": "Developer", "status": "Active"   },
//                  { "name": "Lê Văn C",     "role": "Designer",  "status": "Inactive" }
//                ]
//              }
//            }
//            """, owner);
//
//        // ── 9. Tabs ──────────────────────────────────────────────────────────
//        Region tabs = UiComponentFactory.create("""
//            {
//              "type": "tabs",
//              "props": {
//                "tabs": [
//                  {
//                    "label": "Thông tin",
//                    "content_type": "alert",
//                    "content": {
//                      "title": "Tab 1",
//                      "message": "Nội dung tab Thông tin.",
//                      "variant": "INFO"
//                    }
//                  },
//                  {
//                    "label": "Cảnh báo",
//                    "content_type": "alert",
//                    "content": {
//                      "title": "Chú ý",
//                      "message": "Nội dung tab Cảnh báo.",
//                      "variant": "WARNING"
//                    }
//                  }
//                ]
//              }
//            }
//            """, owner);
//
//        // ── 10. Radio group ──────────────────────────────────────────────────
//        Region radio = UiComponentFactory.create("""
//            {
//              "type": "radio_group",
//              "props": {
//                "title": "Bạn thích framework nào?",
//                "options": ["Spring Boot", "Quarkus", "Micronaut", "Jakarta EE"],
//                "submit_label": "Bình chọn"
//              }
//            }
//            """, owner);
//
//        // ── 11. Select dropdown ──────────────────────────────────────────────
//        Region select = UiComponentFactory.create("""
//            {
//              "type": "select",
//              "props": {
//                "label": "Chọn múi giờ",
//                "options": ["UTC+7 (Hà Nội)", "UTC+8 (Singapore)", "UTC+9 (Tokyo)", "UTC+0 (London)"],
//                "default": "UTC+7 (Hà Nội)",
//                "submit_label": "Áp dụng"
//              }
//            }
//            """, owner);
//
//        // ── 12. Slider ───────────────────────────────────────────────────────
//        Region slider = UiComponentFactory.create("""
//            {
//              "type": "slider",
//              "props": {
//                "label": "Độ sáng màn hình",
//                "min": 0,
//                "max": 100,
//                "value": 75,
//                "submit_label": "Lưu cài đặt"
//              }
//            }
//            """, owner);
//
//        // ── 13. File action (read) ───────────────────────────────────────────
//        Region fileAction = UiComponentFactory.create("""
//            {
//              "type": "file_action",
//              "props": {
//                "action": "read",
//                "path": "%s/demo.txt",
//                "encoding": "UTF-8"
//              }
//            }
//            """.formatted(System.getProperty("user.home")), owner);
//
//        // ── Thêm tất cả vào layout ───────────────────────────────────────────
//        view.addAllResultComponent(
//                alert, diff, checkbox, form,
//                dialog, toast, progress, table,
//                tabs, radio, select, slider, fileAction
//        );
//    }
//}
//
//
////package main.java.client.gui.controllers;
////
////import javafx.application.Platform;
////import javafx.scene.layout.Region;
////import main.java.client.gui.factory.UiAlertFactory;
////import main.java.client.gui.integration.LLMGateWay; // Lớp quản lý kết nối Python của bạn
////import main.java.client.gui.pages.dashboard.BrowserPage;
////
////public class BrowserPageController {
////    private final BrowserPage view;
////    private final LLMGateWay llmGateway;
////
////    public BrowserPageController(BrowserPage view, LLMGateWay llmGateway) {
////        this.view = view;
////        this.llmGateway = llmGateway;
////        this.initEventHandlers();
////    }
////
////    /**
////     * Bắt sự kiện Click nút bấm Search từ View gửi sang
////     */
////    private void initEventHandlers() {
////        view.getSearchButton().setOnAction(event -> handleSearchAction());
////    }
////
////    private void handleSearchAction() {
////        String query = view.getSearchInputText().trim();
////        if (query.isEmpty()) {
////            return;
////        }
////
////        // Hiển thị trạng thái Loading tạm thời trên giao diện
////        view.clearResults();
////        view.addResultComponent(UiAlertFactory.create(
////                "{\"title\":\"System\",\"message\":\"Processing logic with Qwen3.5 via Python...\",\"variant\":\"INFO\"}"
////        ));
////
////        // Chạy bất đồng bộ (Background Thread) để tránh đơ đứng màn hình JavaFX
////        new Thread(() -> {
////            try {
////                // 1. Gọi tới Python thông qua LLMGateWay để nhận chuỗi JSON kết quả
////                // (Python đã xử lý calltool của Qwen3.5 và tính toán xong)
////                String jsonResponseFromPython = llmGateway.sendQuery(query);
////
////                // 2. Sử dụng Factory thuần để parse chuỗi JSON thành Node giao diện
////                Region alertComponent = UiAlertFactory.create(jsonResponseFromPython);
////
////                // 3. Đẩy Component mới lên luồng đồ họa chính của JavaFX
////                Platform.runLater(() -> {
////                    view.clearResults(); // Xóa chữ Loading đi
////                    if (alertComponent != null) {
////                        view.addResultComponent(alertComponent); // Đẩy Alert thật vào
////                    }
////                });
////
////            } catch (Exception e) {
////                Platform.runLater(() -> {
////                    view.clearResults();
////                    view.addResultComponent(UiAlertFactory.create(
////                            "{\"title\":\"Connection Error\",\"message\":\"Cannot reach Python LLM Gateway.\",\"variant\":\"ERROR\"}"
////                    ));
////                });
////                e.printStackTrace();
////            }
////        }).start();
////    }
////}


//package main.java.client.gui.controllers;
//
//import javafx.application.Platform;
//import javafx.geometry.Insets;
//import javafx.geometry.Pos;
//import javafx.scene.control.Label;
//import javafx.scene.control.ProgressIndicator;
//import javafx.scene.image.ImageView;
//import javafx.scene.layout.HBox;
//import javafx.scene.layout.Priority;
//import javafx.scene.layout.Region;
//import javafx.scene.layout.VBox;
//import javafx.stage.Window;
//import main.java.client.gui.components.button.GatewaySubmitEvent;
//import main.java.client.gui.factory.UiComponentFactory;
//import main.java.client.gui.integration.LLMGateWay;
//import main.java.client.gui.integration.LLMGatewayStream;
//import main.java.client.gui.integration.StreamingPreviewManager;
//import main.java.client.gui.pages.dashboard.BrowserPage;
//
//import java.util.Map;
//import java.util.concurrent.ExecutorService;
//import java.util.concurrent.Executors;
//import java.util.logging.Level;
//import java.util.logging.Logger;
//
//public class BrowserPageController {
//    private static final Logger logger = Logger.getLogger(BrowserPageController.class.getName());
//
//    private final BrowserPage view;
//    private final LLMGateWay llmGateway;
//    private final LLMGatewayStream streamGateway;
//    private boolean isStreaming = true;
//    private final ExecutorService executor = Executors.newSingleThreadExecutor();
//
//    public BrowserPageController(LLMGateWay llmGateway, LLMGatewayStream streamGateway) {
//        this.llmGateway = llmGateway;
//        this.streamGateway = streamGateway;
//        this.view = new BrowserPage(llmGateway, streamGateway);
//        this.initEventHandlers();
//    }
//
//    public BrowserPage getView() {
//        return this.view;
//    }
//
//    private void initEventHandlers() {
//        this.isStreaming = view.getStreamButton().isSelected();
//        view.getStreamButton().setOnAction(e -> {
//            isStreaming = view.getStreamButton().isSelected();
//        });
//        view.getSearchButton().setOnAction(event -> handleSearchAction(isStreaming));
//        view.getSearchInput().setOnKeyPressed(event -> {
//            if (event.getCode() == javafx.scene.input.KeyCode.ENTER) {
//                handleSearchAction(isStreaming);
//            }
//        });
//    }
//
////    private void handleSearchAction() {
////        String query = view.getSearchInputText().trim();
////        if (query.isEmpty()) return;
////
////        // Show the user's message immediately
////        view.addResultComponent(UiComponentFactory.create(
////                buildAlertJson("Message", query, "INFO"), null
////        ));
////        view.clearSearchInputText();
////
////        // Get the owner window once on the FX thread before going async
////        Window owner = view.getScene() != null ? view.getScene().getWindow() : null;
////
////        executor.submit(() -> {
////            try {
////                String json = llmGateway.sendQuery(query);
////
//
//    /// /                Debug
//    /// /                System.out.println("=== RAW JSON TO FACTORY ===");
//    /// /                System.out.println(json);
//    /// /                System.out.println("===========================");
////
////                // FIX: use UiComponentFactory (supports all component types)
////                // NOT UiAlertFactory (only supports alert)
////                Region component = UiComponentFactory.create(json, owner);
////
////                Platform.runLater(() -> {
////                    if (component != null) {
////                        view.addResultComponent(component);
////                    }
////                });
////
////            } catch (Exception e) {
////                logger.log(Level.SEVERE, "LLM Gateway error", e);
////                Platform.runLater(() -> view.addResultComponent(
////                        UiComponentFactory.create(
////                                buildAlertJson("Connection Error",
////                                        "Cannot reach Python LLM Gateway.", "ERROR"), null)
////                ));
////            }
////        });
////    }
//
//    // Streaming ONLY
//    private void handleSearchAction() {
//        String query = view.getSearchInputText().trim();
//        if (query.isEmpty()) return;
//
//        view.addResultComponent(UiComponentFactory.create(
//                buildAlertJson("Message", query, "INFO"), null
//        ));
//        view.clearSearchInputText();
//
//        Window owner = view.getScene() != null ? view.getScene().getWindow() : null;
//
//        // ── Live preview label ────────────────────────────────────────────────
//        // TRƯỚC: CSS variable JavaFX không resolve được trong inline style
//        //    -fx-text-fill: -fx-text-secondary     → WARNING: Could not resolve
//        //    -fx-background-color: -fx-background-secondary → ClassCastException
//        //
//        // SAU: chỉ dùng properties JavaFX hiểu trực tiếp trong setStyle()
////        Label streamingLabel = new Label("●  Generating...");
////        streamingLabel.setWrapText(true);
////        streamingLabel.setOpacity(0.55);
////        streamingLabel.setStyle(
////                "-fx-font-size: 13px; -fx-padding: 8 12 8 12;"
////        );
////        streamingLabel.setMaxWidth(Double.MAX_VALUE);
////        streamingLabel.setMaxWidth(Double.MAX_VALUE);
//        HBox streamingLabel = spinner("Generating...");
//        view.addResultComponent(streamingLabel);
//
//        // ── Background thread ─────────────────────────────────────────────────
//        executor.submit(() -> streamGateway.sendQuery(
//                query,
//
//                // onToken — update label live with each chunk
//                token -> Platform.runLater(() -> {
////                    String current = streamingLabel.getText();
////                    streamingLabel.setText(
////                            current.equals("●  Generating...") ? token : current + token
////                    );
////                    streamingLabel.setOpacity(1.0);
//                    Label spinningLabel = (Label) streamingLabel.lookup(".spinning-label");
//                    String current = spinningLabel.getText();
//                    spinningLabel.setText(
//                            current.equals("Generating...") ? token : current + token
//                    );
//                    streamingLabel.setOpacity(1.0);
//                }),
//
//                // onComplete — remove placeholder, render real component
//                json -> Platform.runLater(() -> {
//                    view.removeResultComponent(streamingLabel);
//                    Region component = UiComponentFactory.create(json, owner);
//                    view.addResultComponent(component);
//                }),
//
//                // onError — always remove label first, then show error
//                // TRƯỚC: ConnectException xảy ra trước khi stream bắt đầu
//                //           → label bị add nhưng không bao giờ được remove
//                // SAU:   remove label trong mọi trường hợp lỗi
//                error -> Platform.runLater(() -> {
//                    view.removeResultComponent(streamingLabel);
//                    view.addResultComponent(UiComponentFactory.create(
//                            buildAlertJson("Connection Error",
//                                    "Check connection to server!", "ERROR"),
//                            null
//                    ));
//                })
//        ));
//
////        Stream without rendering json
////        StreamingPreviewManager preview = new StreamingPreviewManager(view, owner);
////        executor.submit(() -> streamGateway.sendQuery(
////                query,
////                preview.onToken(),
////                preview.onComplete(),
////                preview.onError()));
//    }
//
////    private void handleSearchAction(boolean isStreaming) {
////        String query = view.getSearchInputText().trim();
////        if (query.isEmpty()) return;
////
////        System.out.println(isStreaming);
////
////        // 1. Hiển thị tin nhắn của người dùng ngay lập tức
////        view.addResultComponent(UiComponentFactory.create(
////                buildAlertJson("Message", query, "INFO"), null
////        ));
////        view.clearSearchInputText();
////
////        // Lấy window owner một lần duy nhất trên FX thread trước khi chạy bất đồng bộ
////        Window owner = view.getScene() != null ? view.getScene().getWindow() : null;
////
////        if (isStreaming) {
////            // =================================================================
////            // STREAM
////            // =================================================================
////            HBox streamingLabel = spinner("Generating...");
////            view.addResultComponent(streamingLabel);
////
////            executor.submit(() -> streamGateway.sendQuery(
////                    query,
////                    // onToken — update token to chunk
////                    token -> Platform.runLater(() -> {
////                        Label spinningLabel = (Label) streamingLabel.lookup(".spinning-label");
////                        if (spinningLabel != null) {
////                            String current = spinningLabel.getText();
////                            spinningLabel.setText(
////                                    current.equals("Generating...") ? token : current + token
////                            );
////                        }
////                        streamingLabel.setOpacity(1.0);
////                    }),
////                    // onComplete
////                    json -> Platform.runLater(() -> {
////                        view.removeResultComponent(streamingLabel);
////                        Region component = UiComponentFactory.create(json, owner);
////                        if (component != null) {
////                            // Listen for the final submission event from the tab group workflow
////                            component.addEventHandler(GatewaySubmitEvent.GATEWAY_SUBMIT_TYPE, event -> {
////                                Map<String, Object> finalData = event.getFinalData();
////
////                                // 1. Serialize the form data map into a raw text payload
////                                StringBuilder sb = new StringBuilder("User Form Data Response:\n");
////                                finalData.forEach((k, v) -> sb.append(k).append(": ").append(v).append("\n"));
////                                String payload = sb.toString().trim();
////
////                                // 2. Re-trigger handleSearchAction to stream the payload to Python Proxy
////                                Platform.runLater(() -> {
////                                    // Execute helper method to re-activate the dynamic UI stream
////                                    triggerFormStreamAction(payload, isStreaming, owner);
////                                });
////                            });
////
////                            view.addResultComponent(component);
////                        }
////
////                    }),
////                    // onError — remove placeholder and display error
////                    error -> Platform.runLater(() -> {
////                        view.removeResultComponent(streamingLabel);
////                        view.addResultComponent(UiComponentFactory.create(
////                                buildAlertJson("Connection Error", "Check connection to server!", "ERROR"),
////                                null
////                        ));
////                    })
////            ));
////
////        } else {
////            // =================================================================
////            // NO STREAM
////            // =================================================================
////            HBox loadingLabel = spinner("Thinking...");
////            view.addResultComponent(loadingLabel);
////
////            executor.submit(() -> {
////                try {
////                    // call Gateway no stream
////                    String json = llmGateway.sendQuery(query);
////
////                    Region component = UiComponentFactory.create(json, owner);
////
////                    if (component != null) {
////                        // Register event handler for when the tab workflow completes
////                        component.addEventHandler(GatewaySubmitEvent.GATEWAY_SUBMIT_TYPE, event -> {
////                            Map<String, Object> finalData = event.getFinalData();
////
////                            // Data payload to be persisted via Python proxy memory
////                            System.out.println("Controller received final payload: " + finalData);
////
////                            // 1. Format Map into a newline-separated raw text string
////                            StringBuilder sb = new StringBuilder("User Form Data:\n");
////                            finalData.forEach((key, value) -> sb.append(key).append(": ").append(value).append("\n"));
////                            String textPayload = sb.toString().trim();
////
////                            // 2. Submit payload asynchronously to the llmGateway
////                            executor.submit(() -> {
////                                try {
////                                    String responseJson = llmGateway.sendQuery(textPayload);
////
////                                    // Render next UI component on the JavaFX application thread
////                                    Platform.runLater(() -> {
////                                        Region nextUi = UiComponentFactory.create(responseJson, owner);
////                                        view.addResultComponent(nextUi);
////                                    });
////                                } catch (Exception ex) {
////                                    ex.printStackTrace();
////                                }
////                            });
////                        });
////                    }
////
////                    Platform.runLater(() -> {
////                        view.removeResultComponent(loadingLabel); // Remove waiting label
////                        if (component != null) {
////                            view.addResultComponent(component);
////                        }
////                    });
////
////                } catch (Exception e) {
////                    logger.log(Level.SEVERE, "Non stream gateway error", e);
////                    Platform.runLater(() -> {
////                        view.removeResultComponent(loadingLabel);
////                        view.addResultComponent(UiComponentFactory.create(
////                                buildAlertJson("Connection Error", "Cannot reach non stream gateway.", "ERROR"),
////                                null
////                        ));
////                    });
////                }
////            });
////        }
////    }
//
//    /**
//     * Handles the search action initiated by the user, supporting both streaming and non-streaming modes.
//     *
//     * @param isStreaming True if the response should be streamed token by token, false otherwise.
//     */
//    private void handleSearchAction(boolean isStreaming) {
//        String query = view.getSearchInputText().trim();
//        if (query.isEmpty()) return;
//
//        System.out.println(isStreaming);
//
//        // 1. Immediately display the user's query message as an informational alert box
//        view.addResultComponent(UiComponentFactory.create(
//                buildAlertJson("Message", query, "INFO"), null
//        ));
//        view.clearSearchInputText();
//
//        // Retrieve the window owner once on the JavaFX Application Thread before entering background execution
//        Window owner = view.getScene() != null ? view.getScene().getWindow() : null;
//
//        if (isStreaming) {
//            // =================================================================
//            // STREAMING MODE
//            // =================================================================
//            HBox streamingLabel = spinner("Generating...");
//            view.addResultComponent(streamingLabel);
//
//            executor.submit(() -> streamGateway.sendQuery(
//                    query,
//                    // onToken — Update the UI token by token
//                    token -> Platform.runLater(() -> {
//                        Label spinningLabel = (Label) streamingLabel.lookup(".spinning-label");
//                        if (spinningLabel != null) {
//                            String current = spinningLabel.getText();
//                            spinningLabel.setText(
//                                    current.equals("Generating...") ? token : current + token
//                            );
//                        }
//                        streamingLabel.setOpacity(1.0);
//                    }),
//                    // onComplete — Render the component and bind submission event handlers
//                    json -> Platform.runLater(() -> {
//                        view.removeResultComponent(streamingLabel);
//                        Region component = UiComponentFactory.create(json, owner);
//                        if (component != null) {
//
//                            // Single listener for both standalone forms and tabs workflows.
//                            // The factory's create() already converts ComponentSubmitEvent →
//                            // GatewaySubmitEvent for standalone components, so one listener here
//                            // covers both cases with no risk of double-firing.
//                            component.addEventHandler(GatewaySubmitEvent.GATEWAY_SUBMIT_TYPE, event -> {
//                                Map<String, Object> finalData = (Map<String, Object>) (Map<?, ?>) event.getFinalData();
//                                executeGatewaySubmission(finalData, isStreaming, owner);
//                            });
//
//                            view.addResultComponent(component);
//                        }
//                    }),
//                    // onError — Remove placeholder animation and display the connection error
//                    error -> Platform.runLater(() -> {
//                        view.removeResultComponent(streamingLabel);
//                        view.addResultComponent(UiComponentFactory.create(
//                                buildAlertJson("Connection Error", "Check connection to server!", "ERROR"),
//                                null
//                        ));
//                    })
//            ));
//
//        } else {
//            // =================================================================
//            // NON-STREAMING MODE
//            // =================================================================
//            HBox loadingLabel = spinner("Thinking...");
//            view.addResultComponent(loadingLabel);
//
//            executor.submit(() -> {
//                try {
//                    // Invoke the standard synchronous-response query via the non-streaming gateway
//                    String json = llmGateway.sendQuery(query);
//
//                    Region component = UiComponentFactory.create(json, owner);
//
//                    if (component != null) {
//
//                        // Single listener for both standalone forms and tabs workflows.
//                        // The factory's create() already converts ComponentSubmitEvent →
//                        // GatewaySubmitEvent for standalone components, so one listener here
//                        // covers both cases with no risk of double-firing.
//                        component.addEventHandler(GatewaySubmitEvent.GATEWAY_SUBMIT_TYPE, event -> {
//                            Map<String, Object> finalData = (Map<String, Object>) (Map<?, ?>) event.getFinalData();
//                            executeGatewaySubmission(finalData, isStreaming, owner);
//                        });
//                    }
//
//                    Platform.runLater(() -> {
//                        view.removeResultComponent(loadingLabel); // Remove waiting label
//                        if (component != null) {
//                            view.addResultComponent(component);
//                        }
//                    });
//
//                } catch (Exception e) {
//                    logger.log(Level.SEVERE, "Non stream gateway error", e);
//                    Platform.runLater(() -> {
//                        view.removeResultComponent(loadingLabel);
//                        view.addResultComponent(UiComponentFactory.create(
//                                buildAlertJson("Connection Error", "Cannot reach non stream gateway.", "ERROR"),
//                                null
//                        ));
//                    });
//                }
//            });
//        }
//    }
//
//    /**
//     * Shared helper method: Receives Map data from Form/Tabs, formats the text payload string,
//     * and forwards the asynchronous workflow execution to the appropriate Gateway.
//     */
//    private void executeGatewaySubmission(Map<String, Object> formData, boolean isStreaming, Window owner) {
//        // 1. Format the Map into a newline-separated raw text payload string
//        StringBuilder sb = new StringBuilder("User Form Data:\n");
//        formData.forEach((key, value) -> sb.append(key).append(": ").append(value).append("\n"));
//        String textPayload = sb.toString().trim();
//
//        System.out.println("Executing submission to gateway, streaming=" + isStreaming);
//
//        // 2. Route the workflow execution path based on the isStreaming configuration
//        if (isStreaming) {
//            // Forward the subsequent workflow execution to the real-time Stream processor
//            Platform.runLater(() -> {
//                triggerFormStreamAction(textPayload, isStreaming, owner);
//            });
//        } else {
//            // Forward the subsequent workflow execution to the traditional non-streaming Gateway processor
//            executor.submit(() -> {
//                try {
//                    String responseJson = llmGateway.sendQuery(textPayload);
//
//                    // Render the newly received result interface back on the JavaFX Application Thread
//                    Platform.runLater(() -> {
//                        Region nextUi = UiComponentFactory.create(responseJson, owner);
//                        if (nextUi != null) {
//                            // Recursive pattern: Re-bind event handlers if the newly generated UI contains another Form/Tabs component
//                            // Same single-listener pattern — factory handles the ComponentSubmitEvent
//                            // → GatewaySubmitEvent conversion, so no second listener needed here either.
//                            nextUi.addEventHandler(GatewaySubmitEvent.GATEWAY_SUBMIT_TYPE, event -> {
//                                Map<String, Object> finalData = (Map<String, Object>) (Map<?, ?>) event.getFinalData();
//                                executeGatewaySubmission(finalData, isStreaming, owner);
//                            });
//
//                            view.addResultComponent(nextUi);
//                        }
//                    });
//                } catch (Exception ex) {
//                    ex.printStackTrace();
//                }
//            });
//        }
//    }
//
//    private HBox spinner(String message) {
//        HBox row = new HBox(8);
//        row.setAlignment(Pos.BOTTOM_LEFT);
//        row.setPadding(new Insets(8, 0, 0, 0));
//
//        ImageView duckView = new ImageView("/main/resources/static/icons/yellow-duck.png");
//        duckView.setFitWidth(16);
//        duckView.setFitHeight(16);
//        duckView.setPreserveRatio(true);
////        row.setAlignment(Pos.CENTER_LEFT);
//
//        ProgressIndicator pi = new ProgressIndicator(-1);
//        pi.setPrefSize(10, 10);
//        pi.setMinSize(10, 10);
//        HBox.setHgrow(pi, Priority.NEVER);
//
//        VBox iconWrapper = new VBox(2);
//        iconWrapper.getChildren().addAll(pi, duckView);
//        iconWrapper.setPrefSize(16, 16);
//        iconWrapper.setMinSize(16, 16);
//        iconWrapper.setAlignment(Pos.BOTTOM_LEFT);
//        iconWrapper.setPadding(new Insets(0, 0, 4, 0));
//
//        Label lbl = new Label(message);
//        lbl.getStyleClass().add("spinning-label");
//        lbl.setWrapText(true);
//        lbl.setStyle("-fx-font-size: 12px; -fx-opacity: 0.45;");
//        lbl.setPadding(new Insets(0, 16, 0, 0));
//        HBox.setHgrow(lbl, Priority.ALWAYS);
//        lbl.setMaxWidth(Double.MAX_VALUE);
//
//        row.getChildren().addAll(iconWrapper, lbl);
//        return row;
//    }
//
//    private String buildAlertJson(String title, String message, String variant) {
//        return String.format(
//                "{\"type\":\"alert\",\"props\":{\"title\":\"%s\",\"message\":\"%s\",\"variant\":\"%s\"}}",
//                title.replace("\"", "\\\""),
//                message.replace("\"", "\\\""),
//                variant
//        );
//    }
//
//    private void triggerFormStreamAction(String payload, boolean isStreaming, Window owner) {
//        HBox nextStreamingLabel = spinner("Processing form data...");
//        view.addResultComponent(nextStreamingLabel);
//
//        executor.submit(() -> streamGateway.sendQuery(
//                payload, // Push form data string to the Python Proxy
//                // onToken
//                token -> Platform.runLater(() -> {
//                    Label spinningLabel = (Label) nextStreamingLabel.lookup(".spinning-label");
//                    if (spinningLabel != null) {
//                        String current = spinningLabel.getText();
//                        spinningLabel.setText(current.equals("Processing form data...") ? token : current + token);
//                    }
//                }),
//                // onComplete
//                nextJson -> Platform.runLater(() -> {
//                    view.removeResultComponent(nextStreamingLabel);
//                    Region nextComponent = UiComponentFactory.create(nextJson, owner);
//                    if (nextComponent != null) {
//                        // If the newly generated UI is another Form/Tabs component,
//                        // recursively register this handler to handle infinite Multi-step Wizards
//                        nextComponent.addEventHandler(GatewaySubmitEvent.GATEWAY_SUBMIT_TYPE, e -> {
//                            // Handle the next form submission if applicable...
//                        });
//                        view.addResultComponent(nextComponent);
//                    }
//                }),
//                // onError
//                err -> Platform.runLater(() -> {
//                    view.removeResultComponent(nextStreamingLabel);
//                    // Display error message...
//                })
//        ));
//    }
//
//}
//
//
////package main.java.client.gui.controllers;
////
////import javafx.application.Platform;
////import javafx.scene.layout.Region;
////import javafx.stage.Window;
////import main.java.client.gui.factory.UiAlertFactory;
////import main.java.client.gui.factory.UiComponentFactory;
////import main.java.client.gui.integration.LLMGateWay;
////import main.java.client.gui.pages.dashboard.BrowserPage;
////
////import java.util.concurrent.ExecutorService;
////import java.util.concurrent.Executors;
////import java.util.logging.Level;
////import java.util.logging.Logger;
////
////public class BrowserPageController {
////    private static final Logger logger = Logger.getLogger(BrowserPageController.class.getName());
////
////    // Controller manages the lifecycle of its own View
////    private final BrowserPage view;
////    private final LLMGateWay llmGateway;
////    private final ExecutorService executor = Executors.newSingleThreadExecutor();
////
////    // Receives the required Gateway and initializes the View internally
////    public BrowserPageController(LLMGateWay llmGateway) {
////        this.llmGateway = llmGateway;
////
////        // Controller instantiates its own View
////        this.view = new BrowserPage(llmGateway);
////
////        // Bind event handlers after View is created
////        this.initEventHandlers();
////    }
////
////    /**
////     * Getter for the Dashboard/Main layer to retrieve and display the View
////     */
////    public BrowserPage getView() {
////        return this.view;
////    }
////
////    private void initEventHandlers() {
////        System.out.println("LOG in Class main.java.client.gui.controllers.BrowserPageController");
////        view.getSearchButton().setOnAction(event -> handleSearchAction());
////    }
////
////    private void handleSearchAction() {
///// /        this.testAddComponent();
////        String query = view.getSearchInputText().trim();
////        if (query.isEmpty()) {
////            return;
////        }
////
//////        view.clearResults();
////        view.addResultComponent(UiAlertFactory.create(
////                buildAlert("Message", query, "INFO")
////        ));
////
//////        view.getSearchInput().clear();
////        view.clearSearchInputText();
////
////        executor.submit(() -> {
////            try {
////                String jsonResponseFromPython = llmGateway.sendQuery(query);
////                Region alertComponent = UiAlertFactory.create(jsonResponseFromPython);
////
////                Platform.runLater(() -> {
//////                    view.clearResults();
////                    if (alertComponent != null) {
////                        view.addResultComponent(alertComponent);
////                    }
////                });
////            } catch (Exception e) {
////                logger.log(Level.SEVERE, "LLM Gateway error", e);
////                Platform.runLater(() -> {
//////                    view.clearResults();
////                    view.addResultComponent(UiAlertFactory.create(
////                            buildAlert("Connection Error", "Cannot reach Python LLM Gateway.", "ERROR")
////                    ));
////                });
////            }
////        });
////    }
////
////    /**
////     * Builds a safe JSON alert string, escaping special characters in title and message
////     */
////    private String buildAlert(String title, String message, String variant) {
////        return String.format(
////                "{\"title\":\"%s\",\"message\":\"%s\",\"variant\":\"%s\"}",
////                title.replace("\"", "\\\""),
////                message.replace("\"", "\\\""),
////                variant
////        );
////    }
////
////    private void testAddComponent() {
////        Window owner = view.getScene().getWindow();
////
////        // ── 1. Alert ─────────────────────────────────────────────────────────
////        Region alert = UiComponentFactory.create("""
////            {
////              "type": "alert",
////              "props": {
////                "title": "Cập nhật thành công",
////                "message": "Dữ liệu đã được lưu vào cơ sở dữ liệu.",
////                "variant": "SUCCESS"
////              }
////            }
////            """, owner);
////
////        // ── 2. Diff viewer ───────────────────────────────────────────────────
////        Region diff = UiComponentFactory.create("""
////            {
////              "type": "diff",
////              "props": {
////                "title": "Thay đổi: HelloWorld.java",
////                "lines": [
////                  { "type": "context",  "content": "public class HelloWorld {" },
////                  { "type": "removed",  "content": "    System.out.println(\\"Hello World\\");" },
////                  { "type": "added",    "content": "    System.out.println(\\"Xin chào, Thế Giới!\\");" },
////                  { "type": "context",  "content": "}" }
////                ]
////              }
////            }
////            """, owner);
////
////        // ── 3. Checkbox group ────────────────────────────────────────────────
////        Region checkbox = UiComponentFactory.create("""
////            {
////              "type": "checkbox_group",
////              "props": {
////                "title": "Chọn ngôn ngữ bạn biết",
////                "submit_label": "Xác nhận",
////                "options": [
////                  { "id": "java",   "label": "Java",       "checked": true  },
////                  { "id": "python", "label": "Python",     "checked": false },
////                  { "id": "kotlin", "label": "Kotlin",     "checked": false },
////                  { "id": "js",     "label": "JavaScript", "checked": true  }
////                ]
////              }
////            }
////            """, owner);
////
////        // ── 4. Input form ────────────────────────────────────────────────────
////        Region form = UiComponentFactory.create("""
////            {
////              "type": "input_form",
////              "props": {
////                "title": "Đăng ký tài khoản",
////                "submit_label": "Tạo tài khoản",
////                "fields": [
////                  { "id": "name",     "label": "Họ và tên",  "placeholder": "Nguyễn Văn A",  "type": "text"     },
////                  { "id": "email",    "label": "Email",       "placeholder": "a@example.com",  "type": "text"     },
////                  { "id": "password", "label": "Mật khẩu",   "placeholder": "••••••••",       "type": "password" },
////                  { "id": "bio",      "label": "Giới thiệu", "placeholder": "Vài dòng về bạn","type": "textarea" }
////                ]
////              }
////            }
////            """, owner);
////
////        // ── 5. Alert dialog ──────────────────────────────────────────────────
////        Region dialog = UiComponentFactory.create("""
////            {
////              "type": "alert_dialog",
////              "props": {
////                "title": "Xác nhận xóa",
////                "message": "Bạn có chắc muốn xóa mục này không? Hành động này không thể hoàn tác.",
////                "confirm_label": "Xóa ngay",
////                "cancel_label": "Hủy",
////                "variant": "DESTRUCTIVE"
////              }
////            }
////            """, owner);
////
////        // ── 6. Toast ─────────────────────────────────────────────────────────
////        Region toast = UiComponentFactory.create("""
////            {
////              "type": "toast",
////              "props": {
////                "title": "Đã sao chép",
////                "message": "Liên kết đã được sao chép vào clipboard.",
////                "variant": "SUCCESS",
////                "duration_ms": 3000
////              }
////            }
////            """, owner);
////
////        // ── 7. Progress bar ──────────────────────────────────────────────────
////        Region progress = UiComponentFactory.create("""
////            {
////              "type": "progress",
////              "props": {
////                "label": "Đang tải dữ liệu...",
////                "value": 0.65,
////                "indeterminate": false
////              }
////            }
////            """, owner);
////
////        // ── 8. Table ─────────────────────────────────────────────────────────
////        Region table = UiComponentFactory.create("""
////            {
////              "type": "table",
////              "props": {
////                "columns": [
////                  { "id": "name",   "label": "Tên",      "width": 160 },
////                  { "id": "role",   "label": "Vai trò",  "width": 130 },
////                  { "id": "status", "label": "Trạng thái","width": 120 }
////                ],
////                "rows": [
////                  { "name": "Nguyễn Văn A", "role": "Admin",     "status": "Active"   },
////                  { "name": "Trần Thị B",   "role": "Developer", "status": "Active"   },
////                  { "name": "Lê Văn C",     "role": "Designer",  "status": "Inactive" }
////                ]
////              }
////            }
////            """, owner);
////
////        // ── 9. Tabs ──────────────────────────────────────────────────────────
////        Region tabs = UiComponentFactory.create("""
////            {
////              "type": "tabs",
////              "props": {
////                "tabs": [
////                  {
////                    "label": "Thông tin",
////                    "content_type": "alert",
////                    "content": {
////                      "title": "Tab 1",
////                      "message": "Nội dung tab Thông tin.",
////                      "variant": "INFO"
////                    }
////                  },
////                  {
////                    "label": "Cảnh báo",
////                    "content_type": "alert",
////                    "content": {
////                      "title": "Chú ý",
////                      "message": "Nội dung tab Cảnh báo.",
////                      "variant": "WARNING"
////                    }
////                  }
////                ]
////              }
////            }
////            """, owner);
////
////        // ── 10. Radio group ──────────────────────────────────────────────────
////        Region radio = UiComponentFactory.create("""
////            {
////              "type": "radio_group",
////              "props": {
////                "title": "Bạn thích framework nào?",
////                "options": ["Spring Boot", "Quarkus", "Micronaut", "Jakarta EE"],
////                "submit_label": "Bình chọn"
////              }
////            }
////            """, owner);
////
////        // ── 11. Select dropdown ──────────────────────────────────────────────
////        Region select = UiComponentFactory.create("""
////            {
////              "type": "select",
////              "props": {
////                "label": "Chọn múi giờ",
////                "options": ["UTC+7 (Hà Nội)", "UTC+8 (Singapore)", "UTC+9 (Tokyo)", "UTC+0 (London)"],
////                "default": "UTC+7 (Hà Nội)",
////                "submit_label": "Áp dụng"
////              }
////            }
////            """, owner);
////
////        // ── 12. Slider ───────────────────────────────────────────────────────
////        Region slider = UiComponentFactory.create("""
////            {
////              "type": "slider",
////              "props": {
////                "label": "Độ sáng màn hình",
////                "min": 0,
////                "max": 100,
////                "value": 75,
////                "submit_label": "Lưu cài đặt"
////              }
////            }
////            """, owner);
////
////        // ── 13. File action (read) ───────────────────────────────────────────
////        Region fileAction = UiComponentFactory.create("""
////            {
////              "type": "file_action",
////              "props": {
////                "action": "read",
////                "path": "%s/demo.txt",
////                "encoding": "UTF-8"
////              }
////            }
////            """.formatted(System.getProperty("user.home")), owner);
////
////        // ── Thêm tất cả vào layout ───────────────────────────────────────────
////        view.addAllResultComponent(
////                alert, diff, checkbox, form,
////                dialog, toast, progress, table,
////                tabs, radio, select, slider, fileAction
////        );
////    }
////}
////
////
//////package main.java.client.gui.controllers;
//////
//////import javafx.application.Platform;
//////import javafx.scene.layout.Region;
//////import main.java.client.gui.factory.UiAlertFactory;
//////import main.java.client.gui.integration.LLMGateWay; // Lớp quản lý kết nối Python của bạn
//////import main.java.client.gui.pages.dashboard.BrowserPage;
//////
//////public class BrowserPageController {
//////    private final BrowserPage view;
//////    private final LLMGateWay llmGateway;
//////
//////    public BrowserPageController(BrowserPage view, LLMGateWay llmGateway) {
//////        this.view = view;
//////        this.llmGateway = llmGateway;
//////        this.initEventHandlers();
//////    }
//////
//////    /**
//////     * Bắt sự kiện Click nút bấm Search từ View gửi sang
//////     */
//////    private void initEventHandlers() {
//////        view.getSearchButton().setOnAction(event -> handleSearchAction());
//////    }
//////
//////    private void handleSearchAction() {
//////        String query = view.getSearchInputText().trim();
//////        if (query.isEmpty()) {
//////            return;
//////        }
//////
//////        // Hiển thị trạng thái Loading tạm thời trên giao diện
//////        view.clearResults();
//////        view.addResultComponent(UiAlertFactory.create(
//////                "{\"title\":\"System\",\"message\":\"Processing logic with Qwen3.5 via Python...\",\"variant\":\"INFO\"}"
//////        ));
//////
//////        // Chạy bất đồng bộ (Background Thread) để tránh đơ đứng màn hình JavaFX
//////        new Thread(() -> {
//////            try {
//////                // 1. Gọi tới Python thông qua LLMGateWay để nhận chuỗi JSON kết quả
//////                // (Python đã xử lý calltool của Qwen3.5 và tính toán xong)
//////                String jsonResponseFromPython = llmGateway.sendQuery(query);
//////
//////                // 2. Sử dụng Factory thuần để parse chuỗi JSON thành Node giao diện
//////                Region alertComponent = UiAlertFactory.create(jsonResponseFromPython);
//////
//////                // 3. Đẩy Component mới lên luồng đồ họa chính của JavaFX
//////                Platform.runLater(() -> {
//////                    view.clearResults(); // Xóa chữ Loading đi
//////                    if (alertComponent != null) {
//////                        view.addResultComponent(alertComponent); // Đẩy Alert thật vào
//////                    }
//////                });
//////
//////            } catch (Exception e) {
//////                Platform.runLater(() -> {
//////                    view.clearResults();
//////                    view.addResultComponent(UiAlertFactory.create(
//////                            "{\"title\":\"Connection Error\",\"message\":\"Cannot reach Python LLM Gateway.\",\"variant\":\"ERROR\"}"
//////                    ));
//////                });
//////                e.printStackTrace();
//////            }
//////        }).start();
//////    }
//////}