# Đối chiếu kiến trúc Client–Server TCP Socket Standalone

Cập nhật: 04/12/2026 — dự án `quan-ly-thuc-tap-socket`

## 1. Chuyển đổi kiến trúc hoàn chỉnh
Toàn bộ dự án đã được chuẩn hóa về **một TCP Socket Server trung tâm duy nhất** (`UnifiedSocketServer` / `SocketServerMain`) và **Client Desktop Java Swing** (`DesktopClientFrame` / `ClientMain`) giao tiếp hoàn toàn bằng `java.net.ServerSocket` / `java.net.Socket`:

- **Loại bỏ hoàn toàn**: Spring Boot, Web/HTTP/HTTPS, `@RestController`, `HttpClient`, `java.rmi` (`InternshipRemote`, `RmiEndpoint`), thư mục web tĩnh `static/`, và các server TCP tách rời (`DocumentServerMain`, `DocumentSocketServer`, `GradeServerMain`, `GradeSocketServer`).
- **Giao thức thống nhất (`SocketProtocol` — `QLT2`)**:
  - Mọi gói tin đều có `MAGIC`, `packetType`, `requestId` (đối chiếu 1–1 giữa Request và Response), kiểm soát giới hạn kích thước (`MAX_TEXT_BYTES = 4 MB`, `MAX_FILE_BYTES = 12 MB`).
  - Hỗ trợ song song gói tin chuỗi JSON (`REQ_TEXT`) và truyền tệp nhị phân hai chiều (`REQ_FILE_UPLOAD`, `REQ_FILE_DOWNLOAD`) kèm mã kiểm tra toàn vẹn SHA-256.
- **Tích hợp toàn bộ nghiệp vụ vào Server trung tâm**:
  - Quy trình thực tập F1 → F8 (đề xuất, xét sơ bộ, tạo/duyệt đợt, F2 đủ 4 kết quả + ngoại lệ + bổ sung, vòng 2 checklist 6 mục, thẩm định/phê duyệt, tiếp nhận đơn vị, checklist cuối kỳ F7, dashboard & chỉ đạo BGH F8).
  - Văn bản & ký duyệt 3 bên (`VB-01..03`) và xuất file văn bản qua TCP Socket.
  - Theo dõi, chuyên cần, sự cố, 2 phiếu đánh giá riêng & duyệt 3 cấp (`TD-01..03`).
  - Học vụ (`HV-01..03`), Danh mục & Lớp học phần & Danh sách SV (`CUO-01..03`).
  - Nhập điểm (`HAI-01..03`), Duyệt, công bố & thống kê điểm (`TRA-01..03`).

## 2. Chế độ dữ liệu và ngưỡng quy chế
- Hỗ trợ cả chế độ `demo` và `mysql` (`DB_URL`, `DB_USER`, `DB_PASSWORD`).
- Ngưỡng đạt kết quả thực tập không gán cứng trong logic mà cấu hình qua `INTERNSHIP_PASS_THRESHOLD` (hoặc ô cấu hình trên màn hình `ServerMonitorFrame`).
- Tệp minh chứng lưu tại `data/workflow-files` kèm metadata và mã băm SHA-256 trong `WorkflowPipeline`.
