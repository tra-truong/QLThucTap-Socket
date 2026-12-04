package vn.quanlythuctap.client;

import com.fasterxml.jackson.databind.JsonNode;

import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;

final class ClassRosterWindow extends JDialog {
    private static final String STUDYING = "DANG_HOC";
    private final SocketCatalogBridge api;
    private final String token;
    private final long classId;
    private final boolean canEdit;
    private final boolean classActive;
    private final String classCode;
    private final String semesterLabel;
    private final JLabel classSummary = new JLabel();
    private final JCheckBox includeWithdrawn = new JCheckBox("Hiện cả sinh viên đã rút");
    private final JLabel message = new JLabel(" ");
    private final DefaultTableModel model = new DefaultTableModel(
            new String[]{"ID đăng ký", "ID sinh viên", "Mã sinh viên", "Họ tên", "Lớp", "Ngành", "Trạng thái"}, 0) {
        @Override
        public boolean isCellEditable(int row, int column) {
            return false;
        }
    };
    private final JTable table = new JTable(model);
    private final JButton refresh = new JButton("Làm mới");
    private final JButton add = new JButton("Thêm sinh viên");
    private final JButton changeStatus = new JButton("Rút sinh viên");
    private List<JsonNode> enrollments = List.of();

    ClassRosterWindow(Window owner, SocketCatalogBridge api, String token, JsonNode courseClass, boolean canEdit) {
        super(owner, "Danh sách sinh viên lớp học phần", ModalityType.APPLICATION_MODAL);
        this.api = api;
        this.token = token;
        this.canEdit = canEdit;
        classId = courseClass.path("id").asLong();
        classActive = courseClass.path("status").asText().equals("HOAT_DONG");
        classCode = courseClass.path("code").asText();
        JsonNode semester = courseClass.path("semester");
        semesterLabel = semester.path("code").asText() + " — " + semester.path("name").asText();

        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        setLayout(new BorderLayout(8, 8));
        setMinimumSize(new Dimension(900, 520));
        add(createHeader(courseClass), BorderLayout.NORTH);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setAutoCreateRowSorter(true);
        table.getSelectionModel().addListSelectionListener(event -> updateActions());
        add(new JScrollPane(table), BorderLayout.CENTER);

        var actions = new JPanel(new FlowLayout(FlowLayout.LEFT));
        actions.add(refresh);
        if (canEdit) {
            actions.add(add);
            actions.add(changeStatus);
            actions.add(includeWithdrawn);
        }
        var footer = new JPanel(new BorderLayout(6, 6));
        footer.add(actions, BorderLayout.NORTH);
        footer.add(message, BorderLayout.SOUTH);
        add(footer, BorderLayout.SOUTH);

        refresh.addActionListener(event -> reload());
        includeWithdrawn.addActionListener(event -> reload());
        add.addActionListener(event -> addStudents());
        changeStatus.addActionListener(event -> changeStatus());
        pack();
        setSize(1040, 620);
        setLocationRelativeTo(owner);
        reload();
    }

    private JPanel createHeader(JsonNode courseClass) {
        JsonNode course = courseClass.path("course");
        var title = new JLabel(courseClass.path("code").asText() + " — "
                + course.path("code").asText() + " " + course.path("name").asText());
        title.setFont(title.getFont().deriveFont(Font.BOLD, 16f));
        updateClassSummary(courseClass.path("siSo").asInt());
        var panel = new JPanel(new GridLayout(0, 1, 4, 4));
        panel.setBorder(BorderFactory.createEmptyBorder(10, 12, 6, 12));
        panel.add(title);
        panel.add(classSummary);
        return panel;
    }

    private void reload() {
        setBusy(true);
        message.setText("Đang tải danh sách sinh viên...");
        new SwingWorker<List<JsonNode>, Void>() {
            @Override
            protected List<JsonNode> doInBackground() throws Exception {
                return api.listClassStudents(classId, token, canEdit && includeWithdrawn.isSelected());
            }

            @Override
            protected void done() {
                setBusy(false);
                try {
                    enrollments = get();
                    model.setRowCount(0);
                    for (JsonNode row : enrollments) {
                        model.addRow(new Object[]{row.path("registrationId").asLong(), row.path("studentId").asLong(),
                                row.path("studentCode").asText(), row.path("fullName").asText(),
                                row.path("studentClass").asText(), row.path("major").asText(),
                                statusName(row.path("status").asText())});
                    }
                    int activeCount = (int) enrollments.stream()
                            .filter(row -> row.path("status").asText().equals(STUDYING)).count();
                    updateClassSummary(activeCount);
                    message.setText("Có " + enrollments.size() + " sinh viên trong danh sách.");
                    updateActions();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    showError("Tải danh sách sinh viên bị gián đoạn.");
                } catch (ExecutionException e) {
                    showError(messageOf(e.getCause()));
                }
            }
        }.execute();
    }

