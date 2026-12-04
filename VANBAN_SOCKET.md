# Phân hệ Văn bản và Ký duyệt qua TCP Socket trung tâm (VB-01, VB-02, VB-03)

Phân hệ Văn bản (`DocumentService`, `DocumentRepository`, `DocumentSocketClient`, `DocumentClientMain`) đã được **tích hợp hoàn toàn vào TCP Socket Server trung tâm duy nhất** ([`SocketServerMain`](server/src/main/java/vn/quanlythuctap/server/SocketServerMain.java) / [`UnifiedSocketServer`](server/src/main/java/vn/quanlythuctap/server/socket/UnifiedSocketServer.java)) sử dụng giao thức khung TCP `QLT2` có `requestId` ([`SocketProtocol`](common/src/main/java/vn/quanlythuctap/api/SocketProtocol.java)).

Toàn hệ thống **không còn sử dụng Spring Boot, Web/HTTP/HTTPS, REST API hay Java RMI** và không còn chạy server phụ riêng (`vanbanServer` đã được gộp vào `:server:run`).

## 1. Cách chạy

1. Khởi động **TCP Socket Server trung tâm** (cổng mặc định `9090`):
   ```bash
   ./gradlew :server:run
   ```
   (hoặc nháy đúp `run-server.bat` trên Windows).
2. Khởi động **Client Desktop tổng hợp** (có sẵn mục *Văn bản và ký duyệt*):
   ```bash
   ./gradlew :client:run
   ```
   Hoặc mở riêng cửa sổ Swing Văn bản kết nối thẳng vào cùng Server trung tâm `127.0.0.1:9090`:
   ```bash
   ./gradlew :client:vanbanRun
   ```

## 2. Lệnh TCP Socket của phân hệ Văn bản (trên Server trung tâm)
- `DOC_TEMPLATES` — danh sách mẫu văn bản.
- `DOC_DOSSIERS` — danh sách hồ sơ trong phạm vi người dùng.
- `DOC_VERSIONS` — danh sách phiên bản văn bản kèm chữ ký và mã hash SHA-256.
- `DOC_CREATE` — tạo mới/tạo phiên bản mới (`GIAY_GIOI_THIEU`, `DE_CUONG`).
- `DOC_ACT` — các thao tác `SUBMIT`, `SIGN`, `CHECK_ADMIN`, `RETURN`, `STAMP`, `ISSUE`, `RECEIVE`.
- `DOC_EXPORT` — tải tệp xuất văn bản qua gói tin tệp nhị phân `REQ_FILE_DOWNLOAD`.

## 3. Kiểm thử tự động
```bash
./gradlew :server:vanbanSmoke
```
Kiểm thử kết nối trực tiếp `DocumentSocketClient` vào `UnifiedSocketServer` trung tâm: đăng nhập/phiên, phân quyền theo vai trò & phạm vi hồ sơ, mẫu văn bản, bất biến phiên bản, ký đồng thời nhiều luồng (3 bên), tạo phiên bản mới không kế thừa chữ ký cũ, thứ tự kiểm tra hành chính/đóng dấu/phát hành/nhận lại và bảo toàn JSON MySQL.
