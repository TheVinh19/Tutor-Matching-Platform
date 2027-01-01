# consumers

`NoticeRequests`: đọc topic `notification.requests`, nơi booking, payment và care yêu cầu thông báo qua outbox.

`AssessmentEvents`: đọc topic `assessment.events` của assessment-service, báo cho học sinh khi có bài mới (kèm giờ mở, hạn nộp) hoặc bài bị thu hồi, và cho gia sư khi học sinh nộp bài hoặc bài tự nộp lúc hết giờ. Id sự kiện lưu vào `processed_events` trong cùng transaction với thông báo, nên Kafka gửi lại cũng chỉ có một thông báo. Loại sự kiện chưa biết thì bỏ qua.

`TutorEvents`: đọc topic `tutor.events` của tutor-service, báo cho gia sư kết quả duyệt hồ sơ, bản sửa hồ sơ, môn, minh chứng và video, kèm lý do khi chưa được duyệt.

Xem [bản đồ toàn dự án](../../../../../../../../../../docs/architecture/domain-map.md).
