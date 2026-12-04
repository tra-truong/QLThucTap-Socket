package vn.quanlythuctap.api;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import vn.quanlythuctap.api.AppTypes.Session;
import vn.quanlythuctap.api.GradeTypes.Group;
import vn.quanlythuctap.api.GradeTypes.View;

/**
 * Client phân hệ Nhập điểm (HAI-01..03) kết nối trực tiếp vào TCP Socket Server trung tâm qua AppSocketClient.
 * Không dùng cổng riêng, không dùng Java ObjectInputStream, không dùng HTTP/RMI.
 */
public final class GradeSocketClient {
    private final String host;
    private final int port;

    public GradeSocketClient(String host, int port) {
        this.host = host;
        this.port = port;
    }

    private JsonNode invoke(String command, String token, Object payload) throws IOException, BusinessException {
        try (AppSocketClient client = new AppSocketClient(host, port)) {
            if (token != null && !token.isBlank()) client.setToken(token);
            return client.call(command, payload);
        } catch (SocketClientException ex) {
            throw new BusinessException(ex.getMessage());
        }
    }

    public Object request(String action, String token, String... fields) throws IOException, BusinessException {
        if ("VIEW".equals(action)) {
            if (fields.length != 1) throw new BusinessException("Thiếu hoặc thừa trường dữ liệu.");
            return view(token, parseId(fields[0]));
        }
        return invoke(action == null ? "" : action, token, Map.of());
    }

    private static long parseId(String raw) throws BusinessException {
        try { return Long.parseLong(raw); }
        catch (Exception e) { throw new BusinessException("Mã số không hợp lệ."); }
    }

    public Session login(String username, char[] password) throws IOException, BusinessException {
        try {
            JsonNode auth = invoke("AUTH_LOGIN", "", Map.of("username", username == null ? "" : username,
                    "password", password == null ? "" : new String(password)));
            String role = auth.path("role").asText();
            return new Session(auth.path("token").asText(), auth.path("accountId").asLong(),
                    auth.path("name").asText(), role, "SINH_VIEN".equals(role), "TRUONG_KHOA".equals(role));
        } finally {
            if (password != null) Arrays.fill(password, '\0');
        }
    }

    public void logout(String token) throws IOException, BusinessException {
        invoke("AUTH_LOGOUT", token, Map.of());
    }

    public List<Group> groups(String token) throws IOException, BusinessException {
        JsonNode node = invoke("HAI_GROUPS", token, Map.of());
        return SocketProtocol.JSON.convertValue(node, new TypeReference<List<Group>>() {});
    }

    public View view(String token, long round) throws IOException, BusinessException {
        JsonNode node = invoke("HAI_VIEW", token, Map.of("roundId", round));
        return SocketProtocol.JSON.treeToValue(node, View.class);
    }

    public View configure(String token, long round, long revision, String json) throws IOException, BusinessException {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("roundId", round);
        body.put("revision", revision);
        body.put("componentsJson", json == null ? "" : json);
        JsonNode node = invoke("HAI_CONFIGURE", token, body);
        return SocketProtocol.JSON.treeToValue(node, View.class);
    }

    public View save(String token, long round, long revision, String json) throws IOException, BusinessException {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("roundId", round);
        body.put("revision", revision);
        body.put("rowsJson", json == null ? "" : json);
        JsonNode node = invoke("HAI_SAVE", token, body);
        return SocketProtocol.JSON.treeToValue(node, View.class);
    }

    public View preview(String token, long round) throws IOException, BusinessException {
        JsonNode node = invoke("HAI_PREVIEW", token, Map.of("roundId", round));
        return SocketProtocol.JSON.treeToValue(node, View.class);
    }

    public View submit(String token, long round, long revision) throws IOException, BusinessException {
        JsonNode node = invoke("HAI_SUBMIT", token, Map.of("roundId", round, "revision", revision));
        return SocketProtocol.JSON.treeToValue(node, View.class);
    }
}
