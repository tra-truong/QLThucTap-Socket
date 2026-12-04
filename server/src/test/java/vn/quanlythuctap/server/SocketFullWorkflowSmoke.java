package vn.quanlythuctap.server;

import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import vn.quanlythuctap.api.AppSocketClient;
import vn.quanlythuctap.api.SocketClientException;
import vn.quanlythuctap.server.socket.ServerContext;
import vn.quanlythuctap.server.socket.UnifiedSocketServer;

/**
 * Kiểm thử đầu-cuối (E2E) đủ 10/10 bước 100% qua TCP Socket thuần (gói tin chuỗi JSON + gói tin tệp nhị phân),
 * kèm phân hệ lớp học phần (CUO-03) và duyệt & công bố điểm (TRA-01..03).
 */
public final class SocketFullWorkflowSmoke {
    public static void main(String[] args) throws Exception {
        System.setProperty("INTERNSHIP_PASS_THRESHOLD", "5.0");
        ServerContext ctx = ServerContext.demo();
        try (UnifiedSocketServer server = new UnifiedSocketServer("127.0.0.1", 0, ctx, null)) {
            int port = server.port();

            try (AppSocketClient anon = new AppSocketClient("127.0.0.1", port)) {
                check("PONG".equals(anon.call("PING").path("status").asText()), "PING TCP thất bại.");
                expectError(() -> anon.call("ROUND_LIST"), 401, "Cho phép gọi lệnh khi chưa đăng nhập.");
            }

            try (AppSocketClient pdt = login(port, "demo_pdt");
                 AppSocketClient deputyPdt = login(port, "demo_phophongpdt");
                 AppSocketClient ctsv = login(port, "demo_ctsv");
                 AppSocketClient deputyCtsv = login(port, "demo_phophongctsv");
                 AppSocketClient clerk = login(port, "demo_giaovu");
                 AppSocketClient vice = login(port, "demo_phokhoa");
                 AppSocketClient head = login(port, "demo_truongkhoa");
                 AppSocketClient office = login(port, "demo_hanhchinh");
                 AppSocketClient unit = login(port, "demo_donvi");
                 AppSocketClient manager = login(port, "demo_quanlytt");
                 AppSocketClient supervisor = login(port, "demo_huongdan");
                 AppSocketClient teacher = login(port, "demo_gv");
                 AppSocketClient teacher2 = login(port, "demo_gv2");
                 AppSocketClient bgh = login(port, "demo_bgh");
                 AppSocketClient admin = login(port, "demo_admin");
                 AppSocketClient sv01 = login(port, "demo01");
                 AppSocketClient sv02 = login(port, "demo02");
                 AppSocketClient sv03 = login(port, "demo03");
                 AppSocketClient sv04 = login(port, "demo04")) {

                // ==================== BƯỚC 1: ĐĂNG NHẬP & MENU THEO VAI TRÒ ====================
                check(server.activeClients().size() >= 19, "Server phải theo dõi đủ các Client đang kết nối TCP.");
                Set<String> pdtMenu = menuIds(pdt.call("AUTH_ME"));
                Set<String> ctsvMenu = menuIds(ctsv.call("AUTH_ME"));
                Set<String> clerkMenu = menuIds(clerk.call("AUTH_ME"));
                Set<String> headMenu = menuIds(head.call("AUTH_ME"));
                Set<String> svMenu = menuIds(sv01.call("AUTH_ME"));
                Set<String> bghMenu = menuIds(bgh.call("AUTH_ME"));
                Set<String> officeMenu = menuIds(office.call("AUTH_ME"));

                check(pdtMenu.contains("grade-review") && pdtMenu.contains("grade-stats") && pdtMenu.contains("preliminary"), "Menu PĐT thiếu chức năng.");
                check(ctsvMenu.contains("preliminary") && !ctsvMenu.contains("grade-review") && !ctsvMenu.contains("rounds"), "Menu CTSV có chức năng ngoài quyền.");
                check(!clerkMenu.contains("grade-review") && !clerkMenu.contains("grade-stats") && !clerkMenu.contains("eligibility"), "Giáo vụ không được có menu PĐT.");
                check(headMenu.contains("review") && headMenu.contains("rounds") && !headMenu.contains("grade-review"), "Menu Trưởng khoa sai quyền.");
                check(svMenu.contains("results") && svMenu.contains("registration") && !svMenu.contains("preliminary"), "Menu Sinh viên sai quyền.");
                check(bghMenu.contains("executive") && !bghMenu.contains("tracking") && !bghMenu.contains("grade-review"), "Menu BGH sai quyền.");
                check(officeMenu.contains("documents") && !officeMenu.contains("workflow-process"), "Menu Hành chính sai quyền.");
                System.out.println("[BUOC 1/10] PASS - Dang nhap & menu dung phan quyen cho PDT, CTSV, Giao vu, Truong khoa, Sinh vien, BGH, Hanh chinh (" + server.activeClients().size() + " TCP clients).");

                // ==================== BƯỚC 2: ĐỀ XUẤT & XÉT SƠ BỘ F1 + FILE TCP ====================
                expectError(() -> pdt.call("PROCESS_PRELIMINARY", Map.of(
                        "studentId", 2L, "action", "BAN_GIAO_KHOA", "note", "Thử sớm", "evidence", "Thiếu")),
                        400, "Không chặn bàn giao F1 khi thiếu xác nhận.");

                byte[] samplePdfBytes = "%PDF-1.4\nMinh chung hoc vu TCP Socket E2E test\n%%EOF".getBytes(StandardCharsets.UTF_8);
                JsonNode uploadedF1 = pdt.uploadFile("EVIDENCE_UPLOAD",
                        Map.of("resource", "sinh-vien", "id", 3L, "category", "HOC_VU"),
                        "minh-chung-f1.pdf", samplePdfBytes);
                String f1Uuid = uploadedF1.path("id").asText();
                check(!f1Uuid.isBlank() && !uploadedF1.path("sha256").asText().isBlank(), "Upload file TCP phải trả uuid và sha256.");
                AppSocketClient.DownloadedFile downloadedF1 = pdt.downloadFile("EVIDENCE_DOWNLOAD",
                        Map.of("resource", "sinh-vien", "id", 3L, "uuid", f1Uuid));
                check(Arrays.equals(samplePdfBytes, downloadedF1.bytes()), "Tệp tải về qua TCP Socket phải khớp từng byte!");

                String f1Ev = "asset:" + f1Uuid;
                pdt.call("PROCESS_PRELIMINARY", Map.of("studentId", 3L, "action", "DE_XUAT", "note", "Đề xuất SV3", "evidence", f1Ev));
                pdt.call("PROCESS_PRELIMINARY", Map.of("studentId", 3L, "action", "SO_BO_DAO_TAO", "result", "DAT", "note", "Đạt HV", "evidence", f1Ev));
                deputyPdt.call("PROCESS_PRELIMINARY", Map.of("studentId", 3L, "action", "SO_BO_DAO_TAO", "result", "DAT", "note", "Duyệt HV", "evidence", f1Ev));
                // Mới có PĐT, thiếu CTSV -> vẫn phải chặn bàn giao!
                expectError(() -> pdt.call("PROCESS_PRELIMINARY", Map.of(
                        "studentId", 3L, "action", "BAN_GIAO_KHOA", "note", "Thiếu CTSV", "evidence", f1Ev)),
                        400, "Không chặn bàn giao khi thiếu xác nhận CTSV.");
                ctsv.call("PROCESS_PRELIMINARY", Map.of("studentId", 3L, "action", "SO_BO_CTSV", "result", "DAT", "note", "Đạt CTSV", "evidence", f1Ev));
                deputyCtsv.call("PROCESS_PRELIMINARY", Map.of("studentId", 3L, "action", "SO_BO_CTSV", "result", "DAT", "note", "Duyệt CTSV", "evidence", f1Ev));
                JsonNode transferred = pdt.call("PROCESS_PRELIMINARY", Map.of(
                        "studentId", 3L, "action", "BAN_GIAO_KHOA", "note", "Bàn giao Giáo vụ", "evidence", f1Ev));
                JsonNode lastTr = transferred.path("transfers").get(transferred.path("transfers").size() - 1);
                check("GIAO_VU".equals(lastTr.path("recipients").get(0).path("role").asText()), "Lịch sử F1 thiếu người nhận GIAO_VU.");
                System.out.println("[BUOC 2/10] PASS - F1 de xuat, chan ban giao thieu xac nhan, gui/tai file TCP khop tung byte, ban giao Giao vu co lich su nguoi nhan.");

                // ==================== BƯỚC 3: TẠO ĐỢT ====================
                LocalDate today = LocalDate.now();
                LocalDateTime now = LocalDateTime.now();
                expectError(() -> clerk.call("ROUND_CREATE", Map.of(
                        "departmentId", 1L, "name", "Sai ngày", "semester", "HK2", "schoolYear", "2026-2027",
                        "startDate", today.plusDays(10).toString(), "endDate", today.toString(),
                        "opensAt", now.toString(), "closesAt", now.plusDays(5).toString(),
                        "reportAt", now.plusDays(20).toString(), "proposal", "Sai ngày")),
                        400, "Không chặn ngày kết thúc trước ngày bắt đầu.");
                expectError(() -> clerk.call("ROUND_CREATE", Map.of(
                        "departmentId", 2L, "name", "Sai Khoa", "semester", "HK2", "schoolYear", "2026-2027",
                        "startDate", today.toString(), "endDate", today.plusMonths(2).toString(),
                        "opensAt", now.toString(), "closesAt", now.plusDays(5).toString(),
                        "reportAt", now.plusMonths(2).toString(), "proposal", "Ngoài phạm vi")),
                        400, "Không chặn tạo đợt cho Khoa ngoài phạm vi.");

                JsonNode createdRound = clerk.call("ROUND_CREATE", Map.of(
                        "departmentId", 1L, "name", "Đợt TCP Socket E2E", "semester", "HK2", "schoolYear", "2026-2027",
                        "startDate", today.toString(), "endDate", today.plusMonths(3).toString(),
                        "opensAt", now.minusHours(1).toString(), "closesAt", now.plusDays(15).toString(),
                        "reportAt", now.plusMonths(3).toString(), "proposal", "Danh sách đã bàn giao"));
                long roundId = createdRound.path("id").asLong();
                clerk.call("ROUND_STATUS", Map.of("roundId", roundId, "status", "CHO_PHE_DUYET"));
                expectError(() -> head.call("ROUND_STATUS", Map.of("roundId", roundId, "status", "DA_PHE_DUYET")),
                        400, "Không chặn Trưởng khoa duyệt trước khi Phó khoa rà soát.");
                vice.call("PROCESS_PLAN_STEP", Map.of("roundId", roundId, "action", "THAM_DINH_KE_HOACH", "note", "Rà soát đạt", "evidence", "Kế hoạch"));
                head.call("ROUND_STATUS", Map.of("roundId", roundId, "status", "DA_PHE_DUYET"));
                clerk.call("ROUND_STATUS", Map.of("roundId", roundId, "status", "MO_DANG_KY"));
                System.out.println("[BUOC 3/10] PASS - Tao dot, chan sai ngay/sai Khoa/duyet som, Pho khoa ra soat -> Truong khoa duyet -> Mo dang ky.");

                // ==================== BƯỚC 4: ĐĂNG KÝ & VÒNG KIỂM TRA 1 (F2 - ĐỦ 4 KẾT QUẢ) ====================
                check(sv02.call("ROUND_LIST").isEmpty(), "SV demo02 chưa đủ điều kiện không được thấy đợt mở.");
                expectError(() -> sv02.call("DOSSIER_SUBMIT", Map.of("roundId", roundId, "organisationId", 1L, "position", "Vượt luồng", "description", "")),
                        400, "SV demo02 chưa đủ điều kiện vẫn nộp được hồ sơ.");
                sv01.call("DOSSIER_SUBMIT", Map.of("roundId", roundId, "organisationId", 1L, "position", "Backend TCP", "description", "Xây dựng Socket"));
                sv03.call("DOSSIER_SUBMIT", Map.of("roundId", roundId, "organisationId", 1L, "position", "Tester", "description", "Test KHONG_DAT"));

                long d1 = findDossierId(sv01.call("DOSSIER_LIST"), roundId);
                long d3 = findDossierId(sv03.call("DOSSIER_LIST"), roundId);
                long teacherId = teacher.call("AUTH_ME").path("accountId").asLong();
                clerk.call("DOSSIER_ASSIGN_ADVISOR", Map.of("dossierId", d1, "advisorAccountId", teacherId));

                String ev1 = "asset:" + pdt.uploadFile("EVIDENCE_UPLOAD",
                        Map.of("resource", "ho-so", "id", d1, "category", "HOC_VU"),
                        "hs1.pdf", "Hoc vu HS1".getBytes(StandardCharsets.UTF_8)).path("id").asText();
                String ev3 = "asset:" + pdt.uploadFile("EVIDENCE_UPLOAD",
                        Map.of("resource", "ho-so", "id", d3, "category", "HOC_VU"),
                        "hs3.pdf", "Hoc vu HS3".getBytes(StandardCharsets.UTF_8)).path("id").asText();

                // 1) KHONG_DAT trên d3
                clerk.call("PROCESS_STEP", Map.of("dossierId", d3, "action", "KIEM_TRA_VONG_1", "note", "OK", "evidence", ev3, "checklist", List.of("DON_DANG_KY", "MINH_CHUNG")));
                pdt.call("DOSSIER_VERIFY", Map.of("dossierId", d3, "passed", false, "result", "KHONG_DAT", "reason", "Không đủ tín chỉ", "evidence", ev3));

                // 2) CHO_NGOAI_LE trên d1 -> chỉ Phó phòng xử lý, không bỏ qua điều kiện
                clerk.call("PROCESS_STEP", Map.of("dossierId", d1, "action", "KIEM_TRA_VONG_1", "note", "OK", "evidence", ev1, "checklist", List.of("DON_DANG_KY", "MINH_CHUNG")));
                pdt.call("DOSSIER_VERIFY", Map.of("dossierId", d1, "passed", false, "result", "CHO_NGOAI_LE", "reason", "Cần đối soát", "evidence", ev1));
                expectError(() -> clerk.call("PROCESS_STEP", Map.of("dossierId", d1, "action", "XU_LY_NGOAI_LE", "result", "KIEM_TRA_LAI", "note", "Sai quyền", "evidence", ev1)),
                        400, "Giáo vụ không được xử lý ngoại lệ.");
                expectError(() -> deputyPdt.call("PROCESS_STEP", Map.of("dossierId", d1, "action", "XU_LY_NGOAI_LE", "result", "DAT", "note", "Bỏ qua điều kiện", "evidence", ev1)),
                        400, "Phó phòng không được bỏ qua điều kiện khi xử lý ngoại lệ.");
                deputyPdt.call("PROCESS_STEP", Map.of("dossierId", d1, "action", "XU_LY_NGOAI_LE", "result", "KIEM_TRA_LAI", "note", "Kiểm tra lại", "evidence", ev1));

                // 3) CAN_BO_SUNG có hạn -> SV bổ sung
                clerk.call("PROCESS_STEP", Map.of("dossierId", d1, "action", "KIEM_TRA_VONG_1", "note", "Lần 2", "evidence", ev1, "checklist", List.of("DON_DANG_KY", "MINH_CHUNG")));
                pdt.call("DOSSIER_VERIFY", Map.of("dossierId", d1, "passed", false, "result", "CAN_BO_SUNG", "reason", "Bổ sung mô tả", "evidence", ev1, "deadline", today.plusDays(3).toString()));
                sv01.call("DOSSIER_SUPPLEMENT", Map.of("dossierId", d1, "position", "Backend TCP", "description", "Đã bổ sung đầy đủ", "evidence", ev1));

                // 4) DAT từ cả hai phòng
                clerk.call("PROCESS_STEP", Map.of("dossierId", d1, "action", "KIEM_TRA_VONG_1", "note", "Lần 3", "evidence", ev1, "checklist", List.of("DON_DANG_KY", "MINH_CHUNG")));
                pdt.call("DOSSIER_VERIFY", Map.of("dossierId", d1, "passed", true, "result", "DAT", "reason", "Đạt HV", "evidence", ev1));
                deputyPdt.call("DOSSIER_VERIFY", Map.of("dossierId", d1, "passed", true, "result", "DAT", "reason", "Duyệt HV", "evidence", ev1));
                ctsv.call("DOSSIER_VERIFY", Map.of("dossierId", d1, "passed", true, "result", "DAT", "reason", "Đạt CTSV", "evidence", ev1));
                deputyCtsv.call("DOSSIER_VERIFY", Map.of("dossierId", d1, "passed", true, "result", "DAT", "reason", "Duyệt CTSV", "evidence", ev1));
                System.out.println("[BUOC 4/10] PASS - F2 chan demo02, test du 4 ket qua (DAT, CAN_BO_SUNG co han, KHONG_DAT, CHO_NGOAI_LE qua Pho phong khong bo qua dieu kien).");

                // ==================== BƯỚC 5: VÒNG KIỂM TRA 2 ====================
                expectError(() -> vice.call("DOSSIER_FACULTY_REVIEW", Map.of("dossierId", d1, "comment", "Sớm")),
                        400, "Không chặn Phó khoa thẩm định trước vòng 2.");
                expectError(() -> clerk.call("PROCESS_STEP", Map.of("dossierId", d1, "action", "KIEM_TRA_VONG_2", "note", "Thiếu 1 mục", "evidence", ev1,
                        "checklist", List.of("DON_VI", "VI_TRI", "MO_TA", "THOI_GIAN", "NGUOI_HUONG_DAN"))),
                        400, "Không chặn checklist vòng 2 khi thiếu 1 mục (5/6).");
                clerk.call("PROCESS_STEP", Map.of("dossierId", d1, "action", "KIEM_TRA_VONG_2", "note", "Đủ 6 mục", "evidence", ev1,
                        "checklist", List.of("DON_VI", "VI_TRI", "MO_TA", "THOI_GIAN", "NGUOI_HUONG_DAN", "DIEU_KIEN")));
                vice.call("DOSSIER_FACULTY_REVIEW", Map.of("dossierId", d1, "comment", "Thẩm định đạt"));
                head.call("DOSSIER_DECIDE", Map.of("dossierId", d1, "approve", true, "reason", "Phê duyệt đi thực tập"));
                System.out.println("[BUOC 5/10] PASS - Vong 2 chan thieu 1 muc (5/6) & chan tham dinh som; du 6/6 -> Pho khoa tham dinh -> Truong khoa quyet dinh.");

                // ==================== BƯỚC 6: GIẤY TỜ & TIẾP NHẬN ====================
                JsonNode paper = clerk.call("DOC_CREATE", Map.of("dossierId", d1, "type", "GIAY_GIOI_THIEU",
                        "title", "Giấy giới thiệu", "content", "Giới thiệu SV1", "recipient", "Đơn vị 1"));
                int rev = paper.path("revision").asInt();
                clerk.call("DOC_ACT", Map.of("dossierId", d1, "type", "GIAY_GIOI_THIEU", "revision", rev, "action", "SUBMIT", "detail", ""));
                head.call("DOC_ACT", Map.of("dossierId", d1, "type", "GIAY_GIOI_THIEU", "revision", rev, "action", "SIGN", "detail", ""));
                for (String a : List.of("CHECK_ADMIN", "STAMP", "ISSUE")) {
                    office.call("DOC_ACT", Map.of("dossierId", d1, "type", "GIAY_GIOI_THIEU", "revision", rev, "action", a,
                            "detail", "THAM_QUYEN,THE_THUC,SO_VAN_BAN,PHU_LUC,DANH_SACH,HIEU_LUC"));
                }
                AppSocketClient.DownloadedFile exportedDoc = sv01.downloadFile("DOC_EXPORT",
                        Map.of("dossierId", d1, "type", "GIAY_GIOI_THIEU", "revision", rev));
                check(exportedDoc.bytes().length > 50, "Xuất file văn bản qua TCP Socket thất bại.");

                clerk.call("DOSSIER_INTAKE", Map.of("dossierId", d1));
                long mgrId = manager.call("AUTH_ME").path("accountId").asLong();
                long supId = supervisor.call("AUTH_ME").path("accountId").asLong();
                unit.call("DOSSIER_UNIT_DECISION", Map.of("dossierId", d1, "accepted", true, "reason", "Tiếp nhận",
                        "managerAccountId", mgrId, "instructorAccountId", supId,
                        "startDate", today.toString(), "endDate", today.plusMonths(2).toString(),
                        "location", "Phòng Kỹ thuật", "rules", "Nội quy an toàn"));

                JsonNode case1AfterUnit = findCase(bgh.call("PROCESS_CASES"), d1);
                for (JsonNode ev : case1AfterUnit.path("process").path("transfers")) {
                    check(!ev.path("senderName").asText().isBlank() && !ev.path("recipients").isEmpty() && !ev.path("at").asText().isBlank(),
                            "Lịch sử bàn giao phải có đủ người gửi, người nhận, trạng thái và thời điểm.");
                }
                System.out.println("[BUOC 6/10] PASS - Giay gioi thieu (ky -> hanh chinh -> dong dau -> phat hanh -> tai file TCP), chuyen don vi, don vi tiep nhan & gan QL/HD, du lich su.");

                // ==================== BƯỚC 7: ĐỀ CƯƠNG (V1 -> V2 KÝ LẠI) & THEO DÕI ====================
                JsonNode outlineV1 = sv01.call("DOC_CREATE", Map.of("dossierId", d1, "type", "DE_CUONG",
                        "title", "Đề cương v1", "objectives", "Mục tiêu", "content", "Nội dung v1", "expectedResults", "Kết quả v1"));
                int oRev1 = outlineV1.path("revision").asInt();
                sv01.call("DOC_ACT", Map.of("dossierId", d1, "type", "DE_CUONG", "revision", oRev1, "action", "SUBMIT", "detail", ""));
                for (AppSocketClient signer : List.of(sv01, ctsv, supervisor)) {
                    signer.call("DOC_ACT", Map.of("dossierId", d1, "type", "DE_CUONG", "revision", oRev1, "action", "SIGN", "detail", ""));
                }
                // Tạo phiên bản đề cương v2 -> phải reset chữ ký về 0 và yêu cầu ký lại cả 3 bên!
                JsonNode outlineV2 = sv01.call("DOC_CREATE", Map.of("dossierId", d1, "type", "DE_CUONG",
                        "title", "Đề cương v2 cập nhật", "objectives", "Mục tiêu mở rộng", "content", "Nội dung v2", "expectedResults", "Kết quả v2"));
                int oRev2 = outlineV2.path("revision").asInt();
                check(oRev2 == 2 && outlineV2.path("signatures").isEmpty(), "Đổi phiên bản đề cương v2 phải reset chữ ký về 0 để ký lại.");
                sv01.call("DOC_ACT", Map.of("dossierId", d1, "type", "DE_CUONG", "revision", oRev2, "action", "SUBMIT", "detail", ""));
                for (AppSocketClient signer : List.of(sv01, ctsv, supervisor)) {
                    signer.call("DOC_ACT", Map.of("dossierId", d1, "type", "DE_CUONG", "revision", oRev2, "action", "SIGN", "detail", ""));
                }

                JsonNode criteria = clerk.call("TRACKING_CRITERIA_SAVE", Map.of("roundId", roundId, "criteria", List.of(
                        Map.of("name", "TC1", "maxScore", 10, "weight", 10, "order", 1),
                        Map.of("name", "TC2", "maxScore", 10, "weight", 20, "order", 2),
                        Map.of("name", "TC3", "maxScore", 10, "weight", 30, "order", 3),
                        Map.of("name", "TC4", "maxScore", 10, "weight", 40, "order", 4))));
                JsonNode sch = manager.call("TRACKING_SCHEDULE_CREATE", Map.of("dossierId", d1,
                        "startDate", today.toString(), "endDate", today.plusDays(7).toString(),
                        "task", "Xây dựng Socket", "expectedDeliverable", "App TCP", "status", "DANG_THUC_HIEN"));
                long schId = sch.path("id").asLong();
                expectError(() -> sv01.call("TRACKING_LOG_CREATE", Map.of("dossierId", d1, "scheduleId", schId,
                        "date", today.plusDays(30).toString(), "content", "Ngoài lịch", "result", "Lỗi", "evidence", "")),
                        400, "Không chặn nhật ký ngoài khoảng ngày của lịch biểu.");
                long logId = sv01.call("TRACKING_LOG_CREATE", Map.of("dossierId", d1, "scheduleId", schId,
                        "date", today.toString(), "content", "Viết code TCP", "result", "Chạy tốt", "evidence", "log.pdf")).path("id").asLong();
                supervisor.call("TRACKING_LOG_CONFIRM", Map.of("logId", logId, "attendanceStatus", "CO_MAT", "comment", "Tốt"));
                long incId = sv01.call("TRACKING_INCIDENT_CREATE", Map.of("dossierId", d1, "eventType", "SU_CO", "content", "Lỗi mạng", "resolution", "")).path("id").asLong();
                expectError(() -> supervisor.call("TRACKING_INCIDENT_UPDATE", Map.of("incidentId", incId, "status", "DA_XU_LY", "resolution", "")),
                        400, "Không chặn đóng sự cố khi chưa ghi hướng xử lý.");
                supervisor.call("TRACKING_INCIDENT_UPDATE", Map.of("incidentId", incId, "status", "DA_XU_LY", "resolution", "Đã khắc phục"));
                System.out.println("[BUOC 7/10] PASS - De cuong v1 ky 3 ben -> doi v2 reset chu ky va ky lai du 3 ben; lich bieu, nhat ky, chuyen can, su co.");

                // ==================== BƯỚC 8: ĐÁNH GIÁ & CHECKLIST CUỐI KỲ F7 ====================
                supervisor.call("TRACKING_COMMENT_SAVE", Map.of("dossierId", d1, "generalComment", "Rất tốt", "submit", true));
                List<Map<String, Object>> scoreLines = new ArrayList<>();
                int[] pts = {8, 7, 6, 9}; // 10/20/30/40 -> 7.60
                for (int i = 0; i < 4; i++) scoreLines.add(Map.of("criterionId", criteria.get(i).path("id").asLong(), "score", pts[i], "comment", "Đạt"));
                supervisor.call("TRACKING_SCORE_SAVE", Map.of("dossierId", d1, "generalComment", "Đạt chuyên môn", "submit", true, "scores", scoreLines));

                manager.call("TRACKING_SCHEDULE_UPDATE", Map.of("scheduleId", schId, "startDate", today.toString(),
                        "endDate", today.plusDays(7).toString(), "task", "Xây dựng Socket", "expectedDeliverable", "App TCP", "status", "HOAN_THANH"));
                String unitEv = "asset:" + unit.uploadFile("EVIDENCE_UPLOAD",
                        Map.of("resource", "ho-so", "id", d1, "category", "XAC_NHAN_DON_VI"),
                        "xac-nhan.pdf", "Don vi xac nhan".getBytes(StandardCharsets.UTF_8)).path("id").asText();
                String repEv = "asset:" + sv01.uploadFile("EVIDENCE_UPLOAD",
                        Map.of("resource", "ho-so", "id", d1, "category", "BAO_CAO"),
                        "bao-cao.pdf", "Bao cao cuoi ky".getBytes(StandardCharsets.UTF_8)).path("id").asText();
                manager.call("PROCESS_ADJUST", Map.of("dossierId", d1, "action", "TONG_HOP_DON_VI", "note", "Đủ hồ sơ", "evidence", unitEv));
                unit.call("TRACKING_UNIT_CONFIRM", Map.of("dossierId", d1, "note", unitEv));

                List<String> all6 = List.of("BAO_CAO", "NHAT_KY", "PHIEU_NHAN_XET", "PHIEU_DIEM", "XAC_NHAN_DON_VI", "DE_CUONG");
                // Chặn thiếu báo cáo (SV chưa gọi NOP_BAO_CAO_CUOI_KY)
                expectError(() -> clerk.call("PROCESS_FINAL_CHECKLIST", Map.of("dossierId", d1, "action", "GIAO_VU_KIEM_TRA_CUOI_KY",
                        "note", "Chưa nộp báo cáo", "evidence", unitEv, "checklist", all6)),
                        400, "Không chặn checklist cuối kỳ khi SV chưa nộp báo cáo.");
                // SV nộp báo cáo -> thử thiếu 1 mục (5/6) vẫn phải chặn!
                sv01.call("PROCESS_FINAL_REPORT", Map.of("dossierId", d1, "action", "NOP_BAO_CAO_CUOI_KY", "note", "Nộp báo cáo", "evidence", repEv));
                expectError(() -> clerk.call("PROCESS_FINAL_CHECKLIST", Map.of("dossierId", d1, "action", "GIAO_VU_KIEM_TRA_CUOI_KY",
                        "note", "Thiếu 1 mục", "evidence", repEv, "checklist", List.of("BAO_CAO", "NHAT_KY", "PHIEU_NHAN_XET", "PHIEU_DIEM", "XAC_NHAN_DON_VI"))),
                        400, "Không chặn checklist cuối kỳ khi thiếu 1 minh chứng (5/6).");
                // Đủ 6/6 -> Phó khoa thẩm định -> Trưởng khoa duyệt -> PĐT ghi nhận
                clerk.call("PROCESS_FINAL_CHECKLIST", Map.of("dossierId", d1, "action", "GIAO_VU_KIEM_TRA_CUOI_KY", "note", "Đủ 6 mục", "evidence", repEv, "checklist", all6));
                vice.call("TRACKING_FACULTY_REVIEW", Map.of("dossierId", d1, "comment", "Đạt chuyên môn"));
                head.call("TRACKING_FACULTY_APPROVE", Map.of("dossierId", d1, "approve", true, "reason", "Công nhận"));
                pdt.call("TRACKING_ACADEMIC_RECORD", Map.of("dossierId", d1, "note", "Ghi nhận chính thức"));
                System.out.println("[BUOC 8/10] PASS - 2 phieu rieng (7.60), don vi xac nhan, chan thieu BAO_CAO & thieu 5/6 checklist, du 6/6 -> Pho khoa -> Truong khoa -> PDT ghi nhan.");

                // ==================== BƯỚC 9: KẾT QUẢ, DASHBOARD BGH, LỊCH SỬ & PHẠM VI KHOA KHÁC ====================
                JsonNode myGrades = sv01.call("STUDENT_MY_GRADES");
                boolean found760 = false;
                for (JsonNode g : myGrades) {
                    if (new BigDecimal("7.60").compareTo(new BigDecimal(g.path("score").asText("0"))) == 0) found760 = true;
                }
                check(found760, "SV01 phải thấy kết quả chính thức 7.60 qua TCP Socket.");
                check(sv03.call("STUDENT_MY_GRADES").isEmpty(), "SV03 không được thấy kết quả của SV01.");

                JsonNode bghDash = bgh.call("PROCESS_DASHBOARD", Map.of("roundId", roundId));
                check(bghDash.path("completed").asInt() == 1 && bghDash.path("total").asInt() == 2, "Dashboard BGH sai số liệu Đợt #2.");
                check(bgh.call("PROCESS_DASHBOARD", Map.of("facultyId", 2L)).path("total").asInt() == 0, "Lọc Khoa 2 bị rò rỉ dữ liệu.");
                check(bgh.call("PROCESS_DASHBOARD", Map.of("unitId", 999L)).path("total").asInt() == 0, "Lọc Đơn vị 999 bị rò rỉ dữ liệu.");
                expectError(() -> bgh.call("PROCESS_ADJUST", Map.of("dossierId", d3, "action", "CHI_DAO_BGH", "note", "Chỉ đạo thiếu hạn", "evidence", "VB")),
                        400, "BGH chỉ đạo thiếu hạn phải bị chặn.");
                bgh.call("PROCESS_ADJUST", Map.of("dossierId", d3, "action", "CHI_DAO_BGH", "note", "Đề nghị Khoa rà soát",
                        "evidence", "Văn bản BGH", "deadline", today.plusDays(7).toString()));

                // Tạo tài khoản Giáo vụ Khoa 2 (Khoa Kinh tế) kiểm tra cách ly phạm vi
                admin.call("HV_ACCOUNT_SAVE", Map.of("username", "test_gv_khoa2", "password", "Demo@12345",
                        "fullName", "Giáo vụ Khoa 2", "email", "gv2@example.invalid", "role", "GIAO_VU", "facultyId", 2L, "status", "HOAT_DONG"));
                try (AppSocketClient clerkK2 = login(port, "test_gv_khoa2")) {
                    check(clerkK2.call("PROCESS_ROUNDS").isEmpty() && clerkK2.call("PROCESS_CASES").isEmpty(),
                            "Giáo vụ Khoa 2 không được thấy đợt hoặc hồ sơ Khoa 1.");
                    check(teacher2.call("PROCESS_CASES").isEmpty(), "GV không phân công không được thấy hồ sơ.");
                    System.out.println("[BUOC 9/10] PASS - SV tra cuu ket qua 7.60 (cach ly SV khac), BGH loc Dashboard & chi dao, cach ly Khoa 2 & GV khong phan cong.");

                    // ==================== BƯỚC 10: NHÁNH SAI QUYỀN & SAI DỮ LIỆU ====================
                    // Sai quyền
                    expectError(() -> sv01.call("ROUND_STATUS", Map.of("roundId", roundId, "status", "DONG_DANG_KY")), 403, "SV đổi trạng thái đợt.");
                    expectError(() -> sv01.call("DOSSIER_DECIDE", Map.of("dossierId", d1, "approve", true, "reason", "Hack")), 403, "SV duyệt hồ sơ.");
                    expectError(() -> sv01.call("DOSSIER_VERIFY", Map.of("dossierId", d1, "passed", true, "evidence", ev1)), 403, "SV xác minh hồ sơ.");
                    expectError(() -> sv01.call("TRACKING_ACADEMIC_RECORD", Map.of("dossierId", d1, "note", "Hack")), 403, "SV ghi nhận KQ PĐT.");
                    expectError(() -> clerk.call("DOSSIER_VERIFY", Map.of("dossierId", d1, "passed", true, "evidence", ev1)), 403, "Giáo vụ xác minh học vụ.");
                    expectError(() -> clerk.call("DOSSIER_DECIDE", Map.of("dossierId", d1, "approve", true, "reason", "Hack")), 403, "Giáo vụ duyệt hồ sơ.");
                    expectError(() -> clerk.call("APPROVAL_APPROVE", Map.of("sheetId", 1L)), 403, "Giáo vụ duyệt bảng điểm.");
                    expectError(() -> clerkK2.call("ROUND_STATUS", Map.of("roundId", roundId, "status", "DONG_DANG_KY")), 400, "Khoa 2 đổi trạng thái đợt Khoa 1.");
                    expectError(() -> clerkK2.call("PROCESS_STEP", Map.of("dossierId", d1, "action", "KIEM_TRA_VONG_1", "note", "Hack", "evidence", ev1)), 400, "Khoa 2 thao tác hồ sơ Khoa 1.");

                    // Gửi trùng, thiếu minh chứng, chuyển trạng thái sai thứ tự (trên hồ sơ d4 của demo04)
                    sv04.call("DOSSIER_SUBMIT", Map.of("roundId", roundId, "organisationId", 1L, "position", "Dev", "description", "HS4"));
                    expectError(() -> sv04.call("DOSSIER_SUBMIT", Map.of("roundId", roundId, "organisationId", 1L, "position", "Trùng", "description", "")),
                            400, "Không chặn nộp hồ sơ trùng đợt.");
                    long d4 = findDossierId(sv04.call("DOSSIER_LIST"), roundId);
                    clerk.call("PROCESS_STEP", Map.of("dossierId", d4, "action", "KIEM_TRA_VONG_1", "note", "OK", "evidence", "Minh chung", "checklist", List.of("DON_DANG_KY", "MINH_CHUNG")));
                    expectError(() -> pdt.call("DOSSIER_VERIFY", Map.of("dossierId", d4, "passed", true, "result", "DAT", "evidence", "")),
                            400, "Không chặn thiếu minh chứng.");
                    expectError(() -> pdt.call("DOSSIER_VERIFY", Map.of("dossierId", d4, "passed", true, "result", "DAT", "evidence", "text-tu-go")),
                            400, "Không chặn minh chứng không phải tệp đã tải.");
                    expectError(() -> head.call("DOSSIER_DECIDE", Map.of("dossierId", d4, "approve", true, "reason", "Nhảy bước")),
                            400, "Không chặn Trưởng khoa duyệt nhảy bước.");
                    expectError(() -> clerk.call("DOSSIER_INTAKE", Map.of("dossierId", d4)),
                            400, "Không chặn chuyển đơn vị sai thứ tự.");
                    expectError(() -> clerk.call("ROUND_STATUS", Map.of("roundId", roundId, "status", "NHAP")),
                            400, "Không chặn chuyển ngược đợt về NHAP.");
                    // Kiểm tra d4 không bị nhảy bước
                    JsonNode d4After = findCase(clerk.call("PROCESS_CASES"), d4);
                    check("CHO_XAC_MINH".equals(d4After.path("process").path("values").path("stage").asText()),
                            "Hồ sơ d4 bị nhảy bước sau các lệnh lỗi!");
                    System.out.println("[BUOC 10/10] PASS - Chan sai quyen (SV/Giao vu/Khoa 2), gui trung, thieu minh chung, nhay buoc sai thu tu; trang thai giu nguyen.");
                }

                // ==================== BỔ SUNG: TRA-01..03 & CUO-03 QUA TCP SOCKET ====================
                JsonNode q = pdt.call("APPROVAL_QUEUE", Map.of("status", "CHO_DUYET"));
                check(q.size() == 1, "Hàng chờ TRA-01 phải có 1 bảng điểm.");
                long sheet1 = q.get(0).path("id").asLong();
                expectError(() -> pdt.call("APPROVAL_RETURN", Map.of("sheetId", sheet1, "reason", "  ")), 400, "Trả lại thiếu lý do.");
                pdt.call("APPROVAL_APPROVE", Map.of("sheetId", sheet1, "note", "Duyệt qua TCP"));
                pdt.call("APPROVAL_PUBLISH", Map.of("sheetId", sheet1, "note", "Công bố qua TCP"));
                check(sv01.call("APPROVAL_STUDENT_GRADES").size() == 1, "SV01 phải thấy điểm học phần đã công bố qua TCP.");

                JsonNode statsNoT = pdt.call("APPROVAL_STATS", Map.of("classId", 1L));
                check(statsNoT.path("classes").get(0).path("passRate").isNull(), "Không có ngưỡng không được tính passRate.");
                pdt.call("ROSTER_ADD", Map.of("classId", 1L, "studentCodes", List.of("SV20250002")));
                JsonNode statsWithT = pdt.call("APPROVAL_STATS", Map.of("classId", 1L, "passThreshold", new BigDecimal("5.0")));
                JsonNode c1 = statsWithT.path("classes").get(0);
                check(c1.path("totalStudents").asInt() == 2 && c1.path("gradedCount").asInt() == 1 && c1.path("ungradedCount").asInt() == 1
                        && new BigDecimal("100.00").compareTo(new BigDecimal(c1.path("passRate").asText())) == 0,
                        "TRA-03 thống kê qua TCP không khớp CUO-03 hoặc ngưỡng 5.0.");

                // ==================== KIỂM TRA ĐA LUỒNG (>= 3 CLIENT ĐỒNG THỜI) & KÍCH THƯỚC GÓI TIN ====================
                var pool = java.util.concurrent.Executors.newFixedThreadPool(4);
                try {
                    var startGate = new java.util.concurrent.CountDownLatch(1);
                    List<java.util.concurrent.Future<Boolean>> tasks = new ArrayList<>();
                    for (String acc : List.of("demo_pdt", "demo_giaovu", "demo_bgh", "demo01")) {
                        tasks.add(pool.submit(() -> {
                            try (AppSocketClient c = login(port, acc)) {
                                startGate.await();
                                for (int k = 0; k < 5; k++) {
                                    JsonNode me = c.call("AUTH_ME");
                                    if (me.path("role").asText().isBlank()) return false;
                                }
                                return true;
                            }
                        }));
                    }
                    startGate.countDown();
                    for (var f : tasks) check(f.get(15, java.util.concurrent.TimeUnit.SECONDS), "Kiểm thử 4 Client TCP đồng thời thất bại.");
                } finally {
                    pool.shutdownNow();
                }

                // Kiểm soát kích thước gói tin vượt giới hạn (> 12MB bị từ chối ở lớp giao thức)
                boolean rejectedOversized = false;
                try {
                    pdt.uploadFile("EVIDENCE_UPLOAD", Map.of("resource", "ho-so", "id", d1, "category", "KHAC"),
                            "qua-lon.bin", new byte[vn.quanlythuctap.api.SocketProtocol.MAX_FILE_BYTES + 1]);
                } catch (java.io.IOException expected) {
                    rejectedOversized = true;
                }
                check(rejectedOversized, "Không chặn gói tin tệp vượt quá giới hạn kích thước.");

                System.out.printf("TONG KET: 10/10 BUOC + 4 CLIENT DONG THOI + TRA-01..03 + CUO-03 PASS 100%% QUA TCP SOCKET | Goi chuoi: %d | Goi file: %d%n",
                        server.textPacketCount(), server.filePacketCount());
            }
        }
    }

