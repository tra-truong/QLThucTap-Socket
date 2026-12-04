package vn.quanlythuctap.server.duyetcongbo;

import vn.quanlythuctap.server.model.AcademicCatalogStore;
import vn.quanlythuctap.server.model.ClassRosterStore;
import vn.quanlythuctap.server.model.CourseClassStore;
import vn.quanlythuctap.server.model.WorkflowStore;

/** Khởi tạo GradeApprovalStore thuần Java cho chế độ demo hoặc mysql (không dùng Spring). */
public final class GradeApprovalStoreFactory {
    private GradeApprovalStoreFactory() {}

    public static GradeApprovalStore create(String mode, String jdbcUrl, String jdbcUser, String jdbcPassword,
                                            AcademicCatalogStore catalogStore, CourseClassStore courseClassStore,
                                            ClassRosterStore classRosterStore, WorkflowStore workflowStore) {
        return switch (mode) {
            case "demo" -> new DemoGradeApprovalStore(catalogStore, courseClassStore, classRosterStore, workflowStore);
            case "mysql" -> new MysqlGradeApprovalStore(jdbcUrl, jdbcUser, jdbcPassword, courseClassStore, classRosterStore);
            default -> throw new IllegalArgumentException("Chế độ phải là demo hoặc mysql.");
        };
    }
}
