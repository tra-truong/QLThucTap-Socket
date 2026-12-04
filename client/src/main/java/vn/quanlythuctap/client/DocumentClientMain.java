package vn.quanlythuctap.client;

import java.awt.*;
import java.awt.event.*;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.function.Consumer;
import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import vn.quanlythuctap.api.DocumentSocketClient;
import vn.quanlythuctap.api.DocumentTypes.*;
import vn.quanlythuctap.api.DocumentTypes.Event;
import vn.quanlythuctap.api.AppTypes.*;

/** Standalone Swing client for VB-01..03. All network work runs off the EDT. */
public final class DocumentClientMain extends JFrame {
    private final DocumentSocketClient socket;
    private final String endpoint;
    private Session session;
    private List<Version> versions = List.of();
    private List<Template> templates = List.of();
    private final JTextField username = new JTextField(18);
    private final JPasswordField password = new JPasswordField(18);
    private final JButton login = new JButton("Đăng nhập"), logout = new JButton("Đăng xuất");
    private final JButton refresh = new JButton("Làm mới"), create = new JButton("Tạo phiên bản");
    private final JButton submit = new JButton("Gửi ký"), sign = new JButton("Xác nhận ký");
    private final JButton stamp = new JButton("Đóng dấu"), issue = new JButton("Phát hành"), receive = new JButton("Nhận lại");
    private final JButton print = new JButton("In văn bản");
    private final JComboBox<Dossier> dossiers = new JComboBox<>();
    private final JLabel account = new JLabel(), status = new JLabel(" ");
    private final CardLayout cards = new CardLayout();
    private final JPanel body = new JPanel(cards);
    private final DefaultTableModel model = new DefaultTableModel(new String[]{"Mã văn bản", "Phiên bản", "Loại", "Tiêu đề", "Trạng thái", "Chữ ký", "Ngày phát", "Ngày nhận lại"}, 0) {
        @Override public boolean isCellEditable(int row, int column) { return false; }
    };
    private final JTable table = new JTable(model);
    private final JTextArea details = new JTextArea();
    private boolean busy, loadingDossiers;

