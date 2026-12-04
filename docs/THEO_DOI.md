# Phân hệ Theo dõi và Đánh giá thực tập qua TCP Socket (`TD-01`, `TD-02`, `TD-03`)

Phụ trách: **Trương Văn Trà**

## 1. Cách sử dụng trong ứng dụng Client–Server TCP Socket
1. Khởi động **TCP Socket Server trung tâm**: `./gradlew :server:run` (hoặc `run-server.bat`, cổng mặc định `9090`).
2. Khởi động **Desktop Client**: `./gradlew :client:run` (hoặc `run-client.bat`), đăng nhập tài khoản mẫu (mật khẩu `Demo@12345`) rồi chọn mục **Theo dõi và đánh giá** trên menu bên trái.

## 2. Nghiệp vụ và lệnh TCP Socket (`SocketProtocol` — `QLT2`)
- **TD-01 — Lịch biểu, nhật ký & chuyên cần**:
  - Lệnh TCP: `TRACKING_SCHEDULES`, `TRACKING_SCHEDULE_CREATE`, `TRACKING_SCHEDULE_UPDATE`, `TRACKING_LOGS`, `TRACKING_LOG_CREATE`, `TRACKING_LOG_UPDATE`, `TRACKING_LOG_CONFIRM`.
- **TD-02 — Giám sát tiến độ & sự cố**:
  - Lệnh TCP: `TRACKING_PROGRESS`, `TRACKING_ASSIGNEES`, `TRACKING_INCIDENTS`, `TRACKING_INCIDENT_CREATE`, `TRACKING_INCIDENT_UPDATE`, `TRACKING_HISTORY`.
- **TD-03 — Hai phiếu đánh giá riêng & xác nhận 3 cấp**:
  - Lệnh TCP: `TRACKING_CRITERIA_LIST`, `TRACKING_CRITERIA_SAVE`, `TRACKING_EVALUATIONS`, `TRACKING_COMMENT_SAVE`, `TRACKING_SCORE_SAVE`, `TRACKING_UNIT_CONFIRM`, `TRACKING_FACULTY_REVIEW`, `TRACKING_FACULTY_APPROVE`, `TRACKING_ACADEMIC_RECORD`.

## 3. Kiểm thử tự động
```bash
./gradlew :server:socketSmoke :server:trackingPolicySmoke
```
