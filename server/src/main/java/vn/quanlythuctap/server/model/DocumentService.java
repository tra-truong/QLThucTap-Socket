package vn.quanlythuctap.server.model;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.SQLException;
import java.time.*;
import java.util.*;
import vn.quanlythuctap.api.BusinessException;
import vn.quanlythuctap.api.DocumentTypes.*;
import vn.quanlythuctap.api.AppTypes.Session;
import vn.quanlythuctap.server.model.WorkflowStore.DossierItem;

/** VB-01..03 business rules, independent of the Socket transport and Swing UI. */
public final class DocumentService {
    private final WorkflowStore store;
    private final DocumentRepository repository;
    private static final Set<String> CTSV = Set.of("NHAN_VIEN_CTSV", "PHO_PHONG_CTSV");
    public DocumentService(WorkflowStore store, DocumentRepository repository) {
        this.store = store; this.repository = repository;
    }
    public List<Template> templates() {
        return List.of(new Template("DE_CUONG", "Mẫu đề cương thực tập", "Đề cương thực tập",
                "Kiến thức, kỹ năng và mục tiêu cần đạt.", "1. Thông tin đơn vị và vị trí thực tập\n2. Công việc thực hiện\n3. Tiến độ từng tuần\n4. Phương pháp thực hiện",
                "Sản phẩm bàn giao, báo cáo và tiêu chí hoàn thành."),
                new Template("QUYET_DINH","Mẫu quyết định thực tập","Quyết định cho đi thực tập","","Quyết định theo danh sách đã được Khoa phê duyệt.",""),
                new Template("GIAY_GIOI_THIEU", "Mẫu giấy giới thiệu", "Giấy giới thiệu thực tập", "",
                        "Kính gửi: ...\nNhà trường giới thiệu sinh viên ... đến thực tập tại ...\nThời gian thực tập: ...\nKính đề nghị đơn vị hỗ trợ và xác nhận khi hoàn thành.", ""));
    }
    public vn.quanlythuctap.api.AppTypes.Dossier[] dossiers(Session actor) throws SQLException {
        return store.listWorkflowDossiers(actor.accountId()).stream().map(d ->
                new vn.quanlythuctap.api.AppTypes.Dossier(d.id(), d.studentName(), d.roundName(),
                        d.organisationName(), d.position(), d.description(), d.status()))
                .toArray(vn.quanlythuctap.api.AppTypes.Dossier[]::new);
    }
    public List<Version> versions(Session actor, long dossier) throws SQLException, BusinessException {
        visible(actor, dossier); return repository.read(dossier);
    }
    public Version create(Session actor, long dossier, Draft raw) throws SQLException, BusinessException {
        DossierItem item = visible(actor, dossier);
        if (raw == null || !Set.of("DE_CUONG", "GIAY_GIOI_THIEU","QUYET_DINH").contains(Objects.toString(raw.type(), "")))
            throw error("Loại văn bản không hợp lệ.");
        if (raw.type().equals("DE_CUONG")) {
            if (!(actor.role().equals("SINH_VIEN") && item.studentAccountId() == actor.accountId()))
                throw error("Chỉ sinh viên sở hữu hồ sơ được tạo phiên bản đề cương.");
        } else {
            requireClerical(actor);
            if (item.organisationId() == null || !Set.of("CHO_TIEP_NHAN", "DA_TIEP_NHAN", "DANG_THUC_TAP", "HOAN_THANH").contains(item.status()))
                throw error("Chỉ tạo giấy giới thiệu khi hồ sơ đã được duyệt và có đơn vị thực tập.");
        }
        int copies=raw.copies()==null?1:raw.copies();if(copies<1||copies>100)throw error("Số lượng bản từ 1 đến 100.");
        var round=store.listPlanRounds(actor.accountId()).stream().filter(r->r.id()==item.roundId()).findFirst().orElse(null);
        String official=raw.type().equals("DE_CUONG")?"":"Hồ sơ #"+dossier+" · "+item.studentCode()+" · "+item.studentName()+"\nĐơn vị: "+item.organisationName()+"\nĐợt: "+item.roundName()+"\nThời gian: "+(round==null?"":round.startDate()+" – "+round.endDate())+"\nSố bản: "+copies+"\nPhụ lục: "+(raw.appendices()==null?"":raw.appendices())+"\n\n";
        Draft draft = new Draft(raw.type(), field(raw.title(), "Tiêu đề", 200, true),
                field(raw.objectives(), "Mục tiêu", 10000, raw.type().equals("DE_CUONG")),
                official+field(raw.content(), "Nội dung", 20000, true),
                field(raw.expectedResults(), "Kết quả dự kiến", 10000, raw.type().equals("DE_CUONG")),
                field(raw.recipient(), "Nơi nhận", 200, !raw.type().equals("DE_CUONG")));
        List<Version> result = repository.change(dossier, old -> {
            int revision = old.stream().filter(v -> v.type().equals(draft.type())).mapToInt(Version::revision).max().orElse(0) + 1;
            if (old.size() >= 100) throw error("Hồ sơ đã đạt giới hạn 100 phiên bản.");
            String at = now();
            String code = (draft.type().equals("DE_CUONG") ? "DC-" : draft.type().equals("QUYET_DINH")?"QD-":"GGT-") + dossier;
            Version version = new Version(dossier, code, revision, draft.type(), draft.title(), draft.objectives(),
                    draft.content(), draft.expectedResults(), draft.recipient(), hash(dossier, draft), "NHAP",
                    actor.accountId(), at, List.of(), null, null, null, null,
                    List.of(new Event(actor.accountId(), actor.name(), "TAO_PHIEN_BAN", at)));
            List<Version> next = new ArrayList<>(old); next.add(version); return next;
        });
        return result.get(result.size() - 1);
    }
    public Version act(Session actor, long dossier, String type, int revision, String action, String detail)
            throws SQLException, BusinessException {
        DossierItem item = visible(actor, dossier);
        String resolvedSigningRole=action.equals("SIGN")?signingRole(actor,item,type):null;
        List<Version> result = repository.change(dossier, old -> {
            Version v = old.stream().filter(row -> row.type().equals(type) && row.revision() == revision)
                    .findFirst().orElseThrow(() -> error("Không tìm thấy phiên bản văn bản."));
            int latest = old.stream().filter(row -> row.type().equals(type)).mapToInt(Version::revision).max().orElse(0);
            // Return tracking remains available for a dispatched older letter.
            if (revision != latest && !action.equals("RECEIVE")) throw error("Chỉ xử lý phiên bản mới nhất; phiên bản cũ chỉ để tra cứu.");
            String status = v.status(), stampedAt = v.stampedAt(), issuedAt = v.issuedAt(), returnedAt = v.returnedAt();
            Long stampedBy = v.stampedBy();
            List<Signature> signatures = new ArrayList<>(v.signatures());
            String at = now();
            switch (action) {
                case "SUBMIT" -> {
                    if (type.equals("DE_CUONG")) {
                        if (!actor.role().equals("SINH_VIEN") || item.studentAccountId() != actor.accountId())
                            throw error("Chỉ sinh viên sở hữu hồ sơ được gửi đề cương ký.");
                    } else requireClerical(actor);
                    requireStatus(v, "NHAP"); status = "CHO_KY";
                }
                case "SIGN" -> {
                    requireStatus(v, "CHO_KY");
                    String role = resolvedSigningRole;
                    if (signatures.stream().anyMatch(s -> s.role().equals(role))) throw error("Bên này đã ký phiên bản hiện tại.");
                    signatures.add(new Signature(actor.accountId(), actor.name(), role, at, v.contentHash()));
                    Set<String> signed = new HashSet<>(); signatures.forEach(s -> signed.add(s.role()));
                    if (type.equals("DE_CUONG") ? signed.containsAll(Set.of("SINH_VIEN", "CTSV", "NGUOI_HUONG_DAN")) : signed.contains("TRUONG_KHOA")) status = "DA_KY";
                }
                case "CHECK_ADMIN" -> {
                    requireAdministration(actor);requireLetter(v);requireStatus(v,"DA_KY");
                    var checks=new HashSet<>(Arrays.asList(detail==null?new String[0]:detail.split(",")));
                    if(!checks.containsAll(Set.of("THAM_QUYEN","THE_THUC","SO_VAN_BAN","PHU_LUC","DANH_SACH","HIEU_LUC")))throw error("Cần đủ checklist Hành chính: thẩm quyền, thể thức, số, phụ lục, danh sách, hiệu lực.");
                    if(!Set.of("CHO_TIEP_NHAN","DA_TIEP_NHAN","DANG_THUC_TAP").contains(item.status()))throw error("Phê duyệt cho đi không còn hiệu lực.");
                }
                case "RETURN" -> {requireAdministration(actor);requireLetter(v);if(!Set.of("CHO_KY","DA_KY").contains(v.status()))throw error("Văn bản không ở bước có thể trả lại.");field(detail,"Lý do trả lại",4000,true);status="TRA_LAI";}
                case "STAMP" -> {
                    requireAdministration(actor);
                    requireLetter(v);
                    if(v.history().stream().noneMatch(e->e.action().equals("CHECK_ADMIN")))throw error("Hành chính chưa kiểm tra checklist văn bản.");
                    requireStatus(v, "DA_KY"); status = "DA_DONG_DAU"; stampedBy = actor.accountId(); stampedAt = at;
                }
                case "ISSUE" -> {
                    requireAdministration(actor); requireLetter(v); requireStatus(v, "DA_DONG_DAU");
                    status = "DA_PHAT_HANH"; issuedAt = at;
                }
                case "RECEIVE" -> {
                    requireAdministration(actor); requireLetter(v); requireStatus(v, "DA_PHAT_HANH");
                    if (returnedAt != null) throw error("Đã ghi nhận ngày nhận lại.");
                    LocalDate date;
                    try { date = LocalDate.parse(detail == null ? "" : detail); }
                    catch (java.time.format.DateTimeParseException e) { throw error("Ngày nhận lại phải có dạng yyyy-MM-dd."); }
                    if (date.isBefore(LocalDateTime.parse(issuedAt).toLocalDate()) || date.isAfter(LocalDate.now()))
                        throw error("Ngày nhận lại phải từ ngày phát hành đến hôm nay.");
                    returnedAt = date.toString();
                }
                default -> throw error("Thao tác văn bản không hợp lệ.");
            }
            List<Event> events = new ArrayList<>(v.history()); events.add(new Event(actor.accountId(), actor.name(), action, at));
            Version updated = new Version(v.dossierId(), v.code(), v.revision(), v.type(), v.title(), v.objectives(),
                    v.content(), v.expectedResults(), v.recipient(), v.contentHash(), status, v.createdBy(), v.createdAt(),
                    List.copyOf(signatures), stampedBy, stampedAt, issuedAt, returnedAt, List.copyOf(events));
            List<Version> next = new ArrayList<>(old); next.set(next.indexOf(v), updated); return next;
        });
        return result.stream().filter(v -> v.type().equals(type) && v.revision() == revision).findFirst().orElseThrow();
    }
    private DossierItem visible(Session actor, long dossier) throws SQLException, BusinessException {
        return store.listWorkflowDossiers(actor.accountId()).stream().filter(d -> d.id() == dossier).findFirst()
                .orElseThrow(() -> error("Hồ sơ không tồn tại hoặc bạn không có quyền truy cập."));
    }
    private String signingRole(Session actor, DossierItem item, String type) throws BusinessException,SQLException {
        if (type.equals("DE_CUONG")) {
            if (CTSV.contains(actor.role())) return "CTSV";
            if (actor.role().equals("SINH_VIEN") && item.studentAccountId() == actor.accountId()) return "SINH_VIEN";
            if (Set.of("GIANG_VIEN_HUONG_DAN", "NGUOI_HUONG_DAN").contains(actor.role())
                    && (actor.role().equals("NGUOI_HUONG_DAN") ? store.pipeline().read(WorkflowPipeline.dossier(item.id())).get("hostInstructor").equals(""+actor.accountId()) : store.pipeline().read(WorkflowPipeline.dossier(item.id())).get("hostInstructor").isBlank() && Objects.equals(item.advisorAccountId(), actor.accountId()))) return "NGUOI_HUONG_DAN";
        } else if (Set.of("GIAY_GIOI_THIEU","QUYET_DINH").contains(type) && actor.role().equals("TRUONG_KHOA")) {
            return "TRUONG_KHOA";
        }
        throw error("Bạn không phải bên được ký văn bản này. Kiểm tra phân công người hướng dẫn.");
    }
    private static void requireClerical(Session actor) throws BusinessException {
        if (!actor.role().equals("GIAO_VU"))
            throw error("Giấy giới thiệu do Giáo vụ soạn và gửi trình ký.");
    }
    private static void requireAdministration(Session actor) throws BusinessException {
        if (!actor.role().equals("HANH_CHINH"))
            throw error("Đóng dấu, phát hành và ghi nhận văn bản thuộc quyền Hành chính.");
    }
    private static void requireLetter(Version v) throws BusinessException {
        if (!Set.of("GIAY_GIOI_THIEU","QUYET_DINH").contains(v.type())) throw error("Thao tác chỉ dành cho giấy giới thiệu.");
    }
    private static void requireStatus(Version v, String expected) throws BusinessException {
        if (!v.status().equals(expected)) throw error("Văn bản phải ở trạng thái " + expected + ".");
    }
    private static String field(String value, String label, int max, boolean required) throws BusinessException {
        String clean = value == null ? "" : value.trim();
        if ((required && clean.isEmpty()) || clean.length() > max) throw error(label + " cần nhập và tối đa " + max + " ký tự.");
        return clean;
    }
    private static String hash(long dossier, Draft draft) {
        // Length prefixes avoid ambiguous concatenation between fields.
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            for (String value : List.of("" + dossier, draft.type(), draft.title(), draft.objectives(), draft.content(), draft.expectedResults(), draft.recipient())) {
                byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
                digest.update(java.nio.ByteBuffer.allocate(4).putInt(bytes.length).array()); digest.update(bytes);
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
    private static String now() { return LocalDateTime.now().toString(); }
    private static BusinessException error(String message) { return new BusinessException(message); }
}