    private static AppSocketClient login(int port, String username) throws Exception {
        AppSocketClient c = new AppSocketClient("127.0.0.1", port);
        JsonNode auth = c.call("AUTH_LOGIN", Map.of("username", username, "password", "Demo@12345"));
        c.setToken(auth.path("token").asText());
        return c;
    }

    private static Set<String> menuIds(JsonNode auth) {
        Set<String> set = new HashSet<>();
        for (JsonNode m : auth.path("menu")) set.add(m.path("id").asText());
        return set;
    }

    private static long findDossierId(JsonNode list, long roundId) {
        for (JsonNode d : list) if (d.path("roundId").asLong() == roundId) return d.path("id").asLong();
        throw new AssertionError("Không tìm thấy hồ sơ thuộc đợt " + roundId);
    }

    private static JsonNode findCase(JsonNode list, long dossierId) {
        for (JsonNode c : list) if (c.path("dossier").path("id").asLong() == dossierId) return c;
        throw new AssertionError("Không tìm thấy case cho hồ sơ " + dossierId);
    }

    @FunctionalInterface private interface ThrowingRunnable { void run() throws Exception; }

    private static void expectError(ThrowingRunnable action, int expectedCode, String msg) throws Exception {
        try {
            action.run();
        } catch (SocketClientException ex) {
            if (ex.code() == expectedCode) return;
            throw new AssertionError(msg + " (mong đợi mã " + expectedCode + ", nhận " + ex.code() + ": " + ex.getMessage() + ")");
        }
        throw new AssertionError(msg + " (không báo lỗi)");
    }

    private static void check(boolean ok, String msg) {
        if (!ok) throw new AssertionError(msg);
    }
}
