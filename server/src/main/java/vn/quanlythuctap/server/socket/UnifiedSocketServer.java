package vn.quanlythuctap.server.socket;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;
import vn.quanlythuctap.api.AppTypes.Session;
import vn.quanlythuctap.api.BusinessException;
import vn.quanlythuctap.api.ConflictException;
import vn.quanlythuctap.api.SocketClientException;
import vn.quanlythuctap.api.SocketProtocol;
import vn.quanlythuctap.api.SocketProtocol.RequestPacket;
import vn.quanlythuctap.server.socket.SocketDispatcher.DispatchResult;

/**
 * TCP Socket Server trung tâm duy nhất (Standalone).
 * Tiếp nhận kết nối đồng thời từ nhiều Client qua java.net.ServerSocket / Socket,
 * xử lý gói tin chuỗi (JSON) và gói tin tệp nhị phân kèm requestId rồi trả kết quả về Client.
 */
public final class UnifiedSocketServer implements AutoCloseable {
    public record ClientInfo(long clientId, String remoteEndpoint, String connectedAt,
                             String userName, String role, long packetCount) {}

    public record PacketLog(String time, String requestId, long clientId, String remoteEndpoint, String packetType,
                            String command, String detail, long sizeBytes, String status, long elapsedMs) {}

    public interface ServerListener {
        default void onClientsChanged(List<ClientInfo> activeClients) {}
        default void onPacket(PacketLog log) {}
        default void onServerLog(String line) {}
    }

    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm:ss");

    private final String bindHost;
    private final ServerSocket serverSocket;
    private final ServerContext context;
    private final SocketDispatcher dispatcher;
    private final ServerListener listener;
    private final ExecutorService workers;
    private final Thread acceptor;
    private final ConcurrentHashMap<Long, Socket> activeSockets = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, ClientInfo> clientRegistry = new ConcurrentHashMap<>();
    private final AtomicLong clientIdGen = new AtomicLong(1);
    private final AtomicLong textPacketCount = new AtomicLong(0);
    private final AtomicLong filePacketCount = new AtomicLong(0);
    private volatile boolean closed;

    public UnifiedSocketServer(String bindHost, int port, ServerContext context, ServerListener listener) throws IOException {
        this.bindHost = (bindHost == null || bindHost.isBlank()) ? "0.0.0.0" : bindHost.trim();
        this.context = context;
        this.dispatcher = new SocketDispatcher(context);
        this.listener = listener == null ? new ServerListener() {} : listener;
        this.serverSocket = new ServerSocket();
        this.serverSocket.setReuseAddress(true);
        this.serverSocket.bind(new InetSocketAddress(this.bindHost, port), 64);
        this.workers = Executors.newCachedThreadPool(r -> {
            Thread t = new Thread(r, "qltt-tcp-worker");
            t.setDaemon(true);
            return t;
        });
        this.acceptor = new Thread(this::acceptLoop, "qltt-tcp-acceptor");
        this.acceptor.setDaemon(true);
        this.acceptor.start();
        this.listener.onServerLog("TCP Socket Server trung tâm đang lắng nghe tại " + this.bindHost + ":" + port()
                + " | IP máy chủ: " + String.join(", ", detectLocalIpv4Addresses())
                + " | Chế độ: " + context.mode);
    }

    public int port() { return serverSocket.getLocalPort(); }
    public String bindHost() { return bindHost; }
    public ServerContext context() { return context; }
    public long textPacketCount() { return textPacketCount.get(); }
    public long filePacketCount() { return filePacketCount.get(); }
    public List<ClientInfo> activeClients() {
        return clientRegistry.values().stream()
                .sorted(java.util.Comparator.comparingLong(ClientInfo::clientId))
                .toList();
    }

