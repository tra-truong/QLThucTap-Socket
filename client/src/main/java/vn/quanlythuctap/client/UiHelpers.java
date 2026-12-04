package vn.quanlythuctap.client;

import com.fasterxml.jackson.databind.JsonNode;
import java.awt.*;
import java.io.File;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.function.Consumer;
import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import vn.quanlythuctap.api.AppSocketClient;

/** Tiện ích giao diện Swing & truyền tải gói tin TCP Socket (chạy nền ngoài EDT). */
public final class UiHelpers {
    private UiHelpers() {}

    public static <T> void runAsync(Component parent, JLabel status, Callable<T> task, Consumer<T> onSuccess) {
        if (status != null) status.setText("Đang trao đổi gói tin TCP Socket...");
        new SwingWorker<T, Void>() {
            @Override protected T doInBackground() throws Exception { return task.call(); }
            @Override protected void done() {
                try {
                    T result = get();
                    if (status != null) status.setText("Sẵn sàng.");
                    onSuccess.accept(result);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException e) {
                    Throwable cause = e.getCause() == null ? e : e.getCause();
                    String msg = cause.getMessage() == null ? cause.getClass().getSimpleName() : cause.getMessage();
                    if (status != null) status.setText("Lỗi: " + msg);
                    JOptionPane.showMessageDialog(parent, msg, "Thông báo từ TCP Server", JOptionPane.WARNING_MESSAGE);
                }
            }
        }.execute();
    }

    public static DefaultTableModel readOnlyModel(String... columns) {
        return new DefaultTableModel(columns, 0) {
            @Override public boolean isCellEditable(int row, int column) { return false; }
        };
    }

    public static JTable styledTable(DefaultTableModel model) {
        JTable t = new JTable(model);
        t.setRowHeight(24);
        t.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        t.getTableHeader().setReorderingAllowed(false);
        return t;
    }

    public static String fmtTime(String raw) {
        if (raw == null || raw.isBlank()) return "—";
        String s = raw.replace('T', ' ');
        int dot = s.indexOf('.');
        if (dot > 0) s = s.substring(0, dot);
        return s.length() > 16 ? s.substring(0, 16) : s;
    }

    public static String formatTransfers(JsonNode processNode) {
        if (processNode == null || !processNode.has("transfers")) return "Chưa có lịch sử bàn giao.";
        StringBuilder sb = new StringBuilder();
        JsonNode values = processNode.path("values");
        if (values.isObject() && values.has("stage")) {
            sb.append("Bước hiện tại: ").append(values.path("stage").asText("—")).append("\n");
        }
        sb.append("------------------------------------------------------------\n");
        for (JsonNode t : processNode.path("transfers")) {
            sb.append("#").append(t.path("sequence").asText())
              .append(" [").append(fmtTime(t.path("at").asText())).append("] ")
              .append(t.path("action").asText()).append(": ")
              .append(t.path("fromStage").asText("—")).append(" -> ").append(t.path("toStage").asText("—")).append("\n")
              .append("   Người gửi: ").append(t.path("senderName").asText()).append(" (#").append(t.path("senderId").asText()).append(")\n")
              .append("   Người nhận: ");
            List<String> recs = new java.util.ArrayList<>();
            for (JsonNode r : t.path("recipients")) {
                recs.add(r.path("name").asText() + " (" + r.path("role").asText() + ")");
            }
            sb.append(recs.isEmpty() ? "—" : String.join(", ", recs)).append("\n");
            if (!t.path("note").asText("").isBlank()) sb.append("   Ghi chú: ").append(t.path("note").asText()).append("\n");
            if (!t.path("evidence").asText("").isBlank()) sb.append("   Minh chứng: ").append(t.path("evidence").asText()).append("\n");
            sb.append("\n");
        }
        return sb.toString();
    }

    /** Mở hộp thoại chọn file và gửi gói tin FILE_UPLOAD trực tiếp qua TCP Socket. */
    public static void uploadEvidenceViaSocket(Component parent, AppSocketClient client, JLabel status,
                                               String resource, long targetId, String defaultCategory,
                                               Consumer<JsonNode> onUploaded) {
        String[] cats = {"HOC_VU", "CTSV", "BAO_CAO", "XAC_NHAN_DON_VI", "PHU_LUC", "KHAC"};
        JComboBox<String> catBox = new JComboBox<>(cats);
        catBox.setSelectedItem(defaultCategory);
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Chọn tệp minh chứng để gửi qua TCP Socket");
        JPanel accessory = new JPanel(new FlowLayout(FlowLayout.LEFT));
        accessory.add(new JLabel("Loại minh chứng:"));
        accessory.add(catBox);
        int pick = JOptionPane.showConfirmDialog(parent, accessory, "Chọn loại minh chứng", JOptionPane.OK_CANCEL_OPTION);
        if (pick != JOptionPane.OK_OPTION) return;
        if (chooser.showOpenDialog(parent) != JFileChooser.APPROVE_OPTION) return;
        File file = chooser.getSelectedFile();
        String category = (String) catBox.getSelectedItem();
        runAsync(parent, status, () -> {
            byte[] bytes = Files.readAllBytes(file.toPath());
            return client.uploadFile("EVIDENCE_UPLOAD",
                    Map.of("resource", resource, "id", targetId, "category", category),
                    file.getName(), bytes);
        }, asset -> {
            JOptionPane.showMessageDialog(parent,
                    "Đã gửi tệp qua TCP Socket thành công!\n"
                            + "Tên tệp: " + asset.path("filename").asText() + "\n"
                            + "Mã minh chứng: asset:" + asset.path("id").asText() + "\n"
                            + "SHA-256: " + asset.path("sha256").asText(),
                    "Gửi tệp TCP Socket thành công", JOptionPane.INFORMATION_MESSAGE);
            onUploaded.accept(asset);
        });
    }

    /** Tải tệp nhị phân từ TCP Socket Server về máy bằng gói tin FILE_DOWNLOAD. */
    public static void downloadFileViaSocket(Component parent, AppSocketClient client, JLabel status,
                                             String command, Map<String, Object> metadata) {
        runAsync(parent, status, () -> client.downloadFile(command, metadata), downloaded -> {
            JFileChooser chooser = new JFileChooser();
            chooser.setSelectedFile(new File(downloaded.fileName()));
            if (chooser.showSaveDialog(parent) == JFileChooser.APPROVE_OPTION) {
                try {
                    Files.write(chooser.getSelectedFile().toPath(), downloaded.bytes());
                    JOptionPane.showMessageDialog(parent,
                            "Đã nhận tệp qua TCP Socket (" + downloaded.bytes().length + " bytes) và lưu tại:\n"
                                    + chooser.getSelectedFile().getAbsolutePath(),
                            "Tải tệp TCP Socket thành công", JOptionPane.INFORMATION_MESSAGE);
                } catch (Exception ex) {
                    JOptionPane.showMessageDialog(parent, "Không lưu được tệp: " + ex.getMessage(),
                            "Lỗi lưu tệp", JOptionPane.ERROR_MESSAGE);
                }
            }
        });
    }
}
