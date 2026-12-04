package vn.quanlythuctap.client;

import com.fasterxml.jackson.databind.JsonNode;
import java.awt.*;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.List;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.table.DefaultTableModel;
import vn.quanlythuctap.api.AppSocketClient;

/**
 * Các màn hình nghiệp vụ quy trình thực tập (F1, Tạo đợt, F2, Vòng 2, Tiếp nhận, Cuối kỳ F7, Tra cứu SV)
 * giao tiếp 100% qua TCP Socket (chuỗi JSON + tệp nhị phân).
 */
public final class WorkflowPanels {
    public interface Refreshable { void reload(); }

    private WorkflowPanels() {}

    // ==================== 1. SINH VIÊN: ĐIỂM, ĐĂNG KÝ, HỒ SƠ CỦA TÔI ====================
    public static JPanel studentResultsPanel(AppSocketClient client, JLabel status) {
        JPanel p = new JPanel(new BorderLayout(8, 8));
        p.setBorder(new EmptyBorder(8, 8, 8, 8));
        DefaultTableModel m = UiHelpers.readOnlyModel("Học kỳ", "Năm học", "Đợt / Học phần", "Mã lớp", "Điểm", "Kết luận", "Nhận xét", "Công bố lúc");
        JTable t = UiHelpers.styledTable(m);
        JButton reload = new JButton("Làm mới");
        JPanel top = new JPanel(new FlowLayout(FlowLayout.LEFT));
        top.add(new JLabel("Kết quả thực tập & điểm học phần đã công bố chính thức:"));
        top.add(reload);
        p.add(top, BorderLayout.NORTH);
        p.add(new JScrollPane(t), BorderLayout.CENTER);
        Runnable load = () -> UiHelpers.runAsync(p, status, () -> {
            List<JsonNode> all = new ArrayList<>();
            client.call("STUDENT_MY_GRADES").forEach(all::add);
            try {
                for (JsonNode g : client.call("APPROVAL_STUDENT_GRADES")) {
                    var node = vn.quanlythuctap.api.SocketProtocol.JSON.createObjectNode();
                    node.put("semester", g.path("semesterCode").asText());
                    node.put("schoolYear", g.path("semesterName").asText());
                    node.put("roundName", g.path("courseName").asText());
                    node.put("classCode", g.path("classCode").asText() + " (v" + g.path("version").asInt() + ")");
                    node.put("score", g.path("totalScore").asText());
                    node.put("conclusion", "DA_CONG_BO");
                    node.put("comments", g.path("comment").asText());
                    node.put("publishedAt", g.path("publishedAt").asText());
                    all.add(node);
                }
            } catch (Exception ignored) {}
            return all;
        }, rows -> {
            m.setRowCount(0);
            for (JsonNode r : rows) {
                m.addRow(new Object[]{r.path("semester").asText(), r.path("schoolYear").asText(),
                        r.path("roundName").asText(), r.path("classCode").asText(),
                        r.path("score").asText("—"), r.path("conclusion").asText(),
                        r.path("comments").asText(), UiHelpers.fmtTime(r.path("publishedAt").asText())});
            }
        });
        reload.addActionListener(e -> load.run());
        load.run();
        return p;
    }

    public static JPanel registrationPanel(AppSocketClient client, JLabel status) {
        JPanel p = new JPanel(new BorderLayout(10, 10));
        p.setBorder(new EmptyBorder(10, 10, 10, 10));
        JComboBox<Item> roundBox = new JComboBox<>();
        JComboBox<Item> orgBox = new JComboBox<>();
        JComboBox<Item> advBox = new JComboBox<>();
        JTextField posField = new JTextField(30);
        JTextArea descArea = new JTextArea(4, 30);
        JButton submitBtn = new JButton("Nộp đăng ký thực tập");
        JButton reloadBtn = new JButton("Tải đợt đủ điều kiện");

        JPanel form = new JPanel(new GridBagLayout());
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(5, 5, 5, 5); g.anchor = GridBagConstraints.WEST; g.fill = GridBagConstraints.HORIZONTAL;
        int row = 0;
        g.gridx = 0; g.gridy = row; form.add(new JLabel("Đợt đang mở (đủ điều kiện):"), g);
        g.gridx = 1; form.add(roundBox, g); row++;
        g.gridx = 0; g.gridy = row; form.add(new JLabel("Đơn vị thực tập:"), g);
        g.gridx = 1; form.add(orgBox, g); row++;
        g.gridx = 0; g.gridy = row; form.add(new JLabel("Đề nghị GVHD (tùy chọn):"), g);
        g.gridx = 1; form.add(advBox, g); row++;
        g.gridx = 0; g.gridy = row; form.add(new JLabel("Vị trí thực tập dự kiến (*):"), g);
        g.gridx = 1; form.add(posField, g); row++;
        g.gridx = 0; g.gridy = row; form.add(new JLabel("Mô tả công việc:"), g);
        g.gridx = 1; form.add(new JScrollPane(descArea), g); row++;
        JPanel btns = new JPanel(new FlowLayout(FlowLayout.LEFT));
        btns.add(submitBtn); btns.add(reloadBtn);
        g.gridx = 1; g.gridy = row; form.add(btns, g);

        p.add(form, BorderLayout.NORTH);
        Runnable load = () -> UiHelpers.runAsync(p, status, () -> Map.of(
                "rounds", client.call("ROUND_LIST"),
                "orgs", client.call("ORG_LIST"),
                "advisors", client.call("ADVISOR_LIST")), data -> {
            roundBox.removeAllItems();
            for (JsonNode r : data.get("rounds")) roundBox.addItem(new Item(r.path("id").asLong(), r.path("name").asText()));
            submitBtn.setEnabled(roundBox.getItemCount() > 0);
            orgBox.removeAllItems();
            orgBox.addItem(new Item(0, "-- Chưa chọn đơn vị (Khoa bố trí) --"));
            for (JsonNode o : data.get("orgs")) orgBox.addItem(new Item(o.path("id").asLong(), o.path("name").asText()));
            advBox.removeAllItems();
            advBox.addItem(new Item(0, "-- Không chọn --"));
            for (JsonNode a : data.get("advisors")) advBox.addItem(new Item(a.path("accountId").asLong(), a.path("fullName").asText()));
        });
        submitBtn.addActionListener(e -> {
            Item r = (Item) roundBox.getSelectedItem();
            if (r == null) return;
            Item o = (Item) orgBox.getSelectedItem();
            Item a = (Item) advBox.getSelectedItem();
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("roundId", r.id());
            body.put("organisationId", o == null ? 0L : o.id());
            body.put("position", posField.getText().trim());
            body.put("description", descArea.getText().trim());
            if (a != null && a.id() > 0) body.put("advisorAccountId", a.id());
            UiHelpers.runAsync(p, status, () -> client.call("DOSSIER_SUBMIT", body), res -> {
                JOptionPane.showMessageDialog(p, res.path("message").asText("Đã nộp hồ sơ."));
                posField.setText(""); descArea.setText("");
            });
        });
        reloadBtn.addActionListener(e -> load.run());
        load.run();
        return p;
    }