    public static List<String> detectLocalIpv4Addresses() {
        List<String> ips = new ArrayList<>();
        try {
            Enumeration<NetworkInterface> ifaces = NetworkInterface.getNetworkInterfaces();
            while (ifaces != null && ifaces.hasMoreElements()) {
                NetworkInterface iface = ifaces.nextElement();
                if (!iface.isUp() || iface.isVirtual()) continue;
                Enumeration<InetAddress> addrs = iface.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    InetAddress addr = addrs.nextElement();
                    if (addr instanceof Inet4Address ipv4 && !ipv4.isLoopbackAddress()) {
                        ips.add(ipv4.getHostAddress());
                    }
                }
            }
        } catch (Exception ignored) {}
        if (!ips.contains("127.0.0.1")) ips.add("127.0.0.1");
        return ips;
    }

    private void acceptLoop() {
        while (!closed) {
            try {
                Socket socket = serverSocket.accept();
                socket.setTcpNoDelay(true);
                socket.setSoTimeout(300_000);
                long id = clientIdGen.getAndIncrement();
                String endpoint = socket.getInetAddress().getHostAddress() + ":" + socket.getPort();
                activeSockets.put(id, socket);
                clientRegistry.put(id, new ClientInfo(id, endpoint, now(), "Chưa đăng nhập", "—", 0));
                notifyClients();
                listener.onPacket(new PacketLog(now(), "—", id, endpoint, "KET_NOI", "CONNECT",
                        "Client mở kết nối TCP Socket", 0, "CONNECTED", 0));
                workers.execute(() -> handleClient(id, endpoint, socket));
            } catch (IOException e) {
                if (!closed) {
                    listener.onServerLog("Lỗi tiếp nhận kết nối TCP: " + e.getMessage());
                }
            }
        }
    }

    private void handleClient(long clientId, String endpoint, Socket socket) {
        try (socket) {
            DataInputStream in = new DataInputStream(new BufferedInputStream(socket.getInputStream()));
            DataOutputStream out = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream()));
            while (!closed && !socket.isClosed()) {
                RequestPacket req;
                try {
                    req = SocketProtocol.readRequest(in);
                } catch (SocketTimeoutException timeout) {
                    continue;
                }
                if (req == null) break;
                if (req.type() == SocketProtocol.REQ_BYE) {
                    listener.onPacket(new PacketLog(now(), "—", clientId, endpoint, "DONG_KET_NOI", "BYE",
                            "Client chủ động đóng phiên TCP", req.totalBytes(), "CLOSED", 0));
                    break;
                }
                String reqId = req.requestId() == null ? "" : req.requestId();
                long startNs = System.nanoTime();
                boolean isFileReq = req.type() == SocketProtocol.REQ_FILE_UPLOAD
                        || req.type() == SocketProtocol.REQ_FILE_DOWNLOAD;
                if (isFileReq) filePacketCount.incrementAndGet();
                else textPacketCount.incrementAndGet();

                String detail = req.type() == SocketProtocol.REQ_FILE_UPLOAD
                        ? "File: " + req.fileName() + " (" + (req.fileBytes() == null ? 0 : req.fileBytes().length) + " B)"
                        : summarizeJson(req.payloadJson());

                try {
                    DispatchResult res = dispatcher.dispatch(req);
                    long elapsedMs = (System.nanoTime() - startNs) / 1_000_000L;
                    updateClientSession(clientId, res.authenticatedSession(), "AUTH_LOGOUT".equals(req.command()));
                    if (res.isFile()) {
                        var f = res.file();
                        SocketProtocol.writeFileResponse(out, reqId, true, 0, "OK", f.fileName(), f.contentType(), f.bytes());
                        listener.onPacket(new PacketLog(now(), reqId, clientId, endpoint, req.typeName(), req.command(),
                                "Trả file: " + f.fileName() + " (" + f.bytes().length + " B)",
                                req.totalBytes() + f.bytes().length, "OK", elapsedMs));
                    } else {
                        String dataJson = SocketProtocol.JSON.writeValueAsString(res.data());
                        SocketProtocol.writeTextResponse(out, reqId, true, 0, "OK", dataJson);
                        listener.onPacket(new PacketLog(now(), reqId, clientId, endpoint, req.typeName(), req.command(),
                                detail, req.totalBytes() + dataJson.length(), "OK", elapsedMs));
                    }
                } catch (Exception ex) {
                    long elapsedMs = (System.nanoTime() - startNs) / 1_000_000L;
                    int code = mapErrorCode(ex);
                    String msg = mapErrorMessage(ex);
                    if (req.type() == SocketProtocol.REQ_FILE_DOWNLOAD) {
                        SocketProtocol.writeFileResponse(out, reqId, false, code, msg, "", "", new byte[0]);
                    } else {
                        SocketProtocol.writeTextResponse(out, reqId, false, code, msg, "null");
                    }
                    incrementPacketCount(clientId);
                    listener.onPacket(new PacketLog(now(), reqId, clientId, endpoint, req.typeName(), req.command(),
                            detail + " -> " + msg, req.totalBytes(), "ERR " + code, elapsedMs));
                }
            }
        } catch (IOException ignored) {
            // Client disconnected abruptly
        } finally {
            activeSockets.remove(clientId);
            clientRegistry.remove(clientId);
            notifyClients();
            listener.onPacket(new PacketLog(now(), "—", clientId, endpoint, "NGAT_KET_NOI", "DISCONNECT",
                    "Đóng kết nối TCP Socket", 0, "DISCONNECTED", 0));
        }
    }

    private void updateClientSession(long clientId, Session session, boolean logout) {
        clientRegistry.computeIfPresent(clientId, (k, old) -> {
            if (logout) return new ClientInfo(old.clientId(), old.remoteEndpoint(), old.connectedAt(), "Chưa đăng nhập", "—", old.packetCount() + 1);
            if (session != null) return new ClientInfo(old.clientId(), old.remoteEndpoint(), old.connectedAt(), session.name(), session.role(), old.packetCount() + 1);
            return new ClientInfo(old.clientId(), old.remoteEndpoint(), old.connectedAt(), old.userName(), old.role(), old.packetCount() + 1);
        });
        notifyClients();
    }

    private void incrementPacketCount(long clientId) {
        clientRegistry.computeIfPresent(clientId, (k, old) ->
                new ClientInfo(old.clientId(), old.remoteEndpoint(), old.connectedAt(), old.userName(), old.role(), old.packetCount() + 1));
        notifyClients();
    }

    private void notifyClients() { listener.onClientsChanged(activeClients()); }

    private static int mapErrorCode(Throwable e) {
        if (e instanceof SocketClientException sce) return sce.code();
        if (e instanceof ConflictException) return 409;
        if (e instanceof BusinessException || e instanceof IllegalArgumentException) return 400;
        if (e instanceof SQLException) return 503;
        return 500;
    }

    private static String mapErrorMessage(Throwable e) {
        if (e instanceof SocketClientException || e instanceof ConflictException
                || e instanceof BusinessException || e instanceof IllegalArgumentException) {
            return e.getMessage() == null ? "Dữ liệu không hợp lệ." : e.getMessage();
        }
        if (e instanceof SQLException) {
            return "Không thể truy cập cơ sở dữ liệu MySQL. Kiểm tra cấu hình kết nối.";
        }
        return "Lỗi xử lý yêu cầu trên TCP Socket Server: " + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
    }

    private static String summarizeJson(String raw) {
        if (raw == null || raw.isBlank() || "{}".equals(raw.trim())) return "(không tham số)";
        String safe = raw.replaceAll("\"password\"\\s*:\\s*\"[^\"]*\"", "\"password\":\"***\"");
        return safe.length() > 110 ? safe.substring(0, 110) + "..." : safe;
    }

    private static String now() { return LocalDateTime.now().format(TIME_FMT); }

    @Override
    public void close() {
        closed = true;
        try { serverSocket.close(); } catch (IOException ignored) {}
        for (Socket s : activeSockets.values()) {
            try { s.close(); } catch (IOException ignored) {}
        }
        activeSockets.clear();
        clientRegistry.clear();
        workers.shutdownNow();
        notifyClients();
        listener.onServerLog("TCP Socket Server đã dừng.");
    }
}
