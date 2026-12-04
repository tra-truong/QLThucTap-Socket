package vn.quanlythuctap.client;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Map;
import vn.quanlythuctap.api.AppSocketClient;
import vn.quanlythuctap.server.socket.ServerContext;
import vn.quanlythuctap.server.socket.UnifiedSocketServer;

/** Kiểm thử Client TCP Socket Bridge (Danh mục học vụ, Lớp học phần, Danh sách SV) không dùng HTTP. */
public final class ClientUiSmoke {
    public static void main(String[] args) throws Exception {
        ServerContext ctx = ServerContext.demo();
        try (UnifiedSocketServer server = new UnifiedSocketServer("127.0.0.1", 0, ctx, null);
             AppSocketClient client = new AppSocketClient("127.0.0.1", server.port())) {
            JsonNode auth = client.call("AUTH_LOGIN", Map.of("username", "demo_pdt", "password", "Demo@12345"));
            String token = auth.path("token").asText();
            client.setToken(token);

            SocketCatalogBridge bridge = new SocketCatalogBridge(client);
            List<JsonNode> semesters = bridge.list("hoc-ky", token);
            List<JsonNode> courses = bridge.list("hoc-phan", token);
            List<JsonNode> classes = bridge.listCourseClasses(token, Map.of());
            if (semesters.isEmpty() || courses.isEmpty() || classes.isEmpty()) {
                throw new AssertionError("Không tải được danh mục/lớp học phần qua TCP Socket.");
            }
            long firstClassId = classes.get(0).path("id").asLong();
            List<JsonNode> roster = bridge.listClassStudents(firstClassId, token, false);
            if (roster.isEmpty()) throw new AssertionError("Không tải được danh sách sinh viên lớp qua TCP Socket.");
            System.out.println("PASS CLIENT_UI_SMOKE (TCP Socket Bridge): semesters=" + semesters.size()
                    + ", courses=" + courses.size() + ", classes=" + classes.size() + ", roster=" + roster.size());
        }
    }
}
