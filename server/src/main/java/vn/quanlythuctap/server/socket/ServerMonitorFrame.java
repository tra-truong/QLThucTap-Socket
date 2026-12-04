package vn.quanlythuctap.server.socket;

import java.awt.*;
import java.util.List;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.table.DefaultTableModel;
import vn.quanlythuctap.server.socket.UnifiedSocketServer.ClientInfo;
import vn.quanlythuctap.server.socket.UnifiedSocketServer.PacketLog;

/**
 * Giao diện màn hình TCP Socket Server (Standalone).
 * Thể hiện rõ Địa chỉ IP, Cổng Socket phục vụ, danh sách Client kết nối và nhật ký gói tin (chuỗi & file).
 */
public final class ServerMonitorFrame extends JFrame {
    private final JTextField hostField = new JTextField("0.0.0.0", 12);
    private final JTextField portField = new JTextField("9090", 6);
    private final JComboBox<String> modeBox = new JComboBox<>(new String[]{"demo", "mysql"});
    private final JTextField thresholdField = new JTextField("5.0", 5);
    private final JButton startBtn = new JButton("Khởi động Server");
    private final JButton stopBtn = new JButton("Dừng Server");
    private final JButton clearBtn = new JButton("Xóa nhật ký");

    private final JLabel statusLabel = new JLabel("TRẠNG THÁI: CHƯA KHỞI ĐỘNG");
    private final JLabel ipLabel = new JLabel();
    private final JLabel statsLabel = new JLabel("Clients: 0 | Gói chuỗi: 0 | Gói file: 0");

    private final DefaultTableModel clientModel = new DefaultTableModel(
            new String[]{"ID", "Địa chỉ Client (IP:Port)", "Kết nối lúc", "Tài khoản", "Vai trò", "Số gói tin"}, 0) {
        @Override public boolean isCellEditable(int r, int c) { return false; }
    };
    private final DefaultTableModel packetModel = new DefaultTableModel(
            new String[]{"Thời gian", "ReqID", "Client", "Loại gói tin", "Lệnh", "Chi tiết / Tên file", "Kích thước (B)", "Kết quả", "Xử lý (ms)"}, 0) {
        @Override public boolean isCellEditable(int r, int c) { return false; }
    };

    private UnifiedSocketServer server;

