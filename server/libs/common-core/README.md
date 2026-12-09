# common-core

Thư viện jar dùng chung cho các service servlet (không dùng cho api-gateway WebFlux). Tự cấu hình qua Spring Boot auto-configuration:

- `JwtSecurityAutoConfiguration`: kiểm tra JWT HS256 bằng `JWT_SECRET` (≥32 byte, thiếu thì service không khởi động), map claim `role` sang `ROLE_*`, bật `@PreAuthorize`.
- `ApiSecurity.stateless(http)`: cấu hình mặc định cho API stateless; mỗi service tự thêm luật `authorizeHttpRequests`.
- `JwtIssuer`: identity dùng để cấp token; test dùng để tạo token.
- `InternalClients`: `RestClient` gọi `/api/v1/<khu>/internal/**` của service khác bằng token role `SERVICE` hạn 5 phút. Gateway chặn các đường dẫn internal.
- `ApiError` / `ApiException` / `ApiExceptionHandler`: lỗi chuẩn `{code,message,details,requestId}`, không lộ stack trace.
- `AppTime` / `DemoClock` / `DemoJob` (gói `vn.giasu.common.time`): giờ nghiệp vụ cho đồng hồ demo. Chỉ bật ở profile `demo` khi service khai báo `demo.clock.base`; service cần bảng `demo_clock` và hàm `app_now()` (migration `demo_clock`), và `demo/reset.sql` cho nút đặt lại (`DemoReset`). Profile thường: `AppTime` = giờ thật. Đặc tả: `docs/superpowers/specs/2026-12-10-payment-escrow-demo-clock-design.md` mục 8.
