package vn.quanlythuctap.server.socket;

import java.sql.SQLException;
import vn.quanlythuctap.api.SocketProtocol;
import vn.quanlythuctap.server.controller.InternshipController;
import vn.quanlythuctap.server.duyetcongbo.GradeApprovalStore;
import vn.quanlythuctap.server.duyetcongbo.GradeApprovalStoreFactory;
import vn.quanlythuctap.server.model.*;
import vn.quanlythuctap.server.theodoi.TrackingStore;
import vn.quanlythuctap.server.theodoi.TrackingStoreFactory;

/**
 * Khởi tạo toàn bộ kho dữ liệu và dịch vụ nghiệp vụ thuần Java cho TCP Socket Server trung tâm
 * (tích hợp cả Văn bản VB, Nhập điểm HAI, Lớp học phần CUO, Duyệt/Công bố TRA, Theo dõi TD và Quy trình F1-F8).
 */
public final class ServerContext {
    public final String mode;
    public final AcademicCatalogStore catalog;
    public final WorkflowStore workflow;
    public final CourseClassStore courseClasses;
    public final ClassRosterStore classRoster;
    public final CourseGradeService courseGrades;
    public final GradeService haiGrades;
    public final DocumentRepository documentRepository;
    public final DocumentService documents;
    public final TrackingStore tracking;
    public final GradeApprovalStore gradeApproval;
    public final WorkflowProcessService process;
    public final WorkflowEvidence evidence;
    public final WorkflowExtensions extensions;
    public final InternshipController sessions;

    public ServerContext(String mode, String jdbcUrl, String jdbcUser, String jdbcPassword) throws SQLException {
        this("mysql".equalsIgnoreCase(mode) ? "mysql" : "demo", jdbcUrl, jdbcUser, jdbcPassword, null, null);
    }

    private ServerContext(String mode, String jdbcUrl, String jdbcUser, String jdbcPassword,
                          DemoAcademicCatalogStore customCatalog, DemoStore customDemo) throws SQLException {
        this.mode = mode;
        boolean mysql = "mysql".equals(this.mode);
        if (mysql) {
            this.catalog = new MysqlAcademicCatalogStore(jdbcUrl, jdbcUser, jdbcPassword);
            this.workflow = new MysqlStore(jdbcUrl, jdbcUser, jdbcPassword);
            this.courseClasses = new MysqlCourseClassStore(jdbcUrl, jdbcUser, jdbcPassword);
            this.classRoster = new MysqlClassRosterStore(jdbcUrl, jdbcUser, jdbcPassword);
        } else {
            DemoAcademicCatalogStore demoCatalog = customCatalog != null ? customCatalog : new DemoAcademicCatalogStore();
            DemoStore demoWorkflow = customDemo != null ? customDemo : new DemoStore(demoCatalog);
            DemoCourseClassStore demoClasses = new DemoCourseClassStore(demoCatalog, demoWorkflow);
            DemoClassRosterStore demoRoster = new DemoClassRosterStore(demoClasses, demoWorkflow);
            this.catalog = demoCatalog;
            this.workflow = demoWorkflow;
            this.courseClasses = demoClasses;
            this.classRoster = demoRoster;
        }
        CourseGradeRepository gradeRepo = new CourseGradeRepository(
                SocketProtocol.JSON,
                mysql ? jdbcUrl : null,
                mysql ? jdbcUser : null,
                mysql ? jdbcPassword : null);
        this.courseGrades = new CourseGradeService(gradeRepo, courseClasses, classRoster, workflow);
        GradeRepository haiRepo = new GradeRepository(
                SocketProtocol.JSON,
                mysql ? jdbcUrl : null,
                mysql ? jdbcUser : null,
                mysql ? jdbcPassword : null);
        this.haiGrades = new GradeService(workflow, haiRepo);
        this.documentRepository = workflow.documents();
        this.documents = new DocumentService(workflow, documentRepository);
        this.tracking = TrackingStoreFactory.create(this.mode, jdbcUrl, jdbcUser, jdbcPassword, workflow);
        this.gradeApproval = GradeApprovalStoreFactory.create(
                this.mode, jdbcUrl, jdbcUser, jdbcPassword, catalog, courseClasses, classRoster, workflow);
        this.process = new WorkflowProcessService(workflow, documentRepository, tracking);
        this.evidence = new WorkflowEvidence(workflow, process);
        this.extensions = new WorkflowExtensions(workflow, process);
        this.sessions = new InternshipController(workflow);
    }

    public static ServerContext demo() {
        try {
            return new ServerContext("demo", "", "", "");
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    public static ServerContext withDemoStore(DemoStore customDemo) {
        try {
            return new ServerContext("demo", "", "", "", new DemoAcademicCatalogStore(), customDemo);
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }
}
