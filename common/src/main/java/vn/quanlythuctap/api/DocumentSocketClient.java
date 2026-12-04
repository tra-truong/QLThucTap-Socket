package vn.quanlythuctap.api;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import vn.quanlythuctap.api.AppTypes.Dossier;
import vn.quanlythuctap.api.AppTypes.Session;
import vn.quanlythuctap.api.DocumentTypes.Draft;
import vn.quanlythuctap.api.DocumentTypes.Template;
import vn.quanlythuctap.api.DocumentTypes.Version;

/**
 * Client phân hệ Văn bản (VB-01..03) kết nối trực tiếp vào TCP Socket Server trung tâm qua AppSocketClient.
 * Không dùng cổng riêng, không dùng Java ObjectInputStream, không dùng HTTP/RMI.
 */
public final class DocumentSocketClient {
    private final String host;
    private final int port;

    public DocumentSocketClient(String host, int port) {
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
        if ("CREATE".equals(action)) {
            if (fields.length != 7) throw new BusinessException("Thiếu hoặc thừa trường dữ liệu.");
            return create(token, parseId(fields[0]), new Draft(fields[1], fields[2], fields[3], fields[4], fields[5], fields[6]));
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

    public Dossier[] dossiers(String token) throws IOException, BusinessException {
        JsonNode node = invoke("DOC_DOSSIERS", token, Map.of());
        return SocketProtocol.JSON.convertValue(node, Dossier[].class);
    }

    public List<Template> templates(String token) throws IOException, BusinessException {
        JsonNode node = invoke("DOC_TEMPLATES", token, Map.of());
        return SocketProtocol.JSON.convertValue(node, new TypeReference<List<Template>>() {});
    }

    public List<Version> versions(String token, long dossier) throws IOException, BusinessException {
        JsonNode node = invoke("DOC_VERSIONS", token, Map.of("dossierId", dossier));
        return SocketProtocol.JSON.convertValue(node, new TypeReference<List<Version>>() {});
    }

    public Version create(String token, long dossier, Draft d) throws IOException, BusinessException {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("dossierId", dossier);
        body.put("type", d.type());
        body.put("title", d.title());
        body.put("objectives", d.objectives());
        body.put("content", d.content());
        body.put("expectedResults", d.expectedResults());
        body.put("recipient", d.recipient());
        JsonNode node = invoke("DOC_CREATE", token, body);
        return SocketProtocol.JSON.treeToValue(node, Version.class);
    }

    public Version act(String token, long dossier, String type, int revision, String action, String detail)
            throws IOException, BusinessException {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("dossierId", dossier);
        body.put("type", type);
        body.put("revision", revision);
        body.put("action", action);
        body.put("detail", detail == null ? "" : detail);
        JsonNode node = invoke("DOC_ACT", token, body);
        return SocketProtocol.JSON.treeToValue(node, Version.class);
    }
}
