package vn.quanlythuctap.server.socket;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import vn.quanlythuctap.api.BusinessException;
import vn.quanlythuctap.api.ConflictException;
import vn.quanlythuctap.api.DocumentTypes.Draft;
import vn.quanlythuctap.api.DocumentTypes.Version;
import vn.quanlythuctap.api.AppTypes.Round;
import vn.quanlythuctap.api.AppTypes.Session;
import vn.quanlythuctap.api.SocketClientException;
import vn.quanlythuctap.api.SocketProtocol;
import vn.quanlythuctap.api.SocketProtocol.RequestPacket;
import vn.quanlythuctap.server.duyetcongbo.GradeApprovalStore;
import vn.quanlythuctap.server.duyetcongbo.GradeApprovalStore.GradeComponent;
import vn.quanlythuctap.server.duyetcongbo.GradeApprovalStore.StudentScoreInput;
import vn.quanlythuctap.server.duyetcongbo.GradeApprovalStore.SubmitSheetDraft;
import vn.quanlythuctap.server.model.*;
import vn.quanlythuctap.server.model.AcademicCatalogStore.*;
import vn.quanlythuctap.server.model.CourseClassStore.CourseClass;
import vn.quanlythuctap.server.model.CourseGradeService.Component;
import vn.quanlythuctap.server.model.CourseGradeService.RowDraft;
import vn.quanlythuctap.server.model.WorkflowPipeline.Command;
import vn.quanlythuctap.server.model.WorkflowStore.*;
import vn.quanlythuctap.server.theodoi.TrackingStore.*;

/**
 * Bộ điều phối lệnh thuần TCP Socket (không dùng HTTP/HTTPS/REST/Spring).
 * Xử lý cả gói tin chuỗi (JSON) và gói tin tệp nhị phân (upload / download).
 */
public final class SocketDispatcher {
    public record MenuItem(String id, String label) {}
    public record AuthView(String token, long accountId, String name, String role, List<MenuItem> menu) {}
    public record FilePayload(String fileName, String contentType, byte[] bytes) {}
    public record DispatchResult(boolean isFile, Object data, FilePayload file, Session authenticatedSession) {
        public static DispatchResult json(Object data, Session session) { return new DispatchResult(false, data, null, session); }
        public static DispatchResult file(String name, String contentType, byte[] bytes, Session session) {
            return new DispatchResult(true, null, new FilePayload(name, contentType, bytes), session);
        }
    }

    private static final ObjectMapper JSON = SocketProtocol.JSON;
    private static final String[] EDIT_ROLES = {"NHAN_VIEN_DAO_TAO", "PHO_PHONG_DAO_TAO", "GIAO_VU", "QUAN_TRI"};
    private static final String[] PDT_ROLES = {"NHAN_VIEN_DAO_TAO", "PHO_PHONG_DAO_TAO"};
    private static final String[] ALL_ROLES = {
            "SINH_VIEN", "GIAO_VU", "PHO_KHOA", "TRUONG_KHOA", "NHAN_VIEN_DAO_TAO",
            "PHO_PHONG_DAO_TAO", "NHAN_VIEN_CTSV", "PHO_PHONG_CTSV", "HANH_CHINH", "BAN_GIAM_HIEU",
            "GIANG_VIEN_HUONG_DAN", "DON_VI_THUC_TAP", "NGUOI_TIEP_NHAN", "NGUOI_QUAN_LY_THUC_TAP",
            "NGUOI_HUONG_DAN", "QUAN_TRI"
    };

    private final ServerContext ctx;

    public SocketDispatcher(ServerContext ctx) {
        this.ctx = ctx;
    }