    public static JPanel myDossiersPanel(AppSocketClient client, JLabel status) {
        JPanel p = new JPanel(new BorderLayout(8, 8));
        p.setBorder(new EmptyBorder(8, 8, 8, 8));
        DefaultTableModel m = UiHelpers.readOnlyModel("ID", "Đợt", "Đơn vị", "Vị trí", "GVHD", "Trạng thái", "Ngày nộp");
        JTable t = UiHelpers.styledTable(m);
        JButton reload = new JButton("Làm mới");
        JButton supplement = new JButton("Bổ sung hồ sơ");
        JButton uploadReport = new JButton("Tải & Nộp báo cáo cuối kỳ (TCP File)");
        JPanel top = new JPanel(new FlowLayout(FlowLayout.LEFT));
        top.add(reload); top.add(supplement); top.add(uploadReport);
        p.add(top, BorderLayout.NORTH);
        p.add(new JScrollPane(t), BorderLayout.CENTER);
        Runnable load = () -> UiHelpers.runAsync(p, status, () -> client.call("DOSSIER_LIST"), rows -> {
            m.setRowCount(0);
            for (JsonNode r : rows) {
                m.addRow(new Object[]{r.path("id").asLong(), r.path("roundName").asText(), r.path("organisationName").asText(),
                        r.path("position").asText(), r.path("advisorName").asText("—"), r.path("status").asText(),
                        UiHelpers.fmtTime(r.path("submittedAt").asText())});
            }
        });
        supplement.addActionListener(e -> {
            int row = t.getSelectedRow();
            if (row < 0) { JOptionPane.showMessageDialog(p, "Chọn 1 hồ sơ cần bổ sung."); return; }
            long id = (Long) m.getValueAt(row, 0);
            JTextField pos = new JTextField(String.valueOf(m.getValueAt(row, 3)), 25);
            JTextField desc = new JTextField("Đã bổ sung đầy đủ thông tin", 25);
            JTextField ev = new JTextField(25);
            JPanel box = new JPanel(new GridLayout(0, 1, 4, 4));
            box.add(new JLabel("Vị trí:")); box.add(pos);
            box.add(new JLabel("Mô tả:")); box.add(desc);
            box.add(new JLabel("Mã minh chứng (vd asset:... hoặc tải tệp trước):")); box.add(ev);
            if (JOptionPane.showConfirmDialog(p, box, "Bổ sung hồ sơ #" + id, JOptionPane.OK_CANCEL_OPTION) == JOptionPane.OK_OPTION) {
                UiHelpers.runAsync(p, status, () -> client.call("DOSSIER_SUPPLEMENT", Map.of(
                        "dossierId", id, "position", pos.getText().trim(), "description", desc.getText().trim(), "evidence", ev.getText().trim())),
                        res -> { JOptionPane.showMessageDialog(p, res.path("message").asText()); load.run(); });
            }
        });
        uploadReport.addActionListener(e -> {
            int row = t.getSelectedRow();
            if (row < 0) { JOptionPane.showMessageDialog(p, "Chọn 1 hồ sơ để nộp báo cáo cuối kỳ."); return; }
            long id = (Long) m.getValueAt(row, 0);
            UiHelpers.uploadEvidenceViaSocket(p, client, status, "ho-so", id, "BAO_CAO", asset -> {
                String ref = "asset:" + asset.path("id").asText();
                UiHelpers.runAsync(p, status, () -> client.call("PROCESS_FINAL_REPORT", Map.of(
                        "dossierId", id, "action", "NOP_BAO_CAO_CUOI_KY",
                        "note", "Sinh viên nộp báo cáo cuối kỳ qua TCP Socket", "evidence", ref)),
                        r -> { JOptionPane.showMessageDialog(p, "Đã nộp báo cáo cuối kỳ thành công!"); load.run(); });
            });
        });
        reload.addActionListener(e -> load.run());
        load.run();
        return p;
    }