    private void addStudents() {
        var input = new JTextArea(8, 36);
        input.setLineWrap(true);
        input.setWrapStyleWord(true);
        var form = new JPanel(new BorderLayout(6, 6));
        form.add(new JLabel("Nhập mã sinh viên, phân cách bằng dấu phẩy hoặc xuống dòng:"), BorderLayout.NORTH);
        form.add(new JScrollPane(input), BorderLayout.CENTER);
        if (JOptionPane.showConfirmDialog(this, form, "Thêm sinh viên vào lớp",
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return;

        List<String> codes = parseCodes(input.getText());
        if (codes.isEmpty()) {
            showError("Hãy nhập ít nhất một mã sinh viên.");
            return;
        }
        run("Đang thêm sinh viên...", () -> api.addClassStudents(classId, token, codes),
                "Đã thêm sinh viên vào lớp.");
    }

    private void changeStatus() {
        JsonNode row = selectedEnrollment();
        if (row == null) {
            showError("Hãy chọn một sinh viên trong danh sách.");
            return;
        }
        boolean withdrawing = row.path("status").asText().equals(STUDYING);
        String status = withdrawing ? "DA_RUT" : STUDYING;
        String action = withdrawing ? "rút" : "cho học lại";
        if (JOptionPane.showConfirmDialog(this,
                "Xác nhận " + action + " sinh viên " + row.path("studentCode").asText() + "?",
                "Xác nhận", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) return;
        run("Đang cập nhật trạng thái đăng ký...",
                () -> api.changeClassStudentStatus(classId, row.path("studentId").asLong(), token, status),
                "Đã cập nhật trạng thái đăng ký.");
    }

    private void run(String progress, ApiAction action, String doneMessage) {
        setBusy(true);
        message.setText(progress);
        new SwingWorker<JsonNode, Void>() {
            @Override
            protected JsonNode doInBackground() throws Exception {
                return action.run();
            }

            @Override
            protected void done() {
                setBusy(false);
                try {
                    get();
                    message.setText(doneMessage);
                    reload();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    showError("Thao tác bị gián đoạn.");
                } catch (ExecutionException e) {
                    showError(messageOf(e.getCause()));
                }
            }
        }.execute();
    }

    private JsonNode selectedEnrollment() {
        int selected = table.getSelectedRow();
        if (selected < 0) return null;
        long registrationId = ((Number) table.getValueAt(table.convertRowIndexToModel(selected), 0)).longValue();
        return enrollments.stream()
                .filter(row -> row.path("registrationId").asLong() == registrationId)
                .findFirst().orElse(null);
    }

    private void updateActions() {
        JsonNode row = selectedEnrollment();
        add.setEnabled(canEdit && classActive);
        changeStatus.setEnabled(canEdit && classActive && row != null);
        if (row != null) {
            boolean studying = row.path("status").asText().equals(STUDYING);
            changeStatus.setText(studying ? "Rút sinh viên" : "Cho học lại");
        }
    }

    private void setBusy(boolean busy) {
        refresh.setEnabled(!busy);
        includeWithdrawn.setEnabled(!busy && canEdit);
        add.setEnabled(!busy && canEdit && classActive);
        changeStatus.setEnabled(!busy && canEdit && classActive && selectedEnrollment() != null);
    }

    private void showError(String text) {
        message.setText(" ");
        JOptionPane.showMessageDialog(this, text, "Lỗi", JOptionPane.ERROR_MESSAGE);
    }

    private void updateClassSummary(int count) {
        classSummary.setText("Lớp: " + classCode + "     Học kỳ: " + semesterLabel + "     Sĩ số: " + count
                + (classActive ? "" : "     (Lớp đã đóng; không thể thêm hoặc rút sinh viên)"));
    }

    private static List<String> parseCodes(String input) {
        var codes = new ArrayList<String>();
        for (String value : input.split("[,;\\s]+")) if (!value.isBlank()) codes.add(value.trim());
        return List.copyOf(codes);
    }

    private static String statusName(String status) {
        return status.equals(STUDYING) ? "Đang học" : "Đã rút";
    }

    private static String messageOf(Throwable error) {
        return error.getMessage() == null ? "Không thể hoàn tất yêu cầu." : error.getMessage();
    }

    @FunctionalInterface
    private interface ApiAction {
        JsonNode run() throws Exception;
    }
}
