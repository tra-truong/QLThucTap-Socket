# Nghiệm thu kỹ thuật và Sao lưu (Bản TCP Socket Standalone)

## 1. Kiểm thử tự động qua TCP Socket
Các bài smoke tự động đều chạy qua **TCP Socket Server trung tâm duy nhất** (`UnifiedSocketServer`), không dùng HTTP/Web hay RMI:
- `:server:socketSmoke` — kiểm thử đủ 10/10 bước quy trình, truyền tệp nhị phân hai chiều, 4 Client kết nối đồng thời, kiểm soát kích thước gói tin, `CUO-03`, `TRA-01..03`.
- `:server:vanbanSmoke` — kiểm thử văn bản `VB-01..03`, ký đồng thời đa luồng qua Server trung tâm.
- `:server:nhapDiemSmoke` — kiểm thử nhập điểm `HAI-01..03` (53 assertions) qua Server trung tâm.
- `:server:trackingPolicySmoke` — kiểm thử chính sách ngưỡng đạt `INTERNSHIP_PASS_THRESHOLD`.
- `:client:clientUiSmoke` — kiểm thử cầu nối TCP Socket cho Danh mục / Lớp học phần / Danh sách SV.
- `:client:nhapDiemUiSmoke` — kiểm thử giao diện Swing nhập điểm (20 assertions) qua Server trung tâm.

## 2. Sao lưu dữ liệu và minh chứng
Khi chạy chế độ `mysql`, sử dụng `scripts/backup-workflow.ps1` để sao lưu đồng bộ cả cơ sở dữ liệu MySQL và thư mục tệp minh chứng `data/workflow-files`.
