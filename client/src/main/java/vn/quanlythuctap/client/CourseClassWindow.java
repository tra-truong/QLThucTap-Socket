package vn.quanlythuctap.client;

import com.fasterxml.jackson.databind.JsonNode;
import vn.quanlythuctap.api.InternshipRemote.Session;

import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;

final class CourseClassWindow extends JDialog {
    private static final String ACTIVE = "HOAT_DONG";
    private final SocketCatalogBridge api;
    private final String token;
    private final boolean canEdit;
    private final JTextField semesterFilter = new JTextField(5);
    private final JTextField courseFilter = new JTextField(5);
    private final JTextField facultyFilter = new JTextField(5);
    private final JTextField teacherFilter = new JTextField(5);
    private final JTextField queryFilter = new JTextField(14);
    private final JLabel message = new JLabel("Đang tải danh mục...");
    private final DefaultTableModel model = new DefaultTableModel(
            new String[]{"ID", "Mã lớp", "Học kỳ", "Học phần", "Khoa", "Giảng viên", "Sĩ số", "Trạng thái"}, 0) {
        @Override
        public boolean isCellEditable(int row, int column) {
            return false;
        }
    };
    private final JTable table = new JTable(model);
    private final JButton refresh = new JButton("Lọc / Làm mới");
    private final JButton create = new JButton("Mở lớp");
    private final JButton edit = new JButton("Sửa lớp đã chọn");
    private final JButton assign = new JButton("Gán giảng viên");
    private final JButton changeStatus = new JButton("Đóng lớp");
    private final JButton roster = new JButton("Danh sách sinh viên");
    private List<JsonNode> classes = List.of();
    private List<JsonNode> semesters = List.of();
    private List<JsonNode> courses = List.of();
    private List<JsonNode> teachers = List.of();

