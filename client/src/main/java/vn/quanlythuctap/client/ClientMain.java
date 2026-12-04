package vn.quanlythuctap.client;

import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;

/** Điểm khởi chạy ứng dụng Client Desktop độc lập kết nối qua TCP Socket (không dùng Web/HTTP/RMI). */
public final class ClientMain {
    public static void main(String[] args) {
        String host = args.length > 0 ? args[0] : System.getProperty("socket.host", "127.0.0.1");
        int port;
        try {
            port = args.length > 1 ? Integer.parseInt(args[1]) : Integer.parseInt(System.getProperty("socket.port", "9090"));
        } catch (NumberFormatException e) {
            JOptionPane.showMessageDialog(null, "Cổng TCP Socket phải là số nguyên hợp lệ.",
                    "Không thể khởi động Client", JOptionPane.ERROR_MESSAGE);
            return;
        }
        SwingUtilities.invokeLater(() -> {
            try { UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName()); } catch (Exception ignored) {}
            new DesktopClientFrame(host, port).setVisible(true);
        });
    }
}
