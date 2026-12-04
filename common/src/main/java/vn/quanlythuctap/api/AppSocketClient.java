package vn.quanlythuctap.api;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.Map;
import java.util.UUID;

/**
 * TCP Socket Client thuần kết nối trực tiếp tới Server trung tâm qua java.net.Socket.
 * Gắn requestId duy nhất cho từng yêu cầu và đối chiếu requestId trên phản hồi.
 */
public final class AppSocketClient implements AutoCloseable {
    public record DownloadedFile(String fileName, String contentType, byte[] bytes) {}

    private final String host;
    private final int port;
    private final int connectTimeoutMs;
    private final int readTimeoutMs;

    private Socket socket;
    private DataInputStream in;
    private DataOutputStream out;
    private volatile String token = "";

    public AppSocketClient(String host, int port) {
        this(host, port, 5000, 30000);
    }

    public AppSocketClient(String host, int port, int connectTimeoutMs, int readTimeoutMs) {
        this.host = host == null || host.isBlank() ? "127.0.0.1" : host.trim();
        this.port = port;
        this.connectTimeoutMs = connectTimeoutMs;
        this.readTimeoutMs = readTimeoutMs;
    }

    public String host() { return host; }
    public int port() { return port; }
    public String serverEndpoint() { return host + ":" + port; }
    public String token() { return token; }
    public void setToken(String token) { this.token = token == null ? "" : token; }

    public synchronized boolean isConnected() {
        return socket != null && socket.isConnected() && !socket.isClosed();
    }

    public synchronized int localPort() {
        return isConnected() ? socket.getLocalPort() : -1;
    }

    public synchronized void connect() throws IOException {
        if (isConnected()) return;
        Socket s = new Socket();
        try {
            s.connect(new InetSocketAddress(host, port), connectTimeoutMs);
            s.setSoTimeout(readTimeoutMs);
            s.setTcpNoDelay(true);
            this.socket = s;
            this.in = new DataInputStream(new BufferedInputStream(s.getInputStream()));
            this.out = new DataOutputStream(new BufferedOutputStream(s.getOutputStream()));
        } catch (IOException e) {
            try { s.close(); } catch (IOException ignored) {}
            throw new IOException("Không kết nối được tới TCP Socket Server tại " + host + ":" + port
                    + ". Hãy kiểm tra IP, cổng Socket và đảm bảo Server đã khởi động.", e);
        }
    }

    public synchronized JsonNode call(String command, Object payload) throws IOException {
        String json = payload == null ? "{}" : SocketProtocol.JSON.writeValueAsString(payload);
        SocketProtocol.ResponsePacket res = sendWithRetry(SocketProtocol.REQ_TEXT, command, json, "", null);
        if (!res.ok()) {
            throw new SocketClientException(res.code(), res.message());
        }
        String raw = res.dataJson();
        if (raw == null || raw.isBlank() || "null".equals(raw)) return SocketProtocol.JSON.nullNode();
        return SocketProtocol.JSON.readTree(raw);
    }

    public synchronized JsonNode call(String command) throws IOException {
        return call(command, Map.of());
    }

    public synchronized JsonNode uploadFile(String command, Map<String, Object> metadata,
                                            String fileName, byte[] fileBytes) throws IOException {
        String json = metadata == null ? "{}" : SocketProtocol.JSON.writeValueAsString(metadata);
        SocketProtocol.ResponsePacket res = sendWithRetry(
                SocketProtocol.REQ_FILE_UPLOAD, command, json, fileName, fileBytes);
        if (!res.ok()) {
            throw new SocketClientException(res.code(), res.message());
        }
        String raw = res.dataJson();
        if (raw == null || raw.isBlank() || "null".equals(raw)) return SocketProtocol.JSON.nullNode();
        return SocketProtocol.JSON.readTree(raw);
    }

    public synchronized DownloadedFile downloadFile(String command, Object metadata) throws IOException {
        String json = metadata == null ? "{}" : SocketProtocol.JSON.writeValueAsString(metadata);
        SocketProtocol.ResponsePacket res = sendWithRetry(
                SocketProtocol.REQ_FILE_DOWNLOAD, command, json, "", null);
        if (!res.ok()) {
            throw new SocketClientException(res.code(), res.message());
        }
        return new DownloadedFile(res.fileName(), res.contentType(), res.fileBytes());
    }

    private SocketProtocol.ResponsePacket sendWithRetry(byte type, String command, String json,
                                                        String fileName, byte[] fileBytes) throws IOException {
        boolean wasConnected = isConnected();
        connect();
        String requestId = UUID.randomUUID().toString().substring(0, 8);
        try {
            SocketProtocol.writeRequest(out, type, requestId, command, token, json, fileName, fileBytes);
            return verifyRequestId(requestId, SocketProtocol.readResponse(in));
        } catch (IOException e) {
            closeQuietly();
            if (!wasConnected) throw e;
            connect();
            SocketProtocol.writeRequest(out, type, requestId, command, token, json, fileName, fileBytes);
            return verifyRequestId(requestId, SocketProtocol.readResponse(in));
        }
    }

    private static SocketProtocol.ResponsePacket verifyRequestId(String expected, SocketProtocol.ResponsePacket res)
            throws IOException {
        if (!expected.equals(res.requestId())) {
            throw new IOException("Phản hồi TCP lệch requestId (mong đợi " + expected + ", nhận " + res.requestId() + ").");
        }
        return res;
    }

    @Override
    public synchronized void close() {
        if (isConnected()) {
            try {
                SocketProtocol.writeRequest(out, SocketProtocol.REQ_BYE, "", "BYE", token, "", "", null);
            } catch (IOException ignored) {}
        }
        closeQuietly();
    }

    private void closeQuietly() {
        if (socket != null) {
            try { socket.close(); } catch (IOException ignored) {}
        }
        socket = null;
        in = null;
        out = null;
    }
}
