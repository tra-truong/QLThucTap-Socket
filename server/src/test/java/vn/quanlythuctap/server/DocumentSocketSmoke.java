package vn.quanlythuctap.server;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.*;
import vn.quanlythuctap.api.*;
import vn.quanlythuctap.api.DocumentTypes.*;
import vn.quanlythuctap.api.AppTypes.Session;
import vn.quanlythuctap.server.socket.ServerContext;
import vn.quanlythuctap.server.socket.UnifiedSocketServer;
import vn.quanlythuctap.server.model.*;

/** Actual TCP integration test; no HTTP, RMI registry or external database required. */
public final class DocumentSocketSmoke {
    @FunctionalInterface interface Attempt { void run() throws Exception; }
    public static void main(String[] args) throws Exception {
        DemoStore store = new DemoStore();
        DemoWorkflowScenario.approve(store,1,11);
        ObjectMapper json = new ObjectMapper();
        DocumentRepository repository = store.documents();
        try (UnifiedSocketServer server = new UnifiedSocketServer("127.0.0.1", 0, ServerContext.withDemoStore(store), null)) {
            DocumentSocketClient client = new DocumentSocketClient("127.0.0.1", server.port());
            Session student = login(client, "demo01"), outsider = login(client, "demo03"), teacher = login(client, "demo_gv"), office = login(client, "demo_ctsv"), admin = login(client, "demo_admin"), clerk=login(client,"demo_giaovu"), head=login(client,"demo_truongkhoa"), adminOffice=login(client,"demo_hanhchinh");
            fail(() -> client.login("demo01", "wrong".toCharArray()), "Sai mật khẩu vẫn đăng nhập được");
            fail(() -> client.versions("invalid-session", 1), "Token giả được chấp nhận");
            check(client.templates(student.token()).size() == 3, "Thiếu mẫu văn bản");
            check(client.dossiers(student.token()).length == 1, "Thiếu hồ sơ của sinh viên");
            check(client.dossiers(outsider.token()).length == 0, "Lộ hồ sơ của người khác");
            fail(() -> client.versions(outsider.token(), 1), "Đọc trái phép lịch sử");
            Draft outline = new Draft("DE_CUONG", "Đề cương tiếng Việt", "Nắm vững Java", "Lập trình Socket\nKiểm thử đa luồng", "Ứng dụng hoàn chỉnh", "");
            fail(() -> client.create(office.token(), 1, outline), "CTSV tạo thay đề cương sinh viên");
            Version first = client.create(student.token(), 1, outline);
            check(first.revision() == 1 && first.status().equals("NHAP") && first.contentHash().length() == 64, "Sai phiên bản/hash ban đầu");
            fail(() -> client.act(student.token(), 1, "DE_CUONG", 1, "SIGN", ""), "Ký đề cương nháp");
            client.act(student.token(), 1, "DE_CUONG", 1, "SUBMIT", "");
            client.act(student.token(), 1, "DE_CUONG", 1, "SIGN", "");
            fail(() -> client.act(student.token(), 1, "DE_CUONG", 1, "SIGN", ""), "Ký trùng được chấp nhận");
            fail(() -> client.act(admin.token(), 1, "DE_CUONG", 1, "SIGN", ""), "Admin giả chữ ký CTSV");
            ExecutorService pool = Executors.newFixedThreadPool(2);
            try {
                Future<Version> a = pool.submit(() -> client.act(teacher.token(), 1, "DE_CUONG", 1, "SIGN", ""));
                Future<Version> b = pool.submit(() -> client.act(office.token(), 1, "DE_CUONG", 1, "SIGN", ""));
                a.get(20, TimeUnit.SECONDS); b.get(20, TimeUnit.SECONDS);
            } finally { pool.shutdownNow(); }
            Version signed = client.versions(student.token(), 1).get(0);
            check(signed.status().equals("DA_KY") && signed.signatures().size() == 3, "Mất chữ ký khi xử lý đồng thời");
            check(signed.signatures().stream().allMatch(s -> s.contentHash().equals(first.contentHash())), "Chữ ký không gắn với nội dung");
            Version second = client.create(student.token(), 1, new Draft("DE_CUONG", "Đề cương sửa đổi", outline.objectives(), "Nội dung sửa đổi", outline.expectedResults(), ""));
            check(second.revision() == 2 && second.signatures().isEmpty() && !second.contentHash().equals(first.contentHash()), "Phiên bản mới giữ chữ ký cũ");
            fail(() -> client.act(student.token(), 1, "DE_CUONG", 1, "SUBMIT", ""), "Cho thao tác trên phiên bản cũ");
            check(client.versions(student.token(), 1).get(0).equals(signed), "Phiên bản cũ bị thay đổi");
            // Revoked assignment is enforced for subsequent signatures, even with a live login token.
            DemoStore unassignedStore = new DemoStore(); unassignedStore.submit(1, 1, 0, "Java", "Test");
            DocumentService unassigned = new DocumentService(unassignedStore, new DocumentRepository(json, null, null, null));
            unassigned.create(student, 1, outline); unassigned.act(student, 1, "DE_CUONG", 1, "SUBMIT", "");
            fail(() -> unassigned.act(teacher, 1, "DE_CUONG", 1, "SIGN", ""), "GV không được phân công vẫn ký được");
            Draft letter = new Draft("GIAY_GIOI_THIEU", "Giấy giới thiệu", "", "Giới thiệu sinh viên thực tập tại công ty.", "", "Công ty ABC");
            fail(() -> client.create(student.token(), 1, letter), "Sinh viên tạo giấy giới thiệu");
            fail(() -> client.create(clerk.token(), 1, new Draft(letter.type(), letter.title(), "", letter.content(), "", "")), "Nơi nhận rỗng được chấp nhận");
            Version paper = client.create(clerk.token(), 1, letter);
            check(paper.revision() == 1, "Số phiên bản giấy giới thiệu bị lẫn đề cương");
            fail(() -> client.act(adminOffice.token(), 1, letter.type(), 1, "STAMP", ""), "Đóng dấu khi chưa ký");
            fail(() -> client.act(adminOffice.token(), 1, letter.type(), 1, "ISSUE", ""), "Phát hành khi chưa đóng dấu");
            client.act(clerk.token(), 1, letter.type(), 1, "SUBMIT", "");
            fail(() -> client.act(teacher.token(), 1, letter.type(), 1, "SIGN", ""), "GV ký giấy thay CTSV");
            client.act(head.token(), 1, letter.type(), 1, "SIGN", "");
            fail(() -> client.act(student.token(), 1, letter.type(), 1, "STAMP", ""), "Sinh viên đóng dấu");
            client.act(adminOffice.token(),1,letter.type(),1,"CHECK_ADMIN","THAM_QUYEN,THE_THUC,SO_VAN_BAN,PHU_LUC,DANH_SACH,HIEU_LUC");
            client.act(adminOffice.token(), 1, letter.type(), 1, "STAMP", "");
            Version issued = client.act(adminOffice.token(), 1, letter.type(), 1, "ISSUE", "");
            check(issued.issuedAt() != null && issued.stampedBy() == adminOffice.accountId(), "Thiếu ngày phát/người đóng dấu");
            for (String date : List.of("invalid", LocalDate.now().minusDays(1).toString(), LocalDate.now().plusDays(1).toString()))
                fail(() -> client.act(adminOffice.token(), 1, letter.type(), 1, "RECEIVE", date), "Chấp nhận ngày nhận sai: " + date);
            check(client.versions(student.token(), 1).get(2).returnedAt() == null, "Thao tác thất bại vẫn sửa dữ liệu");
            // Dispatch tracking on an older issued revision remains possible after creating its successor.
            client.create(clerk.token(), 1, letter);
            Version received = client.act(adminOffice.token(), 1, letter.type(), 1, "RECEIVE", LocalDate.now().toString());
            check(received.returnedAt() != null && received.recipient().equals("Công ty ABC") && received.history().size() == 7, "Thiếu lịch sử/ngày nhận/nơi nhận");
            fail(() -> client.act(adminOffice.token(), 1, letter.type(), 1, "RECEIVE", LocalDate.now().toString()), "Ghi nhận ngày nhận trùng");
            List<Version> all = client.versions(office.token(), 1);
            List<Version> decoded = json.readValue(json.writeValueAsString(all), new TypeReference<List<Version>>() {});
            check(decoded.equals(all), "JSON lưu MySQL mất nội dung/chữ ký/lịch sử");
            fail(() -> client.request("UNKNOWN", student.token()), "Chấp nhận lệnh không có trong giao thức");
            fail(() -> client.request("CREATE", student.token(), "1"), "Không kiểm tra số trường");
            client.logout(student.token()); fail(() -> client.versions(student.token(), 1), "Phiên đăng xuất vẫn dùng được");
            System.out.println("PASS VB SOCKET: login/session, RBAC/scope, templates, immutable revisions, concurrent three-party signatures, stamp/issue/receive tracking, validation, JSON roundtrip.");
        }
    }
    private static Session login(DocumentSocketClient client, String username) throws Exception { return client.login(username, "Demo@12345".toCharArray()); }
    private static void check(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
    private static void fail(Attempt attempt, String message) throws Exception {
        try { attempt.run(); } catch (BusinessException expected) { return; }
        throw new AssertionError(message);
    }
}