    public ServerMonitorFrame(String initialHost, int initialPort, String initialMode, String initialThreshold, boolean autoStart) {
        super("TCP Socket Server · Hệ thống Quản lý Thực tập & Đánh giá (Standalone — Không Web/HTTP)");
        hostField.setText(initialHost);
        portField.setText(String.valueOf(initialPort));
        modeBox.setSelectedItem(initialMode);
        if (initialThreshold != null && !initialThreshold.isBlank()) thresholdField.setText(initialThreshold);

        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        addWindowListener(new java.awt.event.WindowAdapter() {
            @Override public void windowClosing(java.awt.event.WindowEvent e) {
                stopServer();
                dispose();
                System.exit(0);
            }
        });

        JPanel root = new JPanel(new BorderLayout(10, 10));
        root.setBorder(new EmptyBorder(12, 12, 12, 12));

        // Header card: IP + Socket config
        JPanel top = new JPanel(new BorderLayout(8, 8));
        JPanel titleBar = new JPanel(new BorderLayout());
        JLabel title = new JLabel("MÁY CHỦ TCP SOCKET STANDALONE (ĐẠI HỌC KIẾN TRÚC ĐÀ NẴNG)");
        title.setFont(title.getFont().deriveFont(Font.BOLD, 16f));
        title.setForeground(new Color(23, 51, 79));
        titleBar.add(title, BorderLayout.WEST);
        statusLabel.setFont(statusLabel.getFont().deriveFont(Font.BOLD, 13f));
        statusLabel.setForeground(new Color(180, 40, 40));
        titleBar.add(statusLabel, BorderLayout.EAST);

        ipLabel.setText("IPv4 máy chủ phát hiện: " + String.join("  |  ", UnifiedSocketServer.detectLocalIpv4Addresses())
                + "   (Giao thức: TCP Socket nhị phân + JSON + File — Tuyệt đối không dùng HTTP/Web/API)");
        ipLabel.setForeground(new Color(45, 80, 115));

        JPanel controls = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 4));
        controls.setBorder(BorderFactory.createTitledBorder("Cấu hình Socket phục vụ"));
        controls.add(new JLabel("Bind IP:")); controls.add(hostField);
        controls.add(new JLabel("Port TCP:")); controls.add(portField);
        controls.add(new JLabel("CSDL:")); controls.add(modeBox);
        controls.add(new JLabel("Ngưỡng đạt:")); controls.add(thresholdField);
        controls.add(startBtn);
        controls.add(stopBtn);
        controls.add(clearBtn);

        JPanel infoStrip = new JPanel(new BorderLayout());
        infoStrip.add(ipLabel, BorderLayout.WEST);
        statsLabel.setFont(statsLabel.getFont().deriveFont(Font.BOLD, 12f));
        infoStrip.add(statsLabel, BorderLayout.EAST);

        top.add(titleBar, BorderLayout.NORTH);
        top.add(controls, BorderLayout.CENTER);
        top.add(infoStrip, BorderLayout.SOUTH);

        // Tables split pane
        JTable clientTable = new JTable(clientModel);
        clientTable.setRowHeight(24);
        JPanel clientPane = new JPanel(new BorderLayout());
        clientPane.setBorder(BorderFactory.createTitledBorder("Danh sách Client đang kết nối qua TCP Socket"));
        clientPane.add(new JScrollPane(clientTable), BorderLayout.CENTER);

        JTable packetTable = new JTable(packetModel);
        packetTable.setRowHeight(24);
        packetTable.getColumnModel().getColumn(0).setPreferredWidth(70);
        packetTable.getColumnModel().getColumn(1).setPreferredWidth(145);
        packetTable.getColumnModel().getColumn(2).setPreferredWidth(130);
        packetTable.getColumnModel().getColumn(3).setPreferredWidth(165);
        packetTable.getColumnModel().getColumn(4).setPreferredWidth(360);
        packetTable.getColumnModel().getColumn(5).setPreferredWidth(90);
        packetTable.getColumnModel().getColumn(6).setPreferredWidth(85);
        packetTable.getColumnModel().getColumn(7).setPreferredWidth(75);
        JPanel packetPane = new JPanel(new BorderLayout());
        packetPane.setBorder(BorderFactory.createTitledBorder("Nhật ký gói tin TCP (Chuỗi JSON & Tệp nhị phân)"));
        packetPane.add(new JScrollPane(packetTable), BorderLayout.CENTER);

        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, clientPane, packetPane);
        split.setDividerLocation(185);
        split.setResizeWeight(0.28);

        root.add(top, BorderLayout.NORTH);
        root.add(split, BorderLayout.CENTER);
        setContentPane(root);
        setSize(1180, 720);
        setLocationRelativeTo(null);

        stopBtn.setEnabled(false);
        startBtn.addActionListener(e -> startServer());
        stopBtn.addActionListener(e -> stopServer());
        clearBtn.addActionListener(e -> packetModel.setRowCount(0));

        if (autoStart) SwingUtilities.invokeLater(this::startServer);
    }

    private void startServer() {
        if (server != null) return;
        String host = hostField.getText().trim();
        int port;
        try {
            port = Integer.parseInt(portField.getText().trim());
            if (port < 1 || port > 65535) throw new NumberFormatException();
        } catch (NumberFormatException ex) {
            JOptionPane.showMessageDialog(this, "Cổng TCP phải là số nguyên từ 1 đến 65535.", "Lỗi cấu hình", JOptionPane.ERROR_MESSAGE);
            return;
        }
        String mode = (String) modeBox.getSelectedItem();
        String threshold = thresholdField.getText().trim();
        if (!threshold.isEmpty()) System.setProperty("INTERNSHIP_PASS_THRESHOLD", threshold);

        try {
            String url = System.getenv().getOrDefault("DB_URL", "jdbc:mysql://127.0.0.1:3306/quan_ly_thuc_tap");
            String user = System.getenv().getOrDefault("DB_USER", "thuctap_app");
            String pass = System.getenv().getOrDefault("DB_PASSWORD", "");
            ServerContext ctx = new ServerContext(mode, url, user, pass);
            server = new UnifiedSocketServer(host, port, ctx, new UnifiedSocketServer.ServerListener() {
                @Override public void onClientsChanged(List<ClientInfo> activeClients) {
                    SwingUtilities.invokeLater(() -> refreshClients(activeClients));
                }
                @Override public void onPacket(PacketLog log) {
                    SwingUtilities.invokeLater(() -> appendPacket(log));
                }
                @Override public void onServerLog(String line) {
                    System.out.println("[SERVER] " + line);
                }
            });
            statusLabel.setText("ĐANG PHỤC VỤ TCP SOCKET: " + host + ":" + server.port() + " (" + mode + ")");
            statusLabel.setForeground(new Color(18, 128, 56));
            startBtn.setEnabled(false);
            stopBtn.setEnabled(true);
            hostField.setEnabled(false);
            portField.setEnabled(false);
            modeBox.setEnabled(false);
            thresholdField.setEnabled(false);
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "Không thể khởi động Server: " + ex.getMessage(), "Lỗi khởi động", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void stopServer() {
        if (server != null) {
            server.close();
            server = null;
        }
        statusLabel.setText("TRẠNG THÁI: ĐÃ DỪNG");
        statusLabel.setForeground(new Color(180, 40, 40));
        startBtn.setEnabled(true);
        stopBtn.setEnabled(false);
        hostField.setEnabled(true);
        portField.setEnabled(true);
        modeBox.setEnabled(true);
        thresholdField.setEnabled(true);
    }

    private void refreshClients(List<ClientInfo> clients) {
        clientModel.setRowCount(0);
        for (ClientInfo c : clients) {
            clientModel.addRow(new Object[]{"#" + c.clientId(), c.remoteEndpoint(), c.connectedAt(), c.userName(), c.role(), c.packetCount()});
        }
        updateStats();
    }

    private void appendPacket(PacketLog log) {
        if (packetModel.getRowCount() > 1500) packetModel.removeRow(0);
        packetModel.addRow(new Object[]{
                log.time(), log.requestId(), "#" + log.clientId() + " " + log.remoteEndpoint(), log.packetType(),
                log.command(), log.detail(), log.sizeBytes(), log.status(), log.elapsedMs()
        });
        updateStats();
    }

    private void updateStats() {
        int active = clientModel.getRowCount();
        long text = server == null ? 0 : server.textPacketCount();
        long file = server == null ? 0 : server.filePacketCount();
        statsLabel.setText("Clients đang kết nối: " + active + "  |  Gói tin chuỗi: " + text + "  |  Gói tin file: " + file);
    }
}
