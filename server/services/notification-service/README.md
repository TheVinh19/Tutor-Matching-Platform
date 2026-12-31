# notification-service

Hộp thông báo trên web, gửi email và đọc sự kiện để tạo thông báo. Cổng 8085, database `notification_db`.

- `inbox`: lưu và trả thông báo. Service khác tạo thông báo qua `POST /internal` (role SERVICE).
- `consumers`: đọc topic Kafka `assessment.events` (bài được giao, bị thu hồi, đã nộp, đã chấm bài viết, báo cáo được công bố) và `tutor.events` (kết quả duyệt hồ sơ, bản sửa, môn, minh chứng, video). Bảng `processed_events` giúp mỗi sự kiện chỉ tạo một thông báo.
- `email`: gửi email qua SMTP cho identity-service.
- `delivery`, `templates`: chưa có code.

Xem [bản đồ toàn dự án](../../../docs/architecture/domain-map.md).