    public DispatchResult dispatch(RequestPacket req) throws Exception {
        String cmd = req.command() == null ? "" : req.command().trim();
        JsonNode p = (req.payloadJson() == null || req.payloadJson().isBlank())
                ? JSON.createObjectNode() : JSON.readTree(req.payloadJson());

        // Public commands (no login required)
        if ("PING".equals(cmd)) {
            return DispatchResult.json(Map.of("status", "PONG", "mode", ctx.mode, "time", LocalDateTime.now().toString()), null);
        }
        if ("AUTH_LOGIN".equals(cmd)) {
            String username = text(p, "username");
            String password = text(p, "password");
            if (password.isEmpty()) throw new SocketClientException(401, "Thông tin đăng nhập không hợp lệ.");
            char[] pw = password.toCharArray();
            try {
                Session s = ctx.sessions.login(username, pw);
                return DispatchResult.json(authView(s), s);
            } catch (BusinessException e) {
                throw new SocketClientException(401, e.getMessage());
            } finally {
                Arrays.fill(pw, '\0');
            }
        }
        if ("PUBLIC_LOOKUP_DOSSIER".equals(cmd)) {
            String code = text(p, "mssv").trim();
            if (!code.matches("[A-Za-z0-9._-]{3,30}")) {
                throw bad("MSSV cần có từ 3 đến 30 ký tự chữ hoặc số.");
            }
            Optional<PublicDossierStatus> st = ctx.workflow.findPublicDossierByStudentCode(code);
            return DispatchResult.json(st.map(item -> Map.<String, Object>of(
                    "found", true, "roundName", item.roundName(), "status", item.status(),
                    "submittedAt", item.submittedAt() == null ? "" : item.submittedAt().toString()))
                    .orElseGet(() -> Map.of("found", false, "roundName", "", "status", "", "submittedAt", "")), null);
        }

        // All other commands require valid session token
        Session s = requireSession(req.token());

        if ("AUTH_ME".equals(cmd)) return DispatchResult.json(authView(s), s);
        if ("AUTH_LOGOUT".equals(cmd)) {
            ctx.sessions.logout(req.token());
            return DispatchResult.json(Map.of("message", "Đã đăng xuất."), null);
        }

        // Binary file commands over TCP Socket
        if ("EVIDENCE_UPLOAD".equals(cmd)) {
            String resource = text(p, "resource");
            long id = reqLong(p, "id");
            String category = text(p, "category");
            if (req.type() != SocketProtocol.REQ_FILE_UPLOAD || req.fileBytes() == null) {
                throw bad("Yêu cầu gửi gói tin tệp nhị phân (FILE_UPLOAD).");
            }
            Object asset = ctx.evidence.upload(s.accountId(), resource, id, req.fileName(), category, req.fileBytes());
            return DispatchResult.json(asset, s);
        }
        if ("EVIDENCE_DOWNLOAD".equals(cmd)) {
            String resource = text(p, "resource");
            long id = reqLong(p, "id");
            String uuid = text(p, "uuid");
            byte[] bytes = ctx.evidence.download(s.accountId(), resource, id, uuid);
            String fileName = "minh-chung-" + uuid;
            for (var asset : ctx.evidence.list(s.accountId(), resource, id)) {
                if (asset.id().equals(uuid)) { fileName = asset.filename(); break; }
            }
            return DispatchResult.file(fileName, "application/octet-stream", bytes, s);
        }
        if ("DOC_EXPORT".equals(cmd)) {
            long dossierId = reqLong(p, "dossierId");
            String type = text(p, "type");
            int revision = reqInt(p, "revision");
            Version version = ctx.documents.versions(s, dossierId).stream()
                    .filter(v -> v.type().equals(type) && v.revision() == revision)
                    .findFirst().orElseThrow(() -> new SocketClientException(404, "Không tìm thấy phiên bản văn bản."));
            byte[] bytes = JSON.writerWithDefaultPrettyPrinter().writeValueAsBytes(version);
            return DispatchResult.file("van-ban-" + dossierId + "-" + type + "-v" + revision + ".json",
                    "application/json", bytes, s);
        }

        Object result = switch (cmd) {
            // ==================== EVIDENCE LIST ====================
            case "EVIDENCE_LIST" -> ctx.evidence.list(s.accountId(), text(p, "resource"), reqLong(p, "id"));

            // ==================== ROUNDS & ELIGIBILITY ====================
            case "ROUND_LIST" -> {
                requireRole(s, "SINH_VIEN", "NHAN_VIEN_DAO_TAO", "PHO_PHONG_DAO_TAO", "GIAO_VU", "PHO_KHOA", "TRUONG_KHOA", "BAN_GIAM_HIEU", "QUAN_TRI");
                List<PlanRound> rounds = ctx.workflow.listPlanRounds(s.accountId());
                if (!s.student()) yield rounds;
                var eligibleIds = new HashSet<Long>();
                for (Round r : ctx.workflow.rounds(s.accountId())) {
                    if ("DAT".equals(r.eligibility())) eligibleIds.add(r.id());
                }
                LocalDateTime now = LocalDateTime.now();
                yield rounds.stream().filter(r -> r.status().equals("MO_DANG_KY")
                        && !now.isBefore(r.opensAt()) && !now.isAfter(r.closesAt())
                        && eligibleIds.contains(r.id())).toList();
            }
            case "ROUND_CREATE" -> {
                requireRole(s, "GIAO_VU", "QUAN_TRI");
                RoundDraft draft = JSON.treeToValue(p, RoundDraft.class);
                validateRound(draft);
                yield ctx.workflow.createPlanRound(s.accountId(), new RoundDraft(
                        draft.departmentId(), draft.name().trim(), draft.semester().trim(), draft.schoolYear().trim(),
                        draft.startDate(), draft.endDate(), draft.opensAt(), draft.closesAt(), draft.reportAt(),
                        draft.proposal() == null ? "" : draft.proposal().trim()));
            }
            case "ROUND_STATUS" -> {
                long roundId = reqLong(p, "roundId");
                String status = text(p, "status");
                if (status.isBlank()) throw bad("Thiếu trạng thái đợt.");
                if ("DA_PHE_DUYET".equals(status) || "TU_CHOI".equals(status)) requireRole(s, "TRUONG_KHOA", "QUAN_TRI");
                else requireRole(s, "NHAN_VIEN_DAO_TAO", "PHO_PHONG_DAO_TAO", "GIAO_VU", "QUAN_TRI");
                yield ctx.workflow.changePlanRoundStatus(s.accountId(), roundId, status);
            }
            case "STUDENT_LIST" -> {
                requireRole(s, "NHAN_VIEN_DAO_TAO", "PHO_PHONG_DAO_TAO", "GIAO_VU", "QUAN_TRI");
                long dept = optLong(p, "departmentId", 0L);
                yield ctx.workflow.listStudents(ctx.workflow.scopedFaculty(s.accountId(), dept));
            }
            case "DEPARTMENT_LIST" -> {
                requireRole(s, "NHAN_VIEN_DAO_TAO", "PHO_PHONG_DAO_TAO", "GIAO_VU", "PHO_KHOA", "TRUONG_KHOA", "BAN_GIAM_HIEU", "QUAN_TRI");
                yield ctx.workflow.listDepartments();
            }
            case "ELIGIBILITY_LIST" -> {
                requireRole(s, "NHAN_VIEN_DAO_TAO", "PHO_PHONG_DAO_TAO", "GIAO_VU", "QUAN_TRI");
                long roundId = reqLong(p, "roundId");
                if (ctx.workflow.listPlanRounds(s.accountId()).stream().noneMatch(r -> r.id() == roundId)) {
                    throw bad("Đợt ngoài phạm vi được phân công.");
                }
                yield ctx.workflow.listEligibility(roundId);
            }
            case "ELIGIBILITY_SAVE" -> {
                requireRole(s, "NHAN_VIEN_DAO_TAO", "PHO_PHONG_DAO_TAO", "QUAN_TRI");
                long roundId = reqLong(p, "roundId");
                long studentId = reqLong(p, "studentId");
                boolean eligible = p.path("eligible").asBoolean();
                String reason = text(p, "reason").trim();
                if (reason.isBlank()) throw bad("Nhập lý do kết luận.");
                List<CriterionDraft> criteria = parseList(p.path("criteria"), CriterionDraft.class);
                if (criteria.isEmpty() || criteria.size() > 25) throw bad("Cần nhập từ 1 đến 25 tiêu chí kèm minh chứng.");
                for (CriterionDraft c : criteria) {
                    if (c == null || blank(c.name()) || blank(c.threshold()) || blank(c.comparedValue()) || blank(c.evidence())) {
                        throw bad("Mỗi tiêu chí cần tên, ngưỡng, kết quả đối chiếu và minh chứng.");
                    }
                }
                if (eligible != criteria.stream().allMatch(CriterionDraft::passed)) {
                    throw bad("Kết luận phải khớp với kết quả các tiêu chí.");
                }
                yield ctx.workflow.saveEligibility(s.accountId(), roundId, new EligibilityDraft(studentId, eligible, reason, criteria));
            }
            case "ORG_LIST" -> List.of(ctx.workflow.organisations());
            case "ADVISOR_LIST" -> {
                requireRole(s, "SINH_VIEN", "NHAN_VIEN_DAO_TAO", "PHO_PHONG_DAO_TAO", "GIAO_VU", "TRUONG_KHOA", "QUAN_TRI");
                yield ctx.workflow.listAdvisors();
            }

            // ==================== DOSSIERS & F2 ====================
            case "DOSSIER_LIST" -> ctx.workflow.listWorkflowDossiers(s.accountId());
            case "STUDENT_MY_GRADES" -> {
                requireRole(s, "SINH_VIEN");
                List<Map<String, Object>> out = new ArrayList<>();
                for (PublishedGrade g : ctx.workflow.listPublishedGrades(s.accountId())) {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("semester", g.semester()); m.put("schoolYear", g.schoolYear());
                    m.put("roundName", g.roundName()); m.put("classCode", "");
                    m.put("score", g.score()); m.put("conclusion", g.conclusion());
                    m.put("comments", g.comments()); m.put("publishedAt", g.publishedAt());
                    m.put("components", List.of()); m.put("attendanceStatus", "CO_DIEM"); m.put("absenceReason", "");
                    out.add(m);
                }
                for (CourseGradeService.StudentResult g : ctx.courseGrades.publishedFor(s.accountId())) {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("semester", g.semester()); m.put("schoolYear", g.schoolYear());
                    m.put("roundName", g.courseName()); m.put("classCode", g.classCode());
                    m.put("score", g.score()); m.put("conclusion", "");
                    m.put("comments", g.comments()); m.put("publishedAt", g.publishedAt());
                    m.put("components", g.components()); m.put("attendanceStatus", g.attendanceStatus());
                    m.put("absenceReason", g.absenceReason());
                    out.add(m);
                }
                yield out;
            }
            case "DOSSIER_SUBMIT" -> {
                requireRole(s, "SINH_VIEN");
                long roundId = reqLong(p, "roundId");
                long orgId = optLong(p, "organisationId", 0L);
                String position = text(p, "position").trim();
                String description = text(p, "description").trim();
                Long advisorId = optNullableLong(p, "advisorAccountId");
                if (position.isBlank()) throw bad("Chọn đợt và nhập vị trí dự kiến.");
                if (advisorId != null && ctx.workflow.listAdvisors().stream().noneMatch(a -> a.accountId() == advisorId)) {
                    throw bad("GVHD không hợp lệ.");
                }
                ctx.sessions.submit(s.token(), roundId, orgId, position, description);
                if (advisorId != null) {
                    var item = ctx.workflow.listWorkflowDossiers(s.accountId()).stream()
                            .filter(d -> d.roundId() == roundId).findFirst().orElseThrow();
                    long faculty = ctx.workflow.listStudents(0).stream()
                            .filter(x -> x.accountId() == s.accountId()).findFirst().orElseThrow().departmentId();
                    ctx.workflow.pipeline().change(WorkflowPipeline.dossier(item.id()),
                            (c, old) -> WorkflowFlow.move(ctx.workflow, old, s.accountId(), "DE_NGHI_GVHD",
                                    "GIAO_VU", faculty, null, "Sinh viên đề nghị GVHD", "",
                                    Map.of("proposedAdvisor", "" + advisorId)));
                }
                yield Map.of("message", "Đã tiếp nhận hồ sơ.");
            }
            case "DOSSIER_ASSIGN_ADVISOR" -> {
                requireRole(s, "NHAN_VIEN_DAO_TAO", "PHO_PHONG_DAO_TAO", "GIAO_VU", "TRUONG_KHOA", "QUAN_TRI");
                ctx.workflow.assignAdvisor(s.accountId(), reqLong(p, "dossierId"), reqLong(p, "advisorAccountId"));
                yield Map.of("message", "Đã phân công giảng viên hướng dẫn.");
            }
            case "DOSSIER_ASSIGN_ORG" -> {
                requireRole(s, "NHAN_VIEN_DAO_TAO", "PHO_PHONG_DAO_TAO", "GIAO_VU", "TRUONG_KHOA", "QUAN_TRI");
                ctx.workflow.assignOrganisation(s.accountId(), reqLong(p, "dossierId"), reqLong(p, "organisationId"));
                yield Map.of("message", "Đã bổ sung đơn vị và chuyển hồ sơ sang chờ duyệt.");
            }
            case "DOSSIER_INTAKE" -> {
                requireRole(s, "GIAO_VU");
                ctx.workflow.receiveDossier(s.accountId(), reqLong(p, "dossierId"));
                yield Map.of("message", "Đã xác nhận tiếp nhận hồ sơ.");
            }
            case "DOSSIER_UNIT_CONTACTS" -> {
                requireRole(s, "DON_VI_THUC_TAP", "NGUOI_TIEP_NHAN", "NGUOI_QUAN_LY_THUC_TAP");
                yield ctx.workflow.listUnitContacts(s.accountId(), reqLong(p, "dossierId"));
            }
            case "DOSSIER_UNIT_DECISION" -> {
                requireRole(s, "DON_VI_THUC_TAP", "NGUOI_TIEP_NHAN", "NGUOI_QUAN_LY_THUC_TAP");
                long dossierId = reqLong(p, "dossierId");
                boolean accepted = p.path("accepted").asBoolean();
                String reason = text(p, "reason").trim();
                Long mgrId = optNullableLong(p, "managerAccountId");
                Long insId = optNullableLong(p, "instructorAccountId");
                LocalDate start = optDate(p, "startDate");
                LocalDate end = optDate(p, "endDate");
                String loc = text(p, "location").trim();
                String rules = text(p, "rules").trim();
                if (!accepted && reason.isBlank()) throw bad("Nhập lý do đơn vị chưa thể tiếp nhận.");
                if (accepted && (mgrId == null || insId == null || start == null || end == null
                        || end.isBefore(start) || loc.isBlank() || rules.isBlank())) {
                    throw bad("Khi nhận thực tập cần chọn quản lý, người hướng dẫn, thời gian, địa điểm và quy định.");
                }
                ctx.workflow.decideByHostUnit(s.accountId(), dossierId,
                        new UnitDecisionDraft(accepted, reason, mgrId, insId, start, end, loc, rules));
                yield Map.of("message", accepted ? "Đơn vị đã xác nhận tiếp nhận và phân công người phụ trách."
                        : "Đơn vị từ chối; hồ sơ đã được trả về Khoa để xử lý.");
            }
            case "DOSSIER_VERIFICATIONS" -> {
                requireRole(s, "SINH_VIEN", "NHAN_VIEN_DAO_TAO", "PHO_PHONG_DAO_TAO", "GIAO_VU",
                        "NHAN_VIEN_CTSV", "PHO_PHONG_CTSV", "PHO_KHOA", "TRUONG_KHOA", "QUAN_TRI");
                yield ctx.workflow.listDossierVerifications(s.accountId(), reqLong(p, "dossierId"));
            }
            case "DOSSIER_VERIFY" -> {
                String domain = switch (s.role()) {
                    case "NHAN_VIEN_CTSV", "PHO_PHONG_CTSV" -> "CTSV";
                    case "NHAN_VIEN_DAO_TAO", "PHO_PHONG_DAO_TAO" -> "DAO_TAO";
                    default -> throw forbidden("Vai trò hiện tại không được xác minh hồ sơ.");
                };
                long dossierId = reqLong(p, "dossierId");
                boolean passed = p.path("passed").asBoolean();
                String reason = text(p, "reason").trim();
                String evidence = text(p, "evidence").trim();
                String resultCode = p.hasNonNull("result") ? p.path("result").asText() : null;
                LocalDate deadline = optDate(p, "deadline");
                LocalDate taskDeadline = optDate(p, "taskDeadline");
                if (evidence.isBlank()) throw bad("Ghi rõ giấy tờ hoặc nội dung đã đối chiếu.");
                if (!passed && reason.isBlank()) throw bad("Nhập nội dung cần sinh viên bổ sung.");
                ctx.workflow.verifyDossier(s.accountId(), dossierId, domain,
                        new VerificationDraft(passed, reason, evidence, resultCode, deadline, taskDeadline));
                yield Map.of("message", passed ? "Đã xác nhận hồ sơ đạt yêu cầu." : "Đã xử lý kết quả xác minh.");
            }
            case "DOSSIER_SUPPLEMENT" -> {
                requireRole(s, "SINH_VIEN");
                long dossierId = reqLong(p, "dossierId");
                String pos = text(p, "position").trim();
                String desc = text(p, "description").trim();
                String ev = text(p, "evidence").trim();
                if (pos.isBlank() || ev.isBlank()) throw bad("Nhập vị trí và ghi rõ tài liệu/nội dung vừa bổ sung.");
                ctx.workflow.supplementDossier(s.accountId(), dossierId, pos, desc, ev);
                yield Map.of("message", "Đã gửi lại hồ sơ bổ sung.");
            }
            case "DOSSIER_FACULTY_REVIEW" -> {
                requireRole(s, "PHO_KHOA");
                String comment = text(p, "comment").trim();
                if (comment.isBlank()) throw bad("Nhập ý kiến rà soát chuyên môn của Khoa.");
                ctx.workflow.reviewDossier(s.accountId(), reqLong(p, "dossierId"), comment);
                yield Map.of("message", "Đã ghi nhận bước Phó khoa rà soát hồ sơ.");
            }
            case "DOSSIER_DECIDE" -> {
                requireRole(s, "TRUONG_KHOA");
                boolean approve = p.path("approve").asBoolean();
                String reason = text(p, "reason").trim();
                if (!approve && reason.isBlank()) throw bad("Nhập lý do từ chối hồ sơ.");
                ctx.sessions.decide(s.token(), reqLong(p, "dossierId"), approve, reason);
                yield Map.of("message", approve ? "Đã duyệt hồ sơ." : "Đã từ chối hồ sơ.");
            }

            // ==================== WORKFLOW PIPELINE (F1/F2/F7/F8) ====================
            case "PROCESS_CANDIDATES" -> ctx.process.candidates(s.accountId());
            case "PROCESS_PRELIMINARY" -> ctx.process.preliminary(s.accountId(), reqLong(p, "studentId"), parseCommand(p));
            case "PROCESS_CASES" -> ctx.process.cases(s.accountId());
            case "PROCESS_STEP" -> ctx.process.process(s.accountId(), reqLong(p, "dossierId"), parseCommand(p));
            case "PROCESS_FINAL_REPORT" -> ctx.process.finalReport(s.accountId(), reqLong(p, "dossierId"), parseCommand(p));
            case "PROCESS_FINAL_CHECKLIST" -> ctx.process.finalChecklist(s.accountId(), reqLong(p, "dossierId"), parseCommand(p));
            case "PROCESS_ADJUST" -> ctx.extensions.dossier(s.accountId(), reqLong(p, "dossierId"), parseCommand(p));
            case "PROCESS_ROUNDS" -> ctx.process.rounds(s.accountId());
            case "PROCESS_PLAN_STATE" -> {
                long id = reqLong(p, "roundId");
                if (ctx.process.rounds(s.accountId()).stream().noneMatch(r -> r.id() == id)) throw bad("Đợt ngoài phạm vi.");
                yield ctx.process.storePipeline().read(WorkflowPipeline.round(id));
            }
            case "PROCESS_PLAN_STEP" -> ctx.extensions.round(s.accountId(), reqLong(p, "roundId"), parseCommand(p));
            case "PROCESS_DASHBOARD" -> ctx.process.report(s.accountId(),
                    optNullableLong(p, "facultyId"), optNullableLong(p, "roundId"),
                    optNullableLong(p, "unitId"), p.hasNonNull("major") ? p.path("major").asText() : null);
            case "PROCESS_CONTACTS" -> ctx.process.contacts(s.accountId(), reqLong(p, "dossierId"));

            // ==================== DOCUMENTS (VB-01..03) ====================
            case "DOC_TEMPLATES" -> ctx.documents.templates();
            case "DOC_DOSSIERS" -> List.of(ctx.documents.dossiers(s));
            case "DOC_VERSIONS" -> ctx.documents.versions(s, reqLong(p, "dossierId"));
            case "DOC_CREATE" -> {
                long dossierId = reqLong(p, "dossierId");
                Draft draft = new Draft(text(p, "type"), text(p, "title"), text(p, "objectives"),
                        text(p, "content"), text(p, "expectedResults"), text(p, "recipient"));
                yield ctx.documents.create(s, dossierId, draft);
            }
            case "DOC_ACT" -> ctx.documents.act(s, reqLong(p, "dossierId"), text(p, "type"),
                    reqInt(p, "revision"), text(p, "action"), text(p, "detail"));

            // ==================== TRACKING & EVALUATION (TD-01..03) ====================
            case "TRACKING_PROGRESS" -> ctx.tracking.getProgressReport(s.accountId(), optNullableLong(p, "roundId"));
            case "TRACKING_ASSIGNEES" -> ctx.tracking.listTrackingAssignees(s.accountId(), reqLong(p, "dossierId"));
            case "TRACKING_HISTORY" -> ctx.tracking.listDossierHistory(s.accountId(), reqLong(p, "dossierId"));
            case "TRACKING_SCHEDULES" -> ctx.tracking.listSchedules(s.accountId(), reqLong(p, "dossierId"));
            case "TRACKING_SCHEDULE_CREATE" -> {
                requireRole(s, "NGUOI_QUAN_LY_THUC_TAP", "NGUOI_HUONG_DAN", "DON_VI_THUC_TAP", "GIANG_VIEN_HUONG_DAN", "QUAN_TRI");
                yield ctx.tracking.createSchedule(s.accountId(), reqLong(p, "dossierId"), parseSchedule(p));
            }
            case "TRACKING_SCHEDULE_UPDATE" -> {
                requireRole(s, "NGUOI_QUAN_LY_THUC_TAP", "NGUOI_HUONG_DAN", "DON_VI_THUC_TAP", "GIANG_VIEN_HUONG_DAN", "QUAN_TRI");
                yield ctx.tracking.updateSchedule(s.accountId(), reqLong(p, "scheduleId"), parseSchedule(p));
            }
            case "TRACKING_LOGS" -> ctx.tracking.listLogsAndAttendance(s.accountId(), reqLong(p, "dossierId"));
            case "TRACKING_LOG_CREATE" -> {
                requireRole(s, "SINH_VIEN");
                yield ctx.tracking.createLog(s.accountId(), reqLong(p, "dossierId"), parseLog(p, true));
            }
            case "TRACKING_LOG_UPDATE" -> {
                requireRole(s, "SINH_VIEN");
                yield ctx.tracking.updateLog(s.accountId(), reqLong(p, "logId"), parseLog(p, false));
            }
            case "TRACKING_LOG_CONFIRM" -> {
                requireRole(s, "NGUOI_HUONG_DAN", "NGUOI_QUAN_LY_THUC_TAP", "GIANG_VIEN_HUONG_DAN");
                String att = text(p, "attendanceStatus").trim();
                if (att.isBlank()) throw bad("Chọn trạng thái chuyên cần để xác nhận.");
                yield ctx.tracking.confirmLog(s.accountId(), reqLong(p, "logId"), att, text(p, "comment").trim());
            }
            case "TRACKING_INCIDENTS" -> ctx.tracking.listIncidents(s.accountId(), reqLong(p, "dossierId"));
            case "TRACKING_INCIDENT_CREATE" -> {
                String et = text(p, "eventType").trim();
                String content = text(p, "content").trim();
                if (et.isBlank() || content.isBlank()) throw bad("Cần nhập loại sự kiện và nội dung.");
                yield ctx.tracking.createIncident(s.accountId(), reqLong(p, "dossierId"),
                        new IncidentDraft(et, content, optNullableLong(p, "assigneeAccountId"), text(p, "resolution").trim()));
            }
            case "TRACKING_INCIDENT_UPDATE" -> {
                requireRole(s, "NGUOI_QUAN_LY_THUC_TAP", "NGUOI_HUONG_DAN", "DON_VI_THUC_TAP",
                        "GIANG_VIEN_HUONG_DAN", "NHAN_VIEN_CTSV", "PHO_PHONG_CTSV",
                        "GIAO_VU", "PHO_KHOA", "TRUONG_KHOA", "NHAN_VIEN_DAO_TAO", "PHO_PHONG_DAO_TAO", "QUAN_TRI");
                String st = text(p, "status").trim();
                if (st.isBlank()) throw bad("Chọn trạng thái xử lý sự cố.");
                String res = p.hasNonNull("resolution") ? p.path("resolution").asText().trim() : null;
                yield ctx.tracking.updateIncident(s.accountId(), reqLong(p, "incidentId"),
                        new IncidentUpdate(optNullableLong(p, "assigneeAccountId"), res, st));
            }
            case "TRACKING_CRITERIA_LIST" -> ctx.tracking.listRubricCriteria(s.accountId(), reqLong(p, "roundId"));
            case "TRACKING_CRITERIA_SAVE" -> {
                requireRole(s, "TRUONG_KHOA", "PHO_KHOA", "GIAO_VU", "NHAN_VIEN_DAO_TAO", "PHO_PHONG_DAO_TAO", "QUAN_TRI");
                List<RubricCriterionDraft> list = parseList(p.path("criteria"), RubricCriterionDraft.class);
                if (list.isEmpty()) throw bad("Cần nhập ít nhất 1 tiêu chí chấm điểm.");
                yield ctx.tracking.saveRubricCriteria(s.accountId(), reqLong(p, "roundId"), list);
            }
            case "TRACKING_EVALUATIONS" -> ctx.tracking.getEvaluationBundle(s.accountId(), reqLong(p, "dossierId"));
            case "TRACKING_COMMENT_SAVE" -> {
                requireRole(s, "NGUOI_HUONG_DAN", "NGUOI_QUAN_LY_THUC_TAP", "DON_VI_THUC_TAP", "GIANG_VIEN_HUONG_DAN", "QUAN_TRI");
                String gc = text(p, "generalComment").trim();
                if (gc.isBlank()) throw bad("Nhập nội dung nhận xét thực tập.");
                yield ctx.tracking.saveCommentSheet(s.accountId(), reqLong(p, "dossierId"), gc, p.path("submit").asBoolean());
            }
            case "TRACKING_SCORE_SAVE" -> {
                requireRole(s, "NGUOI_HUONG_DAN", "NGUOI_QUAN_LY_THUC_TAP", "DON_VI_THUC_TAP", "GIANG_VIEN_HUONG_DAN", "QUAN_TRI");
                List<ScoreLineDraft> lines = parseList(p.path("scores"), ScoreLineDraft.class);
                if (lines.isEmpty()) throw bad("Nhập điểm theo từng tiêu chí trước khi lưu.");
                yield ctx.tracking.saveScoreSheet(s.accountId(), reqLong(p, "dossierId"),
                        text(p, "generalComment").trim(), p.path("submit").asBoolean(), lines);
            }
            case "TRACKING_UNIT_CONFIRM" -> {
                requireRole(s, "DON_VI_THUC_TAP");
                yield ctx.tracking.unitConfirmResult(s.accountId(), reqLong(p, "dossierId"), text(p, "note").trim());
            }
            case "TRACKING_FACULTY_REVIEW" -> {
                requireRole(s, "PHO_KHOA");
                String c = text(p, "comment").trim();
                if (c.isBlank()) throw bad("Nhập ý kiến rà soát chuyên môn.");
                ctx.tracking.facultyReviewResult(s.accountId(), reqLong(p, "dossierId"), c);
                yield Map.of("message", "Đã ghi nhận ý kiến rà soát chuyên môn của Khoa.");
            }
            case "TRACKING_FACULTY_APPROVE" -> {
                requireRole(s, "TRUONG_KHOA");
                boolean app = p.path("approve").asBoolean();
                String r = text(p, "reason").trim();
                if (!app && r.isBlank()) throw bad("Nhập lý do khi trả lại kết quả thực tập.");
                yield ctx.tracking.facultyApproveResult(s.accountId(), reqLong(p, "dossierId"), app, r);
            }
            case "TRACKING_ACADEMIC_RECORD" -> {
                requireRole(s, PDT_ROLES);
                yield ctx.tracking.academicRecordResult(s.accountId(), reqLong(p, "dossierId"), text(p, "note").trim());
            }

            // ==================== ACADEMIC MANAGEMENT (HV-01..03) ====================
            case "HV_UNITS" -> { requireRole(s, EDIT_ROLES); yield ctx.catalog.listCampusUnits(); }
            case "HV_UNIT_SAVE" -> {
                requireRole(s, EDIT_ROLES);
                CampusUnitDraft d = new CampusUnitDraft(text(p, "code").trim(), text(p, "name").trim(), text(p, "type").trim());
                Long id = optNullableLong(p, "id");
                yield id == null ? ctx.catalog.createCampusUnit(d) : ctx.catalog.updateCampusUnit(id, d);
            }
            case "HV_UNIT_STATUS" -> { requireRole(s, EDIT_ROLES); yield ctx.catalog.changeCampusUnitStatus(reqLong(p, "id"), text(p, "status")); }
            case "HV_ORGS" -> { requireRole(s, EDIT_ROLES); yield ctx.workflow.listManagedOrganisations(); }
            case "HV_ORG_SAVE" -> {
                requireRole(s, EDIT_ROLES);
                OrganisationDraft d = new OrganisationDraft(text(p, "name").trim(), text(p, "address").trim(),
                        text(p, "contactName").trim(), text(p, "phone").trim());
                Long id = optNullableLong(p, "id");
                yield id == null ? ctx.workflow.createManagedOrganisation(d) : ctx.workflow.updateManagedOrganisation(id, d);
            }
            case "HV_ORG_STATUS" -> { requireRole(s, EDIT_ROLES); yield ctx.workflow.changeManagedOrganisationStatus(reqLong(p, "id"), text(p, "status")); }
            case "HV_ACCOUNTS" -> { requireRole(s, "QUAN_TRI"); yield ctx.workflow.listManagedAccounts(); }
            case "HV_ACCOUNT_SAVE" -> {
                requireRole(s, "QUAN_TRI");
                String role = text(p, "role").trim();
                if (!Arrays.asList(ALL_ROLES).contains(role)) throw bad("Vai trò không hợp lệ.");
                Long id = optNullableLong(p, "id");
                String status = p.hasNonNull("status") && !text(p, "status").isBlank() ? text(p, "status") : "HOAT_DONG";
                if (id != null && s.accountId() == id && "BI_KHOA".equals(status)) throw bad("Không thể tự khóa tài khoản đang đăng nhập.");
                AccountDraft d = new AccountDraft(text(p, "username").trim(), text(p, "password"), text(p, "fullName").trim(),
                        text(p, "email").trim(), role, optNullableLong(p, "facultyId"), optNullableLong(p, "internshipUnitId"), status);
                yield id == null ? ctx.workflow.createManagedAccount(d) : ctx.workflow.updateManagedAccount(id, d);
            }
            case "HV_STUDENTS" -> {
                requireRole(s, EDIT_ROLES);
                long faculty = ctx.workflow.scopedFaculty(s.accountId(), optLong(p, "facultyId", 0L));
                yield ctx.workflow.listStudentProfiles(p.hasNonNull("q") ? text(p, "q") : null, faculty <= 0 ? null : faculty);
            }
            case "HV_STUDENT_SAVE" -> {
                requireRole(s, EDIT_ROLES);
                long facultyId = reqLong(p, "facultyId");
                ctx.workflow.requireFacultyScope(s.accountId(), facultyId);
                StudentDraft d = new StudentDraft(text(p, "username").trim(), text(p, "password"), text(p, "fullName").trim(),
                        text(p, "email").trim(), text(p, "studentCode").trim(), facultyId, text(p, "className").isBlank() ? text(p, "studentClass").trim() : text(p, "className").trim(),
                        text(p, "major").trim(), optDate(p, "birthDate"),
                        p.hasNonNull("studyStatus") ? text(p, "studyStatus") : "DANG_HOC");
                Long id = optNullableLong(p, "id");
                yield id == null ? ctx.workflow.createStudentProfile(d) : ctx.workflow.updateStudentProfile(id, d);
            }

            // ==================== CATALOG, CLASSES & ROSTER (CUO-01..03) ====================
            case "CATALOG_SEMESTERS" -> ctx.catalog.listSemesters();
            case "CATALOG_SEMESTER_SAVE" -> {
                requireRole(s, EDIT_ROLES);
                SemesterDraft d = JSON.treeToValue(p, SemesterDraft.class);
                Long id = optNullableLong(p, "id");
                yield id == null ? ctx.catalog.createSemester(d) : ctx.catalog.updateSemester(id, d);
            }
            case "CATALOG_SEMESTER_STATUS" -> { requireRole(s, EDIT_ROLES); yield ctx.catalog.changeSemesterStatus(reqLong(p, "id"), text(p, "status")); }
            case "CATALOG_COURSES" -> ctx.catalog.listCourses();
            case "CATALOG_COURSE_SAVE" -> {
                requireRole(s, EDIT_ROLES);
                CourseDraft d = new CourseDraft(text(p, "code").trim(), text(p, "name").trim(),
                        p.path("credits").asInt(), reqLong(p, "facultyId"));
                Long id = optNullableLong(p, "id");
                yield id == null ? ctx.catalog.createCourse(d) : ctx.catalog.updateCourse(id, d);
            }
            case "CATALOG_COURSE_STATUS" -> { requireRole(s, EDIT_ROLES); yield ctx.catalog.changeCourseStatus(reqLong(p, "id"), text(p, "status")); }
            case "CATALOG_FACULTIES" -> ctx.catalog.listFaculties();
            case "CATALOG_FACULTY_SAVE" -> {
                requireRole(s, EDIT_ROLES);
                FacultyDraft d = new FacultyDraft(text(p, "code").trim(), text(p, "name").trim());
                Long id = optNullableLong(p, "id");
                yield id == null ? ctx.catalog.createFaculty(d) : ctx.catalog.updateFaculty(id, d);
            }
            case "CATALOG_FACULTY_STATUS" -> { requireRole(s, EDIT_ROLES); yield ctx.catalog.changeFacultyStatus(reqLong(p, "id"), text(p, "status")); }
            case "CLASS_LIST" -> {
                requireClassViewer(s);
                Long assigned = "GIANG_VIEN_HUONG_DAN".equals(s.role()) ? s.accountId() : null;
                yield ctx.courseClasses.list(optNullableLong(p, "hocKyId"), optNullableLong(p, "hocPhanId"),
                        optNullableLong(p, "khoaId"), optNullableLong(p, "giangVienId"), text(p, "q"), assigned);
            }
            case "CLASS_DETAIL" -> {
                requireClassViewer(s);
                CourseClass cc = requireClass(reqLong(p, "id"));
                if ("GIANG_VIEN_HUONG_DAN".equals(s.role()) && (cc.teacher() == null || cc.teacher().accountId() != s.accountId())) {
                    throw forbidden("Bạn không được xem lớp học phần chưa được phân công cho mình.");
                }
                yield cc;
            }
            case "CLASS_SAVE" -> {
                requireRole(s, EDIT_ROLES);
                CourseClassStore.Draft d = new CourseClassStore.Draft(text(p, "code").trim(), reqLong(p, "hocKyId"), reqLong(p, "hocPhanId"));
                Long id = optNullableLong(p, "id");
                yield id == null ? ctx.courseClasses.create(d) : ctx.courseClasses.update(id, d);
            }
            case "CLASS_ASSIGN_TEACHER" -> {
                requireRole(s, EDIT_ROLES);
                yield ctx.courseClasses.assignTeacher(reqLong(p, "id"), optNullableLong(p, "giangVienId"));
            }
            case "CLASS_STATUS" -> {
                requireRole(s, EDIT_ROLES);
                yield ctx.courseClasses.changeStatus(reqLong(p, "id"), text(p, "status"));
            }
            case "CLASS_TEACHERS" -> { requireRole(s, EDIT_ROLES); yield ctx.courseClasses.listTeachers(); }
            case "ROSTER_LIST" -> {
                requireClassViewer(s);
                boolean include = p.path("includeDaRut").asBoolean(false);
                if (include) requireRole(s, EDIT_ROLES);
                long classId = reqLong(p, "classId");
                CourseClass cc = requireClass(classId);
                if ("GIANG_VIEN_HUONG_DAN".equals(s.role()) && (cc.teacher() == null || cc.teacher().accountId() != s.accountId())) {
                    throw forbidden("Bạn không được xem danh sách sinh viên của lớp chưa được phân công cho mình.");
                }
                yield ctx.classRoster.list(classId, include);
            }
            case "ROSTER_ADD" -> {
                requireRole(s, EDIT_ROLES);
                long classId = reqLong(p, "classId");
                requireClass(classId);
                List<String> codes = parseList(p.path("studentCodes"), String.class);
                yield ctx.classRoster.addStudents(classId, codes);
            }
            case "ROSTER_STATUS" -> {
                requireRole(s, EDIT_ROLES);
                long classId = reqLong(p, "classId");
                requireClass(classId);
                yield ctx.classRoster.changeStatus(classId, reqLong(p, "studentId"), text(p, "status"));
            }

            // ==================== COURSE GRADES (HAI-01..03) ====================
            case "COURSE_GRADE_GET" -> {
                long classId = reqLong(p, "classId");
                CourseClass cc = requireClass(classId);
                if ("GIANG_VIEN_HUONG_DAN".equals(s.role())) requireAssignedTeacher(s, cc);
                else requireRole(s, PDT_ROLES);
                yield ctx.courseGrades.get(classId);
            }
            case "COURSE_GRADE_CONFIGURE" -> {
                long classId = reqLong(p, "classId");
                requireAssignedTeacher(s, requireClass(classId));
                List<Component> comps = parseList(p.path("components"), Component.class);
                yield ctx.courseGrades.configure(s.accountId(), classId, reqLong(p, "revision"), comps);
            }
            case "COURSE_GRADE_DRAFT" -> {
                long classId = reqLong(p, "classId");
                requireAssignedTeacher(s, requireClass(classId));
                List<RowDraft> rows = parseList(p.path("rows"), RowDraft.class);
                yield ctx.courseGrades.saveDraft(s.accountId(), classId, reqLong(p, "revision"), rows);
            }
            case "COURSE_GRADE_SUBMIT" -> {
                long classId = reqLong(p, "classId");
                requireAssignedTeacher(s, requireClass(classId));
                yield ctx.courseGrades.submit(s.accountId(), classId, reqLong(p, "revision"));
            }
            case "COURSE_GRADE_PENDING" -> { requireRole(s, PDT_ROLES); yield ctx.courseGrades.pending(); }
            case "COURSE_GRADE_DECIDE" -> {
                requireRole(s, PDT_ROLES);
                yield ctx.courseGrades.decide(s.accountId(), reqLong(p, "classId"), reqLong(p, "revision"),
                        p.path("approve").asBoolean(), text(p, "reason"));
            }
            case "COURSE_GRADE_PUBLISH" -> {
                requireRole(s, PDT_ROLES);
                yield ctx.courseGrades.publish(s.accountId(), reqLong(p, "classId"), reqLong(p, "revision"));
            }
            case "COURSE_GRADE_STATS" -> {
                requireRole(s, PDT_ROLES);
                long classId = reqLong(p, "classId");
                requireClass(classId);
                yield ctx.courseGrades.stats(classId, optDecimal(p, "nguongDat"));
            }
            case "COURSE_GRADE_SEMESTER_STATS" -> {
                requireRole(s, PDT_ROLES);
                long semesterId = reqLong(p, "semesterId");
                BigDecimal threshold = optDecimal(p, "nguongDat");
                var rows = new ArrayList<CourseGradeService.Stats>();
                for (var c : ctx.courseClasses.list(semesterId, null, null, null, "", null)) {
                    rows.add(ctx.courseGrades.stats(c.id(), threshold));
                }
                int total = rows.stream().mapToInt(CourseGradeService.Stats::totalStudents).sum();
                int withGrade = rows.stream().mapToInt(CourseGradeService.Stats::withGrade).sum();
                int without = rows.stream().mapToInt(CourseGradeService.Stats::withoutGrade).sum();
                int excused = rows.stream().mapToInt(CourseGradeService.Stats::excusedAbsent).sum();
                int passed = rows.stream().mapToInt(CourseGradeService.Stats::passed).sum();
                var res = new LinkedHashMap<String, Object>();
                res.put("semesterId", semesterId); res.put("classes", rows);
                res.put("totalStudents", total); res.put("withGrade", withGrade);
                res.put("withoutGrade", without); res.put("excusedAbsent", excused);
                res.put("passed", passed); res.put("passingThreshold", threshold);
                res.put("passRate", threshold == null || withGrade == 0 ? null
                        : BigDecimal.valueOf(passed * 100L).divide(BigDecimal.valueOf(withGrade), 2, RoundingMode.HALF_UP));
                yield res;
            }
            case "COURSE_GRADE_HISTORY" -> {
                long classId = reqLong(p, "classId");
                CourseClass cc = requireClass(classId);
                if ("GIANG_VIEN_HUONG_DAN".equals(s.role())) requireAssignedTeacher(s, cc);
                else requireRole(s, PDT_ROLES);
                yield ctx.courseGrades.history(classId);
            }

            // ==================== HAI GRADING (HAI-01..03 TÍCH HỢP SERVER TRUNG TÂM) ====================
            case "HAI_GROUPS" -> ctx.haiGrades.groups(s);
            case "HAI_VIEW" -> ctx.haiGrades.view(s, reqLong(p, "roundId"));
            case "HAI_PREVIEW" -> ctx.haiGrades.preview(s, reqLong(p, "roundId"));
            case "HAI_SUBMIT" -> ctx.haiGrades.submit(s, reqLong(p, "roundId"), reqLong(p, "revision"));
            case "HAI_CONFIGURE" -> {
                String raw = text(p, "componentsJson");
                List<vn.quanlythuctap.api.GradeTypes.Component> comps;
                try {
                    comps = JSON.readValue(raw, new com.fasterxml.jackson.core.type.TypeReference<List<vn.quanlythuctap.api.GradeTypes.Component>>() {});
                } catch (Exception ex) {
                    throw bad("Dữ liệu cấu hình thành phần không đúng định dạng JSON.");
                }
                yield ctx.haiGrades.configure(s, reqLong(p, "roundId"), reqLong(p, "revision"), comps);
            }
            case "HAI_SAVE" -> {
                String raw = text(p, "rowsJson");
                List<vn.quanlythuctap.api.GradeTypes.DraftRow> rows;
                try {
                    rows = JSON.readValue(raw, new com.fasterxml.jackson.core.type.TypeReference<List<vn.quanlythuctap.api.GradeTypes.DraftRow>>() {});
                } catch (Exception ex) {
                    throw bad("Dữ liệu bảng điểm nháp không đúng định dạng JSON.");
                }
                yield ctx.haiGrades.save(s, reqLong(p, "roundId"), reqLong(p, "revision"), rows);
            }

            // ==================== GRADE APPROVAL & PUBLISHING (TRA-01..03) ====================
            case "APPROVAL_QUEUE" -> {
                requireRole(s, "NHAN_VIEN_DAO_TAO", "PHO_PHONG_DAO_TAO", "GIANG_VIEN_HUONG_DAN",
                        "TRUONG_KHOA", "PHO_KHOA", "GIAO_VU", "BAN_GIAM_HIEU", "QUAN_TRI");
                String st = p.hasNonNull("status") && !text(p, "status").isBlank() ? text(p, "status") : "ALL";
                yield ctx.gradeApproval.listSheets(s.accountId(), s.role(), st,
                        optNullableLong(p, "semesterId"), optNullableLong(p, "classId"));
            }
            case "APPROVAL_DETAIL" -> {
                requireRole(s, "NHAN_VIEN_DAO_TAO", "PHO_PHONG_DAO_TAO", "GIANG_VIEN_HUONG_DAN",
                        "TRUONG_KHOA", "PHO_KHOA", "GIAO_VU", "BAN_GIAM_HIEU", "QUAN_TRI");
                yield ctx.gradeApproval.getSheetDetail(s.accountId(), s.role(), reqLong(p, "sheetId"));
            }
            case "APPROVAL_SUBMIT" -> {
                requireRole(s, "GIANG_VIEN_HUONG_DAN");
                List<GradeComponent> comps = parseList(p.path("components"), GradeComponent.class);
                List<StudentScoreInput> rows = parseList(p.path("rows"), StudentScoreInput.class);
                yield ctx.gradeApproval.submitForApproval(s.accountId(), s.role(),
                        new SubmitSheetDraft(reqLong(p, "classId"), comps, rows, text(p, "note").trim()));
            }
            case "APPROVAL_APPROVE" -> {
                requireRole(s, PDT_ROLES);
                yield ctx.gradeApproval.approveSheet(s.accountId(), s.role(), reqLong(p, "sheetId"), text(p, "note").trim());
            }
            case "APPROVAL_RETURN" -> {
                requireRole(s, PDT_ROLES);
                String reason = text(p, "reason").trim();
                if (reason.isBlank()) throw bad("Khi trả lại bảng điểm bắt buộc phải nhập lý do.");
                yield ctx.gradeApproval.returnSheet(s.accountId(), s.role(), reqLong(p, "sheetId"), reason);
            }
            case "APPROVAL_PUBLISH" -> {
                requireRole(s, PDT_ROLES);
                yield ctx.gradeApproval.publishSheet(s.accountId(), s.role(), reqLong(p, "sheetId"), text(p, "note").trim());
            }
            case "APPROVAL_HISTORY" -> {
                requireRole(s, "NHAN_VIEN_DAO_TAO", "PHO_PHONG_DAO_TAO", "GIANG_VIEN_HUONG_DAN",
                        "TRUONG_KHOA", "PHO_KHOA", "GIAO_VU", "BAN_GIAM_HIEU", "QUAN_TRI");
                yield ctx.gradeApproval.listSheetHistory(s.accountId(), s.role(), reqLong(p, "sheetId"));
            }
            case "APPROVAL_CLASS_HISTORY" -> {
                requireRole(s, "NHAN_VIEN_DAO_TAO", "PHO_PHONG_DAO_TAO", "GIANG_VIEN_HUONG_DAN",
                        "TRUONG_KHOA", "PHO_KHOA", "GIAO_VU", "BAN_GIAM_HIEU", "QUAN_TRI");
                yield ctx.gradeApproval.listClassHistory(s.accountId(), s.role(), reqLong(p, "classId"));
            }
            case "APPROVAL_PUBLISHED" -> {
                requireRole(s, "NHAN_VIEN_DAO_TAO", "PHO_PHONG_DAO_TAO", "GIANG_VIEN_HUONG_DAN",
                        "TRUONG_KHOA", "PHO_KHOA", "GIAO_VU", "BAN_GIAM_HIEU", "QUAN_TRI");
                yield ctx.gradeApproval.listPublishedSheets(s.accountId(), s.role(),
                        optNullableLong(p, "semesterId"), optNullableLong(p, "classId"));
            }
            case "APPROVAL_STUDENT_GRADES" -> {
                requireRole(s, "SINH_VIEN");
                yield ctx.gradeApproval.listStudentPublishedGrades(s.accountId());
            }
            case "APPROVAL_STATS" -> {
                requireRole(s, "NHAN_VIEN_DAO_TAO", "PHO_PHONG_DAO_TAO", "GIANG_VIEN_HUONG_DAN",
                        "TRUONG_KHOA", "PHO_KHOA", "GIAO_VU", "BAN_GIAM_HIEU", "QUAN_TRI");
                BigDecimal threshold = optDecimal(p, "passThreshold");
                if (threshold != null && (threshold.compareTo(BigDecimal.ZERO) < 0 || threshold.compareTo(BigDecimal.TEN) > 0)) {
                    throw bad("Ngưỡng đạt phải nằm trong khoảng từ 0 đến 10.");
                }
                yield ctx.gradeApproval.getStatistics(s.accountId(), s.role(),
                        optNullableLong(p, "semesterId"), optNullableLong(p, "classId"), threshold);
            }

            default -> throw new SocketClientException(404, "Lệnh TCP không tồn tại: " + cmd);
        };
        return DispatchResult.json(result, s);
    }

