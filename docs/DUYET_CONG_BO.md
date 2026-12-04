# Phân hệ Duyệt và Công bố bảng điểm qua TCP Socket (`TRA-01`, `TRA-02`, `TRA-03`)

Phụ trách: **Trương Văn Trà**

## 1. Kiến trúc TCP Socket trung tâm (không dùng Spring / HTTP / Web)

- **CSDL MySQL**: `database/duyet_cong_bo.sql` (chỉ dùng `SELECT / INSERT / UPDATE`, không dùng `DELETE`; tạo 3 bảng `bang_diem_lop`, `ket_qua_hoc_phan`, `lich_su_bang_diem`).
- **Xử lý nghiệp vụ trên Server**: gói `vn.quanlythuctap.server.duyetcongbo` (`GradeApprovalStore`, `GradeApprovalCalculations`, `DemoGradeApprovalStore`, `MysqlGradeApprovalStore`, `GradeApprovalStoreFactory`), được nối vào `ServerContext` và `SocketDispatcher` của **TCP Socket Server trung tâm** (`UnifiedSocketServer`).
- **Giao diện Desktop Swing**: tab **Duyệt và công bố điểm** và **Thống kê điểm** trong `ModulePanels` / `DesktopClientFrame`, kết nối bằng `java.net.Socket` qua `AppSocketClient`.

## 2. Danh sách lệnh TCP Socket (`SocketProtocol` — `QLT2` có `requestId`)

| Nhóm | Lệnh TCP | Quyền | Mô tả |
|---|---|---|---|
| **TRA-01** | `APPROVAL_QUEUE` | PĐT, GV (lớp mình), Lãnh đạo | Hàng chờ bảng điểm theo trạng thái (`ALL`, `CHO_DUYET`, `DA_DUYET`, `DA_CONG_BO`, `TRA_LAI`) |
| **TRA-01** | `APPROVAL_DETAIL` | PĐT, GV (lớp mình), Lãnh đạo | Chi tiết phiên bản bảng điểm (thành phần, điểm từng SV, lịch sử) |
| **TRA-01** | `APPROVAL_SUBMIT` | `GIANG_VIEN_HUONG_DAN` (lớp phụ trách) | Gửi bảng điểm chờ duyệt / gửi lại phiên bản mới |
| **TRA-01** | `APPROVAL_APPROVE` | Chỉ `NHAN_VIEN_DAO_TAO`, `PHO_PHONG_DAO_TAO` | Duyệt bảng điểm `CHO_DUYET -> DA_DUYET` |
| **TRA-01** | `APPROVAL_RETURN` | Chỉ `NHAN_VIEN_DAO_TAO`, `PHO_PHONG_DAO_TAO` | Trả lại bảng điểm `CHO_DUYET -> TRA_LAI` (bắt buộc `reason`) |
| **TRA-02** | `APPROVAL_PUBLISH` | Chỉ `NHAN_VIEN_DAO_TAO`, `PHO_PHONG_DAO_TAO` | Công bố `DA_DUYET -> DA_CONG_BO`, bảo toàn phiên bản và lịch sử |
| **TRA-02** | `APPROVAL_HISTORY` / `APPROVAL_CLASS_HISTORY` | PĐT, GV (lớp mình), Lãnh đạo | Lịch sử thao tác theo phiên bản / toàn lớp |
| **TRA-02** | `APPROVAL_PUBLISHED` | PĐT, GV (lớp mình), Lãnh đạo | Danh sách bản công bố |
| **TRA-02** | `APPROVAL_STUDENT_GRADES` | `SINH_VIEN` | Sinh viên tra cứu điểm đã công bố của riêng mình |
| **TRA-03** | `APPROVAL_STATS` | PĐT, GV (lớp mình), Lãnh đạo | Thống kê lớp & học kỳ khớp `ClassRosterStore`; chỉ tính tỷ lệ đạt khi có `passThreshold` |

## 3. Chạy và kiểm thử
- Khởi động Server trung tâm: `./gradlew :server:run` (hoặc `run-server.bat`)
- Khởi động Client Desktop: `./gradlew :client:run` (hoặc `run-client.bat`)
- Chạy kiểm thử tự động qua TCP Socket: `./gradlew :server:socketSmoke`
