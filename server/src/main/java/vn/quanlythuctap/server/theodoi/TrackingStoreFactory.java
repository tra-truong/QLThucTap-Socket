package vn.quanlythuctap.server.theodoi;

import vn.quanlythuctap.server.model.WorkflowStore;

/** Khởi tạo TrackingStore thuần Java cho chế độ demo hoặc mysql (không dùng Spring). */
public final class TrackingStoreFactory {
    private TrackingStoreFactory() {}

    public static TrackingStore create(String mode, String jdbcUrl, String jdbcUser, String jdbcPassword,
                                       WorkflowStore workflowStore) {
        return switch (mode) {
            case "demo" -> new DemoTrackingDao(workflowStore);
            case "mysql" -> new MysqlTrackingDao(jdbcUrl, jdbcUser, jdbcPassword);
            default -> throw new IllegalArgumentException("Chế độ phải là demo hoặc mysql.");
        };
    }
}
