package vn.quanlythuctap.server;

import java.awt.GraphicsEnvironment;
import java.util.concurrent.CountDownLatch;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import vn.quanlythuctap.server.socket.ServerContext;
import vn.quanlythuctap.server.socket.ServerMonitorFrame;
import vn.quanlythuctap.server.socket.UnifiedSocketServer;

/**
 * Điểm khởi chạy TCP Socket Server độc lập (Standalone) cho toàn bộ hệ thống.
 * Hỗ trợ chế độ giao diện giám sát Swing (mặc định) hoặc console (--headless).
 */
public final class SocketServerMain {
    public static void main(String[] args) throws Exception {
        String host = env("SOCKET_HOST", "0.0.0.0");
        int port = Integer.parseInt(env("SOCKET_PORT", "9090"));
        String mode = env("INTERNSHIP_MODE", "demo");
        String threshold = env("INTERNSHIP_PASS_THRESHOLD", "5.0");
        boolean headless = GraphicsEnvironment.isHeadless();

        for (String arg : args) {
            if ("--headless".equalsIgnoreCase(arg)) headless = true;
            else if (arg.startsWith("--host=")) host = arg.substring(7);
            else if (arg.startsWith("--port=")) port = Integer.parseInt(arg.substring(7));
            else if (arg.startsWith("--mode=")) mode = arg.substring(7);
            else if (arg.startsWith("--threshold=")) threshold = arg.substring(12);
        }

        if (!threshold.isBlank()) System.setProperty("INTERNSHIP_PASS_THRESHOLD", threshold);

        if (headless) {
            String url = env("DB_URL", "jdbc:mysql://127.0.0.1:3306/quan_ly_thuc_tap");
            String user = env("DB_USER", "thuctap_app");
            String pass = env("DB_PASSWORD", "");
            ServerContext ctx = new ServerContext(mode, url, user, pass);
            try (UnifiedSocketServer server = new UnifiedSocketServer(host, port, ctx, new UnifiedSocketServer.ServerListener() {
                @Override public void onServerLog(String line) { System.out.println("[SERVER] " + line); }
                @Override public void onPacket(UnifiedSocketServer.PacketLog log) {
                    System.out.printf("[%s] [%s] #%d %s | %s | %s | %s | %d B | %s (%d ms)%n",
                            log.time(), log.requestId(), log.clientId(), log.remoteEndpoint(), log.packetType(),
                            log.command(), log.detail(), log.sizeBytes(), log.status(), log.elapsedMs());
                }
            })) {
                CountDownLatch stop = new CountDownLatch(1);
                Runtime.getRuntime().addShutdownHook(new Thread(stop::countDown));
                stop.await();
            }
            return;
        }

        final String fHost = host;
        final int fPort = port;
        final String fMode = mode;
        final String fThreshold = threshold;
        SwingUtilities.invokeLater(() -> {
            try { UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName()); } catch (Exception ignored) {}
            new ServerMonitorFrame(fHost, fPort, fMode, fThreshold, true).setVisible(true);
        });
    }

    private static String env(String name, String fallback) {
        String v = System.getenv(name);
        return v == null || v.isBlank() ? fallback : v.trim();
    }
}
