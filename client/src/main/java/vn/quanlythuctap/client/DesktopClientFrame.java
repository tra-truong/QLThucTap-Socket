package vn.quanlythuctap.client;

import com.fasterxml.jackson.databind.JsonNode;
import java.awt.*;
import java.util.*;
import java.util.List;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import vn.quanlythuctap.api.AppSocketClient;
import vn.quanlythuctap.api.InternshipRemote.Session;

/**
 * Ứng dụng Desktop Client độc lập (Standalone Swing) giao tiếp 100% qua TCP Socket.
 * Không dùng HTTP, HTTPS, trình duyệt Web hay REST API.
 */
public final class DesktopClientFrame extends JFrame {
    private final CardLayout rootCards = new CardLayout();
    private final JPanel root = new JPanel(rootCards);

    // Login screen fields
    private final JTextField hostField = new JTextField("127.0.0.1", 16);
    private final JTextField portField = new JTextField("9090", 6);
    private final JTextField userField = new JTextField(18);
    private final JPasswordField passField = new JPasswordField(18);
    private final JButton loginBtn = new JButton("Kết nối TCP & Đăng nhập");
    private final JButton lookupBtn = new JButton("Tra cứu nhanh MSSV");
    private final JLabel loginStatus = new JLabel("Sẵn sàng kết nối TCP Socket Server.");

    // Main app workspace
    private final JLabel connectionBadge = new JLabel();
    private final JLabel userBadge = new JLabel();
    private final JLabel statusBar = new JLabel("Sẵn sàng.");
    private final JPanel menuList = new JPanel();
    private final JPanel contentHost = new JPanel(new BorderLayout());
    private final JButton logoutBtn = new JButton("Ngắt kết nối & Đăng xuất");

    private AppSocketClient client;
    private Session session;

    public DesktopClientFrame(String defaultHost, int defaultPort) {
        super("Client Desktop (TCP Socket) · Hệ thống Quản lý Thực tập & Đánh giá — ĐH Kiến trúc Đà Nẵng");
        hostField.setText(defaultHost);
        portField.setText(String.valueOf(defaultPort));
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        addWindowListener(new java.awt.event.WindowAdapter() {
            @Override public void windowClosing(java.awt.event.WindowEvent e) {
                disconnect();
                dispose();
                System.exit(0);
            }
        });

        root.add(buildLoginScreen(), "login");
        root.add(buildWorkspaceScreen(), "app");
        setContentPane(root);
        setSize(1240, 760);
        setLocationRelativeTo(null);

        loginBtn.addActionListener(e -> performLogin());
        passField.addActionListener(e -> performLogin());
        lookupBtn.addActionListener(e -> performPublicLookup());
        logoutBtn.addActionListener(e -> performLogout());
    }

