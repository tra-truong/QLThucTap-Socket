package vn.quanlythuctap.client;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.awt.*;
import java.awt.event.*;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.function.Consumer;
import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import vn.quanlythuctap.api.*;
import vn.quanlythuctap.api.GradeTypes.*;
import vn.quanlythuctap.api.GradeTypes.Component;
import vn.quanlythuctap.api.GradeTypes.Event;
import vn.quanlythuctap.api.AppTypes.Session;

/** HAI desktop UI. Every remote call runs off Swing's event dispatch thread. */
public final class GradeClientMain extends JFrame {
    private final GradeSocketClient socket;
    private final ObjectMapper json = new ObjectMapper();
    private Session session;
    private View view;
    private boolean busy, loading, dirty;
    private final JTextField username = new JTextField(20);
    private final JPasswordField password = new JPasswordField(20);
    private final JButton login = new JButton("Đăng nhập"), logout = new JButton("Đăng xuất");
    private final JButton refresh = new JButton("Làm mới"), configure = new JButton("Cấu hình đánh giá");
    private final JButton save = new JButton("Lưu nháp"), preview = new JButton("Xem trước tổng điểm"), submit = new JButton("Xem trước và gửi duyệt");
    private final JComboBox<Group> groups = new JComboBox<>();
    private final JLabel identity = new JLabel(), status = new JLabel(" ");
    private final JTextArea history = new JTextArea(5, 40);
    private final CardLayout cards = new CardLayout();
    private final JPanel body = new JPanel(cards);
    private final DefaultTableModel model = new DefaultTableModel() {
        @Override public boolean isCellEditable(int row, int column) {
            return view != null && view.sheet().status().equals("NHAP") && !busy && column >= 2 && column < getColumnCount() - 1;
        }
    };
    private final JTable table = new JTable(model);

