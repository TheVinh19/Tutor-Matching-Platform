# consumers

`AssessmentEvents`: đọc topic `assessment.events` của assessment-service, báo cho học sinh khi có bài mới và cho gia sư khi học sinh nộp bài. Id sự kiện lưu vào `processed_events` trong cùng transaction với thông báo, nên Kafka gửi lại cũng chỉ có một thông báo. Loại sự kiện chưa biết thì bỏ qua.

Xem [bản đồ toàn dự án](../../../../../../../../../../docs/architecture/domain-map.md).
