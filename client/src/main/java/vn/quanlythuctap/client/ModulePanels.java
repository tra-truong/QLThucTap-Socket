package vn.quanlythuctap.client;

import com.fasterxml.jackson.databind.JsonNode;
import java.awt.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import java.util.List;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.table.DefaultTableModel;
import vn.quanlythuctap.api.AppSocketClient;
import vn.quanlythuctap.api.AppTypes.Session;

/**
 * Các màn hình Văn bản (VB), Theo dõi & Đánh giá (TD), Điều hành BGH (F8),
 * Duyệt & Công bố & Thống kê điểm (TRA), Quản lý Học vụ & Lớp học phần (HV/CUO) qua TCP Socket thuần.
 */
public final class ModulePanels {
    private ModulePanels() {}

    // ==================== 1. VĂN BẢN & KÝ DUYỆT (VB-01..03) ====================
    public static JPanel documentsPanel(AppSocketClient client, String role, JLabel status) {
        JPanel p = new JPanel(new BorderLayout(8, 8));
        p.setBorder(new EmptyBorder(8, 8, 8, 8));
        JComboBox<WorkflowPanels.Item> dossierBox = new JComboBox<>();
        DefaultTableModel m = UiHelpers.readOnlyModel("Mã VB", "Loại", "Phiên bản", "Tiêu đề", "Trạng thái", "Số chữ ký", "SHA-256");
        JTable t = UiHelpers.styledTable(m);
        JTextArea detailArea = new JTextArea(8, 60);
        detailArea.setEditable(false);
        List<JsonNode> versions = new ArrayList<>();

        JPanel bar = new JPanel(new FlowLayout(FlowLayout.LEFT));
        JButton reload = new JButton("Làm mới");
        JButton createPaper = new JButton("Tạo Giấy giới thiệu");
        JButton createOutline = new JButton("Tạo/Đổi Đề cương");
        JButton submitBtn = new JButton("Gửi trình ký");
        JButton signBtn = new JButton("Ký xác nhận");
        JButton checkAdmin = new JButton("Kiểm tra Hành chính");
        JButton stampBtn = new JButton("Đóng dấu");
        JButton issueBtn = new JButton("Phát hành");
        JButton exportBtn = new JButton("Tải tệp văn bản (TCP File)");
        bar.add(new JLabel("Hồ sơ:")); bar.add(dossierBox); bar.add(reload);
        if ("GIAO_VU".equals(role)) { bar.add(createPaper); bar.add(submitBtn); }
        if ("SINH_VIEN".equals(role)) { bar.add(createOutline); bar.add(submitBtn); bar.add(signBtn); }
        if (List.of("TRUONG_KHOA", "NHAN_VIEN_CTSV", "PHO_PHONG_CTSV", "NGUOI_HUONG_DAN", "GIANG_VIEN_HUONG_DAN").contains(role)) bar.add(signBtn);
        if ("HANH_CHINH".equals(role)) { bar.add(checkAdmin); bar.add(stampBtn); bar.add(issueBtn); }
        bar.add(exportBtn);

        Runnable loadVersions = () -> {
            WorkflowPanels.Item it = (WorkflowPanels.Item) dossierBox.getSelectedItem();
            if (it == null) return;
            UiHelpers.runAsync(p, status, () -> client.call("DOC_VERSIONS", Map.of("dossierId", it.id())), arr -> {
                versions.clear(); m.setRowCount(0);
                for (JsonNode v : arr) {
                    versions.add(v);
                    m.addRow(new Object[]{v.path("code").asText(), v.path("type").asText(), "v" + v.path("revision").asInt(),
                            v.path("title").asText(), v.path("status").asText(), v.path("signatures").size(),
                            v.path("contentHash").asText("")});
                }
                if (!versions.isEmpty()) { t.setRowSelectionInterval(0, 0); detailArea.setText(versions.get(0).toPrettyString()); }
                else detailArea.setText("Hồ sơ #" + it.id() + " chưa có phiên bản văn bản nào.");
            });
        };
        Runnable loadDossiers = () -> UiHelpers.runAsync(p, status, () -> client.call("DOC_DOSSIERS"), arr -> {
            dossierBox.removeAllItems();
            for (JsonNode d : arr) {
                dossierBox.addItem(new WorkflowPanels.Item(d.path("id").asLong(),
                        "#" + d.path("id").asLong() + " · " + d.path("student").asText() + " · " + d.path("status").asText()));
            }
            if (dossierBox.getItemCount() > 0) loadVersions.run();
        });
        dossierBox.addActionListener(e -> { if (dossierBox.getSelectedItem() != null) loadVersions.run(); });
        t.getSelectionModel().addListSelectionListener(e -> {
            int r = t.getSelectedRow();
            if (r >= 0 && r < versions.size()) detailArea.setText(versions.get(r).toPrettyString());
        });

        createPaper.addActionListener(e -> {
            WorkflowPanels.Item it = (WorkflowPanels.Item) dossierBox.getSelectedItem(); if (it == null) return;
            UiHelpers.runAsync(p, status, () -> client.call("DOC_CREATE", Map.of(
                    "dossierId", it.id(), "type", "GIAY_GIOI_THIEU", "title", "Giấy giới thiệu thực tập",
                    "content", "Giới thiệu sinh viên đến đơn vị theo hồ sơ đã duyệt.", "recipient", "Đơn vị thực tập")),
                    r -> { JOptionPane.showMessageDialog(p, "Đã tạo Giấy giới thiệu v" + r.path("revision").asInt()); loadVersions.run(); });
        });
        createOutline.addActionListener(e -> {
            WorkflowPanels.Item it = (WorkflowPanels.Item) dossierBox.getSelectedItem(); if (it == null) return;
            String title = JOptionPane.showInputDialog(p, "Tiêu đề đề cương:", "Đề cương thực tập tốt nghiệp");
            if (title == null || title.isBlank()) return;
            UiHelpers.runAsync(p, status, () -> client.call("DOC_CREATE", Map.of(
                    "dossierId", it.id(), "type", "DE_CUONG", "title", title.trim(),
                    "objectives", "Rèn luyện kỹ năng chuyên môn", "content", "Thực hiện nhiệm vụ và lập báo cáo",
                    "expectedResults", "Sản phẩm và báo cáo thực tập")),
                    r -> { JOptionPane.showMessageDialog(p, "Đã tạo Đề cương v" + r.path("revision").asInt()); loadVersions.run(); });
        });

        java.util.function.BiConsumer<String, String> act = (action, detail) -> {
            WorkflowPanels.Item it = (WorkflowPanels.Item) dossierBox.getSelectedItem();
            int r = t.getSelectedRow();
            if (it == null || r < 0 || r >= versions.size()) { JOptionPane.showMessageDialog(p, "Chọn 1 phiên bản văn bản."); return; }
            JsonNode v = versions.get(r);
            UiHelpers.runAsync(p, status, () -> client.call("DOC_ACT", Map.of(
                    "dossierId", it.id(), "type", v.path("type").asText(), "revision", v.path("revision").asInt(),
                    "action", action, "detail", detail)),
                    res -> { JOptionPane.showMessageDialog(p, "Thực hiện " + action + " thành công!"); loadVersions.run(); });
        };
        submitBtn.addActionListener(e -> act.accept("SUBMIT", ""));
        signBtn.addActionListener(e -> act.accept("SIGN", "Ký điện tử xác nhận đúng phiên bản"));
        checkAdmin.addActionListener(e -> act.accept("CHECK_ADMIN", "THAM_QUYEN,THE_THUC,SO_VAN_BAN,PHU_LUC,DANH_SACH,HIEU_LUC"));
        stampBtn.addActionListener(e -> act.accept("STAMP", "Đóng dấu nhà trường"));
        issueBtn.addActionListener(e -> act.accept("ISSUE", "Phát hành bản chính thức"));
        exportBtn.addActionListener(e -> {
            WorkflowPanels.Item it = (WorkflowPanels.Item) dossierBox.getSelectedItem();
            int r = t.getSelectedRow();
            if (it == null || r < 0 || r >= versions.size()) return;
            JsonNode v = versions.get(r);
            UiHelpers.downloadFileViaSocket(p, client, status, "DOC_EXPORT",
                    Map.of("dossierId", it.id(), "type", v.path("type").asText(), "revision", v.path("revision").asInt()));
        });
        reload.addActionListener(e -> loadDossiers.run());

        p.add(bar, BorderLayout.NORTH);
        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, new JScrollPane(t), new JScrollPane(detailArea));
        split.setDividerLocation(240);
        p.add(split, BorderLayout.CENTER);
        loadDossiers.run();
        return p;
    }

    // ==================== 2. THEO DÕI & ĐÁNH GIÁ (TD-01..03) ====================
    public static JPanel trackingPanel(AppSocketClient client, String role, JLabel status) {
        JPanel p = new JPanel(new BorderLayout(8, 8));
        p.setBorder(new EmptyBorder(8, 8, 8, 8));
        JComboBox<WorkflowPanels.Item> dossierBox = new JComboBox<>();
        JButton reload = new JButton("Làm mới");
        JPanel top = new JPanel(new FlowLayout(FlowLayout.LEFT));
        top.add(new JLabel("Hồ sơ theo dõi:")); top.add(dossierBox); top.add(reload);

        DefaultTableModel schM = UiHelpers.readOnlyModel("ID", "Từ ngày", "Đến ngày", "Nhiệm vụ", "Sản phẩm", "Trạng thái");
        DefaultTableModel logM = UiHelpers.readOnlyModel("ID", "Mốc lịch", "Ngày", "Nội dung", "Chuyên cần", "Người xác nhận");
        DefaultTableModel incM = UiHelpers.readOnlyModel("ID", "Loại", "Nội dung", "Hướng xử lý", "Trạng thái");
        JTable schT = UiHelpers.styledTable(schM), logT = UiHelpers.styledTable(logM), incT = UiHelpers.styledTable(incM);
        JTextArea evalArea = new JTextArea(12, 60); evalArea.setEditable(false);

        JTabbedPane tabs = new JTabbedPane();
        // Tab TD-01 Lịch & Nhật ký
        JPanel td01 = new JPanel(new BorderLayout(6, 6));
        JPanel td01Bar = new JPanel(new FlowLayout(FlowLayout.LEFT));
        JButton addSch = new JButton("Thêm lịch biểu"), doneSch = new JButton("Hoàn thành lịch"), addLog = new JButton("Ghi nhật ký"), confirmLog = new JButton("Xác nhận chuyên cần");
        td01Bar.add(addSch); td01Bar.add(doneSch); td01Bar.add(addLog); td01Bar.add(confirmLog);
        JSplitPane td01Split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, new JScrollPane(schT), new JScrollPane(logT));
        td01Split.setDividerLocation(180);
        td01.add(td01Bar, BorderLayout.NORTH); td01.add(td01Split, BorderLayout.CENTER);
        tabs.addTab("TD-01 · Lịch biểu & Nhật ký", td01);

        // Tab TD-02 Sự cố
        JPanel td02 = new JPanel(new BorderLayout(6, 6));
        JPanel td02Bar = new JPanel(new FlowLayout(FlowLayout.LEFT));
        JButton addInc = new JButton("Ghi nhận sự cố"), closeInc = new JButton("Đóng sự cố");
        td02Bar.add(addInc); td02Bar.add(closeInc);
        td02.add(td02Bar, BorderLayout.NORTH); td02.add(new JScrollPane(incT), BorderLayout.CENTER);
        tabs.addTab("TD-02 · Giám sát & Sự cố", td02);

        // Tab TD-03 Phiếu nhận xét, Phiếu điểm & Kết quả
        JPanel td03 = new JPanel(new BorderLayout(6, 6));
        JPanel td03Bar = new JPanel(new FlowLayout(FlowLayout.LEFT));
        JButton saveCriteria = new JButton("Lưu 4 tiêu chí mẫu (100%)");
        JButton commentBtn = new JButton("Lập & Nộp Phiếu nhận xét");
        JButton scoreBtn = new JButton("Lập & Nộp Phiếu chấm điểm");
        td03Bar.add(saveCriteria); td03Bar.add(commentBtn); td03Bar.add(scoreBtn);
        td03.add(td03Bar, BorderLayout.NORTH); td03.add(new JScrollPane(evalArea), BorderLayout.CENTER);
        tabs.addTab("TD-03 · Đánh giá & Kết quả", td03);

        List<JsonNode> dossiers = new ArrayList<>();
        Runnable loadDetail = () -> {
            WorkflowPanels.Item it = (WorkflowPanels.Item) dossierBox.getSelectedItem();
            if (it == null) return;
            long id = it.id();
            UiHelpers.runAsync(p, status, () -> Map.of(
                    "sch", client.call("TRACKING_SCHEDULES", Map.of("dossierId", id)),
                    "logs", client.call("TRACKING_LOGS", Map.of("dossierId", id)),
                    "inc", client.call("TRACKING_INCIDENTS", Map.of("dossierId", id)),
                    "eval", client.call("TRACKING_EVALUATIONS", Map.of("dossierId", id))), data -> {
                schM.setRowCount(0);
                for (JsonNode s : data.get("sch")) schM.addRow(new Object[]{s.path("id").asLong(), s.path("startDate").asText(),
                        s.path("endDate").asText(), s.path("task").asText(), s.path("expectedDeliverable").asText(), s.path("status").asText()});
                logM.setRowCount(0);
                for (JsonNode l : data.get("logs").path("logs")) logM.addRow(new Object[]{l.path("id").asLong(), l.path("scheduleId").asLong(),
                        l.path("date").asText(), l.path("content").asText(), l.path("attendanceStatus").asText(), l.path("confirmedByName").asText("—")});
                incM.setRowCount(0);
                for (JsonNode i : data.get("inc")) incM.addRow(new Object[]{i.path("id").asLong(), i.path("eventType").asText(),
                        i.path("content").asText(), i.path("resolution").asText(), i.path("status").asText()});
                evalArea.setText(data.get("eval").toPrettyString());
            });
        };
        Runnable loadList = () -> UiHelpers.runAsync(p, status, () -> client.call("DOSSIER_LIST"), arr -> {
            dossiers.clear(); dossierBox.removeAllItems();
            for (JsonNode d : arr) {
                dossiers.add(d);
                dossierBox.addItem(new WorkflowPanels.Item(d.path("id").asLong(),
                        "#" + d.path("id").asLong() + " · " + d.path("studentCode").asText() + " · " + d.path("studentName").asText()));
            }
            if (dossierBox.getItemCount() > 0) loadDetail.run();
        });
        dossierBox.addActionListener(e -> { if (dossierBox.getSelectedItem() != null) loadDetail.run(); });
        reload.addActionListener(e -> loadList.run());

        addSch.addActionListener(e -> {
            WorkflowPanels.Item it = (WorkflowPanels.Item) dossierBox.getSelectedItem(); if (it == null) return;
            LocalDate today = LocalDate.now();
            UiHelpers.runAsync(p, status, () -> client.call("TRACKING_SCHEDULE_CREATE", Map.of(
                    "dossierId", it.id(), "startDate", today.toString(), "endDate", today.plusDays(14).toString(),
                    "task", "Thực hiện nhiệm vụ chuyên môn", "expectedDeliverable", "Báo cáo tuần và mã nguồn", "status", "DANG_THUC_HIEN")),
                    r -> { JOptionPane.showMessageDialog(p, "Đã thêm lịch biểu #" + r.path("id").asLong()); loadDetail.run(); });
        });
        doneSch.addActionListener(e -> {
            int r = schT.getSelectedRow(); if (r < 0) return;
            long sid = (Long) schM.getValueAt(r, 0);
            UiHelpers.runAsync(p, status, () -> client.call("TRACKING_SCHEDULE_UPDATE", Map.of(
                    "scheduleId", sid, "startDate", schM.getValueAt(r, 1), "endDate", schM.getValueAt(r, 2),
                    "task", schM.getValueAt(r, 3), "expectedDeliverable", schM.getValueAt(r, 4), "status", "HOAN_THANH")),
                    res -> { JOptionPane.showMessageDialog(p, "Đã cập nhật hoàn thành lịch."); loadDetail.run(); });
        });
        addLog.addActionListener(e -> {
            WorkflowPanels.Item it = (WorkflowPanels.Item) dossierBox.getSelectedItem();
            int r = schT.getSelectedRow();
            if (it == null || r < 0) { JOptionPane.showMessageDialog(p, "Chọn 1 mốc lịch biểu ở bảng trên."); return; }
            long sid = (Long) schM.getValueAt(r, 0);
            String date = String.valueOf(schM.getValueAt(r, 1));
            UiHelpers.runAsync(p, status, () -> client.call("TRACKING_LOG_CREATE", Map.of(
                    "dossierId", it.id(), "scheduleId", sid, "date", date,
                    "content", "Thực hiện chức năng TCP Socket", "result", "Hoàn thành và kiểm thử đạt", "evidence", "nhat-ky.pdf")),
                    res -> { JOptionPane.showMessageDialog(p, "Đã ghi nhật ký thực tập."); loadDetail.run(); });
        });
        confirmLog.addActionListener(e -> {
            int r = logT.getSelectedRow(); if (r < 0) return;
            long lid = (Long) logM.getValueAt(r, 0);
            UiHelpers.runAsync(p, status, () -> client.call("TRACKING_LOG_CONFIRM", Map.of(
                    "logId", lid, "attendanceStatus", "CO_MAT", "comment", "Xác nhận có mặt đầy đủ")),
                    res -> { JOptionPane.showMessageDialog(p, "Đã xác nhận chuyên cần."); loadDetail.run(); });
        });
        addInc.addActionListener(e -> {
            WorkflowPanels.Item it = (WorkflowPanels.Item) dossierBox.getSelectedItem(); if (it == null) return;
            String content = JOptionPane.showInputDialog(p, "Nội dung sự cố/phản ánh:", "Cần hỗ trợ môi trường thử nghiệm");
            if (content == null || content.isBlank()) return;
            UiHelpers.runAsync(p, status, () -> client.call("TRACKING_INCIDENT_CREATE", Map.of(
                    "dossierId", it.id(), "eventType", "SU_CO", "content", content.trim(), "resolution", "")),
                    res -> { JOptionPane.showMessageDialog(p, "Đã ghi nhận sự cố."); loadDetail.run(); });
        });
        closeInc.addActionListener(e -> {
            int r = incT.getSelectedRow(); if (r < 0) return;
            long iid = (Long) incM.getValueAt(r, 0);
            String resText = JOptionPane.showInputDialog(p, "Hướng xử lý (bắt buộc để đóng sự cố):", "Đã cấp máy chủ thử nghiệm và hỗ trợ xử lý.");
            if (resText == null) return;
            UiHelpers.runAsync(p, status, () -> client.call("TRACKING_INCIDENT_UPDATE", Map.of(
                    "incidentId", iid, "status", "DA_XU_LY", "resolution", resText.trim())),
                    res -> { JOptionPane.showMessageDialog(p, "Đã đóng sự cố."); loadDetail.run(); });
        });
        saveCriteria.addActionListener(e -> {
            int idx = dossierBox.getSelectedIndex();
            if (idx < 0 || idx >= dossiers.size()) return;
            long roundId = dossiers.get(idx).path("roundId").asLong();
            List<Map<String, Object>> criteria = List.of(
                    Map.of("name", "Chuyên cần", "maxScore", 10, "weight", 10, "order", 1),
                    Map.of("name", "Kỹ năng chuyên môn", "maxScore", 10, "weight", 20, "order", 2),
                    Map.of("name", "Tiến độ & Chất lượng", "maxScore", 10, "weight", 30, "order", 3),
                    Map.of("name", "Sản phẩm & Báo cáo", "maxScore", 10, "weight", 40, "order", 4));
            UiHelpers.runAsync(p, status, () -> client.call("TRACKING_CRITERIA_SAVE", Map.of("roundId", roundId, "criteria", criteria)),
                    res -> { JOptionPane.showMessageDialog(p, "Đã lưu 4 tiêu chí chấm điểm cho đợt #" + roundId); loadDetail.run(); });
        });
        commentBtn.addActionListener(e -> {
            WorkflowPanels.Item it = (WorkflowPanels.Item) dossierBox.getSelectedItem(); if (it == null) return;
            String c = JOptionPane.showInputDialog(p, "Nội dung Phiếu nhận xét:", "Thái độ nghiêm túc, chủ động hoàn thành tốt nhiệm vụ.");
            if (c == null || c.isBlank()) return;
            UiHelpers.runAsync(p, status, () -> client.call("TRACKING_COMMENT_SAVE", Map.of(
                    "dossierId", it.id(), "generalComment", c.trim(), "submit", true)),
                    res -> { JOptionPane.showMessageDialog(p, "Đã nộp Phiếu nhận xét!"); loadDetail.run(); });
        });
        scoreBtn.addActionListener(e -> {
            WorkflowPanels.Item it = (WorkflowPanels.Item) dossierBox.getSelectedItem(); if (it == null) return;
            int idx = dossierBox.getSelectedIndex();
            long roundId = dossiers.get(idx).path("roundId").asLong();
            UiHelpers.runAsync(p, status, () -> client.call("TRACKING_CRITERIA_LIST", Map.of("roundId", roundId)), critArr -> {
                if (!critArr.isArray() || critArr.isEmpty()) {
                    JOptionPane.showMessageDialog(p, "Đợt #" + roundId + " chưa có tiêu chí chấm điểm."); return;
                }
                List<JTextField> fields = new ArrayList<>();
                List<Long> ids = new ArrayList<>();
                JPanel box = new JPanel(new GridLayout(0, 2, 4, 4));
                double[] defaults = {8, 7, 6, 9};
                int i = 0;
                for (JsonNode c : critArr) {
                    ids.add(c.path("id").asLong());
                    JTextField f = new JTextField(String.valueOf(i < defaults.length ? defaults[i] : 8.5));
                    fields.add(f);
                    box.add(new JLabel(c.path("name").asText() + " (" + c.path("weight").asText() + "%):"));
                    box.add(f);
                    i++;
                }
                if (JOptionPane.showConfirmDialog(p, box, "Nhập Phiếu chấm điểm", JOptionPane.OK_CANCEL_OPTION) == JOptionPane.OK_OPTION) {
                    List<Map<String, Object>> lines = new ArrayList<>();
                    for (int k = 0; k < ids.size(); k++) {
                        lines.add(Map.of("criterionId", ids.get(k), "score", new BigDecimal(fields.get(k).getText().trim()), "comment", "Đạt"));
                    }
                    UiHelpers.runAsync(p, status, () -> client.call("TRACKING_SCORE_SAVE", Map.of(
                            "dossierId", it.id(), "generalComment", "Đạt yêu cầu chuyên môn", "submit", true, "scores", lines)),
                            res -> { JOptionPane.showMessageDialog(p, "Đã nộp Phiếu chấm điểm!"); loadDetail.run(); });
                }
            });
        });

        p.add(top, BorderLayout.NORTH);
        p.add(tabs, BorderLayout.CENTER);
        loadList.run();
        return p;
    }

    // ==================== 3. ĐIỀU HÀNH BAN GIÁM HIỆU (F8) ====================
    public static JPanel executivePanel(AppSocketClient client, JLabel status) {
        JPanel p = new JPanel(new BorderLayout(8, 8));
        p.setBorder(new EmptyBorder(8, 8, 8, 8));
        JTextField facField = new JTextField(5), roundField = new JTextField(5), unitField = new JTextField(5);
        JButton filterBtn = new JButton("Lọc Dashboard");
        JButton directBtn = new JButton("Chỉ đạo xử lý hồ sơ chọn");
        JLabel kpi = new JLabel(" ");
        kpi.setFont(kpi.getFont().deriveFont(Font.BOLD, 13f));
        DefaultTableModel m = UiHelpers.readOnlyModel("ID HS", "MSSV", "Sinh viên", "Khoa", "Đơn vị", "Trạng thái", "Bước");
        JTable t = UiHelpers.styledTable(m);

        JPanel top = new JPanel(new BorderLayout(4, 4));
        JPanel bar = new JPanel(new FlowLayout(FlowLayout.LEFT));
        bar.add(new JLabel("Khoa ID:")); bar.add(facField);
        bar.add(new JLabel("Đợt ID:")); bar.add(roundField);
        bar.add(new JLabel("Đơn vị ID:")); bar.add(unitField);
        bar.add(filterBtn); bar.add(directBtn);
        top.add(bar, BorderLayout.NORTH); top.add(kpi, BorderLayout.SOUTH);

        Runnable load = () -> {
            Map<String, Object> body = new LinkedHashMap<>();
            if (!facField.getText().isBlank()) body.put("facultyId", Long.parseLong(facField.getText().trim()));
            if (!roundField.getText().isBlank()) body.put("roundId", Long.parseLong(roundField.getText().trim()));
            if (!unitField.getText().isBlank()) body.put("unitId", Long.parseLong(unitField.getText().trim()));
            UiHelpers.runAsync(p, status, () -> client.call("PROCESS_DASHBOARD", body), r -> {
                kpi.setText("Tổng HS: " + r.path("total").asLong() + "  |  Đủ sơ bộ: " + r.path("eligible").asLong()
                        + "  |  Đang thực tập: " + r.path("inProgress").asLong() + "  |  Đã công nhận: " + r.path("completed").asLong()
                        + "  |  Quá hạn: " + r.path("overdue").asLong() + "  |  Cảnh báo: " + r.path("risks").size());
                m.setRowCount(0);
                for (JsonNode c : r.path("dossiers")) {
                    JsonNode d = c.path("dossier");
                    m.addRow(new Object[]{d.path("id").asLong(), d.path("studentCode").asText(), d.path("studentName").asText(),
                            c.path("facultyName").asText(), d.path("organisationName").asText(), d.path("status").asText(),
                            c.path("process").path("values").path("stage").asText()});
                }
            });
        };
        directBtn.addActionListener(e -> {
            int row = t.getSelectedRow(); if (row < 0) return;
            long id = (Long) m.getValueAt(row, 0);
            String note = JOptionPane.showInputDialog(p, "Nội dung chỉ đạo xử lý:", "Đề nghị Khoa kiểm tra và báo cáo tiến độ.");
            if (note == null || note.isBlank()) return;
            UiHelpers.runAsync(p, status, () -> client.call("PROCESS_ADJUST", Map.of(
                    "dossierId", id, "action", "CHI_DAO_BGH", "note", note.trim(),
                    "evidence", "Văn bản chỉ đạo BGH", "deadline", LocalDate.now().plusDays(7).toString())),
                    r -> { JOptionPane.showMessageDialog(p, "Đã ghi nhận chỉ đạo của Ban Giám hiệu."); load.run(); });
        });
        filterBtn.addActionListener(e -> load.run());
        p.add(top, BorderLayout.NORTH);
        p.add(new JScrollPane(t), BorderLayout.CENTER);
        load.run();
        return p;
    }

    // ==================== 4. DUYỆT, CÔNG BỐ & THỐNG KÊ ĐIỂM (TRA-01..03) ====================
    public static JPanel gradeApprovalPanel(AppSocketClient client, String role, JLabel status) {
        JPanel p = new JPanel(new BorderLayout(8, 8));
        p.setBorder(new EmptyBorder(8, 8, 8, 8));
        JComboBox<String> filterBox = new JComboBox<>(new String[]{"ALL", "CHO_DUYET", "DA_DUYET", "DA_CONG_BO", "TRA_LAI"});
        DefaultTableModel m = UiHelpers.readOnlyModel("ID", "Lớp HP", "Học kỳ", "Phiên bản", "Giảng viên", "SV có điểm", "ĐTB", "Trạng thái");
        JTable t = UiHelpers.styledTable(m);
        JTextArea detail = new JTextArea(11, 60); detail.setEditable(false);

        JPanel bar = new JPanel(new FlowLayout(FlowLayout.LEFT));
        JButton reload = new JButton("Làm mới");
        JButton approveBtn = new JButton("Duyệt (CHO_DUYET → DA_DUYET)");
        JButton returnBtn = new JButton("Trả lại (bắt buộc lý do)");
        JButton publishBtn = new JButton("Công bố (DA_DUYET → DA_CONG_BO)");
        bar.add(new JLabel("Trạng thái:")); bar.add(filterBox); bar.add(reload);
        if ("NHAN_VIEN_DAO_TAO".equals(role) || "PHO_PHONG_DAO_TAO".equals(role)) {
            bar.add(approveBtn); bar.add(returnBtn); bar.add(publishBtn);
        }

        Runnable load = () -> UiHelpers.runAsync(p, status,
                () -> client.call("APPROVAL_QUEUE", Map.of("status", filterBox.getSelectedItem())), arr -> {
            m.setRowCount(0);
            for (JsonNode s : arr) {
                m.addRow(new Object[]{s.path("id").asLong(), s.path("classCode").asText(), s.path("semesterCode").asText(),
                        "v" + s.path("version").asInt(), s.path("teacherName").asText(),
                        s.path("gradedCount").asInt() + "/" + s.path("studentCount").asInt(),
                        s.path("averageScore").asText("—"), s.path("status").asText()});
            }
        });
        t.getSelectionModel().addListSelectionListener(e -> {
            int r = t.getSelectedRow(); if (r < 0) return;
            long id = (Long) m.getValueAt(r, 0);
            UiHelpers.runAsync(p, status, () -> client.call("APPROVAL_DETAIL", Map.of("sheetId", id)),
                    d -> detail.setText(d.toPrettyString()));
        });
        approveBtn.addActionListener(e -> {
            int r = t.getSelectedRow(); if (r < 0) return;
            long id = (Long) m.getValueAt(r, 0);
            UiHelpers.runAsync(p, status, () -> client.call("APPROVAL_APPROVE", Map.of("sheetId", id, "note", "Phòng Đào tạo duyệt bảng điểm")),
                    res -> { JOptionPane.showMessageDialog(p, "Đã duyệt bảng điểm #" + id); load.run(); });
        });
        returnBtn.addActionListener(e -> {
            int r = t.getSelectedRow(); if (r < 0) return;
            long id = (Long) m.getValueAt(r, 0);
            String reason = JOptionPane.showInputDialog(p, "Nhập lý do trả lại bảng điểm (bắt buộc):");
            if (reason == null) return;
            UiHelpers.runAsync(p, status, () -> client.call("APPROVAL_RETURN", Map.of("sheetId", id, "reason", reason)),
                    res -> { JOptionPane.showMessageDialog(p, "Đã trả lại bảng điểm #" + id); load.run(); });
        });
        publishBtn.addActionListener(e -> {
            int r = t.getSelectedRow(); if (r < 0) return;
            long id = (Long) m.getValueAt(r, 0);
            UiHelpers.runAsync(p, status, () -> client.call("APPROVAL_PUBLISH", Map.of("sheetId", id, "note", "Công bố chính thức")),
                    res -> { JOptionPane.showMessageDialog(p, "Đã công bố bảng điểm #" + id); load.run(); });
        });
        filterBox.addActionListener(e -> load.run());
        reload.addActionListener(e -> load.run());
        p.add(bar, BorderLayout.NORTH);
        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, new JScrollPane(t), new JScrollPane(detail));
        split.setDividerLocation(240);
        p.add(split, BorderLayout.CENTER);
        load.run();
        return p;
    }

    public static JPanel gradeStatsPanel(AppSocketClient client, JLabel status) {
        JPanel p = new JPanel(new BorderLayout(8, 8));
        p.setBorder(new EmptyBorder(8, 8, 8, 8));
        JTextField thresholdField = new JTextField(6);
        JButton reload = new JButton("Cập nhật thống kê");
        DefaultTableModel semM = UiHelpers.readOnlyModel("Học kỳ", "Lớp công bố", "Tổng SV", "Có KQ", "Chưa có KQ", "ĐTB", "Đạt / Chưa đạt", "Tỷ lệ đạt");
        DefaultTableModel clsM = UiHelpers.readOnlyModel("Lớp HP", "Học kỳ", "Bản công bố", "Tổng SV", "Có / Chưa KQ", "ĐTB (Min-Max)", "Đạt / Chưa đạt", "Tỷ lệ đạt");
        JPanel bar = new JPanel(new FlowLayout(FlowLayout.LEFT));
        bar.add(new JLabel("Ngưỡng đạt 0–10 (để trống = không tính tỷ lệ đạt):")); bar.add(thresholdField); bar.add(reload);

        Runnable load = () -> {
            Map<String, Object> body = new LinkedHashMap<>();
            if (!thresholdField.getText().isBlank()) body.put("passThreshold", new BigDecimal(thresholdField.getText().trim()));
            UiHelpers.runAsync(p, status, () -> client.call("APPROVAL_STATS", body), r -> {
                semM.setRowCount(0);
                for (JsonNode s : r.path("semesters")) {
                    String pf = s.path("passedCount").isNull() ? "Chưa đặt ngưỡng" : s.path("passedCount").asInt() + " / " + s.path("failedCount").asInt();
                    String rate = s.path("passRate").isNull() ? "—" : s.path("passRate").asText() + "%";
                    semM.addRow(new Object[]{s.path("semesterCode").asText(), s.path("publishedClasses").asInt() + "/" + s.path("totalClasses").asInt(),
                            s.path("totalStudents").asInt(), s.path("gradedCount").asInt(), s.path("ungradedCount").asInt(),
                            s.path("averageScore").asText("—"), pf, rate});
                }
                clsM.setRowCount(0);
                for (JsonNode c : r.path("classes")) {
                    String pf = c.path("passedCount").isNull() ? "Chưa đặt ngưỡng" : c.path("passedCount").asInt() + " / " + c.path("failedCount").asInt();
                    String rate = c.path("passRate").isNull() ? "—" : c.path("passRate").asText() + "%";
                    clsM.addRow(new Object[]{c.path("classCode").asText(), c.path("semesterCode").asText(),
                            c.path("publishedVersion").isNull() ? "Chưa công bố" : "v" + c.path("publishedVersion").asInt(),
                            c.path("totalStudents").asInt(), c.path("gradedCount").asInt() + " / " + c.path("ungradedCount").asInt(),
                            c.path("averageScore").asText("—") + " (" + c.path("minScore").asText("—") + "–" + c.path("maxScore").asText("—") + ")",
                            pf, rate});
                }
            });
        };
        reload.addActionListener(e -> load.run());
        p.add(bar, BorderLayout.NORTH);
        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT,
                new JScrollPane(UiHelpers.styledTable(semM)), new JScrollPane(UiHelpers.styledTable(clsM)));
        split.setDividerLocation(180);
        p.add(split, BorderLayout.CENTER);
        load.run();
        return p;
    }

    // ==================== 5. QUẢN LÝ HỌC VỤ & LỚP HỌC PHẦN (HV / CUO) ====================
    public static JPanel academicToolsPanel(Frame owner, AppSocketClient client, Session session, JLabel status) {
        JPanel p = new JPanel(new BorderLayout(10, 10));
        p.setBorder(new EmptyBorder(12, 12, 12, 12));
        JPanel bar = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 6));
        JButton openCatalog = new JButton("Mở Danh mục Học kỳ / Học phần / Khoa (CUO-01)");
        JButton openClasses = new JButton("Mở Lớp học phần & Danh sách SV (CUO-02 / CUO-03)");
        JButton openGrades = new JButton("Mở Bảng nhập điểm (HAI-01..03)");
        JButton reloadUnits = new JButton("Tải Đơn vị & Tài khoản");
        bar.add(openCatalog); bar.add(openClasses); bar.add(openGrades); bar.add(reloadUnits);

        SocketCatalogBridge bridge = new SocketCatalogBridge(client);
        openCatalog.addActionListener(e -> new AcademicCatalogWindow(owner, bridge, session).setVisible(true));
        openClasses.addActionListener(e -> new CourseClassWindow(owner, bridge, session).setVisible(true));
        openGrades.addActionListener(e -> new GradeClientMain(client.host(), client.port()).setVisible(true));

        DefaultTableModel m = UiHelpers.readOnlyModel("ID", "Mã / Tài khoản", "Tên / Họ tên", "Loại / Vai trò", "Trạng thái");
        JTable t = UiHelpers.styledTable(m);
        reloadUnits.addActionListener(e -> UiHelpers.runAsync(p, status,
                () -> "QUAN_TRI".equals(session.role()) ? client.call("HV_ACCOUNTS") : client.call("HV_ORGS"), arr -> {
            m.setRowCount(0);
            for (JsonNode n : arr) {
                if (n.has("username")) m.addRow(new Object[]{n.path("id").asLong(), n.path("username").asText(),
                        n.path("fullName").asText(), n.path("role").asText(), n.path("status").asText()});
                else m.addRow(new Object[]{n.path("id").asLong(), n.path("phone").asText(),
                        n.path("name").asText(), n.path("representative").asText(), n.path("status").asText()});
            }
        }));
        p.add(bar, BorderLayout.NORTH);
        p.add(new JScrollPane(t), BorderLayout.CENTER);
        return p;
    }
}
