package vn.quanlythuctap.client;

import com.fasterxml.jackson.databind.JsonNode;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.GridLayout;
import java.awt.Frame;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.JTabbedPane;
import javax.swing.ListSelectionModel;
import javax.swing.SwingWorker;
import javax.swing.table.DefaultTableModel;
import vn.quanlythuctap.api.InternshipRemote.Session;

final class AcademicCatalogWindow extends JDialog {
    private static final String ACTIVE = "HOAT_DONG";
    private static final String INACTIVE = "NGUNG_HOAT_DONG";
    private final SocketCatalogBridge api;
    private final String token;
    private final boolean canEdit;
    private final JTabbedPane tabs = new JTabbedPane();
    private final List<CatalogTab> catalogTabs = new ArrayList<>();

    AcademicCatalogWindow(Frame owner, SocketCatalogBridge api, Session session) {
        super(owner, "Danh mục học vụ", ModalityType.APPLICATION_MODAL);
        this.api = api;
        token = session.token();
        canEdit = List.of("NHAN_VIEN_DAO_TAO", "PHO_PHONG_DAO_TAO", "GIAO_VU", "QUAN_TRI")
                .contains(session.role());
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        setLayout(new BorderLayout(8, 8));
        setMinimumSize(new java.awt.Dimension(900, 600));
        for (String resource : List.of("hoc-ky", "hoc-phan", "khoa")) {
            CatalogTab tab = new CatalogTab(resource);
            catalogTabs.add(tab);
            tabs.addTab(tab.title, tab);
        }
        tabs.addChangeListener(event -> selectedTab().reload());
        add(tabs, BorderLayout.CENTER);
        pack();
        setSize(1100, 680);
        setLocationRelativeTo(owner);
        catalogTabs.get(0).reload();
    }

    private CatalogTab selectedTab() {
        return catalogTabs.get(tabs.getSelectedIndex());
    }

    private final class CatalogTab extends JPanel {
        private final String resource;
        private final String title;
        private final DefaultTableModel model;
        private final JTable table;
        private final JLabel message = new JLabel(" ");
        private final JTextField code = new JTextField(16);
        private final JTextField name = new JTextField(24);
        private final JTextField year = new JTextField(12);
        private final JTextField startDate = new JTextField(12);
        private final JTextField endDate = new JTextField(12);
        private final JTextField credits = new JTextField(6);
        private final JComboBox<FacultyChoice> faculty = new JComboBox<>();
        private final JButton save = new JButton();
        private final JButton cancelEdit = new JButton("Hủy sửa");
        private final JButton edit = new JButton("Sửa mục đã chọn");
        private final JButton status = new JButton("Ngừng hoạt động");
        private final JButton refresh = new JButton("Làm mới");
        private List<JsonNode> items = List.of();
        private Long editingId;

        private CatalogTab(String resource) {
            super(new BorderLayout(8, 8));
            this.resource = resource;
            title = switch (resource) {
                case "hoc-ky" -> "Học kỳ";
                case "hoc-phan" -> "Học phần";
                default -> "Khoa";
            };
            String[] columns = switch (resource) {
                case "hoc-ky" -> new String[]{"ID", "Mã", "Tên", "Năm học", "Ngày bắt đầu", "Ngày kết thúc", "Trạng thái"};
                case "hoc-phan" -> new String[]{"ID", "Mã", "Tên", "Tín chỉ", "Khoa", "Trạng thái"};
                default -> new String[]{"ID", "Mã khoa", "Tên khoa", "Trạng thái"};
            };
            model = new DefaultTableModel(columns, 0) {
                @Override public boolean isCellEditable(int row, int column) { return false; }
            };
            table = new JTable(model);
            table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
            table.setAutoCreateRowSorter(true);
            table.getColumnModel().getColumn(0).setMinWidth(0);
            table.getColumnModel().getColumn(0).setMaxWidth(0);
            table.getSelectionModel().addListSelectionListener(event -> updateActionLabels());

            var top = new JPanel(new BorderLayout());
            var actions = new JPanel(new FlowLayout(FlowLayout.LEFT));
            actions.add(refresh);
            if (canEdit) {
                actions.add(edit);
                actions.add(status);
            }
            top.add(actions, BorderLayout.WEST);
            top.add(message, BorderLayout.SOUTH);
            add(top, BorderLayout.NORTH);
            add(new JScrollPane(table), BorderLayout.CENTER);
            if (canEdit) add(createForm(), BorderLayout.SOUTH);
            refresh.addActionListener(event -> reload());
            edit.addActionListener(event -> beginEdit());
            status.addActionListener(event -> changeStatus());
            save.addActionListener(event -> save());
            cancelEdit.addActionListener(event -> clearForm());
            updateActionLabels();
        }