    private Session requireSession(String token) throws Exception {
        if (token == null || token.isBlank()) throw new SocketClientException(401, "Cần đăng nhập để tiếp tục.");
        try {
            return ctx.sessions.currentSession(token.trim());
        } catch (BusinessException e) {
            throw new SocketClientException(401, e.getMessage());
        }
    }

    private CourseClass requireClass(long classId) throws SQLException, SocketClientException {
        CourseClass cc = ctx.courseClasses.find(classId);
        if (cc == null) throw new SocketClientException(404, "Không tìm thấy lớp học phần.");
        return cc;
    }

    private void requireClassViewer(Session s) throws SocketClientException {
        if ("GIANG_VIEN_HUONG_DAN".equals(s.role())) return;
        requireRole(s, EDIT_ROLES);
    }

    private void requireAssignedTeacher(Session s, CourseClass cc) throws SocketClientException {
        if (!"GIANG_VIEN_HUONG_DAN".equals(s.role())) {
            requireRole(s, PDT_ROLES);
        } else if (cc.teacher() == null || cc.teacher().accountId() != s.accountId()) {
            throw forbidden("Bạn chỉ được nhập điểm lớp học phần được phân công.");
        }
    }

    private static void requireRole(Session s, String... roles) throws SocketClientException {
        for (String r : roles) if (r.equals(s.role())) return;
        throw forbidden("Vai trò hiện tại không được phép thực hiện thao tác này.");
    }

