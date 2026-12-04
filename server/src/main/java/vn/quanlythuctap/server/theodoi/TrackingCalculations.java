package vn.quanlythuctap.server.theodoi;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import vn.quanlythuctap.server.theodoi.TrackingStore.AttendanceSummary;
import vn.quanlythuctap.server.theodoi.TrackingStore.DailyAttendance;
import vn.quanlythuctap.server.theodoi.TrackingStore.LogItem;
import vn.quanlythuctap.server.theodoi.TrackingStore.RubricCriterion;
import vn.quanlythuctap.server.theodoi.TrackingStore.ScoreLine;

/** Các quy tắc tính toán dùng chung cho DemoTrackingDao và MysqlTrackingDao (TD-01, TD-02, TD-03). */
final class TrackingCalculations {
    static final BigDecimal HUNDRED = new BigDecimal("100.00");
    static final BigDecimal TEN = BigDecimal.TEN;
    static final Set<String> VALID_SCHEDULE_STATUS = Set.of("DU_KIEN", "DANG_THUC_HIEN", "HOAN_THANH", "HUY");
    static final Set<String> VALID_CONFIRM_ATTENDANCE = Set.of("CO_MAT", "VANG_CO_PHEP", "VANG_KHONG_PHEP");
    static final Set<String> VALID_INCIDENT_TYPE = Set.of("GIAM_SAT", "SU_CO");
    static final Set<String> VALID_INCIDENT_STATUS = Set.of("MO", "DANG_XU_LY", "DA_XU_LY");

    private TrackingCalculations() {}

    /** No academic pass score is inferred: the school must configure its approved threshold. */
    static String conclusion(BigDecimal finalScore) throws vn.quanlythuctap.api.BusinessException {
        String configured = System.getProperty("INTERNSHIP_PASS_THRESHOLD");
        if (configured == null || configured.isBlank()) configured = System.getenv("INTERNSHIP_PASS_THRESHOLD");
        return conclusion(finalScore, configured);
    }
    static String conclusion(BigDecimal finalScore,String configured) throws vn.quanlythuctap.api.BusinessException {
        if(configured==null||configured.isBlank())throw new vn.quanlythuctap.api.BusinessException("Chưa cấu hình ngưỡng đạt theo quy chế trường (INTERNSHIP_PASS_THRESHOLD).");
        try {
            BigDecimal threshold=new BigDecimal(configured.trim());
            if(threshold.compareTo(BigDecimal.ZERO)<0||threshold.compareTo(TEN)>0)throw new IllegalArgumentException();
            return finalScore.compareTo(threshold)>=0?"DAT":"KHONG_DAT";
        } catch(Exception e) {
            throw new vn.quanlythuctap.api.BusinessException("INTERNSHIP_PASS_THRESHOLD phải là số từ 0 đến 10.");
        }
    }

    /** Tổng hợp chuyên cần theo ngày duy nhất để không đếm trùng khi nhiều mục lịch chồng ngày (KT17). */
    static AttendanceSummary summarizeAttendance(List<LogItem> logs) {
        Map<LocalDate, List<LogItem>> byDate = new LinkedHashMap<>();
        List<LogItem> sorted = new ArrayList<>(logs);
        sorted.sort(Comparator.comparing(LogItem::date).thenComparingLong(LogItem::id));
        for (LogItem item : sorted) {
            byDate.computeIfAbsent(item.date(), k -> new ArrayList<>()).add(item);
        }
        int present = 0;
        int excused = 0;
        int unexcused = 0;
        int pending = 0;
        List<DailyAttendance> daily = new ArrayList<>();
        for (var entry : byDate.entrySet()) {
            LocalDate date = entry.getKey();
            List<LogItem> dayLogs = entry.getValue();
            String effective = resolveDailyStatus(dayLogs);
            switch (effective) {
                case "CO_MAT" -> present++;
                case "VANG_CO_PHEP" -> excused++;
                case "VANG_KHONG_PHEP" -> unexcused++;
                default -> pending++;
            }
            List<String> tasks = dayLogs.stream().map(LogItem::scheduleTask).distinct().toList();
            daily.add(new DailyAttendance(date, dayLogs.size(), effective, tasks));
        }
        return new AttendanceSummary(logs.size(), byDate.size(), present, excused, unexcused, pending, List.copyOf(daily));
    }

    private static String resolveDailyStatus(List<LogItem> dayLogs) {
        boolean hasPresent = false;
        boolean hasExcused = false;
        boolean hasPending = false;
        for (LogItem item : dayLogs) {
            switch (item.attendanceStatus()) {
                case "CO_MAT" -> hasPresent = true;
                case "VANG_CO_PHEP" -> hasExcused = true;
                case "CHO_XAC_NHAN" -> hasPending = true;
                default -> { }
            }
        }
        if (hasPresent) return "CO_MAT";
        if (hasExcused) return "VANG_CO_PHEP";
        if (hasPending) return "CHO_XAC_NHAN";
        return "VANG_KHONG_PHEP";
    }

    static BigDecimal totalWeight(List<RubricCriterion> criteria) {
        BigDecimal sum = BigDecimal.ZERO;
        for (RubricCriterion c : criteria) {
            if (c.weight() != null) sum = sum.add(c.weight());
        }
        return sum.setScale(2, RoundingMode.HALF_UP);
    }

    static BigDecimal computeWeightedScore(List<ScoreLine> lines) {
        if (lines == null || lines.isEmpty()) return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        BigDecimal total = BigDecimal.ZERO;
        for (ScoreLine line : lines) {
            if (line.maxScore() == null || line.maxScore().compareTo(BigDecimal.ZERO) <= 0) continue;
            BigDecimal normalized = line.score()
                    .multiply(TEN)
                    .divide(line.maxScore(), 6, RoundingMode.HALF_UP)
                    .multiply(line.weight())
                    .divide(HUNDRED, 6, RoundingMode.HALF_UP);
            total = total.add(normalized);
        }
        return total.setScale(2, RoundingMode.HALF_UP);
    }

    static boolean isOverdue(LocalDate endDate, String status, LocalDate today) {
        if (endDate == null || status == null) return false;
        return endDate.isBefore(today) && !status.equals("HOAN_THANH") && !status.equals("HUY");
    }

    static List<String> buildAlerts(String dossierStatus, int totalSchedules, int overdueSchedules,
                                    int totalLogs, int pendingLogs, int unexcusedDays,
                                    int openIncidents, int inProgressIncidents,
                                    boolean hasCommentSheet, boolean hasScoreSheet, String resultStatus) {
        List<String> alerts = new ArrayList<>();
        if (overdueSchedules > 0) alerts.add("Có " + overdueSchedules + " mốc lịch quá hạn");
        if (openIncidents + inProgressIncidents > 0) alerts.add("Có " + (openIncidents + inProgressIncidents) + " sự cố chưa đóng");
        if (pendingLogs > 0) alerts.add("Có " + pendingLogs + " nhật ký chờ xác nhận");
        if (unexcusedDays > 0) alerts.add("Vắng không phép " + unexcusedDays + " ngày");
        if ("DANG_THUC_TAP".equals(dossierStatus) && totalSchedules > 0 && totalLogs == 0) {
            alerts.add("Chưa ghi nhật ký thực tập");
        }
        if ((hasCommentSheet ^ hasScoreSheet) && (resultStatus == null || resultStatus.isBlank())) {
            alerts.add(hasCommentSheet ? "Thiếu phiếu chấm điểm" : "Thiếu phiếu nhận xét");
        }
        return List.copyOf(alerts);
    }
}
