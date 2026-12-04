package vn.quanlythuctap.api;

import java.io.Serializable;

/**
 * Các kiểu dữ liệu dùng chung giữa TCP Socket Server và Client (thuần Java, không dùng RMI/HTTP).
 */
public final class AppTypes {
    private AppTypes() {}

    public record Session(String token, long accountId, String name, String role, boolean student, boolean facultyHead)
            implements Serializable {}

    public record Round(long id, String name, String eligibility) implements Serializable {
        @Override public String toString() { return name + " (" + eligibility + ")"; }
    }

    public record Organisation(long id, String name) implements Serializable {
        @Override public String toString() { return name; }
    }

    public record Dossier(long id, String student, String round, String organisation, String position,
                          String description, String status) implements Serializable {}

    public record PlanRound(long id, long departmentId, String name, String semester, String schoolYear,
                            String startDate, String endDate, String opensAt, String closesAt,
                            String reportAt, String proposal, String status) implements Serializable {
        @Override public String toString() { return name + " — " + status; }
    }

    public record RoundDraft(long departmentId, String name, String semester, String schoolYear,
                             String startDate, String endDate, String opensAt, String closesAt,
                             String reportAt, String proposal) implements Serializable {}

    public record DepartmentSummary(long id, String name) implements Serializable {
        @Override public String toString() { return name; }
    }

    public record StudentSummary(long studentId, long accountId, long departmentId, String username,
                                 String fullName, String studentCode, String studyStatus) implements Serializable {
        @Override public String toString() { return studentCode + " — " + fullName; }
    }

    public record CriterionDraft(String name, String threshold, String comparedValue, String evidence,
                                 boolean passed) implements Serializable {}

    public record EligibilityDraft(long studentId, boolean eligible, String reason,
                                   CriterionDraft[] criteria) implements Serializable {
        public EligibilityDraft {
            criteria = criteria == null ? new CriterionDraft[0] : criteria.clone();
        }
        @Override public CriterionDraft[] criteria() { return criteria.clone(); }
    }

    public record Criterion(long id, String name, String threshold, String comparedValue, String evidence,
                            boolean passed, String checkedAt) implements Serializable {}

    public record EligibilityResult(long id, long roundId, long studentId, String studentCode, String fullName,
                                    String conclusion, String reason, String checkedAt,
                                    Criterion[] criteria) implements Serializable {
        public EligibilityResult {
            criteria = criteria == null ? new Criterion[0] : criteria.clone();
        }
        @Override public Criterion[] criteria() { return criteria.clone(); }
    }
}