    // ==================== 2. ĐỀ XUẤT & XÉT SƠ BỘ (F1) ====================
    public static JPanel preliminaryPanel(AppSocketClient client, String role, JLabel status) {
        JPanel p = new JPanel(new BorderLayout(8, 8));
        p.setBorder(new EmptyBorder(8, 8, 8, 8));
        DefaultTableModel m = UiHelpers.readOnlyModel("ID SV", "MSSV", "Họ tên", "PĐT", "CTSV", "Trạng thái F1");
        JTable t = UiHelpers.styledTable(m);
        JTextArea histArea = new JTextArea(12, 60);
        histArea.setEditable(false);
        List<JsonNode> cache = new ArrayList<>();

        JPanel bar = new JPanel(new FlowLayout(FlowLayout.LEFT));
        JButton reload = new JButton("Làm mới");
        JButton uploadBtn = new JButton("Gửi file minh chứng (TCP)");
        JButton downloadBtn = new JButton("Tải file minh chứng (TCP)");
        JButton proposeBtn = new JButton("Đề xuất SV");
        JButton screenPdtBtn = new JButton("Xét/Duyệt sơ bộ PĐT");
        JButton screenCtsvBtn = new JButton("Xét/Duyệt sơ bộ CTSV");
        JButton transferBtn = new JButton("Bàn giao Khoa");
        bar.add(reload); bar.add(uploadBtn); bar.add(downloadBtn);
        if (List.of("NHAN_VIEN_DAO_TAO", "NHAN_VIEN_CTSV").contains(role)) bar.add(proposeBtn);
        if (role.contains("DAO_TAO")) { bar.add(screenPdtBtn); bar.add(transferBtn); }
        if (role.contains("CTSV")) bar.add(screenCtsvBtn);

        Runnable load = () -> UiHelpers.runAsync(p, status, () -> client.call("PROCESS_CANDIDATES"), arr -> {
            cache.clear(); m.setRowCount(0);
            for (JsonNode c : arr) {
                cache.add(c);
                JsonNode st = c.path("student");
                JsonNode vals = c.path("process").path("values");
                m.addRow(new Object[]{st.path("studentId").asLong(), st.path("studentCode").asText(), st.path("fullName").asText(),
                        vals.path("DAO_TAO").asText("—"), vals.path("CTSV").asText("—"), vals.path("stage").asText("CHUA_XET")});
            }
            if (!cache.isEmpty()) { t.setRowSelectionInterval(0, 0); histArea.setText(UiHelpers.formatTransfers(cache.get(0).path("process"))); }
        });

        t.getSelectionModel().addListSelectionListener(e -> {
            int r = t.getSelectedRow();
            if (r >= 0 && r < cache.size()) histArea.setText(UiHelpers.formatTransfers(cache.get(r).path("process")));
        });

        uploadBtn.addActionListener(e -> {
            int r = t.getSelectedRow();
            if (r < 0) return;
            long sid = (Long) m.getValueAt(r, 0);
            UiHelpers.uploadEvidenceViaSocket(p, client, status, "sinh-vien", sid, role.contains("CTSV") ? "CTSV" : "HOC_VU", a -> load.run());
        });
        downloadBtn.addActionListener(e -> {
            int r = t.getSelectedRow();
            if (r < 0) return;
            long sid = (Long) m.getValueAt(r, 0);
            UiHelpers.runAsync(p, status, () -> client.call("EVIDENCE_LIST", Map.of("resource", "sinh-vien", "id", sid)), list -> {
                if (!list.isArray() || list.isEmpty()) { JOptionPane.showMessageDialog(p, "Chưa có tệp minh chứng nào."); return; }
                List<String> opts = new ArrayList<>();
                for (JsonNode a : list) opts.add(a.path("id").asText() + " | " + a.path("filename").asText() + " (" + a.path("category").asText() + ")");
                String chosen = (String) JOptionPane.showInputDialog(p, "Chọn tệp tải qua TCP Socket:", "Tải minh chứng",
                        JOptionPane.PLAIN_MESSAGE, null, opts.toArray(), opts.get(0));
                if (chosen != null) {
                    String uuid = chosen.split(" \\| ")[0];
                    UiHelpers.downloadFileViaSocket(p, client, status, "EVIDENCE_DOWNLOAD",
                            Map.of("resource", "sinh-vien", "id", sid, "uuid", uuid));
                }
            });
        });

        proposeBtn.addActionListener(e -> {
            int r = t.getSelectedRow(); if (r < 0) return;
            long sid = (Long) m.getValueAt(r, 0);
            UiHelpers.runAsync(p, status, () -> client.call("PROCESS_PRELIMINARY", Map.of(
                    "studentId", sid, "action", "DE_XUAT", "note", "Đề xuất xét sơ bộ F1", "evidence", "Danh sách dự kiến")),
                    res -> { JOptionPane.showMessageDialog(p, "Đã đề xuất sinh viên."); load.run(); });
        });

        java.util.function.BiConsumer<String, String> doScreen = (action, label) -> {
            int r = t.getSelectedRow(); if (r < 0) return;
            long sid = (Long) m.getValueAt(r, 0);
            UiHelpers.runAsync(p, status, () -> client.call("EVIDENCE_LIST", Map.of("resource", "sinh-vien", "id", sid)), assets -> {
                JComboBox<String> resultBox = new JComboBox<>(new String[]{"DAT", "KHONG_DAT"});
                JComboBox<String> evBox = new JComboBox<>();
                for (JsonNode a : assets) evBox.addItem("asset:" + a.path("id").asText() + " (" + a.path("filename").asText() + ")");
                evBox.setEditable(true);
                JTextField note = new JTextField("Đạt điều kiện theo quy chế", 28);
                JPanel box = new JPanel(new GridLayout(0, 1, 4, 4));
                box.add(new JLabel("Kết quả:")); box.add(resultBox);
                box.add(new JLabel("Minh chứng đã tải (chọn hoặc nhập asset:...):")); box.add(evBox);
                box.add(new JLabel("Ghi chú:")); box.add(note);
                if (JOptionPane.showConfirmDialog(p, box, label, JOptionPane.OK_CANCEL_OPTION) == JOptionPane.OK_OPTION) {
                    String evRaw = String.valueOf(evBox.getSelectedItem());
                    String ev = evRaw.contains(" (") ? evRaw.substring(0, evRaw.indexOf(" (")) : evRaw.trim();
                    UiHelpers.runAsync(p, status, () -> client.call("PROCESS_PRELIMINARY", Map.of(
                            "studentId", sid, "action", action, "result", resultBox.getSelectedItem(),
                            "note", note.getText().trim(), "evidence", ev)),
                            res -> { JOptionPane.showMessageDialog(p, "Đã ghi nhận " + label + "."); load.run(); });
                }
            });
        };
        screenPdtBtn.addActionListener(e -> doScreen.accept("SO_BO_DAO_TAO", "Xét/Duyệt sơ bộ PĐT"));
        screenCtsvBtn.addActionListener(e -> doScreen.accept("SO_BO_CTSV", "Xét/Duyệt sơ bộ CTSV"));
        transferBtn.addActionListener(e -> {
            int r = t.getSelectedRow(); if (r < 0) return;
            long sid = (Long) m.getValueAt(r, 0);
            UiHelpers.runAsync(p, status, () -> client.call("PROCESS_PRELIMINARY", Map.of(
                    "studentId", sid, "action", "BAN_GIAO_KHOA", "note", "Bàn giao danh sách đạt sơ bộ về Khoa", "evidence", "Hồ sơ F1")),
                    res -> { JOptionPane.showMessageDialog(p, "Đã bàn giao danh sách cho Giáo vụ Khoa!"); load.run(); });
        });
        reload.addActionListener(e -> load.run());
        p.add(bar, BorderLayout.NORTH);
        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, new JScrollPane(t), new JScrollPane(histArea));
        split.setDividerLocation(260);
        p.add(split, BorderLayout.CENTER);
        load.run();
        return p;
    }

    // ==================== 3. KẾ HOẠCH & ĐỢT THỰC TẬP ====================
    public static JPanel roundsPanel(AppSocketClient client, String role, JLabel status) {
        JPanel p = new JPanel(new BorderLayout(8, 8));
        p.setBorder(new EmptyBorder(8, 8, 8, 8));
        DefaultTableModel m = UiHelpers.readOnlyModel("ID", "Tên đợt", "Học kỳ", "Năm học", "Bắt đầu", "Kết thúc", "Trạng thái");
        JTable t = UiHelpers.styledTable(m);
        JPanel bar = new JPanel(new FlowLayout(FlowLayout.LEFT));
        JButton reload = new JButton("Làm mới");
        JButton create = new JButton("Tạo đợt mới");
        JButton viceReview = new JButton("Phó khoa rà soát kế hoạch");
        JButton submitBtn = new JButton("Gửi duyệt");
        JButton approveBtn = new JButton("Trưởng khoa duyệt");
        JButton openBtn = new JButton("Mở đăng ký");
        JButton closeBtn = new JButton("Đóng đăng ký");
        bar.add(reload);
        if (List.of("GIAO_VU", "QUAN_TRI").contains(role)) { bar.add(create); bar.add(submitBtn); bar.add(openBtn); bar.add(closeBtn); }
        if ("PHO_KHOA".equals(role)) bar.add(viceReview);
        if (List.of("TRUONG_KHOA", "QUAN_TRI").contains(role)) bar.add(approveBtn);

        Runnable load = () -> UiHelpers.runAsync(p, status, () -> client.call("PROCESS_ROUNDS"), arr -> {
            m.setRowCount(0);
            for (JsonNode r : arr) {
                m.addRow(new Object[]{r.path("id").asLong(), r.path("name").asText(), r.path("semester").asText(),
                        r.path("schoolYear").asText(), r.path("startDate").asText(), r.path("endDate").asText(), r.path("status").asText()});
            }
        });
        create.addActionListener(e -> {
            LocalDate today = LocalDate.now();
            JTextField name = new JTextField("Đợt thực tập TCP " + today, 26);
            JTextField dept = new JTextField("1", 6);
            JTextField sem = new JTextField("HK2", 8);
            JTextField yr = new JTextField("2026-2027", 10);
            JTextField sd = new JTextField(today.toString(), 12);
            JTextField ed = new JTextField(today.plusMonths(3).toString(), 12);
            JPanel box = new JPanel(new GridLayout(0, 2, 6, 6));
            box.add(new JLabel("Mã Khoa:")); box.add(dept);
            box.add(new JLabel("Tên đợt:")); box.add(name);
            box.add(new JLabel("Học kỳ:")); box.add(sem);
            box.add(new JLabel("Năm học:")); box.add(yr);
            box.add(new JLabel("Ngày bắt đầu (yyyy-MM-dd):")); box.add(sd);
            box.add(new JLabel("Ngày kết thúc (yyyy-MM-dd):")); box.add(ed);
            if (JOptionPane.showConfirmDialog(p, box, "Tạo kế hoạch / đợt thực tập", JOptionPane.OK_CANCEL_OPTION) == JOptionPane.OK_OPTION) {
                LocalDateTime now = LocalDateTime.now();
                UiHelpers.runAsync(p, status, () -> client.call("ROUND_CREATE", Map.of(
                        "departmentId", Long.parseLong(dept.getText().trim()), "name", name.getText().trim(),
                        "semester", sem.getText().trim(), "schoolYear", yr.getText().trim(),
                        "startDate", sd.getText().trim(), "endDate", ed.getText().trim(),
                        "opensAt", now.minusHours(1).toString(), "closesAt", now.plusDays(30).toString(),
                        "reportAt", now.plusMonths(3).toString(), "proposal", "Danh sách Nhà trường đã bàn giao.")),
                        res -> { JOptionPane.showMessageDialog(p, "Đã tạo đợt #" + res.path("id").asLong()); load.run(); });
            }
        });
        viceReview.addActionListener(e -> {
            int r = t.getSelectedRow(); if (r < 0) return;
            long id = (Long) m.getValueAt(r, 0);
            UiHelpers.runAsync(p, status, () -> client.call("PROCESS_PLAN_STEP", Map.of(
                    "roundId", id, "action", "THAM_DINH_KE_HOACH", "note", "Phó khoa rà soát đạt yêu cầu", "evidence", "Kế hoạch đợt")),
                    res -> { JOptionPane.showMessageDialog(p, "Phó khoa đã rà soát kế hoạch."); load.run(); });
        });
        java.util.function.Consumer<String> setStatus = st -> {
            int r = t.getSelectedRow(); if (r < 0) return;
            long id = (Long) m.getValueAt(r, 0);
            UiHelpers.runAsync(p, status, () -> client.call("ROUND_STATUS", Map.of("roundId", id, "status", st)),
                    res -> { JOptionPane.showMessageDialog(p, "Đã chuyển đợt sang " + st); load.run(); });
        };
        submitBtn.addActionListener(e -> setStatus.accept("CHO_PHE_DUYET"));
        approveBtn.addActionListener(e -> setStatus.accept("DA_PHE_DUYET"));
        openBtn.addActionListener(e -> setStatus.accept("MO_DANG_KY"));
        closeBtn.addActionListener(e -> setStatus.accept("DONG_DANG_KY"));
        reload.addActionListener(e -> load.run());
        p.add(bar, BorderLayout.NORTH);
        p.add(new JScrollPane(t), BorderLayout.CENTER);
        load.run();
        return p;
    }

    // ==================== 4. LUỒNG HỒ SƠ & BÀN GIAO (F2 -> F7) ====================
    public static JPanel workflowProcessPanel(AppSocketClient client, String role, JLabel status) {
        JPanel p = new JPanel(new BorderLayout(8, 8));
        p.setBorder(new EmptyBorder(8, 8, 8, 8));
        DefaultTableModel m = UiHelpers.readOnlyModel("ID", "MSSV", "Sinh viên", "Đợt", "Đơn vị", "Trạng thái HS", "Bước quy trình");
        JTable t = UiHelpers.styledTable(m);
        JTextArea detailArea = new JTextArea(13, 70);
        detailArea.setEditable(false);
        List<JsonNode> cache = new ArrayList<>();

        JPanel bar = new JPanel(new FlowLayout(FlowLayout.LEFT));
        JButton reload = new JButton("Làm mới");
        JButton uploadEv = new JButton("Gửi file minh chứng (TCP)");
        JButton downloadEv = new JButton("Tải file minh chứng (TCP)");
        bar.add(reload); bar.add(uploadEv); bar.add(downloadEv);

        JButton assignAdv = new JButton("Gán GVHD");
        JButton round1 = new JButton("Kiểm tra vòng 1");
        JButton verify = new JButton("Xác minh PĐT/CTSV");
        JButton handleEx = new JButton("Xử lý ngoại lệ");
        JButton round2 = new JButton("Checklist vòng 2 (6 mục)");
        JButton viceRev = new JButton("Phó khoa thẩm định");
        JButton headDecide = new JButton("Trưởng khoa duyệt");
        JButton intake = new JButton("Chuyển đơn vị");
        JButton unitDecide = new JButton("Đơn vị tiếp nhận & gán");
        JButton mgrSummary = new JButton("Quản lý tổng hợp");
        JButton unitConfirm = new JButton("Đơn vị xác nhận hoàn thành");
        JButton finalCheck = new JButton("Checklist cuối kỳ (6 mục)");
        JButton finalVice = new JButton("Phó khoa thẩm định KQ");
        JButton finalHead = new JButton("Trưởng khoa duyệt KQ");
        JButton finalPdt = new JButton("PĐT ghi nhận KQ");

        if ("GIAO_VU".equals(role)) { bar.add(assignAdv); bar.add(round1); bar.add(round2); bar.add(intake); bar.add(finalCheck); }
        if (role.contains("DAO_TAO") || role.contains("CTSV")) bar.add(verify);
        if (role.startsWith("PHO_PHONG_")) bar.add(handleEx);
        if ("PHO_KHOA".equals(role)) { bar.add(viceRev); bar.add(finalVice); }
        if ("TRUONG_KHOA".equals(role)) { bar.add(headDecide); bar.add(finalHead); }
        if (List.of("DON_VI_THUC_TAP", "NGUOI_TIEP_NHAN").contains(role)) { bar.add(unitDecide); bar.add(unitConfirm); }
        if ("NGUOI_QUAN_LY_THUC_TAP".equals(role)) bar.add(mgrSummary);
        if (role.contains("DAO_TAO")) bar.add(finalPdt);

        Runnable load = () -> UiHelpers.runAsync(p, status, () -> client.call("PROCESS_CASES"), arr -> {
            cache.clear(); m.setRowCount(0);
            for (JsonNode c : arr) {
                cache.add(c);
                JsonNode d = c.path("dossier");
                m.addRow(new Object[]{d.path("id").asLong(), d.path("studentCode").asText(), d.path("studentName").asText(),
                        d.path("roundName").asText(), d.path("organisationName").asText(), d.path("status").asText(),
                        c.path("process").path("values").path("stage").asText("—")});
            }
            if (!cache.isEmpty()) { t.setRowSelectionInterval(0, 0); detailArea.setText(UiHelpers.formatTransfers(cache.get(0).path("process"))); }
        });
        t.getSelectionModel().addListSelectionListener(e -> {
            int r = t.getSelectedRow();
            if (r >= 0 && r < cache.size()) detailArea.setText(UiHelpers.formatTransfers(cache.get(r).path("process")));
        });

        java.util.function.Supplier<Long> selectedId = () -> {
            int r = t.getSelectedRow();
            if (r < 0) { JOptionPane.showMessageDialog(p, "Hãy chọn 1 hồ sơ trong bảng."); return null; }
            return (Long) m.getValueAt(r, 0);
        };

        uploadEv.addActionListener(e -> {
            Long id = selectedId.get(); if (id == null) return;
            UiHelpers.uploadEvidenceViaSocket(p, client, status, "ho-so", id, "HOC_VU", a -> load.run());
        });
        downloadEv.addActionListener(e -> {
            Long id = selectedId.get(); if (id == null) return;
            UiHelpers.runAsync(p, status, () -> client.call("EVIDENCE_LIST", Map.of("resource", "ho-so", "id", id)), list -> {
                if (!list.isArray() || list.isEmpty()) { JOptionPane.showMessageDialog(p, "Chưa có tệp minh chứng nào."); return; }
                List<String> opts = new ArrayList<>();
                for (JsonNode a : list) opts.add(a.path("id").asText() + " | " + a.path("filename").asText() + " (" + a.path("category").asText() + ")");
                String chosen = (String) JOptionPane.showInputDialog(p, "Chọn tệp tải qua TCP Socket:", "Tải minh chứng hồ sơ #" + id,
                        JOptionPane.PLAIN_MESSAGE, null, opts.toArray(), opts.get(0));
                if (chosen != null) UiHelpers.downloadFileViaSocket(p, client, status, "EVIDENCE_DOWNLOAD",
                        Map.of("resource", "ho-so", "id", id, "uuid", chosen.split(" \\| ")[0]));
            });
        });

        assignAdv.addActionListener(e -> {
            Long id = selectedId.get(); if (id == null) return;
            UiHelpers.runAsync(p, status, () -> client.call("ADVISOR_LIST"), advs -> {
                List<Item> items = new ArrayList<>();
                for (JsonNode a : advs) items.add(new Item(a.path("accountId").asLong(), a.path("fullName").asText()));
                Item pick = (Item) JOptionPane.showInputDialog(p, "Chọn GVHD:", "Phân công GVHD",
                        JOptionPane.PLAIN_MESSAGE, null, items.toArray(), items.isEmpty() ? null : items.get(0));
                if (pick != null) UiHelpers.runAsync(p, status,
                        () -> client.call("DOSSIER_ASSIGN_ADVISOR", Map.of("dossierId", id, "advisorAccountId", pick.id())),
                        r -> { JOptionPane.showMessageDialog(p, r.path("message").asText()); load.run(); });
            });
        });
        round1.addActionListener(e -> {
            Long id = selectedId.get(); if (id == null) return;
            JCheckBox c1 = new JCheckBox("Đơn đăng ký đầy đủ", true), c2 = new JCheckBox("Minh chứng hợp lệ", true);
            JPanel box = new JPanel(new GridLayout(0, 1)); box.add(c1); box.add(c2);
            if (JOptionPane.showConfirmDialog(p, box, "Kiểm tra vòng 1", JOptionPane.OK_CANCEL_OPTION) == JOptionPane.OK_OPTION) {
                List<String> checks = new ArrayList<>();
                if (c1.isSelected()) checks.add("DON_DANG_KY");
                if (c2.isSelected()) checks.add("MINH_CHUNG");
                UiHelpers.runAsync(p, status, () -> client.call("PROCESS_STEP", Map.of(
                        "dossierId", id, "action", "KIEM_TRA_VONG_1", "note", "Kiểm tra vòng 1",
                        "evidence", "Đơn và minh chứng", "checklist", checks)),
                        r -> { JOptionPane.showMessageDialog(p, "Đã chuyển PĐT/CTSV xác minh."); load.run(); });
            }
        });
        verify.addActionListener(e -> {
            Long id = selectedId.get(); if (id == null) return;
            UiHelpers.runAsync(p, status, () -> client.call("EVIDENCE_LIST", Map.of("resource", "ho-so", "id", id)), assets -> {
                JComboBox<String> resBox = new JComboBox<>(new String[]{"DAT", "CAN_BO_SUNG", "KHONG_DAT", "CHO_NGOAI_LE"});
                JComboBox<String> evBox = new JComboBox<>();
                for (JsonNode a : assets) evBox.addItem("asset:" + a.path("id").asText() + " (" + a.path("filename").asText() + ")");
                evBox.setEditable(true);
                JTextField reason = new JTextField("Đạt điều kiện xác minh", 26);
                JTextField deadline = new JTextField(LocalDate.now().plusDays(5).toString(), 12);
                JPanel box = new JPanel(new GridLayout(0, 1, 4, 4));
                box.add(new JLabel("Kết quả xác minh:")); box.add(resBox);
                box.add(new JLabel("Tệp minh chứng:")); box.add(evBox);
                box.add(new JLabel("Lý do / nhận xét:")); box.add(reason);
                box.add(new JLabel("Hạn bổ sung (khi chọn CAN_BO_SUNG):")); box.add(deadline);
                if (JOptionPane.showConfirmDialog(p, box, "Xác minh hồ sơ #" + id, JOptionPane.OK_CANCEL_OPTION) == JOptionPane.OK_OPTION) {
                    String outcome = (String) resBox.getSelectedItem();
                    String evRaw = String.valueOf(evBox.getSelectedItem());
                    String ev = evRaw.contains(" (") ? evRaw.substring(0, evRaw.indexOf(" (")) : evRaw.trim();
                    Map<String, Object> body = new LinkedHashMap<>();
                    body.put("dossierId", id); body.put("passed", "DAT".equals(outcome));
                    body.put("result", outcome); body.put("reason", reason.getText().trim()); body.put("evidence", ev);
                    if ("CAN_BO_SUNG".equals(outcome)) body.put("deadline", deadline.getText().trim());
                    UiHelpers.runAsync(p, status, () -> client.call("DOSSIER_VERIFY", body),
                            r -> { JOptionPane.showMessageDialog(p, r.path("message").asText()); load.run(); });
                }
            });
        });
        handleEx.addActionListener(e -> {
            Long id = selectedId.get(); if (id == null) return;
            String pick = (String) JOptionPane.showInputDialog(p, "Kết luận xử lý ngoại lệ:", "Xử lý ngoại lệ",
                    JOptionPane.PLAIN_MESSAGE, null, new String[]{"KIEM_TRA_LAI", "KHONG_DAT"}, "KIEM_TRA_LAI");
            if (pick != null) UiHelpers.runAsync(p, status, () -> client.call("PROCESS_STEP", Map.of(
                    "dossierId", id, "action", "XU_LY_NGOAI_LE", "result", pick,
                    "note", "Phó phòng xử lý ngoại lệ", "evidence", "Biên bản đối soát")),
                    r -> { JOptionPane.showMessageDialog(p, "Đã xử lý ngoại lệ."); load.run(); });
        });
        round2.addActionListener(e -> {
            Long id = selectedId.get(); if (id == null) return;
            String[] keys = {"DON_VI", "VI_TRI", "MO_TA", "THOI_GIAN", "NGUOI_HUONG_DAN", "DIEU_KIEN"};
            JCheckBox[] cbs = new JCheckBox[keys.length];
            JPanel box = new JPanel(new GridLayout(0, 1));
            for (int i = 0; i < keys.length; i++) { cbs[i] = new JCheckBox(keys[i], true); box.add(cbs[i]); }
            if (JOptionPane.showConfirmDialog(p, box, "Checklist vòng 2 (đủ 6 mục)", JOptionPane.OK_CANCEL_OPTION) == JOptionPane.OK_OPTION) {
                List<String> checks = new ArrayList<>();
                for (int i = 0; i < keys.length; i++) if (cbs[i].isSelected()) checks.add(keys[i]);
                UiHelpers.runAsync(p, status, () -> client.call("PROCESS_STEP", Map.of(
                        "dossierId", id, "action", "KIEM_TRA_VONG_2", "note", "Đối chiếu vòng 2",
                        "evidence", "Checklist đơn vị", "checklist", checks)),
                        r -> { JOptionPane.showMessageDialog(p, "Đã chuyển Phó khoa thẩm định."); load.run(); });
            }
        });
        viceRev.addActionListener(e -> {
            Long id = selectedId.get(); if (id == null) return;
            String c = JOptionPane.showInputDialog(p, "Ý kiến thẩm định chuyên môn:", "Phù hợp chuyên môn và khối lượng.");
            if (c != null) UiHelpers.runAsync(p, status, () -> client.call("DOSSIER_FACULTY_REVIEW", Map.of("dossierId", id, "comment", c)),
                    r -> { JOptionPane.showMessageDialog(p, r.path("message").asText()); load.run(); });
        });
        headDecide.addActionListener(e -> {
            Long id = selectedId.get(); if (id == null) return;
            int ch = JOptionPane.showConfirmDialog(p, "Phê duyệt cho sinh viên đi thực tập?", "Trưởng khoa quyết định", JOptionPane.YES_NO_CANCEL_OPTION);
            if (ch == JOptionPane.CANCEL_OPTION || ch == JOptionPane.CLOSED_OPTION) return;
            boolean ok = ch == JOptionPane.YES_OPTION;
            String reason = ok ? "Phê duyệt cho đi thực tập." : JOptionPane.showInputDialog(p, "Lý do từ chối:");
            if (reason == null) return;
            UiHelpers.runAsync(p, status, () -> client.call("DOSSIER_DECIDE", Map.of("dossierId", id, "approve", ok, "reason", reason)),
                    r -> { JOptionPane.showMessageDialog(p, r.path("message").asText()); load.run(); });
        });
        intake.addActionListener(e -> {
            Long id = selectedId.get(); if (id == null) return;
            UiHelpers.runAsync(p, status, () -> client.call("DOSSIER_INTAKE", Map.of("dossierId", id)),
                    r -> { JOptionPane.showMessageDialog(p, r.path("message").asText()); load.run(); });
        });
        unitDecide.addActionListener(e -> {
            Long id = selectedId.get(); if (id == null) return;
            UiHelpers.runAsync(p, status, () -> client.call("DOSSIER_UNIT_CONTACTS", Map.of("dossierId", id)), contacts -> {
                JComboBox<Item> mgr = new JComboBox<>(), ins = new JComboBox<>();
                for (JsonNode u : contacts) {
                    Item it = new Item(u.path("accountId").asLong(), u.path("fullName").asText() + " (" + u.path("role").asText() + ")");
                    if ("NGUOI_QUAN_LY_THUC_TAP".equals(u.path("role").asText())) mgr.addItem(it);
                    if ("NGUOI_HUONG_DAN".equals(u.path("role").asText())) ins.addItem(it);
                }
                LocalDate today = LocalDate.now();
                JTextField sd = new JTextField(today.toString()), ed = new JTextField(today.plusMonths(2).toString());
                JTextField loc = new JTextField("Phòng Kỹ thuật"), rules = new JTextField("Nội quy an toàn và chuyên cần");
                JPanel box = new JPanel(new GridLayout(0, 2, 4, 4));
                box.add(new JLabel("Người quản lý:")); box.add(mgr);
                box.add(new JLabel("Người hướng dẫn:")); box.add(ins);
                box.add(new JLabel("Từ ngày:")); box.add(sd);
                box.add(new JLabel("Đến ngày:")); box.add(ed);
                box.add(new JLabel("Địa điểm:")); box.add(loc);
                box.add(new JLabel("Quy định:")); box.add(rules);
                if (JOptionPane.showConfirmDialog(p, box, "Đơn vị tiếp nhận & phân công", JOptionPane.OK_CANCEL_OPTION) == JOptionPane.OK_OPTION) {
                    Item mIt = (Item) mgr.getSelectedItem(), iIt = (Item) ins.getSelectedItem();
                    UiHelpers.runAsync(p, status, () -> client.call("DOSSIER_UNIT_DECISION", Map.of(
                            "dossierId", id, "accepted", true, "reason", "Đơn vị tiếp nhận",
                            "managerAccountId", mIt == null ? 0L : mIt.id(), "instructorAccountId", iIt == null ? 0L : iIt.id(),
                            "startDate", sd.getText().trim(), "endDate", ed.getText().trim(),
                            "location", loc.getText().trim(), "rules", rules.getText().trim())),
                            r -> { JOptionPane.showMessageDialog(p, r.path("message").asText()); load.run(); });
                }
            });
        });
        mgrSummary.addActionListener(e -> {
            Long id = selectedId.get(); if (id == null) return;
            UiHelpers.uploadEvidenceViaSocket(p, client, status, "ho-so", id, "XAC_NHAN_DON_VI", asset ->
                    UiHelpers.runAsync(p, status, () -> client.call("PROCESS_ADJUST", Map.of(
                            "dossierId", id, "action", "TONG_HOP_DON_VI", "note", "Quản lý tổng hợp đủ hồ sơ đơn vị",
                            "evidence", "asset:" + asset.path("id").asText())),
                            r -> { JOptionPane.showMessageDialog(p, "Đã tổng hợp đánh giá đơn vị."); load.run(); }));
        });
        unitConfirm.addActionListener(e -> {
            Long id = selectedId.get(); if (id == null) return;
            UiHelpers.runAsync(p, status, () -> client.call("EVIDENCE_LIST", Map.of("resource", "ho-so", "id", id)), assets -> {
                String ref = "";
                for (JsonNode a : assets) if ("XAC_NHAN_DON_VI".equals(a.path("category").asText())) ref = "asset:" + a.path("id").asText();
                final String fRef = ref.isBlank() ? "Xác nhận hoàn thành" : ref;
                UiHelpers.runAsync(p, status, () -> client.call("TRACKING_UNIT_CONFIRM", Map.of("dossierId", id, "note", fRef)),
                        r -> { JOptionPane.showMessageDialog(p, "Đơn vị đã xác nhận hoàn thành thực tập!"); load.run(); });
            });
        });
        finalCheck.addActionListener(e -> {
            Long id = selectedId.get(); if (id == null) return;
            UiHelpers.runAsync(p, status, () -> client.call("EVIDENCE_LIST", Map.of("resource", "ho-so", "id", id)), assets -> {
                String[] keys = {"BAO_CAO", "NHAT_KY", "PHIEU_NHAN_XET", "PHIEU_DIEM", "XAC_NHAN_DON_VI", "DE_CUONG"};
                JCheckBox[] cbs = new JCheckBox[keys.length];
                JComboBox<String> evBox = new JComboBox<>();
                for (JsonNode a : assets) evBox.addItem("asset:" + a.path("id").asText() + " (" + a.path("category").asText() + ": " + a.path("filename").asText() + ")");
                JPanel box = new JPanel(new GridLayout(0, 1));
                for (int i = 0; i < keys.length; i++) { cbs[i] = new JCheckBox(keys[i], true); box.add(cbs[i]); }
                box.add(new JLabel("Chọn tệp báo cáo/minh chứng đối chiếu:")); box.add(evBox);
                if (JOptionPane.showConfirmDialog(p, box, "Checklist cuối kỳ F7 (6 mục)", JOptionPane.OK_CANCEL_OPTION) == JOptionPane.OK_OPTION) {
                    List<String> checks = new ArrayList<>();
                    for (int i = 0; i < keys.length; i++) if (cbs[i].isSelected()) checks.add(keys[i]);
                    String evRaw = evBox.getSelectedItem() == null ? "" : String.valueOf(evBox.getSelectedItem());
                    String ev = evRaw.contains(" (") ? evRaw.substring(0, evRaw.indexOf(" (")) : evRaw.trim();
                    UiHelpers.runAsync(p, status, () -> client.call("PROCESS_FINAL_CHECKLIST", Map.of(
                            "dossierId", id, "action", "GIAO_VU_KIEM_TRA_CUOI_KY", "note", "Đối chiếu đủ 6 minh chứng cuối kỳ",
                            "evidence", ev, "checklist", checks)),
                            r -> { JOptionPane.showMessageDialog(p, "Đã chuyển Phó khoa thẩm định kết quả."); load.run(); });
                }
            });
        });
        finalVice.addActionListener(e -> {
            Long id = selectedId.get(); if (id == null) return;
            UiHelpers.runAsync(p, status, () -> client.call("TRACKING_FACULTY_REVIEW", Map.of("dossierId", id, "comment", "Đủ hồ sơ, đạt chuyên môn")),
                    r -> { JOptionPane.showMessageDialog(p, r.path("message").asText()); load.run(); });
        });
        finalHead.addActionListener(e -> {
            Long id = selectedId.get(); if (id == null) return;
            UiHelpers.runAsync(p, status, () -> client.call("TRACKING_FACULTY_APPROVE", Map.of("dossierId", id, "approve", true, "reason", "Công nhận kết quả")),
                    r -> { JOptionPane.showMessageDialog(p, "Trưởng khoa đã duyệt kết quả."); load.run(); });
        });
        finalPdt.addActionListener(e -> {
            Long id = selectedId.get(); if (id == null) return;
            UiHelpers.runAsync(p, status, () -> client.call("TRACKING_ACADEMIC_RECORD", Map.of("dossierId", id, "note", "Ghi nhận kết quả chính thức")),
                    r -> { JOptionPane.showMessageDialog(p, "Phòng Đào tạo đã ghi nhận kết quả chính thức!"); load.run(); });
        });

        reload.addActionListener(e -> load.run());
        p.add(bar, BorderLayout.NORTH);
        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, new JScrollPane(t), new JScrollPane(detailArea));
        split.setDividerLocation(250);
        p.add(split, BorderLayout.CENTER);
        load.run();
        return p;
    }

    public record Item(long id, String label) {
        @Override public String toString() { return label; }
    }
}