    private static SocketClientException bad(String msg) { return new SocketClientException(400, msg); }
    private static SocketClientException forbidden(String msg) { return new SocketClientException(403, msg); }
    private static boolean blank(String s) { return s == null || s.isBlank(); }

    private static String text(JsonNode p, String field) {
        return p != null && p.hasNonNull(field) ? p.path(field).asText("") : "";
    }

    private static long reqLong(JsonNode p, String field) throws SocketClientException {
        if (p == null || !p.hasNonNull(field)) throw bad("Thiếu tham số bắt buộc: " + field);
        return p.path(field).asLong();
    }

    private static int reqInt(JsonNode p, String field) throws SocketClientException {
        if (p == null || !p.hasNonNull(field)) throw bad("Thiếu tham số bắt buộc: " + field);
        return p.path(field).asInt();
    }

    private static long optLong(JsonNode p, String field, long fallback) {
        return p != null && p.hasNonNull(field) ? p.path(field).asLong(fallback) : fallback;
    }

    private static Long optNullableLong(JsonNode p, String field) {
        if (p == null || !p.hasNonNull(field)) return null;
        String s = p.path(field).asText("");
        if (s.isBlank()) return null;
        return p.path(field).asLong();
    }

    private static BigDecimal optDecimal(JsonNode p, String field) {
        if (p == null || !p.hasNonNull(field)) return null;
        String s = p.path(field).asText("");
        if (s.isBlank()) return null;
        return new BigDecimal(s);
    }