    GradeClientMain(String host, int port) {
        super("Nhập và tính điểm · Java Socket · " + host + ":" + port);
        socket = new GradeSocketClient(host, port);
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override public void windowClosing(WindowEvent event) {
                if (busy || !discard()) return;
                if (session == null) dispose();
                else work(() -> { try { socket.logout(session.token()); } catch (Exception ignored) {} return null; }, ignored -> dispose());
            }
        });
        JPanel entry = new JPanel(new GridBagLayout()), form = new JPanel(new GridLayout(0, 1, 8, 8));
        form.add(new JLabel("NHẬP VÀ TÍNH ĐIỂM · HAI-01 ĐẾN HAI-03"));
        form.add(new JLabel("Tài khoản giảng viên phụ trách")); form.add(username);
        form.add(new JLabel("Mật khẩu")); form.add(password); form.add(login); entry.add(form); body.add(entry, "login");
        JPanel screen = new JPanel(new BorderLayout(8, 8)), top = new JPanel(new BorderLayout(8, 8));
        JPanel account = new JPanel(new FlowLayout(FlowLayout.LEFT)); account.add(identity); account.add(logout);
        top.add(account, BorderLayout.NORTH); top.add(groups, BorderLayout.CENTER);
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT));
        for (JButton button : List.of(refresh, configure, save, preview, submit)) buttons.add(button);
        top.add(buttons, BorderLayout.SOUTH); screen.add(top, BorderLayout.NORTH);
        table.setRowHeight(28); table.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        table.putClientProperty("terminateEditOnFocusLost", Boolean.TRUE);
        model.addTableModelListener(e -> { if (!loading && e.getType() == javax.swing.event.TableModelEvent.UPDATE) { dirty = true; status.setText("Có thay đổi chưa lưu. Ô trống là chưa nhập; điểm 0 là hợp lệ."); } });
        history.setEditable(false); history.setLineWrap(true); history.setWrapStyleWord(true);
        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, new JScrollPane(table), new JScrollPane(history));
        split.setResizeWeight(.8); screen.add(split, BorderLayout.CENTER);
        screen.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10)); body.add(screen, "grades");
        add(body); add(status, BorderLayout.SOUTH);
        login.addActionListener(e -> login()); password.addActionListener(e -> login.doClick());
        logout.addActionListener(e -> { if (discard()) work(() -> { socket.logout(session.token()); return null; }, ignored -> reset()); });
        refresh.addActionListener(e -> { if (discard()) loadGroups(); });
        groups.addActionListener(e -> {
            if (loading || busy) return;
            Group selected = (Group) groups.getSelectedItem();
            if (!discard()) {
                loading = true;
                if (view != null) for (int i = 0; i < groups.getItemCount(); i++) if (groups.getItemAt(i).roundId() == view.group().roundId()) groups.setSelectedIndex(i);
                loading = false; return;
            }
            load(selected);
        });
        configure.addActionListener(e -> configure());
        save.addActionListener(e -> saveThen(false, false));
        preview.addActionListener(e -> saveThen(true, false));
        submit.addActionListener(e -> saveThen(true, true));
        setMinimumSize(new Dimension(1150, 720)); pack(); setLocationRelativeTo(null); controls();
    }
    private boolean discard() {
        stopEditing();
        return !dirty || JOptionPane.showConfirmDialog(this, "Bỏ thay đổi chưa lưu?", "Dữ liệu nháp", JOptionPane.YES_NO_OPTION) == JOptionPane.YES_OPTION;
    }
    private void stopEditing() { if (table.isEditing()) table.getCellEditor().stopCellEditing(); }
    private void login() {
        String user = username.getText().trim(); char[] secret = password.getPassword(); password.setText("");
        work(() -> {
            Session logged = socket.login(user, secret);
            try { return new Loaded(logged, socket.groups(logged.token())); }
            catch (Exception e) { socket.logout(logged.token()); throw e; }
        }, loaded -> {
            session = loaded.session(); identity.setText(session.name() + " · " + session.role());
            cards.show(body, "grades"); fillGroups(loaded.groups());
        });
    }
    private record Loaded(Session session, List<Group> groups) {}
    private void loadGroups() { work(() -> socket.groups(session.token()), this::fillGroups); }
    private void fillGroups(List<Group> rows) {
        long old = view == null ? -1 : view.group().roundId();
        loading = true; groups.removeAllItems();
        rows.forEach(groups::addItem);
        for (int i = 0; i < groups.getItemCount(); i++) if (groups.getItemAt(i).roundId() == old) groups.setSelectedIndex(i);
        loading = false; load((Group) groups.getSelectedItem());
    }
    private void load(Group group) {
        if (group == null) {
            view = null; dirty = false; loading = true; model.setRowCount(0); model.setColumnCount(0); loading = false;
            history.setText("Chưa có sinh viên đã được tiếp nhận và phân công cho bạn."); controls(); return;
        }
        work(() -> socket.view(session.token(), group.roundId()), this::render);
    }
    private void render(View next) {
        view = next; loading = true;
        List<String> columns = new ArrayList<>(List.of("Mã SV", "Sinh viên"));
        for (Component c : view.sheet().components()) columns.add(c.name() + " / " + c.maximum() + " (" + c.weight() + "%)");
        columns.add("Nhận xét"); columns.add("Điểm tổng / 10"); model.setColumnIdentifiers(columns.toArray()); model.setRowCount(0);
        for (Row row : view.rows()) {
            List<Object> cells = new ArrayList<>(List.of(row.studentCode(), row.studentName()));
            row.scores().forEach(score -> cells.add(score == null ? "" : score.toPlainString()));
            cells.add(row.comments()); cells.add(row.total() == null ? "Chưa đủ điểm" : format(row.total())); model.addRow(cells.toArray());
        }
        for (int i = 0; i < table.getColumnCount(); i++) table.getColumnModel().getColumn(i).setPreferredWidth(i == 1 || i == table.getColumnCount() - 2 ? 240 : 160);
        loading = false; dirty = false;
        StringBuilder text = new StringBuilder("Trạng thái: ").append(view.sheet().status()).append(" · Phiên bản ").append(view.sheet().revision())
                .append("\nLuồng F7: GVHD đánh giá → Đơn vị xác nhận → Giáo vụ kiểm tra → Phó khoa thẩm định → Trưởng khoa duyệt → PĐT ghi nhận.\n");
        for (Event event : view.sheet().history()) text.append(event.at()).append(" · ").append(event.name()).append(" · ").append(event.action()).append(" · v").append(event.revision()).append("\n");
        history.setText(text.toString()); history.setCaretPosition(0); controls();
    }
    private static BigDecimal decimal(Object value) {
        String text = value == null ? "" : value.toString().trim();
        if (text.isEmpty()) return null;
        if (!text.matches("[+-]?\\d+(?:[.,]\\d{1,2})?")) throw new IllegalArgumentException("Điểm và trọng số phải là số, tối đa 2 chữ số thập phân (dùng dấu , hoặc .).");
        return new BigDecimal(text.replace(',', '.'));
    }
    private static String format(BigDecimal value) { return value.setScale(2).toPlainString().replace('.', ','); }
    private List<DraftRow> drafts() {
        stopEditing(); List<DraftRow> result = new ArrayList<>();
        for (int row = 0; row < model.getRowCount(); row++) {
            List<BigDecimal> scores = new ArrayList<>();
            for (int i = 0; i < view.sheet().components().size(); i++) scores.add(decimal(model.getValueAt(row, i + 2)));
            result.add(new DraftRow(view.rows().get(row).dossierId(), scores, String.valueOf(model.getValueAt(row, model.getColumnCount() - 2))));
        }
        return result;
    }
    private void saveThen(boolean showPreview, boolean send) {
        try {
            long round = view.group().roundId(), revision = view.sheet().revision();
            boolean editable = view.sheet().status().equals("NHAP");
            String payload = json.writeValueAsString(drafts());
            work(() -> {
                View saved = editable ? socket.save(session.token(), round, revision, payload) : socket.view(session.token(), round);
                return saved;
            }, saved -> {
                render(saved);
                if (!showPreview) { status.setText("Đã lưu điểm nháp và nhận xét."); return; }
                work(() -> socket.preview(session.token(), round), checked -> {
                    StringBuilder text = new StringBuilder("ĐIỂM TỔNG THEO THANG 10\n");
                    for (Row row : checked.rows()) text.append(row.studentCode()).append(" · ").append(row.studentName()).append(": ").append(format(row.total())).append("\n");
                    text.append("\nGửi duyệt chuyển sang CHO_XAC_NHAN_DON_VI và khóa sửa.\nKết quả chưa được công bố cho sinh viên.");
                    JTextArea paper = new JTextArea(text.toString(), 18, 65); paper.setEditable(false);
                    if (send) {
                        if (JOptionPane.showConfirmDialog(this, new JScrollPane(paper), "Xác nhận gửi duyệt", JOptionPane.OK_CANCEL_OPTION) == JOptionPane.OK_OPTION)
                            work(() -> socket.submit(session.token(), round, checked.sheet().revision()), this::render);
                    } else JOptionPane.showMessageDialog(this, new JScrollPane(paper), "Xem trước", JOptionPane.INFORMATION_MESSAGE);
                });
            });
        } catch (Exception e) { error(e); }
    }
    private void configure() {
        if (!discard()) return;
        DefaultTableModel config = new DefaultTableModel(new String[]{"Thành phần", "Điểm tối đa", "Trọng số (%)"}, 0);
        if (view.sheet().components().isEmpty()) {
            String[] names = {"Chuyên cần", "Thái độ", "Kỹ năng", "Chất lượng công việc"};
            for (int i = 0; i < 4; i++) config.addRow(new Object[]{names[i], "10", String.valueOf((i + 1) * 10)});
        } else for (Component c : view.sheet().components()) config.addRow(new Object[]{c.name(), c.maximum(), c.weight()});
        JTable editor = new JTable(config); editor.setRowHeight(28); editor.putClientProperty("terminateEditOnFocusLost", Boolean.TRUE);
        JPanel panel = new JPanel(new BorderLayout()); panel.add(new JScrollPane(editor));
        JPanel actions = new JPanel(); JButton add = new JButton("Thêm"), remove = new JButton("Xóa dòng");
        actions.add(add); actions.add(remove); panel.add(actions, BorderLayout.SOUTH);
        add.addActionListener(e -> { if (editor.isEditing()) editor.getCellEditor().stopCellEditing(); if (config.getRowCount() < 25) config.addRow(new Object[]{"", "10", "0"}); });
        remove.addActionListener(e -> { int row = editor.getSelectedRow(); if (editor.isEditing()) editor.getCellEditor().stopCellEditing(); if (row >= 0) config.removeRow(row); });
        panel.setPreferredSize(new Dimension(700, 330));
        if (JOptionPane.showConfirmDialog(this, panel, "Cấu hình thành phần (tổng trọng số 100%)", JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) return;
        if (editor.isEditing()) editor.getCellEditor().stopCellEditing();
        try {
            List<Component> components = new ArrayList<>();
            for (int row = 0; row < config.getRowCount(); row++) components.add(new Component(String.valueOf(config.getValueAt(row, 0)), decimal(config.getValueAt(row, 1)), decimal(config.getValueAt(row, 2))));
            long round = view.group().roundId(), revision = view.sheet().revision(); String payload = json.writeValueAsString(components);
            work(() -> socket.configure(session.token(), round, revision, payload), this::render);
        } catch (Exception e) { error(e); }
    }
    private void controls() {
        boolean ready = session != null && !busy, loaded = ready && view != null;
        boolean editable = loaded && view.sheet().status().equals("NHAP");
        login.setEnabled(!busy); logout.setEnabled(ready); refresh.setEnabled(ready); groups.setEnabled(ready);
        configure.setEnabled(editable); save.setEnabled(editable && !view.sheet().components().isEmpty());
        preview.setEnabled(loaded && !view.sheet().components().isEmpty()); submit.setEnabled(editable && !view.sheet().components().isEmpty()); table.setEnabled(loaded);
    }
    private void reset() {
        session = null; view = null; dirty = false; loading = true; groups.removeAllItems(); model.setRowCount(0); loading = false;
        history.setText(""); cards.show(body, "login"); controls();
    }
    private void error(Throwable cause) {
        String message = cause.getMessage();
        if (message != null && (message.startsWith("Phiên đã hết hạn") || message.startsWith("Tài khoản không còn"))) reset();
        JOptionPane.showMessageDialog(this, message == null ? cause.toString() : message, "Lỗi nhập điểm", JOptionPane.ERROR_MESSAGE);
    }
    private <T> void work(Callable<T> task, Consumer<T> success) {
        if (busy) return;
        busy = true; controls(); status.setText("Đang xử lý qua Java Socket…");
        new SwingWorker<T, Void>() {
            @Override protected T doInBackground() throws Exception { return task.call(); }
            @Override protected void done() {
                busy = false; status.setText(" ");
                try { success.accept(get()); }
                catch (InterruptedException e) { Thread.currentThread().interrupt(); error(e); }
                catch (ExecutionException e) { error(e.getCause()); }
                finally { controls(); }
            }
        }.execute();
    }
    public static void main(String[] args) {
        String host = args.length > 0 ? args[0] : "127.0.0.1";
        int port;
        try { port = args.length > 1 ? Integer.parseInt(args[1]) : 9090; if (port < 1 || port > 65535) throw new NumberFormatException(); }
        catch (NumberFormatException e) { System.err.println("Cổng phải từ 1 đến 65535."); return; }
        int selectedPort = port;
        SwingUtilities.invokeLater(() -> {
            try { UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName()); } catch (Exception ignored) {}
            new GradeClientMain(host, selectedPort).setVisible(true);
        });
    }
}
