package vn.quanlythuctap.server;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.*;
import vn.quanlythuctap.api.*;
import vn.quanlythuctap.api.GradeTypes.*;
import vn.quanlythuctap.server.socket.ServerContext;
import vn.quanlythuctap.server.socket.UnifiedSocketServer;
import vn.quanlythuctap.server.model.*;

/** Real TCP end-to-end tests; no HTTP/RMI listener and no external database needed. */
public final class GradeSocketSmoke {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static int assertions;
    @FunctionalInterface private interface Attempt { void run() throws Exception; }
    public static void main(String[] args) throws Exception {
        DemoStore store = new DemoStore();
        for (long student : new long[]{1, 3, 4}) {
            DemoWorkflowScenario.practicing(store,student,student==4?16:11);
        }
        store.submit(5, 1, 1, "Chưa tiếp nhận", "Không được nhập điểm");
        long waiting = store.listWorkflowDossiers(5).get(0).id(); store.assignAdvisor(12, waiting, 11);
        var repository = new GradeRepository(JSON, null, null, null);
        var service = new GradeService(store, repository);
        try (var server = new UnifiedSocketServer("127.0.0.1", 0, ServerContext.withDemoStore(store), null)) {
            var client = new GradeSocketClient("127.0.0.1", server.port());
            reject(() -> client.groups(""), "chưa đăng nhập");
            reject(() -> client.login("demo_gv", "sai".toCharArray()), "sai mật khẩu");
            String token = client.login("demo_gv", "Demo@12345".toCharArray()).token();
            String other = client.login("demo_gv2", "Demo@12345".toCharArray()).token();
            String student = client.login("demo01", "Demo@12345".toCharArray()).token();
            String admin = client.login("demo_admin", "Demo@12345".toCharArray()).token();
            reject(() -> client.groups(student), "sinh viên truy cập nhập điểm");
            reject(() -> client.configure(admin, 1, 0, "[]"), "admin sửa thay giảng viên");
            check(client.groups(token).size() == 1, "Danh sách nhóm theo phân công");
            View initial = client.view(token, 1);
            check(initial.rows().size() == 2, "Chỉ lấy SV cùng GVHD đã tiếp nhận");
            check(client.view(other, 1).rows().size() == 1, "GVHD khác có nhóm riêng");
            reject(() -> client.view(token, 999), "đợt ngoài phân công");
            reject(() -> client.configure(token, 1, 0, "[]"), "cấu hình rỗng");
            reject(() -> client.configure(token, 1, 0, "null"), "cấu hình null");
            reject(() -> client.configure(token, 1, 0, "{}"), "sai kiểu JSON");
            reject(() -> client.configure(token, 1, 0, "[null]"), "thành phần null");
            reject(() -> client.configure(token, 1, 0, "[{\"name\":\"A\",\"maximum\":0,\"weight\":100}]"), "thang 0");
            reject(() -> client.configure(token, 1, 0, "[{\"name\":\"A\",\"maximum\":10,\"weight\":101}]"), "trọng số vượt 100");
            List<Component> components = components(10, 20, 30, 40);
            List<Component> duplicates = new ArrayList<>(components); duplicates.set(1, components.get(0));
            reject(() -> client.configure(token, 1, 0, JSON.writeValueAsString(duplicates)), "trùng tên");
            View configured = client.configure(token, 1, 0, JSON.writeValueAsString(components));
            check(configured.sheet().revision() == 1, "Tăng phiên bản sau lưu");
            reject(() -> client.configure(token, 1, 0, JSON.writeValueAsString(components)), "phiên bản cũ");
            long first = configured.rows().get(0).dossierId(), second = configured.rows().get(1).dossierId();
            List<DraftRow> missing = List.of(new DraftRow(first, Arrays.asList(bd("8"), null, bd("6"), bd("9")), "Nhận xét"));
            View draft = client.save(token, 1, 1, JSON.writeValueAsString(missing));
            check(draft.rows().get(0).scores().get(1) == null && draft.rows().get(0).total() == null, "Giữ ô trống khác 0");
            reject(() -> client.preview(token, 1), "xem trước thiếu điểm");
            reject(() -> client.submit(token, 1, 2), "gửi thiếu điểm");
            reject(() -> client.configure(token, 1, 2, JSON.writeValueAsString(components)), "đổi cấu hình đã có dữ liệu");
            long outside = client.view(other, 1).rows().get(0).dossierId();
            reject(() -> client.save(token, 1, 2, rows(new DraftRow(outside, scores("8", "7", "6", "9"), ""))), "SV ngoài lớp");
            reject(() -> client.save(token, 1, 2, rows(new DraftRow(waiting, scores("8", "7", "6", "9"), ""))), "SV chưa tiếp nhận");
            reject(() -> client.save(token, 1, 2, rows(new DraftRow(first, scores("-1", "7", "6", "9"), ""))), "điểm âm");
            reject(() -> client.save(token, 1, 2, rows(new DraftRow(first, scores("11", "7", "6", "9"), ""))), "điểm vượt thang");
            reject(() -> client.save(token, 1, 2, rows(new DraftRow(first, scores("8.001", "7", "6", "9"), ""))), "quá 2 số thập phân");
            reject(() -> client.save(token, 1, 2, rows(new DraftRow(first, List.of(bd("8")), ""))), "số ô sai cấu hình");
            DraftRow good = new DraftRow(first, scores("8", "7", "6", "9"), "Đánh giá chuyên cần, thái độ, kỹ năng và công việc.");
            reject(() -> client.save(token, 1, 2, JSON.writeValueAsString(List.of(good, good))), "trùng dòng");
            reject(() -> client.save(token, 1, 2, JSON.writeValueAsString(List.of(good, new DraftRow(second, scores("99", "7", "6", "9"), "")))), "lô có dòng sai");
            check(client.view(token, 1).sheet().revision() == 2 && client.view(token, 1).rows().get(0).scores().get(1) == null, "Lô sai không lưu một phần");
            DraftRow zero = new DraftRow(second, scores("0", "0", "0", "0"), "Điểm 0 hợp lệ");
            View saved = client.save(token, 1, 2, JSON.writeValueAsString(List.of(good, zero)));
            check(saved.rows().get(0).total().compareTo(bd("7.60")) == 0, "Ví dụ bắt buộc 8,7,6,9 = 7,60");
            check(saved.rows().get(1).total().compareTo(bd("0.00")) == 0, "Tổng 0 hợp lệ");
            check(client.preview(token, 1).rows().size() == 2, "Xem trước đủ điểm");
            DemoWorkflowScenario.changeAdvisor(store,second,16);
            reject(() -> client.submit(token, 1, 3), "chặn gửi điểm SV đã chuyển nhóm");
            View pruned = client.save(token, 1, 3, rows(good));
            check(pruned.sheet().drafts().size() == 1, "Lưu lại loại điểm SV đã chuyển nhóm");
            DemoWorkflowScenario.changeAdvisor(store,second,11);
            reject(() -> client.submit(token, 1, 4), "SV vừa được phân công chưa có điểm");
            client.save(token, 1, 4, rows(zero));
            // Two real connections race at the same expected revision: only one must succeed.
            ExecutorService workers = Executors.newFixedThreadPool(2);
            try {
                Callable<Boolean> race = () -> { try { client.save(token, 1, 5, rows(good)); return true; } catch (BusinessException e) { return false; } };
                List<Future<Boolean>> results = workers.invokeAll(List.of(race, race));
                check(results.get(0).get() != results.get(1).get(), "Hai cửa sổ không ghi đè cùng phiên bản");
            } finally { workers.shutdownNow(); }
            View sent = client.submit(token, 1, 6);
            check(sent.sheet().status().equals("CHO_XAC_NHAN_DON_VI"), "Bàn giao đúng bước 2 F7, chưa công bố");
            check(sent.sheet().history().get(sent.sheet().history().size() - 1).accountId() == 11, "Lưu người gửi và phiên bản");
            check(sent.sheet().history().get(sent.sheet().history().size() - 1).at() != null, "Lưu thời điểm bàn giao");
            reject(() -> client.save(token, 1, 7, rows(good)), "sửa sau gửi");
            reject(() -> client.submit(token, 1, 7), "gửi trùng");
            reject(() -> client.configure(token, 1, 7, JSON.writeValueAsString(components)), "cấu hình sau gửi");
            check(client.view(other, 1).sheet().components().isEmpty(), "Không rò cấu hình/điểm sang GV khác");
            // Invalid weight total can be saved as a configuration draft, but not previewed or submitted.
            client.configure(other, 1, 0, JSON.writeValueAsString(components(10, 20, 30, 30)));
            client.save(other, 1, 1, rows(new DraftRow(outside, scores("8", "7", "6", "9"), "")));
            reject(() -> client.preview(other, 1), "tổng trọng số 90 khi xem trước");
            reject(() -> client.submit(other, 1, 2), "tổng trọng số 90 khi gửi");
            check(GradeService.total(List.of(new Component("Thang 20", bd("20"), bd("100"))), List.of(bd("16"))).compareTo(bd("8.00")) == 0, "Chuẩn hóa điểm tối đa khác 10");
            check(JSON.readValue(JSON.writeValueAsString(sent.sheet()), Sheet.class).equals(sent.sheet()), "Round trip payload MySQL JSON");
            reject(() -> client.request("UNKNOWN", token), "lệnh lạ");
            reject(() -> client.request("VIEW", token, "1", "extra"), "thừa trường");
            reject(() -> client.request("VIEW", token, "abc"), "mã đợt sai kiểu");
            client.logout(token); reject(() -> client.view(token, 1), "phiên đã đăng xuất");
            // Student publication remains under the existing official-result flow.
            check(store.listPublishedGrades(3).isEmpty(), "Gửi duyệt không công bố điểm cho SV");
        }
        System.out.println("HAI Socket smoke OK: " + assertions + " assertions.");
    }
    private static String rows(DraftRow row) throws Exception { return JSON.writeValueAsString(List.of(row)); }
    private static List<BigDecimal> scores(String... values) { return Arrays.stream(values).map(GradeSocketSmoke::bd).toList(); }
    private static BigDecimal bd(String value) { return new BigDecimal(value); }
    private static List<Component> components(int... weights) {
        List<Component> result = new ArrayList<>();
        for (int i = 0; i < weights.length; i++) result.add(new Component("Tiêu chí " + (i + 1), bd("10"), BigDecimal.valueOf(weights[i])));
        return result;
    }
    private static void reject(Attempt attempt, String label) throws Exception {
        try { attempt.run(); } catch (BusinessException expected) { assertions++; return; }
        throw new AssertionError("Không chặn: " + label);
    }
    private static void check(boolean value, String label) { if (!value) throw new AssertionError(label); assertions++; }
}