    private static LocalDate optDate(JsonNode p, String field) {
        String s = text(p, field).trim();
        return s.isEmpty() ? null : LocalDate.parse(s);
    }

    private static LocalDateTime optDateTime(JsonNode p, String field) {
        String s = text(p, field).trim();
        return s.isEmpty() ? null : LocalDateTime.parse(s);
    }

    private static <T> List<T> parseList(JsonNode node, Class<T> type) throws Exception {
        if (node == null || !node.isArray()) return List.of();
        List<T> out = new ArrayList<>();
        for (JsonNode item : node) out.add(JSON.treeToValue(item, type));
        return out;
    }

    private static Command parseCommand(JsonNode p) throws Exception {
        JsonNode src = p.hasNonNull("command") ? p.path("command") : p;
        Map<String, String> data = new LinkedHashMap<>();
        if (src.hasNonNull("data") && src.path("data").isObject()) {
            var it = src.path("data").fields();
            while (it.hasNext()) {
                var e = it.next();
                data.put(e.getKey(), e.getValue().asText(""));
            }
        }
        return new Command(
                text(src, "action"), text(src, "note"), text(src, "evidence"),
                text(src, "result"), text(src, "deadline"),
                parseList(src.path("checklist"), String.class), data);
    }

    private static ScheduleDraft parseSchedule(JsonNode p) throws SocketClientException {
        LocalDate start = optDate(p, "startDate"), end = optDate(p, "endDate");
        String task = text(p, "task").trim(), deliv = text(p, "expectedDeliverable").trim();
        if (start == null || end == null || task.isBlank() || deliv.isBlank()) {
            throw bad("Cần nhập ngày bắt đầu, ngày kết thúc, nhiệm vụ và sản phẩm dự kiến.");
        }
        if (end.isBefore(start)) throw bad("Ngày kết thúc không được trước ngày bắt đầu.");
        String status = text(p, "status").trim();
        return new ScheduleDraft(start, end, task, deliv, status.isEmpty() ? "DU_KIEN" : status);
    }

