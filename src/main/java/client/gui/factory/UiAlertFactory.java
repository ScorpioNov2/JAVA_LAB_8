package main.java.client.gui.factory;

import main.java.client.gui.components.alert.UiAlert;
import main.java.client.gui.components.alert.AlertVariant;

public class UiAlertFactory {

    /**
     * Parse chuỗi JSON thô bằng code thuần và trả về đối tượng UiAlert
     * Định dạng JSON mong đợi: {"title":"...", "message":"...", "variant":"..."}
     */
    public static UiAlert create(String rawJson) {
        // Cấu hình mặc định nếu parse lỗi
        String title = "System Error";
        String message = "Cannot parse UI data.";
        AlertVariant variant = AlertVariant.ERROR;

        try {
            // 1. Làm sạch chuỗi: xóa bỏ dấu ngoặc nhọn đầu cuối và các dấu cách dư thừa
            String cleanJson = rawJson.trim();
            if (cleanJson.startsWith("{") && cleanJson.endsWith("}")) {
                cleanJson = cleanJson.substring(1, cleanJson.length() - 1);
            }

            // 2. Bóc tách giá trị của từng trường bằng hàm cắt chuỗi thủ công
            String extractedTitle = getJsonValue(cleanJson, "title");
            String extractedMessage = getJsonValue(cleanJson, "message");
            String extractedVariant = getJsonValue(cleanJson, "variant");

            // 3. Ánh xạ biến variant sang Enum của Java
            if (extractedVariant != null) {
                try {
                    variant = AlertVariant.valueOf(extractedVariant.trim().toUpperCase());
                } catch (IllegalArgumentException e) {
                    variant = AlertVariant.INFO; // Fallback nếu chuỗi không khớp Enum
                }
            }

            if (extractedTitle != null) title = extractedTitle;
            if (extractedMessage != null) message = extractedMessage;

        } catch (Exception e) {
            System.err.println("[UiAlertFactory Pure Error]: " + e.getMessage());
        }

        // Trả về đúng đối tượng UiAlert bằng code thuần
        return new UiAlert(title, message, variant);
    }

    /**
     * Hàm hỗ trợ cắt chuỗi thủ công để tìm giá trị theo Key trong JSON
     */
    private static String getJsonValue(String json, String key) {
        // Tìm vị trí của key trong chuỗi, ví dụ: "title"
        String targetKey = "\"" + key + "\"";
        int keyIndex = json.indexOf(targetKey);
        if (keyIndex == -1) return null;

        // Tìm dấu hai chấm ':' nằm sau key
        int colonIndex = json.indexOf(":", keyIndex + targetKey.length());
        if (colonIndex == -1) return null;

        // Tìm dấu ngoặc kép mở đầu tiên '"' nằm sau dấu hai chấm
        int openQuoteIndex = json.indexOf("\"", colonIndex);
        if (openQuoteIndex == -1) return null;

        // Tìm dấu ngoặc kép đóng '"' kết thúc giá trị
        int closeQuoteIndex = json.indexOf("\"", openQuoteIndex + 1);
        if (closeQuoteIndex == -1) return null;

        // Cắt lấy đoạn text ở giữa hai dấu ngoặc kép
        String value = json.substring(openQuoteIndex + 1, closeQuoteIndex);

        // Giải mã các ký tự xuống dòng (\n) hoặc dấu nháy (\") bị ép kiểu chuỗi nếu có
        return value.replace("\\n", "\n").replace("\\\"", "\"");
    }
}