    private DocumentClientMain(String host, int port) {
        super("Văn bản và ký duyệt · Java Socket");
        socket = new DocumentSocketClient(host, port); endpoint = host + ":" + port;
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override public void windowClosing(WindowEvent e) {
                if (busy) return;
                if (session == null) dispose();
                else work(() -> { try { socket.logout(session.token()); } catch (Exception ignored) {} return null; }, ignored -> dispose());
            }
        });
        setMinimumSize(new Dimension(1050, 720));
        JPanel entry = new JPanel(new GridBagLayout()), form = new JPanel(new GridLayout(0, 1, 6, 8));
        form.setBorder(BorderFactory.createEmptyBorder(24, 24, 24, 24));
        form.add(new JLabel("VĂN BẢN VÀ KÝ DUYỆT · TCP " + endpoint));
        form.add(new JLabel("Tài khoản")); form.add(username); form.add(new JLabel("Mật khẩu")); form.add(password); form.add(login);
        entry.add(form); body.add(entry, "login");
        JPanel screen = new JPanel(new BorderLayout(8, 8)), top = new JPanel(new BorderLayout(6, 6));
        JPanel identity = new JPanel(new FlowLayout(FlowLayout.LEFT)); identity.add(account); identity.add(logout);
        top.add(identity, BorderLayout.NORTH);
        dossiers.setRenderer(new DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean selected, boolean focus) {
                return super.getListCellRendererComponent(list, value instanceof Dossier d ? "HS " + d.id() + " · " + d.student() + " · " + d.round() : "Chưa có hồ sơ", index, selected, focus);
            }
        });
        top.add(dossiers, BorderLayout.CENTER);
        JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEFT));
        for (JButton button : List.of(refresh, create, submit, sign, stamp, issue, receive, print)) actions.add(button);
        top.add(actions, BorderLayout.SOUTH); screen.add(top, BorderLayout.NORTH);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION); table.setAutoCreateRowSorter(true);
        details.setEditable(false); details.setLineWrap(true); details.setWrapStyleWord(true);
        details.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, new JScrollPane(table), new JScrollPane(details));
        split.setResizeWeight(.45); screen.add(split, BorderLayout.CENTER);
        screen.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12)); body.add(screen, "documents");
        add(body); status.setBorder(BorderFactory.createEmptyBorder(6, 12, 8, 12)); add(status, BorderLayout.SOUTH);
        login.addActionListener(e -> login()); password.addActionListener(e -> login.doClick());
        logout.addActionListener(e -> work(() -> { socket.logout(session.token()); return null; }, value -> reset()));
        refresh.addActionListener(e -> loadDossiers());
        dossiers.addActionListener(e -> { if (!loadingDossiers) loadVersions(); });
        table.getSelectionModel().addListSelectionListener(e -> { if (!e.getValueIsAdjusting()) showDetails(); });
        create.addActionListener(e -> createVersion());
        submit.addActionListener(e -> act("SUBMIT")); sign.addActionListener(e -> act("SIGN"));
        stamp.addActionListener(e -> act("STAMP")); issue.addActionListener(e -> act("ISSUE")); receive.addActionListener(e -> act("RECEIVE"));
        print.addActionListener(e -> {
            JTextArea paper = new JTextArea(documentText(selected())); paper.setLineWrap(true); paper.setWrapStyleWord(true);
            work(() -> paper.print(), ignored -> {});
        });
        pack(); setLocationRelativeTo(null); updateActions();
    }
    private void login() {
        String user = username.getText().trim(); char[] secret = password.getPassword(); password.setText("");
        work(() -> socket.login(user, secret), value -> {
            session = value; account.setText(session.name() + " · " + session.role() + " · TCP " + endpoint);
            cards.show(body, "documents"); loadDossiers();
        });
    }
    private void reset() {
        session = null; versions = List.of(); templates = List.of(); model.setRowCount(0); details.setText("");
        loadingDossiers = true; dossiers.removeAllItems(); loadingDossiers = false;
        cards.show(body, "login"); updateActions();
    }
    private record Loaded(Dossier[] dossiers, List<Template> templates) {}
    private void loadDossiers() {
        long oldId = dossierId();
        work(() -> new Loaded(socket.dossiers(session.token()), socket.templates(session.token())), loaded -> {
            templates = loaded.templates(); loadingDossiers = true; dossiers.removeAllItems();
            for (Dossier d : loaded.dossiers()) dossiers.addItem(d);
            for (int i = 0; i < dossiers.getItemCount(); i++) if (dossiers.getItemAt(i).id() == oldId) dossiers.setSelectedIndex(i);
            loadingDossiers = false; loadVersions();
        });
    }
    private long dossierId() { return dossiers.getSelectedItem() instanceof Dossier d ? d.id() : 0; }
    private void loadVersions() {
        long id = dossierId();
        if (id == 0) { versions = List.of(); renderVersions(); status.setText("Chưa có hồ sơ trong phạm vi quyền. Tạo và phân công hồ sơ ở phân hệ hiện có."); return; }
        work(() -> socket.versions(session.token(), id), rows -> { versions = rows; renderVersions(); });
    }
    private void renderVersions() {
        model.setRowCount(0);
        for (Version v : versions) model.addRow(new Object[]{v.code(), v.revision(), v.type(), v.title(), v.status(),
                v.signatures().size() + "/" + (v.type().equals("DE_CUONG") ? 3 : 1), v.issuedAt(), v.returnedAt()});
        if (!versions.isEmpty()) {
            int row = table.convertRowIndexToView(versions.size() - 1); table.setRowSelectionInterval(row, row);
        }
        showDetails();
    }
    private Version selected() {
        int row = table.getSelectedRow(); return row < 0 ? null : versions.get(table.convertRowIndexToModel(row));
    }
    private static String documentText(Version v) {
        if (v == null) return "";
        StringBuilder b = new StringBuilder(v.title()).append("\n").append(v.code()).append(" / v").append(v.revision())
                .append("\nTrạng thái: ").append(v.status()).append("\nNơi nhận: ").append(v.recipient())
                .append("\n\nMỤC TIÊU\n").append(v.objectives()).append("\n\nNỘI DUNG\n").append(v.content())
                .append("\n\nKẾT QUẢ DỰ KIẾN\n").append(v.expectedResults())
                .append("\n\nXÁC NHẬN BẰNG TÀI KHOẢN\n");
        for (Signature s : v.signatures()) b.append(s.role()).append(": ").append(s.name()).append(" (#").append(s.accountId()).append(") · ").append(s.signedAt()).append("\n");
        b.append("\nĐóng dấu: ").append(v.stampedAt()).append(" · tài khoản #").append(v.stampedBy())
                .append("\nNgày phát: ").append(v.issuedAt()).append("\nNgày nhận lại: ").append(v.returnedAt())
                .append("\nSHA-256 nội dung: ").append(v.contentHash()).append("\n\nLỊCH SỬ XỬ LÝ\n");
        for (Event event : v.history()) b.append(event.at()).append(" · ").append(event.name()).append(" · ").append(event.action()).append("\n");
        return b.toString().replace("null", "Chưa ghi nhận");
    }
    private void showDetails() { details.setText(documentText(selected())); details.setCaretPosition(0); updateActions(); }
    private boolean office() { return session != null && List.of("NHAN_VIEN_CTSV", "PHO_PHONG_CTSV", "QUAN_TRI").contains(session.role()); }
    private void updateActions() {
        boolean ready = session != null && !busy; Version v = selected();
        login.setEnabled(!busy); logout.setEnabled(ready); refresh.setEnabled(ready); dossiers.setEnabled(ready);
        create.setEnabled(ready && dossierId() > 0 && (office() || session.student()));
        boolean latest = v != null && versions.stream().noneMatch(row -> row.type().equals(v.type()) && row.revision() > v.revision());
        boolean outline = v != null && v.type().equals("DE_CUONG");
        submit.setEnabled(ready && latest && v.status().equals("NHAP") && (outline ? session.student() : office()));
        String signingRole = session == null ? "" : switch(session.role()) {
            case "SINH_VIEN" -> "SINH_VIEN";
            case "NHAN_VIEN_CTSV", "PHO_PHONG_CTSV" -> "CTSV";
            case "GIANG_VIEN_HUONG_DAN", "NGUOI_HUONG_DAN" -> "NGUOI_HUONG_DAN";
            default -> "";
        };
        sign.setEnabled(ready && latest && v.status().equals("CHO_KY") && !signingRole.isEmpty()
                && (outline || signingRole.equals("CTSV")) && v.signatures().stream().noneMatch(s -> s.role().equals(signingRole)));
        stamp.setEnabled(ready && latest && !outline && office() && v.status().equals("DA_KY"));
        issue.setEnabled(ready && latest && !outline && office() && v.status().equals("DA_DONG_DAU"));
        receive.setEnabled(ready && v != null && !outline && office() && v.status().equals("DA_PHAT_HANH") && v.returnedAt() == null);
        print.setEnabled(ready && v != null);
    }
    private void createVersion() {
        List<Template> available = templates.stream().filter(t -> session.student() ? t.type().equals("DE_CUONG") : t.type().equals("GIAY_GIOI_THIEU")).toList();
        if (available.isEmpty()) return;
        Template template = available.get(0); Version previous = selected();
        JTextField title = new JTextField(template.title()), recipient = new JTextField();
        JTextArea objectives = area(template.objectives(), 3), content = area(template.content(), 8), results = area(template.expectedResults(), 3);
        JPanel form = new JPanel(); form.setLayout(new BoxLayout(form, BoxLayout.Y_AXIS));
        form.add(new JLabel(template.name() + " · Tạo phiên bản mới, chữ ký được thực hiện lại."));
        if (previous != null && previous.type().equals(template.type())) {
            JButton copy = new JButton("Sao chép nội dung phiên bản đang chọn");
            copy.addActionListener(e -> { title.setText(previous.title()); recipient.setText(previous.recipient()); objectives.setText(previous.objectives()); content.setText(previous.content()); results.setText(previous.expectedResults()); });
            form.add(copy);
        }
        form.add(new JLabel("Tiêu đề")); form.add(title);
        if (template.type().equals("DE_CUONG")) { form.add(new JLabel("Mục tiêu")); form.add(new JScrollPane(objectives)); }
        form.add(new JLabel("Nội dung")); form.add(new JScrollPane(content));
        if (template.type().equals("DE_CUONG")) { form.add(new JLabel("Kết quả dự kiến")); form.add(new JScrollPane(results)); }
        else { form.add(new JLabel("Nơi nhận (bắt buộc)")); form.add(recipient); }
        JScrollPane scroll = new JScrollPane(form); scroll.setPreferredSize(new Dimension(650, 560));
        if (JOptionPane.showConfirmDialog(this, scroll, "Tạo phiên bản " + template.type(), JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) return;
        Draft draft = new Draft(template.type(), title.getText(), objectives.getText(), content.getText(), results.getText(), recipient.getText());
        long id = dossierId(); work(() -> socket.create(session.token(), id, draft), ignored -> loadVersions());
    }
    private static JTextArea area(String text, int rows) {
        JTextArea area = new JTextArea(text, rows, 48); area.setLineWrap(true); area.setWrapStyleWord(true); return area;
    }
    private void act(String action) {
        Version v = selected(); if (v == null) return;
        String detail = "";
        if (action.equals("RECEIVE")) {
            detail = JOptionPane.showInputDialog(this, "Ngày nhận lại (yyyy-MM-dd)", LocalDate.now().toString());
            if (detail == null) return;
        } else if (JOptionPane.showConfirmDialog(this, "Xác nhận " + action + " cho " + v + "?", "Xác nhận thao tác", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) return;
        String finalDetail = detail;
        work(() -> socket.act(session.token(), v.dossierId(), v.type(), v.revision(), action, finalDetail), ignored -> loadVersions());
    }
    private <T> void work(Callable<T> task, Consumer<T> success) {
        if (busy) return;
        busy = true; updateActions(); status.setText("Đang xử lý qua Socket " + endpoint + "…");
        new SwingWorker<T, Void>() {
            @Override protected T doInBackground() throws Exception { return task.call(); }
            @Override protected void done() {
                busy = false; status.setText(" ");
                try { success.accept(get()); }
                catch (InterruptedException e) { Thread.currentThread().interrupt(); status.setText("Thao tác bị gián đoạn."); }
                catch (ExecutionException e) {
                    Throwable cause = e.getCause(); String message = cause.getMessage();
                    if (!(cause instanceof vn.quanlythuctap.api.BusinessException)) message = "Không kết nối hoặc đọc được server Socket tại " + endpoint + ". " + message;
                    if (message != null && (message.startsWith("Phiên đã hết hạn") || message.startsWith("Tài khoản không còn"))) reset();
                    JOptionPane.showMessageDialog(DocumentClientMain.this, message, "Lỗi xử lý", JOptionPane.ERROR_MESSAGE);
                } finally { updateActions(); }
            }
        }.execute();
    }
    public static void main(String[] args) {
        String host = args.length > 0 ? args[0] : "127.0.0.1";
        int port;
        try { port = args.length > 1 ? Integer.parseInt(args[1]) : 9090; if (port < 1 || port > 65535) throw new NumberFormatException(); }
        catch (NumberFormatException e) { System.err.println("Cổng Socket phải từ 1 đến 65535."); return; }
        int selectedPort = port;
        SwingUtilities.invokeLater(() -> {
            try { UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName()); } catch (Exception ignored) {}
            new DocumentClientMain(host, selectedPort).setVisible(true);
        });
    }
}