    private static LogDraft parseLog(JsonNode p, boolean requireKey) throws SocketClientException {
        String content = text(p, "content").trim(), result = text(p, "result").trim();
        if (content.isBlank() || result.isBlank()) throw bad("Cần nhập nội dung công việc và kết quả thực hiện.");
        long scheduleId = optLong(p, "scheduleId", 0L);
        LocalDate date = optDate(p, "date");
        if (requireKey && (scheduleId <= 0 || date == null)) throw bad("Cần chọn mục lịch biểu và ngày ghi nhật ký.");
        LocalDateTime in = optDateTime(p, "checkIn"), out = optDateTime(p, "checkOut");
        if (in != null && out != null && out.isBefore(in)) throw bad("Giờ ra không được trước giờ vào.");
        return new LogDraft(scheduleId, date, content, result, in, out, text(p, "evidence").trim());
    }

    private static void validateRound(RoundDraft draft) throws SocketClientException {
        if (draft == null || draft.departmentId() <= 0 || blank(draft.name()) || blank(draft.semester())
                || blank(draft.schoolYear()) || draft.startDate() == null || draft.endDate() == null
                || draft.opensAt() == null || draft.closesAt() == null || draft.reportAt() == null) {
            throw bad("Thiếu thông tin kế hoạch hoặc đợt.");
        }
        if (draft.endDate().isBefore(draft.startDate()) || draft.closesAt().isBefore(draft.opensAt())) {
            throw bad("Ngày kết thúc phải sau ngày bắt đầu.");
        }
        if (draft.reportAt().toLocalDate().isBefore(draft.startDate())) {
            throw bad("Lịch báo cáo không được trước ngày bắt đầu thực tập.");
        }
    }

