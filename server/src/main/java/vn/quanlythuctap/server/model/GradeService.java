package vn.quanlythuctap.server.model;

import java.math.*;
import java.time.LocalDateTime;
import java.util.*;
import vn.quanlythuctap.api.BusinessException;
import vn.quanlythuctap.api.GradeTypes.*;
import vn.quanlythuctap.api.AppTypes.Session;
import vn.quanlythuctap.server.model.WorkflowStore.DossierItem;

/** HAI-01..03: teacher assessment hands off to company confirmation (F7 step 2). */
public final class GradeService {
    private final WorkflowStore store;
    private final GradeRepository repository;
    public GradeService(WorkflowStore store, GradeRepository repository) { this.store = store; this.repository = repository; }

    private void teacher(Session actor) throws Exception {
        var account = store.byId(actor.accountId());
        if (account == null || !Set.of("GIANG_VIEN_HUONG_DAN", "NGUOI_HUONG_DAN").contains(account.role()))
            throw new BusinessException("Chỉ giảng viên phụ trách được nhập và gửi điểm.");
    }
    public List<Group> groups(Session actor) throws Exception {
        teacher(actor);
        Map<Long, Group> groups = new LinkedHashMap<>();
        for (DossierItem d : store.listWorkflowDossiers(actor.accountId())) {
            if (Objects.equals(d.advisorAccountId(), actor.accountId()) && eligible(d))
                groups.putIfAbsent(d.roundId(), new Group(d.roundId(), actor.accountId(), d.roundName() + " · " + actor.name()));
        }
        return List.copyOf(groups.values());
    }
    private static boolean eligible(DossierItem d) {
        return Set.of("DA_TIEP_NHAN", "DANG_THUC_TAP", "HOAN_THANH").contains(d.status());
    }
    private List<DossierItem> roster(Session actor, long round) throws Exception {
        teacher(actor);
        List<DossierItem> rows = store.listWorkflowDossiers(actor.accountId()).stream()
                .filter(d -> d.roundId() == round && Objects.equals(d.advisorAccountId(), actor.accountId()) && eligible(d)).toList();
        if (rows.isEmpty()) throw new BusinessException("Không có sinh viên đã tiếp nhận thuộc nhóm được phân công.");
        if (rows.size() > 500) throw new BusinessException("Mỗi bảng tối đa 500 sinh viên.");
        return rows;
    }
    public View view(Session actor, long round) throws Exception {
        return view(actor, round, repository.read(round, actor.accountId()), roster(actor, round));
    }
    private View view(Session actor, long round, Sheet sheet, List<DossierItem> roster) throws BusinessException {
        List<Row> rows = new ArrayList<>();
        for (DossierItem d : roster) {
            DraftRow draft = sheet.drafts().stream().filter(r -> r.dossierId() == d.id()).findFirst().orElse(null);
            List<BigDecimal> scores = draft == null ? Collections.nCopies(sheet.components().size(), null) : draft.scores();
            rows.add(new Row(d.id(), d.studentCode(), d.studentName(), scores,
                    draft == null ? "" : draft.comments(), total(sheet.components(), scores)));
        }
        return new View(new Group(round, actor.accountId(), roster.get(0).roundName()), sheet, List.copyOf(rows));
    }
    private static void revision(Sheet old, long revision) throws BusinessException {
        if (old.revision() != revision) throw new BusinessException("Bảng điểm đã thay đổi. Làm mới trước khi lưu.");
        if (!old.status().equals("NHAP")) throw new BusinessException("Bảng đã gửi duyệt; không được sửa hoặc gửi lại.");
    }
    private static Sheet next(Session actor, Sheet old, List<Component> components, List<DraftRow> drafts, String status, String action) {
        List<Event> history = new ArrayList<>(old.history());
        history.add(new Event(actor.accountId(), actor.name(), action, LocalDateTime.now().toString(), old.revision() + 1));
        return new Sheet(old.revision() + 1, status, List.copyOf(components), List.copyOf(drafts), List.copyOf(history));
    }
    public View configure(Session actor, long round, long revision, List<Component> components) throws Exception {
        roster(actor, round);
        if (components == null || components.isEmpty() || components.size() > 25)
            throw new BusinessException("Cần từ 1 đến 25 thành phần đánh giá.");
        Set<String> names = new HashSet<>();
        List<Component> clean = new ArrayList<>();
        for (Component c : components) {
            if (c == null || c.name() == null || c.name().isBlank() || c.name().trim().length() > 200
                    || !names.add(c.name().trim().toLowerCase(Locale.ROOT)))
                throw new BusinessException("Tên thành phần phải có nội dung, tối đa 200 ký tự và không trùng.");
            decimal(c.maximum(), "Điểm tối đa", new BigDecimal("0.01"), new BigDecimal("999.99"));
            decimal(c.weight(), "Trọng số", BigDecimal.ZERO, new BigDecimal("100"));
            clean.add(new Component(c.name().trim(), c.maximum(), c.weight()));
        }
        Sheet sheet = repository.change(round, actor.accountId(), old -> {
            roster(actor, round); revision(old, revision);
            if (old.drafts().stream().anyMatch(r -> r.scores().stream().anyMatch(Objects::nonNull) || !r.comments().isBlank()))
                throw new BusinessException("Đã có điểm hoặc nhận xét. Xóa dữ liệu nháp trước khi đổi cấu hình.");
            return next(actor, old, clean, List.of(), "NHAP", "CAU_HINH");
        });
        return view(actor, round, sheet, roster(actor, round));
    }
    public View save(Session actor, long round, long revision, List<DraftRow> drafts) throws Exception {
        roster(actor, round);
        if (drafts == null || drafts.isEmpty() || drafts.size() > 500) throw new BusinessException("Cần từ 1 đến 500 dòng điểm.");
        Sheet sheet = repository.change(round, actor.accountId(), old -> {
            List<DossierItem> roster = roster(actor, round); revision(old, revision);
            if (old.components().isEmpty()) throw new BusinessException("Cấu hình thành phần trước khi nhập điểm.");
            Set<Long> ids = new HashSet<>();
            Set<Long> currentIds = new HashSet<>();
            roster.forEach(d -> currentIds.add(d.id()));
            List<DraftRow> merged = new ArrayList<>(old.drafts().stream().filter(r -> currentIds.contains(r.dossierId())).toList());
            for (DraftRow row : drafts) {
                if (row == null || !ids.add(row.dossierId()) || roster.stream().noneMatch(d -> d.id() == row.dossierId()))
                    throw new BusinessException("Sinh viên ngoài nhóm phụ trách hoặc trùng dòng điểm.");
                if (row.comments() != null && row.comments().length() > 4000) throw new BusinessException("Nhận xét tối đa 4.000 ký tự.");
                validateScores(old.components(), row.scores());
                merged.removeIf(r -> r.dossierId() == row.dossierId());
                merged.add(new DraftRow(row.dossierId(), Collections.unmodifiableList(new ArrayList<>(row.scores())),
                        row.comments() == null ? "" : row.comments().trim()));
            }
            return next(actor, old, old.components(), merged, "NHAP", "LUU_NHAP");
        });
        return view(actor, round, sheet, roster(actor, round));
    }
    public View preview(Session actor, long round) throws Exception {
        View result = view(actor, round); ready(result); return result;
    }
    public View submit(Session actor, long round, long revision) throws Exception {
        roster(actor, round);
        Sheet sheet = repository.change(round, actor.accountId(), old -> {
            revision(old, revision); ready(view(actor, round, old, roster(actor, round)));
            // Never publishes a school result: company confirmation is the next authority in slide 13.
            return next(actor, old, old.components(), old.drafts(), "CHO_XAC_NHAN_DON_VI", "GUI_DUYET");
        });
        return view(actor, round, sheet, roster(actor, round));
    }
    private static void ready(View view) throws BusinessException {
        BigDecimal sum = view.sheet().components().stream().map(Component::weight).reduce(BigDecimal.ZERO, BigDecimal::add);
        if (sum.compareTo(new BigDecimal("100")) != 0) throw new BusinessException("Tổng trọng số phải bằng 100%.");
        Set<Long> currentIds = new HashSet<>();
        view.rows().forEach(r -> currentIds.add(r.dossierId()));
        if (view.sheet().drafts().stream().anyMatch(r -> !currentIds.contains(r.dossierId())))
            throw new BusinessException("Phân công sinh viên đã thay đổi. Lưu lại nháp theo danh sách hiện tại trước khi gửi.");
        for (Row row : view.rows()) if (row.total() == null) throw new BusinessException("Thiếu điểm của " + row.studentCode() + ". Ô trống không phải điểm 0.");
    }
    private static void decimal(BigDecimal value, String label, BigDecimal min, BigDecimal max) throws BusinessException {
        if (value == null || value.scale() > 2 || value.compareTo(min) < 0 || value.compareTo(max) > 0)
            throw new BusinessException(label + " phải từ " + min + " đến " + max + ", tối đa 2 chữ số thập phân.");
    }
    private static void validateScores(List<Component> components, List<BigDecimal> scores) throws BusinessException {
        if (scores == null || scores.size() != components.size()) throw new BusinessException("Số ô điểm không khớp cấu hình.");
        for (int i = 0; i < scores.size(); i++) if (scores.get(i) != null)
            decimal(scores.get(i), "Điểm thành phần " + components.get(i).name(), BigDecimal.ZERO, components.get(i).maximum());
    }
    public static BigDecimal total(List<Component> components, List<BigDecimal> scores) throws BusinessException {
        validateScores(components, scores);
        if (components.isEmpty() || scores.stream().anyMatch(Objects::isNull)) return null;
        if (components.stream().map(Component::weight).reduce(BigDecimal.ZERO, BigDecimal::add)
                .compareTo(new BigDecimal("100")) != 0) return null;
        // Normalize each component to the ten-point scale. Round only the final result.
        BigDecimal result = BigDecimal.ZERO;
        for (int i = 0; i < components.size(); i++) {
            Component c = components.get(i);
            result = result.add(scores.get(i).multiply(c.weight()).divide(c.maximum(), 20, RoundingMode.HALF_UP));
        }
        return result.divide(BigDecimal.TEN, 2, RoundingMode.HALF_UP);
    }
}