    private JPanel buildLoginScreen() {
        JPanel outer = new JPanel(new GridBagLayout());
        outer.setBackground(new Color(240, 245, 250));
        JPanel card = new JPanel(new BorderLayout(12, 12));
        card.setBackground(Color.WHITE);
        card.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(new Color(200, 212, 224)),
                new EmptyBorder(24, 28, 24, 28)));

        JLabel heading = new JLabel("TRƯỜNG ĐẠI HỌC KIẾN TRÚC ĐÀ NẴNG");
        heading.setFont(heading.getFont().deriveFont(Font.BOLD, 16f));
        heading.setForeground(new Color(23, 51, 79));
        JLabel sub = new JLabel("Ứng dụng Client–Server TCP Socket độc lập (Standalone — Không dùng Web/HTTP)");
        sub.setForeground(new Color(80, 100, 120));
        JPanel hdr = new JPanel(new GridLayout(0, 1, 2, 2));
        hdr.setOpaque(false);
        hdr.add(heading); hdr.add(sub);

        JPanel form = new JPanel(new GridBagLayout());
        form.setOpaque(false);
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(6, 4, 6, 4); g.anchor = GridBagConstraints.WEST; g.fill = GridBagConstraints.HORIZONTAL;
        int r = 0;
        g.gridx = 0; g.gridy = r; form.add(new JLabel("IP Server TCP:"), g);
        g.gridx = 1; form.add(hostField, g); r++;
        g.gridx = 0; g.gridy = r; form.add(new JLabel("Cổng Socket TCP:"), g);
        g.gridx = 1; form.add(portField, g); r++;
        g.gridx = 0; g.gridy = r; form.add(new JLabel("Tên đăng nhập:"), g);
        g.gridx = 1; form.add(userField, g); r++;
        g.gridx = 0; g.gridy = r; form.add(new JLabel("Mật khẩu:"), g);
        g.gridx = 1; form.add(passField, g); r++;

        JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 4));
        actions.setOpaque(false);
        actions.add(loginBtn); actions.add(lookupBtn);
        g.gridx = 1; g.gridy = r; form.add(actions, g); r++;

        JLabel hint = new JLabel("<html><small>Tài khoản mẫu (mật khẩu <b>Demo@12345</b>): demo_pdt, demo_ctsv, demo_giaovu, demo_phokhoa, demo_truongkhoa,<br>"
                + "demo_hanhchinh, demo_donvi, demo_quanlytt, demo_huongdan, demo_gv, demo_bgh, demo_admin, demo01, demo02</small></html>");
        hint.setForeground(new Color(90, 105, 120));

        JPanel bottom = new JPanel(new BorderLayout(4, 6));
        bottom.setOpaque(false);
        bottom.add(hint, BorderLayout.NORTH);
        bottom.add(loginStatus, BorderLayout.SOUTH);

        card.add(hdr, BorderLayout.NORTH);
        card.add(form, BorderLayout.CENTER);
        card.add(bottom, BorderLayout.SOUTH);
        outer.add(card);
        return outer;
    }

    private JPanel buildWorkspaceScreen() {
        JPanel app = new JPanel(new BorderLayout(8, 8));
        app.setBorder(new EmptyBorder(8, 8, 8, 8));

        JPanel top = new JPanel(new BorderLayout(8, 8));
        top.setBackground(new Color(23, 51, 79));
        top.setBorder(new EmptyBorder(10, 14, 10, 14));
        connectionBadge.setForeground(new Color(180, 235, 195));
        connectionBadge.setFont(connectionBadge.getFont().deriveFont(Font.BOLD, 12f));
        userBadge.setForeground(Color.WHITE);
        userBadge.setFont(userBadge.getFont().deriveFont(Font.BOLD, 13f));
        JPanel rightTop = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
        rightTop.setOpaque(false);
        rightTop.add(userBadge); rightTop.add(logoutBtn);
        top.add(connectionBadge, BorderLayout.WEST);
        top.add(rightTop, BorderLayout.EAST);

        menuList.setLayout(new BoxLayout(menuList, BoxLayout.Y_AXIS));
        menuList.setBorder(new EmptyBorder(6, 6, 6, 6));
        JScrollPane navScroll = new JScrollPane(menuList);
        navScroll.setPreferredSize(new Dimension(245, 0));
        navScroll.setBorder(BorderFactory.createTitledBorder("Chức năng theo vai trò"));

        app.add(top, BorderLayout.NORTH);
        app.add(navScroll, BorderLayout.WEST);
        app.add(contentHost, BorderLayout.CENTER);
        app.add(statusBar, BorderLayout.SOUTH);
        return app;
    }

    private void performPublicLookup() {
        String mssv = JOptionPane.showInputDialog(this, "Nhập Mã số sinh viên (vd: SV20250001):", "SV20250001");
        if (mssv == null || mssv.isBlank()) return;
        String host = hostField.getText().trim();
        int port = parsePort();
        if (port < 0) return;
        UiHelpers.runAsync(this, loginStatus, () -> {
            try (AppSocketClient temp = new AppSocketClient(host, port)) {
                return temp.call("PUBLIC_LOOKUP_DOSSIER", Map.of("mssv", mssv.trim()));
            }
        }, res -> {
            if (!res.path("found").asBoolean()) {
                JOptionPane.showMessageDialog(this, "Không tìm thấy hồ sơ thực tập cho MSSV " + mssv);
            } else {
                JOptionPane.showMessageDialog(this,
                        "Đợt: " + res.path("roundName").asText()
                                + "\nTrạng thái: " + res.path("status").asText()
                                + "\nNgày nộp: " + UiHelpers.fmtTime(res.path("submittedAt").asText()),
                        "Kết quả tra cứu qua TCP Socket", JOptionPane.INFORMATION_MESSAGE);
            }
        });
    }

    private void performLogin() {
        String host = hostField.getText().trim();
        int port = parsePort();
        if (port < 0) return;
        String user = userField.getText().trim();
        String pass = new String(passField.getPassword());
        passField.setText("");
        if (user.isEmpty() || pass.isEmpty()) {
            JOptionPane.showMessageDialog(this, "Nhập tên đăng nhập và mật khẩu.");
            return;
        }
        loginBtn.setEnabled(false);
        UiHelpers.runAsync(this, loginStatus, () -> {
            disconnect();
            AppSocketClient c = new AppSocketClient(host, port);
            c.connect();
            JsonNode auth = c.call("AUTH_LOGIN", Map.of("username", user, "password", pass));
            c.setToken(auth.path("token").asText());
            return Map.of("client", c, "auth", auth);
        }, data -> {
            loginBtn.setEnabled(true);
            this.client = (AppSocketClient) data.get("client");
            JsonNode auth = (JsonNode) data.get("auth");
            String role = auth.path("role").asText();
            this.session = new Session(auth.path("token").asText(), auth.path("accountId").asLong(),
                    auth.path("name").asText(), role, "SINH_VIEN".equals(role), "TRUONG_KHOA".equals(role));
            connectionBadge.setText("TCP SOCKET ĐANG KẾT NỐI: " + client.serverEndpoint() + " (Local Port: " + client.localPort() + ")");
            userBadge.setText(session.name() + " · " + session.role());
            buildMenu(auth.path("menu"));
            rootCards.show(root, "app");
        });
        // Re-enable login button if error occurred via EDT listener
        SwingUtilities.invokeLater(() -> loginBtn.setEnabled(true));
    }

    private void buildMenu(JsonNode menuArray) {
        menuList.removeAll();
        List<String[]> items = new ArrayList<>();
        for (JsonNode m : menuArray) items.add(new String[]{m.path("id").asText(), m.path("label").asText()});
        for (String[] item : items) {
            JButton btn = new JButton(item[1]);
            btn.setAlignmentX(Component.LEFT_ALIGNMENT);
            btn.setMaximumSize(new Dimension(Integer.MAX_VALUE, 34));
            btn.setHorizontalAlignment(SwingConstants.LEFT);
            btn.addActionListener(e -> openSection(item[0], item[1]));
            menuList.add(btn);
            menuList.add(Box.createVerticalStrut(4));
        }
        menuList.revalidate();
        menuList.repaint();
        if (!items.isEmpty()) openSection(items.get(0)[0], items.get(0)[1]);
    }

    private void openSection(String id, String title) {
        contentHost.removeAll();
        JPanel panel = switch (id) {
            case "results" -> WorkflowPanels.studentResultsPanel(client, statusBar);
            case "registration" -> WorkflowPanels.registrationPanel(client, statusBar);
            case "my-dossiers" -> WorkflowPanels.myDossiersPanel(client, statusBar);
            case "preliminary" -> WorkflowPanels.preliminaryPanel(client, session.role(), statusBar);
            case "rounds", "school-plans", "eligibility" -> WorkflowPanels.roundsPanel(client, session.role(), statusBar);
            case "documents" -> ModulePanels.documentsPanel(client, session.role(), statusBar);
            case "tracking" -> ModulePanels.trackingPanel(client, session.role(), statusBar);
            case "executive" -> ModulePanels.executivePanel(client, statusBar);
            case "grade-review" -> ModulePanels.gradeApprovalPanel(client, session.role(), statusBar);
            case "grade-stats" -> ModulePanels.gradeStatsPanel(client, statusBar);
            case "academic-units", "internship-units", "accounts", "students", "course-classes", "course-grades" ->
                    ModulePanels.academicToolsPanel(this, client, session, statusBar);
            default -> WorkflowPanels.workflowProcessPanel(client, session.role(), statusBar);
        };
        JPanel wrapped = new JPanel(new BorderLayout(4, 4));
        JLabel lbl = new JLabel("  " + title);
        lbl.setFont(lbl.getFont().deriveFont(Font.BOLD, 15f));
        lbl.setForeground(new Color(23, 51, 79));
        wrapped.add(lbl, BorderLayout.NORTH);
        wrapped.add(panel, BorderLayout.CENTER);
        contentHost.add(wrapped, BorderLayout.CENTER);
        contentHost.revalidate();
        contentHost.repaint();
    }

    private void performLogout() {
        if (client != null) {
            try { client.call("AUTH_LOGOUT"); } catch (Exception ignored) {}
            disconnect();
        }
        session = null;
        loginStatus.setText("Đã ngắt kết nối TCP Socket.");
        rootCards.show(root, "login");
    }

    private void disconnect() {
        if (client != null) {
            client.close();
            client = null;
        }
    }

    private int parsePort() {
        try {
            int p = Integer.parseInt(portField.getText().trim());
            if (p < 1 || p > 65535) throw new NumberFormatException();
            return p;
        } catch (NumberFormatException ex) {
            JOptionPane.showMessageDialog(this, "Cổng Socket TCP phải từ 1 đến 65535.");
            return -1;
        }
    }
}