    public static AuthView authView(Session s) {
        return new AuthView(s.token(), s.accountId(), s.name(), s.role(), menuFor(s.role()));
    }

    public static List<MenuItem> menuFor(String role) {
        var base = switch (role) {
            case "SINH_VIEN" -> List.of(
                    new MenuItem("results", "Điểm và nhận xét"),
                    new MenuItem("registration", "Đăng ký thực tập"),
                    new MenuItem("my-dossiers", "Hồ sơ của tôi"),
                    new MenuItem("documents", "Văn bản và ký duyệt"));
            case "GIANG_VIEN_HUONG_DAN" -> List.of(
                    new MenuItem("assigned", "Hồ sơ được phân công"),
                    new MenuItem("course-grades", "Nhập điểm học phần"),
                    new MenuItem("documents", "Văn bản và ký duyệt"));
            case "NGUOI_HUONG_DAN" -> List.of(
                    new MenuItem("assigned", "Hồ sơ được phân công"),
                    new MenuItem("documents", "Văn bản và ký duyệt"));
            case "DON_VI_THUC_TAP", "NGUOI_TIEP_NHAN", "NGUOI_QUAN_LY_THUC_TAP" -> List.of(
                    new MenuItem("unit-intake", "Tiếp nhận thực tập"));
            case "TRUONG_KHOA" -> List.of(
                    new MenuItem("review", "Duyệt hồ sơ"),
                    new MenuItem("missing-unit", "Hồ sơ thiếu đơn vị"),
                    new MenuItem("rounds", "Duyệt đợt"),
                    new MenuItem("documents", "Văn bản và ký duyệt"));
            case "PHO_KHOA" -> List.of(
                    new MenuItem("review", "Rà soát hồ sơ chuyên môn"),
                    new MenuItem("monitoring", "Theo dõi hồ sơ"));
            case "NHAN_VIEN_DAO_TAO", "GIAO_VU", "PHO_PHONG_DAO_TAO" -> List.of(
                    new MenuItem("rounds", "Kế hoạch và đợt"),
                    new MenuItem("eligibility", "Xét điều kiện"),
                    new MenuItem("intake", "Tiếp nhận và phân công"),
                    new MenuItem("academic-units", "Đơn vị học vụ"),
                    new MenuItem("internship-units", "Đơn vị thực tập"),
                    new MenuItem("students", "Hồ sơ sinh viên"),
                    new MenuItem("course-classes", "Danh mục & Lớp học phần"),
                    new MenuItem("grade-review", "Duyệt và công bố điểm"),
                    new MenuItem("grade-stats", "Thống kê điểm"),
                    new MenuItem("documents", "Văn bản và ký duyệt"));
            case "NHAN_VIEN_CTSV", "PHO_PHONG_CTSV" -> List.of(
                    new MenuItem("monitoring", "Theo dõi hồ sơ"),
                    new MenuItem("documents", "Văn bản và ký duyệt"));
            case "HANH_CHINH" -> List.of(
                    new MenuItem("documents", "Đóng dấu và phát hành văn bản"));
            case "BAN_GIAM_HIEU" -> List.of(
                    new MenuItem("executive", "Điều hành toàn trường"));
            case "QUAN_TRI" -> List.of(
                    new MenuItem("rounds", "Kế hoạch và đợt"),
                    new MenuItem("eligibility", "Xét điều kiện"),
                    new MenuItem("intake", "Tiếp nhận và phân công"),
                    new MenuItem("monitoring", "Theo dõi hồ sơ"),
                    new MenuItem("academic-units", "Đơn vị học vụ"),
                    new MenuItem("internship-units", "Đơn vị thực tập"),
                    new MenuItem("accounts", "Tài khoản và vai trò"),
                    new MenuItem("students", "Hồ sơ sinh viên"),
                    new MenuItem("course-classes", "Danh mục & Lớp học phần"),
                    new MenuItem("grade-review", "Duyệt và công bố điểm"),
                    new MenuItem("documents", "Văn bản và ký duyệt"));
            default -> List.of(new MenuItem("my-dossiers", "Hồ sơ"));
        };
        var menu = new ArrayList<>(base);
        if (List.of("GIAO_VU", "PHO_KHOA", "TRUONG_KHOA", "BAN_GIAM_HIEU", "NHAN_VIEN_DAO_TAO", "PHO_PHONG_DAO_TAO").contains(role)) {
            menu.add(new MenuItem("school-plans", "Kế hoạch và phê duyệt cấp trường"));
        }
        if (!"HANH_CHINH".equals(role)) {
            menu.add(new MenuItem("workflow-process", "Luồng hồ sơ và bàn giao"));
        }
        if (List.of("GIAO_VU", "PHO_KHOA", "TRUONG_KHOA", "NHAN_VIEN_DAO_TAO", "PHO_PHONG_DAO_TAO",
                "NHAN_VIEN_CTSV", "PHO_PHONG_CTSV", "QUAN_TRI").contains(role)) {
            menu.add(new MenuItem("preliminary", "Đề xuất và xét sơ bộ"));
        }
        if (!List.of("HANH_CHINH", "BAN_GIAM_HIEU").contains(role)) {
            menu.add(new MenuItem("tracking", "Theo dõi và đánh giá"));
        }
        if ("GIAO_VU".equals(role)) {
            menu.removeIf(item -> List.of("grade-review", "grade-stats", "eligibility").contains(item.id()));
        }
        return List.copyOf(menu);
    }
}
