package vn.quanlythuctap.client;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import vn.quanlythuctap.api.AppSocketClient;

/** Bộ chuyển tiếp TCP Socket thuần cho các cửa sổ Danh mục học vụ, Lớp học phần và Danh sách sinh viên. */
public final class SocketCatalogBridge {
    private final AppSocketClient client;

    public SocketCatalogBridge(AppSocketClient client) {
        this.client = client;
    }

    public List<JsonNode> list(String resource, String token) throws IOException {
        String cmd = switch (resource) {
            case "hoc-ky" -> "CATALOG_SEMESTERS";
            case "hoc-phan" -> "CATALOG_COURSES";
            case "khoa" -> "CATALOG_FACULTIES";
            case "giang-vien" -> "CLASS_TEACHERS";
            default -> throw new IOException("Tài nguyên không hỗ trợ: " + resource);
        };
        return toList(client.call(cmd));
    }

    public JsonNode save(String resource, Long id, String token, Map<String, Object> values) throws IOException {
        String cmd = switch (resource) {
            case "hoc-ky" -> "CATALOG_SEMESTER_SAVE";
            case "hoc-phan" -> "CATALOG_COURSE_SAVE";
            case "khoa" -> "CATALOG_FACULTY_SAVE";
            case "lop-hoc-phan" -> "CLASS_SAVE";
            default -> throw new IOException("Tài nguyên không hỗ trợ: " + resource);
        };
        Map<String, Object> body = new LinkedHashMap<>(values);
        if (id != null) body.put("id", id);
        return client.call(cmd, body);
    }

    public JsonNode changeStatus(String resource, long id, String token, String status) throws IOException {
        String cmd = switch (resource) {
            case "hoc-ky" -> "CATALOG_SEMESTER_STATUS";
            case "hoc-phan" -> "CATALOG_COURSE_STATUS";
            case "khoa" -> "CATALOG_FACULTY_STATUS";
            case "lop-hoc-phan" -> "CLASS_STATUS";
            default -> throw new IOException("Tài nguyên không hỗ trợ: " + resource);
        };
        return client.call(cmd, Map.of("id", id, "status", status));
    }

    public List<JsonNode> listCourseClasses(String token, Map<String, String> filters) throws IOException {
        Map<String, Object> payload = new LinkedHashMap<>();
        if (filters != null) {
            filters.forEach((k, v) -> {
                if (v != null && !v.isBlank()) payload.put(k, v.trim());
            });
        }
        return toList(client.call("CLASS_LIST", payload));
    }

    public JsonNode assignTeacher(long id, String token, Long teacherId) throws IOException {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("id", id);
        payload.put("giangVienId", teacherId);
        return client.call("CLASS_ASSIGN_TEACHER", payload);
    }

    public List<JsonNode> listClassStudents(long classId, String token, boolean includeWithdrawn) throws IOException {
        return toList(client.call("ROSTER_LIST", Map.of("classId", classId, "includeDaRut", includeWithdrawn)));
    }

    public JsonNode addClassStudents(long classId, String token, List<String> studentCodes) throws IOException {
        return client.call("ROSTER_ADD", Map.of("classId", classId, "studentCodes", studentCodes));
    }

    public JsonNode changeClassStudentStatus(long classId, long studentId, String token, String status) throws IOException {
        return client.call("ROSTER_STATUS", Map.of("classId", classId, "studentId", studentId, "status", status));
    }

    private static List<JsonNode> toList(JsonNode node) {
        List<JsonNode> out = new ArrayList<>();
        if (node != null && node.isArray()) node.forEach(out::add);
        return out;
    }
}