        private JPanel createForm() {
            var form = new JPanel(new GridLayout(0, 4, 8, 6));
            form.setBorder(BorderFactory.createTitledBorder("Thông tin " + title.toLowerCase()));
            form.add(new JLabel("Mã"));
            form.add(code);
            form.add(new JLabel("Tên"));
            form.add(name);
            if (resource.equals("hoc-ky")) {
                form.add(new JLabel("Năm học"));
                form.add(year);
                form.add(new JLabel("Ngày bắt đầu (yyyy-MM-dd)"));
                form.add(startDate);
                form.add(new JLabel("Ngày kết thúc (yyyy-MM-dd)"));
                form.add(endDate);
            } else if (resource.equals("hoc-phan")) {
                form.add(new JLabel("Số tín chỉ"));
                form.add(credits);
                form.add(new JLabel("Khoa"));
                form.add(faculty);
            }
            var buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT));
            save.setText("Thêm " + title.toLowerCase());
            cancelEdit.setVisible(false);
            buttons.add(cancelEdit);
            buttons.add(save);
            JPanel wrapper = new JPanel(new BorderLayout());
            wrapper.add(form, BorderLayout.CENTER);
            wrapper.add(buttons, BorderLayout.SOUTH);
            return wrapper;
        }

        private void reload() {
            message.setText("Đang tải...");
            setBusy(true);
            new SwingWorker<LoadResult, Void>() {
                @Override protected LoadResult doInBackground() throws Exception {
                    List<JsonNode> rows = api.list(resource, token);
                    List<JsonNode> faculties = resource.equals("hoc-phan") ? api.list("khoa", token) : List.of();
                    return new LoadResult(rows, faculties);
                }

                @Override protected void done() {
                    setBusy(false);
                    try {
                        LoadResult result = get();
                        items = result.items();
                        updateFaculties(result.faculties());
                        showRows();
                        message.setText("Có " + items.size() + " " + title.toLowerCase() + ".");
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        showError("Tải danh mục bị gián đoạn.");
                    } catch (ExecutionException e) {
                        showError(messageOf(e.getCause()));
                    }
                }
            }.execute();
        }

        private void updateFaculties(List<JsonNode> rows) {
            faculty.removeAllItems();
            for (JsonNode row : rows) faculty.addItem(new FacultyChoice(row.path("id").asLong(),
                    row.path("code").asText() + " — " + row.path("name").asText()
                            + (row.path("status").asText().equals(ACTIVE) ? "" : " (đã ngừng)")));
        }

        private void showRows() {
            model.setRowCount(0);
            for (JsonNode item : items) {
                if (resource.equals("hoc-ky")) model.addRow(new Object[]{item.path("id").asLong(),
                        item.path("code").asText(), item.path("name").asText(), item.path("schoolYear").asText(),
                        item.path("startDate").asText(), item.path("endDate").asText(), item.path("status").asText()});
                else if (resource.equals("hoc-phan")) model.addRow(new Object[]{item.path("id").asLong(),
                        item.path("code").asText(), item.path("name").asText(), item.path("credits").asInt(),
                        item.path("facultyName").asText(), item.path("status").asText()});
                else model.addRow(new Object[]{item.path("id").asLong(), item.path("code").asText(),
                        item.path("name").asText(), item.path("status").asText()});
            }
            updateActionLabels();
        }

        private void beginEdit() {
            JsonNode item = selectedItem();
            if (item == null) return;
            editingId = item.path("id").asLong();
            code.setText(item.path("code").asText());
            name.setText(item.path("name").asText());
            if (resource.equals("hoc-ky")) {
                year.setText(item.path("schoolYear").asText());
                startDate.setText(item.path("startDate").asText());
                endDate.setText(item.path("endDate").asText());
            } else if (resource.equals("hoc-phan")) {
                credits.setText(item.path("credits").asText());
                long facultyId = item.path("facultyId").asLong();
                for (int i = 0; i < faculty.getItemCount(); i++)
                    if (faculty.getItemAt(i).id() == facultyId) faculty.setSelectedIndex(i);
            }
            save.setText("Lưu thay đổi");
            cancelEdit.setVisible(true);
        }

        private void save() {
            try {
                Long saveId = editingId;
                Map<String, Object> body = new LinkedHashMap<>();
                body.put("code", code.getText().trim());
                body.put("name", name.getText().trim());
                if (resource.equals("hoc-ky")) {
                    body.put("schoolYear", year.getText().trim());
                    body.put("startDate", LocalDate.parse(startDate.getText().trim()).toString());
                    body.put("endDate", LocalDate.parse(endDate.getText().trim()).toString());
                } else if (resource.equals("hoc-phan")) {
                    body.put("credits", Integer.parseInt(credits.getText().trim()));
                    FacultyChoice selected = (FacultyChoice) faculty.getSelectedItem();
                    if (selected == null) throw new IllegalArgumentException("Hãy chọn khoa.");
                    body.put("facultyId", selected.id());
                }
                setBusy(true);
                new SwingWorker<JsonNode, Void>() {
                    @Override protected JsonNode doInBackground() throws Exception {
                        return api.save(resource, saveId, token, body);
                    }

                    @Override protected void done() {
                        setBusy(false);
                        try {
                            get();
                            clearForm();
                            message.setText(saveId == null ? "Đã thêm dữ liệu." : "Đã cập nhật dữ liệu.");
                            reload();
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                            showError("Lưu dữ liệu bị gián đoạn.");
                        } catch (ExecutionException e) {
                            showError(messageOf(e.getCause()));
                        }
                    }
                }.execute();
            } catch (NumberFormatException e) {
                showError("Số tín chỉ phải là số nguyên dương.");
            } catch (java.time.format.DateTimeParseException e) {
                showError("Ngày phải đúng định dạng yyyy-MM-dd.");
            } catch (IllegalArgumentException e) {
                showError(e.getMessage());
            }
        }

        private void changeStatus() {
            JsonNode item = selectedItem();
            if (item == null) return;
            String next = item.path("status").asText().equals(ACTIVE) ? INACTIVE : ACTIVE;
            String action = next.equals(ACTIVE) ? "kích hoạt" : "ngừng hoạt động";
            if (JOptionPane.showConfirmDialog(this, "Xác nhận " + action + " " + title.toLowerCase() + " này?",
                    "Xác nhận", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) return;
            setBusy(true);
            new SwingWorker<JsonNode, Void>() {
                @Override protected JsonNode doInBackground() throws Exception {
                    return api.changeStatus(resource, item.path("id").asLong(), token, next);
                }

                @Override protected void done() {
                    setBusy(false);
                    try {
                        get();
                        message.setText("Đã " + action + ".");
                        reload();
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        showError("Đổi trạng thái bị gián đoạn.");
                    } catch (ExecutionException e) {
                        showError(messageOf(e.getCause()));
                    }
                }
            }.execute();
        }

        private JsonNode selectedItem() {
            int selected = table.getSelectedRow();
            if (selected < 0) {
                showError("Hãy chọn một " + title.toLowerCase() + " trong danh sách.");
                return null;
            }
            long id = ((Number) table.getValueAt(table.convertRowIndexToModel(selected), 0)).longValue();
            return items.stream().filter(item -> item.path("id").asLong() == id).findFirst().orElse(null);
        }

        private void updateActionLabels() {
            JsonNode item = selectedItemQuietly();
            edit.setEnabled(canEdit && item != null);
            status.setEnabled(canEdit && item != null);
            if (item != null)
                status.setText(item.path("status").asText().equals(ACTIVE) ? "Ngừng hoạt động" : "Kích hoạt");
        }

        private JsonNode selectedItemQuietly() {
            int selected = table.getSelectedRow();
            if (selected < 0) return null;
            long id = ((Number) table.getValueAt(table.convertRowIndexToModel(selected), 0)).longValue();
            return items.stream().filter(item -> item.path("id").asLong() == id).findFirst().orElse(null);
        }

        private void clearForm() {
            editingId = null;
            code.setText("");
            name.setText("");
            year.setText("");
            startDate.setText("");
            endDate.setText("");
            credits.setText("");
            save.setText("Thêm " + title.toLowerCase());
            cancelEdit.setVisible(false);
        }

        private void setBusy(boolean busy) {
            refresh.setEnabled(!busy);
            save.setEnabled(!busy && canEdit);
            edit.setEnabled(!busy && canEdit && table.getSelectedRow() >= 0);
            status.setEnabled(!busy && canEdit && table.getSelectedRow() >= 0);
        }

        private void showError(String text) {
            message.setText(" ");
            JOptionPane.showMessageDialog(this, text, "Lỗi", JOptionPane.ERROR_MESSAGE);
        }
    }

    private static String messageOf(Throwable error) {
        return error.getMessage() == null ? "Không thể hoàn tất yêu cầu." : error.getMessage();
    }

    private record LoadResult(List<JsonNode> items, List<JsonNode> faculties) {}
    private record FacultyChoice(long id, String label) {
        @Override public String toString() { return label; }
    }
}