    CourseClassWindow(Frame owner, SocketCatalogBridge api, Session session) {
        super(owner, "Quản lý lớp học phần", ModalityType.APPLICATION_MODAL);
        this.api = api;
        token = session.token();
        canEdit = List.of("NHAN_VIEN_DAO_TAO", "PHO_PHONG_DAO_TAO", "GIAO_VU", "QUAN_TRI")
                .contains(session.role());
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        setLayout(new BorderLayout(8, 8));
        setMinimumSize(new java.awt.Dimension(1000, 600));
        add(createFilters(), BorderLayout.NORTH);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setAutoCreateRowSorter(true);
        table.getColumnModel().getColumn(0).setMinWidth(0);
        table.getColumnModel().getColumn(0).setMaxWidth(0);
        table.getSelectionModel().addListSelectionListener(event -> updateActions());
        add(new JScrollPane(table), BorderLayout.CENTER);
        add(createActions(), BorderLayout.SOUTH);
        refresh.addActionListener(event -> reload());
        create.addActionListener(event -> editClass(null));
        edit.addActionListener(event -> editClass(selectedItem()));
        assign.addActionListener(event -> assignTeacher());
        changeStatus.addActionListener(event -> changeStatus());
        roster.addActionListener(event -> openRoster());
        table.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mouseClicked(java.awt.event.MouseEvent event) {
                if (event.getClickCount() == 2) showDetails(selectedItemQuietly());
            }
        });
        pack();
        setSize(1120, 680);
        setLocationRelativeTo(owner);
        loadReferences();
    }

    private JPanel createFilters() {
        var panel = new JPanel(new GridLayout(0, 6, 6, 4));
        panel.setBorder(BorderFactory.createTitledBorder("Tìm kiếm và lọc (nhập ID danh mục nếu cần)"));
        panel.add(new JLabel("Học kỳ ID"));
        panel.add(semesterFilter);
        panel.add(new JLabel("Học phần ID"));
        panel.add(courseFilter);
        panel.add(new JLabel("Khoa ID"));
        panel.add(facultyFilter);
        panel.add(new JLabel("Giảng viên ID"));
        panel.add(teacherFilter);
        panel.add(new JLabel("Mã lớp / tên học phần"));
        panel.add(queryFilter);
        panel.add(new JLabel());
        panel.add(refresh);
        return panel;
    }

    private JPanel createActions() {
        var panel = new JPanel(new BorderLayout(6, 6));
        var buttons = new JPanel(new FlowLayout(FlowLayout.LEFT));
        if (canEdit) {
            buttons.add(create);
            buttons.add(edit);
            buttons.add(assign);
            buttons.add(changeStatus);
        }
        buttons.add(roster);
        buttons.add(new JLabel("Nhấp đúp một lớp để xem chi tiết."));
        panel.add(buttons, BorderLayout.NORTH);
        panel.add(message, BorderLayout.SOUTH);
        return panel;
    }

    private void loadReferences() {
        setBusy(true);
        new SwingWorker<ReferenceData, Void>() {
            @Override
            protected ReferenceData doInBackground() throws Exception {
                return new ReferenceData(api.list("hoc-ky", token), api.list("hoc-phan", token),
                        canEdit ? api.list("giang-vien", token) : List.of());
            }

            @Override
            protected void done() {
                setBusy(false);
                try {
                    ReferenceData result = get();
                    semesters = result.semesters();
                    courses = result.courses();
                    teachers = result.teachers();
                    reload();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    showError("Tải danh mục lớp học phần bị gián đoạn.");
                } catch (ExecutionException e) {
                    showError(messageOf(e.getCause()));
                }
            }
        }.execute();
    }

    private void reload() {
        final Map<String, String> filters;
        try {
            filters = filters();
        } catch (IllegalArgumentException e) {
            showError(e.getMessage());
            return;
        }
        message.setText("Đang tải danh sách lớp...");
        setBusy(true);
        new SwingWorker<List<JsonNode>, Void>() {
            @Override
            protected List<JsonNode> doInBackground() throws Exception {
                return api.listCourseClasses(token, filters);
            }

            @Override
            protected void done() {
                setBusy(false);
                try {
                    classes = get();
                    model.setRowCount(0);
                    for (JsonNode item : classes) {
                        JsonNode semester = item.path("semester");
                        JsonNode course = item.path("course");
                        JsonNode faculty = course.path("faculty");
                        JsonNode teacher = item.path("teacher");
                        model.addRow(new Object[]{item.path("id").asLong(), item.path("code").asText(),
                                semester.path("code").asText() + " — " + semester.path("name").asText(),
                                course.path("code").asText() + " — " + course.path("name").asText(),
                                faculty.path("code").asText() + " — " + faculty.path("name").asText(),
                                teacher.isNull() ? "Chưa gán" : teacher.path("fullName").asText(),
                                item.path("siSo").asInt(),
                                statusName(item.path("status").asText())});
                    }
                    message.setText("Có " + classes.size() + " lớp học phần.");
                    updateActions();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    showError("Tải danh sách lớp bị gián đoạn.");
                } catch (ExecutionException e) {
                    showError(messageOf(e.getCause()));
                }
            }
        }.execute();
    }

    private Map<String, String> filters() {
        var result = new LinkedHashMap<String, String>();
        addIdFilter(result, "hocKyId", semesterFilter.getText(), "Học kỳ");
        addIdFilter(result, "hocPhanId", courseFilter.getText(), "Học phần");
        addIdFilter(result, "khoaId", facultyFilter.getText(), "Khoa");
        addIdFilter(result, "giangVienId", teacherFilter.getText(), "Giảng viên");
        if (!queryFilter.getText().isBlank()) result.put("q", queryFilter.getText().trim());
        return result;
    }

    private static void addIdFilter(Map<String, String> filters, String key, String value, String label) {
        if (value.isBlank()) return;
        try {
            long id = Long.parseLong(value.trim());
            if (id <= 0) throw new NumberFormatException();
            filters.put(key, Long.toString(id));
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(label + " ID phải là số nguyên dương.");
        }
    }

    private void editClass(JsonNode item) {
        JTextField code = new JTextField(item == null ? "" : item.path("code").asText(), 22);
        JComboBox<SemesterChoice> semester = new JComboBox<>();
        for (JsonNode row : semesters)
            semester.addItem(new SemesterChoice(row.path("id").asLong(),
                    row.path("code").asText() + " — " + row.path("name").asText()
                            + inactiveLabel(row.path("status").asText())));
        JComboBox<CourseChoice> course = new JComboBox<>();
        for (JsonNode row : courses)
            course.addItem(new CourseChoice(row.path("id").asLong(),
                    row.path("code").asText() + " — " + row.path("name").asText()
                            + " (" + row.path("credits").asInt() + " tín chỉ)" + inactiveLabel(row.path("status").asText())));
        if (item != null) {
            selectSemester(semester, item.path("semester").path("id").asLong());
            selectCourse(course, item.path("course").path("id").asLong());
        }
        var form = new JPanel(new GridLayout(0, 2, 8, 8));
        form.add(new JLabel("Mã lớp"));
        form.add(code);
        form.add(new JLabel("Học kỳ"));
        form.add(semester);
        form.add(new JLabel("Học phần"));
        form.add(course);
        String title = item == null ? "Mở lớp học phần" : "Sửa lớp học phần";
        if (JOptionPane.showConfirmDialog(this, form, title, JOptionPane.OK_CANCEL_OPTION)
                != JOptionPane.OK_OPTION) return;
        SemesterChoice selectedSemester = (SemesterChoice) semester.getSelectedItem();
        CourseChoice selectedCourse = (CourseChoice) course.getSelectedItem();
        if (code.getText().isBlank() || selectedSemester == null || selectedCourse == null) {
            showError("Nhập mã lớp và chọn học kỳ, học phần.");
            return;
        }
        Map<String, Object> values = Map.of("code", code.getText().trim(),
                "hocKyId", selectedSemester.id(), "hocPhanId", selectedCourse.id());
        Long id = item == null ? null : item.path("id").asLong();
        run("Đang lưu lớp học phần...", () -> api.save("lop-hoc-phan", id, token, values),
                result -> reload(), "Lưu lớp học phần thành công.");
    }

    private void assignTeacher() {
        JsonNode item = selectedItem();
        if (item == null) return;
        var choices = new ArrayList<TeacherChoice>();
        choices.add(new TeacherChoice(null, "Bỏ phân công"));
        for (JsonNode teacher : teachers)
            choices.add(new TeacherChoice(teacher.path("id").asLong(),
                    teacher.path("fullName").asText() + " (ID " + teacher.path("id").asLong() + ")"));
        JComboBox<TeacherChoice> choice = new JComboBox<>(choices.toArray(TeacherChoice[]::new));
        JsonNode currentTeacher = item.path("teacher");
        Long currentId = currentTeacher.isNull() ? null : currentTeacher.path("accountId").asLong();
        for (int i = 0; i < choice.getItemCount(); i++)
            if (java.util.Objects.equals(choice.getItemAt(i).id(), currentId)) choice.setSelectedIndex(i);
        if (JOptionPane.showConfirmDialog(this, choice, "Chọn giảng viên hướng dẫn",
                JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) return;
        TeacherChoice selected = (TeacherChoice) choice.getSelectedItem();
        if (selected == null) return;
        run("Đang cập nhật giảng viên...",
                () -> api.assignTeacher(item.path("id").asLong(), token, selected.id()),
                result -> reload(), "Đã cập nhật giảng viên.");
    }

    private void changeStatus() {
        JsonNode item = selectedItem();
        if (item == null) return;
        boolean active = item.path("status").asText().equals(ACTIVE);
        String next = active ? "NGUNG_HOAT_DONG" : ACTIVE;
        String action = active ? "đóng" : "mở lại";
        if (JOptionPane.showConfirmDialog(this, "Xác nhận " + action + " lớp " + item.path("code").asText() + "?",
                "Xác nhận", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) return;
        run("Đang cập nhật trạng thái...",
                () -> api.changeStatus("lop-hoc-phan", item.path("id").asLong(), token, next),
                result -> reload(), "Đã " + action + " lớp.");
    }

    private void showDetails(JsonNode item) {
        if (item == null) return;
        JsonNode semester = item.path("semester");
        JsonNode course = item.path("course");
        JsonNode faculty = course.path("faculty");
        JsonNode teacher = item.path("teacher");
        String teacherText = teacher.isNull() ? "Chưa gán" : teacher.path("fullName").asText()
                + " (ID " + teacher.path("accountId").asLong() + ")";
        String details = "Mã lớp: " + item.path("code").asText()
                + "\nHọc kỳ: " + semester.path("code").asText() + " — " + semester.path("name").asText()
                + "\nHọc phần: " + course.path("code").asText() + " — " + course.path("name").asText()
                + "\nSố tín chỉ: " + course.path("credits").asInt()
                + "\nKhoa: " + faculty.path("code").asText() + " — " + faculty.path("name").asText()
                + "\nGiảng viên: " + teacherText + "\nSĩ số: " + item.path("siSo").asInt()
                + "\nTrạng thái: " + statusName(item.path("status").asText());
        JOptionPane.showMessageDialog(this, details, "Chi tiết lớp học phần", JOptionPane.INFORMATION_MESSAGE);
    }

    private void openRoster() {
        JsonNode item = selectedItem();
        if (item == null) return;
        var window = new ClassRosterWindow(this, api, token, item, canEdit);
        window.setVisible(true);
        reload();
    }

    private void run(String progress, ApiAction action, java.util.function.Consumer<JsonNode> success, String doneMessage) {
        message.setText(progress);
        setBusy(true);
        new SwingWorker<JsonNode, Void>() {
            @Override
            protected JsonNode doInBackground() throws Exception {
                return action.run();
            }

            @Override
            protected void done() {
                setBusy(false);
                try {
                    JsonNode result = get();
                    message.setText(doneMessage);
                    success.accept(result);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    showError("Thao tác bị gián đoạn.");
                } catch (ExecutionException e) {
                    showError(messageOf(e.getCause()));
                }
            }
        }.execute();
    }

    private JsonNode selectedItem() {
        JsonNode item = selectedItemQuietly();
        if (item == null) showError("Hãy chọn một lớp trong danh sách.");
        return item;
    }

    private JsonNode selectedItemQuietly() {
        int selected = table.getSelectedRow();
        if (selected < 0) return null;
        long id = ((Number) table.getValueAt(table.convertRowIndexToModel(selected), 0)).longValue();
        return classes.stream().filter(row -> row.path("id").asLong() == id).findFirst().orElse(null);
    }

    private void updateActions() {
        JsonNode item = selectedItemQuietly();
        edit.setEnabled(canEdit && item != null);
        assign.setEnabled(canEdit && item != null);
        changeStatus.setEnabled(canEdit && item != null);
        roster.setEnabled(item != null);
        if (item != null) changeStatus.setText(item.path("status").asText().equals(ACTIVE) ? "Đóng lớp" : "Mở lại lớp");
    }

    private void setBusy(boolean busy) {
        refresh.setEnabled(!busy);
        create.setEnabled(!busy && canEdit);
        edit.setEnabled(!busy && canEdit && selectedItemQuietly() != null);
        assign.setEnabled(!busy && canEdit && selectedItemQuietly() != null);
        changeStatus.setEnabled(!busy && canEdit && selectedItemQuietly() != null);
        roster.setEnabled(!busy && selectedItemQuietly() != null);
    }

    private void showError(String text) {
        message.setText(" ");
        JOptionPane.showMessageDialog(this, text, "Lỗi", JOptionPane.ERROR_MESSAGE);
    }

    private static void selectSemester(JComboBox<SemesterChoice> choices, long id) {
        for (int i = 0; i < choices.getItemCount(); i++)
            if (choices.getItemAt(i).id() == id) {
                choices.setSelectedIndex(i);
                return;
            }
    }

    private static void selectCourse(JComboBox<CourseChoice> choices, long id) {
        for (int i = 0; i < choices.getItemCount(); i++)
            if (choices.getItemAt(i).id() == id) {
                choices.setSelectedIndex(i);
                return;
            }
    }

    private static String inactiveLabel(String status) {
        return ACTIVE.equals(status) ? "" : " (đã ngừng)";
    }

    private static String statusName(String status) {
        return ACTIVE.equals(status) ? "Đang hoạt động" : "Ngừng hoạt động";
    }

    private static String messageOf(Throwable error) {
        return error.getMessage() == null ? "Không thể hoàn tất yêu cầu." : error.getMessage();
    }

    @FunctionalInterface
    private interface ApiAction {
        JsonNode run() throws Exception;
    }

    private record ReferenceData(List<JsonNode> semesters, List<JsonNode> courses, List<JsonNode> teachers) {
    }

    private record SemesterChoice(long id, String label) {
        @Override
        public String toString() {
            return label;
        }
    }

    private record CourseChoice(long id, String label) {
        @Override
        public String toString() {
            return label;
        }
    }

    private record TeacherChoice(Long id, String label) {
        @Override
        public String toString() {
            return label;
        }
    }
}
