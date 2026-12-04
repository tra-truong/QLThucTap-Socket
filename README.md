# Hệ thống Quản lý Thực tập & Đánh giá Quá trình Học tập (Client–Server TCP Socket Standalone)

Ứng dụng **Client–Server độc lập (Standalone)** xây dựng hoàn toàn bằng **Java + TCP Socket (`ServerSocket` / `Socket`) + Swing Desktop GUI** — **tuyệt đối không sử dụng giao thức Web (HTTP/HTTPS), REST API, Spring Web hay Microservice**.

## 1. Nguyên lý hoạt động Client–Server TCP Socket

- **TCP Socket Server độc lập** ([`SocketServerMain`](server/src/main/java/vn/quanlythuctap/server/SocketServerMain.java), [`ServerMonitorFrame`](server/src/main/java/vn/quanlythuctap/server/socket/ServerMonitorFrame.java), [`UnifiedSocketServer`](server/src/main/java/vn/quanlythuctap/server/socket/UnifiedSocketServer.java)):
  - Lắng nghe trực tiếp qua `java.net.ServerSocket` trên địa chỉ IP cấu hình (mặc định `0.0.0.0:9090`), hiển thị rõ các địa chỉ **IPv4 máy chủ** và **cổng Socket đang phục vụ**.
  - Tiếp nhận nhiều kết nối đồng thời từ các Client qua `java.net.Socket`, hiển thị danh sách **Clients đang kết nối** (`ID`, `IP:Port`, tài khoản, vai trò, số gói tin).
  - Xử lý cả **gói tin chuỗi JSON (`REQ_TEXT`)** lẫn **gói tin tệp nhị phân (`REQ_FILE_UPLOAD` / `REQ_FILE_DOWNLOAD`)** theo khung giao thức `QLTT` ([`SocketProtocol`](common/src/main/java/vn/quanlythuctap/api/SocketProtocol.java)) và trả kết quả trực tiếp qua TCP Socket.
- **TCP Socket Client độc lập** ([`ClientMain`](client/src/main/java/vn/quanlythuctap/client/ClientMain.java), [`DesktopClientFrame`](client/src/main/java/vn/quanlythuctap/client/DesktopClientFrame.java), [`AppSocketClient`](common/src/main/java/vn/quanlythuctap/api/AppSocketClient.java)):
  - Giao diện desktop Java Swing cho phép nhập **IP Server + Cổng TCP** để kết nối tới Server (trên cùng máy `127.0.0.1` hoặc qua mạng LAN bằng IP máy chủ).
  - Đầy đủ chức năng theo vai trò: F1 Đề xuất & Xét sơ bộ, Tạo đợt, F2 Đăng ký & Xác minh 4 kết quả, Checklist vòng 2, Văn bản & Ký duyệt (VB-01..03), Theo dõi & Đánh giá (TD-01..03), Checklist cuối kỳ F7, Điều hành Ban Giám hiệu (F8), Danh mục & Lớp học phần (CUO-01..03), Duyệt & Công bố & Thống kê điểm (TRA-01..03), gửi/tải tệp minh chứng nhị phân qua TCP Socket.

## 2. Cách chạy ứng dụng

### Khởi động TCP Socket Server (màn hình giám sát IP, Socket & gói tin)
```bash
./gradlew :server:run
```
Hoặc chạy chế độ console không giao diện:
```bash
./gradlew :server:run --args="--headless --host=0.0.0.0 --port=9090 --mode=demo --threshold=5.0"
```

### Khởi động TCP Socket Client (Desktop Swing — mở được nhiều cửa sổ Client cùng lúc)
```bash
./gradlew :client:run
```
(Hoặc truyền IP/Port máy chủ qua LAN: `./gradlew :client:run --args="192.168.1.10 9090"`).

### Các tài khoản mẫu (mật khẩu chung `Demo@12345`)
- `demo_pdt`, `demo_phophongpdt`, `demo_ctsv`, `demo_phophongctsv`
- `demo_giaovu`, `demo_phokhoa`, `demo_truongkhoa`, `demo_hanhchinh`
- `demo_donvi`, `demo_quanlytt`, `demo_huongdan`, `demo_gv`, `demo_gv2`
- `demo_bgh`, `demo_admin`, `demo01`..`demo10` (`demo02` là mẫu chưa đủ điều kiện)

## 3. Kiểm thử tự động toàn hệ thống qua TCP Socket

```bash
./gradlew :server:socketSmoke :server:vanbanSmoke :server:nhapDiemSmoke :server:trackingPolicySmoke :client:clientUiSmoke :client:nhapDiemUiSmoke
```
