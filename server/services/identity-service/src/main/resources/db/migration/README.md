# identity-service migrations

`V1__accounts.sql` tạo bảng `accounts`. Never edit an applied migration; add a new `V<n>__description.sql` instead.
`V3__phone.sql`: cột `phone` (SĐT liên hệ, chưa xác minh), chỉ lộ cho bên kia khi kế hoạch đã chốt.
`V6__full_name.sql`: cột `full_name` (họ tên chủ tài khoản học sinh, có thể trống). Tên gia sư nằm ở tutor-service.
