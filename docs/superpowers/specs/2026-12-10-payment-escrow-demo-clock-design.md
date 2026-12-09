# Thanh toán Escrow sát thật và đồng hồ demo

Ngày: 2026-12-10. Người dùng chốt: làm thanh toán "thật nhất có thể" khi chưa có công ty hay key live; những gì thiếu thì tự dựng thay thế. Kèm đồng hồ demo để hội đồng kiểm chứng các luồng phụ thuộc thời gian (kết thúc sớm/muộn, tự nghiệm thu, đối soát ngày 8, chi ngày 10).

Áp dụng P02, P03, P05, P06, P07, P11, P14, P15. Không tiền thật.

## 1. Hướng đi

- Chiều thu đi qua **cổng thật ở chế độ sandbox** (VNPay sandbox, tiền ảo).
- Mọi việc cần giấy phép (giữ tiền, chia 85/15, chi hộ, hoàn) giao cho **đối tác giả lập** `mock/payment-provider`. Đối tác này chạy như một công ty riêng: container, database và API key riêng; webhook có chữ ký HMAC.
- Nền tảng không bao giờ sửa số dư bên đối tác; chỉ gửi lệnh `hold` / `release` / `refundCharge` / `refundSession` / `payout` và nhận kết quả qua webhook.
- `payment-service` giữ **sổ tiền theo buổi** làm bản đối chiếu.
- Khi có công ty: đổi key VNPay sang live, thay đối tác giả lập bằng adapter của đối tác có giấy phép. Sổ tiền và luồng giữ nguyên.

| Thành phần | Cổng | Database | Ghi chú |
|---|---|---|---|
| payment-service | 8084 | `payment_db` | Đã có khung, chưa có nghiệp vụ |
| mock/payment-provider (đối tác giả lập) | 9000 | `partner_db` | Spring Boot nhỏ + một trang web giả lập |
| VNPay sandbox | bên ngoài | — | Cần URL công khai cho IPN: Cloudflare Tunnel trỏ vào 8088 khi demo |

## 2. Thiếu gì, thay bằng gì

| Thiếu | Thay bằng |
|---|---|
| Công ty, key live | VNPay sandbox: `vnp_TmnCode`, `vnp_HashSecret` lấy từ tài khoản test, thẻ test công khai |
| Đối tác giữ tiền (Escrow) | Đối tác giả lập giữ số dư theo từng buổi |
| API chi hộ | Đối tác giả lập nhận lệnh chi theo lô, trả webhook thành công/thất bại |
| eKYC gia sư | Gia sư khai tên chủ tài khoản và số tài khoản; đối tác giả lập "xác minh" (khớp tên, có thể từ chối) trước khi cho nhận tiền |
| File đối soát | Đối tác giả lập xuất CSV hằng ngày; job của payment-service so với sổ |
| Ca lỗi khó tạo bằng cổng thật | Trang đối tác giả lập có nút: trả đúng, trả muộn, trả kịp nhưng gửi xác nhận muộn, sai tiền, thất bại, gửi lại webhook, giữ tiền thành công nhưng gửi xác nhận muộn, chi thất bại |
| Thuế | Dòng khấu trừ theo tỷ lệ cấu hình, mặc định 0%; báo cáo ghi cần kế toán xác định |

Cổng thu chọn được khi tạo giao dịch: `VNPAY_SANDBOX` hoặc `PARTNER_MOCK` (đi thẳng qua trang đối tác giả lập, dùng khi không có mạng hoặc cần ca lỗi).

## 3. Interface nhà cung cấp

```java
interface PaymentProvider {
    Charge createCharge(UUID chargeId, long amount, Instant expiresAt, String returnUrl);
    boolean verifyWebhook(Map<String, String> params, String signature);
    PaymentResult query(UUID chargeId); // VNPay querydr, đối tác giả lập lookup: dùng cho nút "Kiểm tra trạng thái"
}

interface EscrowPartner {
    CommandResult hold(UUID commandId, UUID chargeId, List<SessionAmount> sessions);
    CommandResult release(UUID commandId, UUID sessionId, long tutorShare, long platformShare);
    CommandResult refundCharge(UUID commandId, UUID chargeId, long amount, String reason);
    CommandResult refundSession(UUID commandId, UUID sessionId, long amount, String reason);
    CommandResult payout(UUID commandId, UUID batchId, List<PayoutLine> lines);
    CommandResult lookup(UUID commandId);
    TutorAccount onboardTutor(UUID tutorId, String holderName, String bankAccount, String bankCode);
}
```

- Mỗi lệnh có `commandId` riêng, payment lưu trước khi gửi. Đối tác nhận lại cùng `commandId` thì trả kết quả lần trước, không làm lại. `lookup` tra kết quả khi webhook không về.
- `refundCharge`: hoàn theo giao dịch gốc, đúng số **thực thu** đối tác báo. Dùng khi tiền chưa phân bổ cho từng buổi: trả muộn, sai số tiền, giữ tiền thất bại, booking từ chối chốt. Ví dụ kế hoạch 800.000đ, thực thu 750.000đ → hoàn 750.000đ.
- `refundSession`: hoàn một buổi cụ thể sau khi kế hoạch đã chốt.

Hiện thực: `VnpaySandboxProvider`, `PartnerMockProvider`, `MockEscrowPartner`. Key chỉ ở `.env`.

## 4. Luồng

### 4.1 Trả tiền kỳ học

1. Gia sư gửi kế hoạch → plan `PROPOSED`, giữ lịch tối đa 24 giờ, không vượt giờ buổi đầu trừ 12 giờ (P03).
2. Học sinh bấm "Xác nhận và thanh toán". payment-service chốt số tiền **đến từng buổi** trước khi gọi cổng, lưu cùng phiên bản kế hoạch:
   - Mỗi buổi một dòng `charge_items` = đơn giá đ/ca của bảng P15 theo Hạng và hình thức lúc gửi kế hoạch. Ca dự kiến luôn 120 phút (P02, CA02), nên mọi buổi của một kế hoạch cùng đơn giá; giờ học thực tế dài hay ngắn không đổi số tiền (P04).
   - Tổng các dòng phải bằng số tiền charge; lệch thì không tạo charge. Số buổi phải >0, tổng tiền >0 (P02).
   - Chia 85/15, hoàn một buổi, thu bù khi đổi lịch đều lấy số gốc từ dòng của buổi đó.
3. Tạo `charge` hạn 10 phút, không vượt hạn giữ kế hoạch. Mỗi phiên bản kế hoạch chỉ có một charge đang chờ (khóa duy nhất).
   - Bấm lại hoặc tải lại trang khi charge còn chờ và còn hạn → trả lại đúng charge đó: cùng QR, cùng thời hạn còn lại. Hai lần bấm chỉ tạo một giao dịch.
   - Charge cũ hết hạn hoặc thất bại thì mới tạo charge mới, không kéo dài hạn kế hoạch; QR cũ không dùng lại.
4. Học sinh trả trên VNPay sandbox hoặc trang đối tác giả lập.
5. Webhook về `POST /api/v1/payments/webhooks/{provider}` (gateway mở riêng đường này, không cần JWT, bắt buộc chữ ký).
6. payment-service kiểm tra chữ ký, mã giao dịch, số tiền, thời hạn. Mã trùng (bảng `webhook_events`, khóa duy nhất `provider_ref`) thì trả OK và không làm gì thêm.
   - Thời hạn xét theo **lúc học sinh trả**, không theo lúc webhook đến, nếu cổng gửi thời điểm thanh toán nằm trong phần được ký (`vnp_PayDate` của VNPay, `paidAt` của đối tác giả lập). Không có thì dùng lúc nhận webhook. Ví dụ QR hết hạn 10:10, học sinh trả 10:09, webhook đến 10:11 → trong hạn.
   - Hạn giao dịch và hạn giữ lịch là hai việc riêng: booking vẫn tự kiểm tra hạn giữ kế hoạch (bước 9). Lịch đã giải phóng thì hoàn và ghi rõ lý do.
7. Kết quả:
   - Đúng tiền, trong hạn → charge `PAID_AWAITING_HOLD`, gọi `hold` sang đối tác, ghi mỗi buổi một dòng `PENDING_HOLD`. Chưa báo booking.
   - Sau hạn → `refundCharge` đúng số thực thu, lý do `LATE`, không chốt lịch.
   - Sai tiền → `refundCharge` đúng số thực thu, lý do `MISMATCH`, không chốt lịch.
   - Thất bại → `FAILED`, học sinh được thử lại nếu kế hoạch còn hạn.
8. Kết quả lệnh `hold`:
   - Đối tác xác nhận → charge `HELD`, các dòng buổi `HELD`, ghi outbox `PaymentSucceeded`.
   - Đối tác từ chối → `refundCharge`, lý do `HOLD_FAILED`, không báo chốt.
   - Chưa có xác nhận sau 10 phút → charge `HOLD_UNKNOWN` ("Đang tra soát"), không hoàn ngay. Job gọi `lookup(commandId)` mỗi phút. Đối tác báo đã giữ → đi tiếp như xác nhận (booking tự từ chối nếu kế hoạch đã hết hạn, xem bước 9). Đối tác báo không giữ → `refundCharge`, lý do `HOLD_FAILED`.
   - Mỗi charge hoàn tối đa một lần: lệnh hoàn của charge dùng một `commandId` cố định, gửi lại bao nhiêu lần đối tác cũng chỉ hoàn một lần.
9. booking-service nhận `PaymentSucceeded` → kiểm tra hạn giữ kế hoạch còn hiệu lực và các buổi còn `HELD` → plan `CONFIRMED`, sessions `SCHEDULED`, phát `PlanConfirmed`. Kế hoạch đã hết hạn trong lúc chờ đối tác → booking từ chối chốt, phát `PlanConfirmFailed`; payment nhận sự kiện này thì `refundCharge` toàn bộ số thực thu, lý do `PLAN_EXPIRED`.
10. payment cũng nhận `PlanConfirmed` và ghi `plan_confirmed_at` lên charge. Nhờ vậy trang trạng thái thanh toán chỉ cần hỏi payment.

Mọi nhánh hoàn: gửi `refundCharge` thì charge `REFUNDING` kèm lý do (`LATE`, `MISMATCH`, `HOLD_FAILED`, `PLAN_EXPIRED`); chỉ chuyển `REFUNDED` khi webhook đối tác xác nhận đã hoàn.

Gia hạn dùng chung luồng này (charge loại `RENEWAL`).

### 4.2 Tiền theo buổi

booking phát sự kiện kết quả buổi; payment cập nhật dòng `session_funds` tương ứng.

| Sự kiện từ booking | Trạng thái tiền buổi | Ghi chú |
|---|---|---|
| Buổi nghiệm thu (bấm hoặc tự động sau 24h) | `ELIGIBLE`, loại `TAUGHT` | `service_date` = ngày dạy thật; `eligible_at` = lúc nghiệm thu |
| Học sinh vắng đã xác minh | `ELIGIBLE`, loại `COMPENSATION` | `service_date` = ngày buổi dự kiến (P05); `eligible_at` = lúc xác nhận vắng |
| Mở vụ việc | `LOCKED` | Chỉ khóa buổi liên quan (P14) |
| Admin kết luận lỗi gia sư | `REFUNDED` | Gọi `refundSession` sang đối tác |
| Học sinh tự hủy/dừng | Giữ nguyên, không hoàn | P06 |
| Admin hủy theo phạm vi rủi ro gia sư mất liên lạc | `REFUNDED` cho từng buổi được liệt kê | Gồm kỳ gia hạn đã trả chưa bắt đầu (P06) |

Chia tiền: `tutor = round(amount × 0.85)` đến đồng, `platform = amount − tutor` (P05). Ví dụ 200.000đ → 170.000 / 30.000.

Hai mốc thời gian của mỗi dòng tiền, không gộp:

- `service_date`: dòng thuộc tháng đối soát nào (tháng dương lịch Việt Nam, P05).
- `eligible_at`: thời điểm khoản được quyết toán đủ điều kiện (nghiệm thu, xác nhận vắng, hoặc admin kết luận vụ việc). Mốc 72 giờ của P11 tính từ đây.
- Mở vụ rồi kết luận cho gia sư → `eligible_at` đặt lại bằng lúc kết luận.

### 4.3 Đối soát và chi

1. 23:59 ngày 8 tháng M+1 (giờ Việt Nam, theo đồng hồ hệ thống) là mốc chốt `cutoff`. Job tạo `payout_batch` gồm các dòng `ELIGIBLE` có `service_date` thuộc tháng M hoặc trước đó và `eligible_at + 72 giờ ≤ cutoff`. Dòng chưa đủ sang đợt sau, không lùi ngày (P11).
   - Điều kiện luôn xét tại `cutoff`, không xét tại `app_now()`. Job chạy bù muộn (đồng hồ tua thẳng tới ngày 10, hoặc service khởi động lại) vẫn cho ra cùng một đợt.
   - Mỗi `cutoff` chỉ tạo một đợt (khóa duy nhất theo tháng).
2. Đợt chốt ngày 8 là **bản chốt cố định**: danh sách buổi và số tiền không sửa sau mốc, dùng để đối chiếu.
3. Tranh chấp mở sau mốc chốt, trước khi chi (ví dụ ngày 9): dòng của buổi đó chuyển `LOCKED`, vẫn nằm trong bản chốt nhưng không được chi. Kết luận cho gia sư → `eligible_at` đặt lại lúc kết luận, vào đợt sau. Kết luận lỗi gia sư → `refundSession`.
4. Ngày 10, ngay trước khi chi: kiểm tra lại từng dòng; chỉ dòng không bị khóa mới gọi `release`, rồi gọi `payout` theo lô, mỗi gia sư một dòng bằng tổng các dòng đã release. `release` chỉ gọi ở bước này, vì đối tác không có lệnh khóa lại khoản đã giải ngân.
   - Ví dụ: bản chốt có 8 buổi; ngày 9 học sinh khiếu nại một buổi → ngày 10 gia sư nhận 1.190.000đ cho 7 buổi, 170.000đ hiện "Đang chờ giải quyết".
5. Webhook chi thành công → `PAID_OUT`; thất bại → giữ trong đợt, admin bấm thử lại (cùng `commandId`).
6. Gia sư chưa qua xác minh tài khoản → các dòng của gia sư đó không release, không chi, chuyển đợt sau; báo gia sư khai thông tin.
7. Đã chi rồi mới có kết luận hoàn → dòng `RECOVER_DUE` (`CAN_THU_HOI`); admin đổi sang `RECOVERED` hoặc `HARD_TO_RECOVER` (P11).
8. Hằng ngày: tải CSV của đối tác, so số dư và trạng thái với sổ; lệch thì tạo cảnh báo cho admin.

### 4.4 Đổi lịch có thu bù

charge loại `TOP_UP` đúng số chênh dương, hạn 10 phút. Lịch cũ giữ nguyên, lịch mới tạm giữ. Trả đủ thì booking chốt lịch mới và giải phóng lịch cũ trong một transaction; thất bại/hết hạn thì bỏ giữ mới; tiền muộn hoàn (P03, P08).

## 5. Dữ liệu (`payment_db`)

| Bảng | Nội dung chính |
|---|---|
| `rank_prices` | Hạng, hình thức, đ/giờ, đ/ca (seed P15) |
| `charges` | plan, phiên bản kế hoạch, loại `PLAN` / `RENEWAL` / `TOP_UP`, số tiền, số thực thu, provider, `provider_ref` duy nhất, hạn, `paid_at` cổng báo, trạng thái, lý do hoàn, `plan_confirmed_at` |
| `charge_items` | charge, session, Hạng, hình thức, đơn giá đ/ca, số tiền; tổng các dòng = số tiền charge |
| `webhook_events` | `provider_ref` duy nhất, payload, kết quả xử lý |
| `session_funds` | session, plan, gia sư, số tiền, loại, trạng thái, phần gia sư/nền tảng, `service_date`, `eligible_at`, batch |
| `ledger_entries` | Sổ chỉ thêm: mỗi lần đổi trạng thái tiền một dòng, không sửa/xóa |
| `payout_batches`, `payout_lines` | Đợt chi, dòng chi theo gia sư, trạng thái |
| `tutor_payout_accounts` | Chủ tài khoản, số tài khoản (che khi hiển thị), trạng thái xác minh |
| `outbox` | Sự kiện chờ gửi Kafka |

`partner_db` của đối tác giả lập: tài khoản giữ tiền theo buổi, tài khoản gia sư, tài khoản nền tảng, giao dịch, lô chi. Hai database không đọc chéo.

## 6. Giao tiếp giữa service

- payment → booking: Kafka topic `payment.events` (`PaymentSucceeded`, `PaymentRefunded`), gửi qua outbox.
- booking → payment: topic `booking.events` (`PlanConfirmed`, `PlanConfirmFailed`, `SessionAccepted`, `LearnerAbsenceConfirmed`, `CaseOpened`, `CaseDecided`, `SessionsCancelledByAdmin`), cũng qua outbox.
- Consumer lưu `event_id` đã xử lý, nhận lặp thì bỏ qua.
- Đây là lần đầu dùng Kafka trong code; các luồng khác giữ REST nội bộ như hiện tại.
- booking bỏ cờ `PAYMENT_PENDING_MOCK`; `payment_status` lấy theo sự kiện.

## 7. Giao diện

- **Học sinh:** trang thanh toán (QR/redirect, đồng hồ đếm 10 phút, thử lại); trên trang kế hoạch hiện từng buổi đang giữ / đã giải ngân / đã hoàn; lịch sử giao dịch.
- **Trang trạng thái thanh toán** (`/learner/plans/{id}/payment`), mở lại được từ trang kế hoạch bất cứ lúc nào. Lấy charge mới nhất của phiên bản kế hoạch từ payment. Học sinh trả xong rồi đóng tab trước khi được chuyển về, mở lại kế hoạch vẫn thấy đúng số đã thu và kết quả chốt lịch.

  | Tình huống | Học sinh thấy | Hệ thống xử lý |
  |---|---|---|
  | Bấm "Xác nhận và thanh toán" hai lần hoặc tải lại trang | Cùng một yêu cầu thanh toán, cùng thời hạn còn lại | Trả lại charge đang chờ của đúng phiên bản kế hoạch; chỉ một giao dịch |
  | Quay về từ cổng trước khi payment nhận xác nhận | "Đang kiểm tra giao dịch", nút "Kiểm tra trạng thái" | Nút gọi `POST /api/v1/payments/charges/{id}/check`: payment hỏi cổng (`query`) và xử lý kết quả như webhook (trùng `provider_ref` thì bỏ qua). Khi demo không có tunnel cho IPN, nút này cũng thay được webhook |
  | Cổng đã xác nhận thu, đối tác hoặc booking còn xử lý | "Đã nhận tiền · Đang xác nhận lịch học" | Ẩn nút trả tiền. Có `plan_confirmed_at` thì hiện "Xem lịch học" |
  | Đã thu nhưng kế hoạch hết hạn, không chốt được lịch | "Đang hoàn 800.000đ" kèm mã giao dịch | Hoàn theo giao dịch gốc. Chỉ hiện "Đã hoàn" khi đối tác xác nhận (`REFUNDED`) |

- **Gia sư:** trang "Thu nhập": khai tài khoản nhận tiền, khoản chờ, đủ điều kiện, đợt chi kế tiếp, đã chi.
- **Admin:** đối soát theo đợt, chi lại dòng thất bại, khoản khóa, khoản cần thu hồi, doanh thu 15%, cảnh báo lệch CSV.
- **"Xem cách tính"** cạnh mọi số tiền chi (gia sư và admin): bấm vào 1.190.000đ thấy 7 buổi × 170.000đ (ngày dạy, lúc nghiệm thu, mốc đủ 72 giờ) và buổi thứ tám đang khóa vì vụ việc nào, kèm liên kết tới vụ. Dùng chính màn này để giải thích giữ tiền, đối soát và tranh chấp khi bảo vệ.
- **Trang đối tác giả lập** (`:9000`): màn trả tiền với các nút ca lỗi; số dư theo buổi/gia sư/nền tảng; lô chi.

## 8. Đồng hồ demo

### Mục đích

Tua thời gian toàn hệ thống để hội đồng xem trong vài phút những luồng thật sự kéo dài hàng giờ đến hàng tuần.

### Cơ chế

Đã làm cho tutor, booking, notification, assessment, care (2026-12-10). payment-service và đối tác giả lập tham gia khi xây phần thanh toán.

- Mỗi database có bảng một dòng `demo_clock(shift interval)` và hàm `app_now()` = `now()` + shift. Migration cũng đổi mọi cột `DEFAULT now()` thành `DEFAULT app_now()`.
- Java: `AppTime` trong `common-core` (`instant()`, `now()`, `today()`, `clock(zone)`), đọc shift qua bean `DemoClock` (cache 1 giây). `Schedule.today()` và mọi `Instant.now()` / `OffsetDateTime.now()` / `LocalDate.now()` nghiệp vụ đổi sang `AppTime`.
- 87 chỗ `now()` nghiệp vụ trong SQL đổi sang `app_now()`. `ClockUsageTest` (common-core) quét code main của 5 service, báo lỗi nếu còn `now()` hoặc `.now(` không qua `AppTime`.
- Profile thường: không có bean `DemoClock`, shift luôn 0, endpoint đồng hồ không đăng ký.
- **Giữ giờ thật** cho phần bảo mật: hạn JWT, mã OTP email, đăng nhập Google, giới hạn đăng nhập. Vì vậy identity (chỉ có thời gian bảo mật) và ai-service (hạn mức AI theo ngày, nhật ký gọi AI) không theo đồng hồ demo.
- Web: `appNow()` (`web/src/lib/app-time.ts`) = giờ máy + shift, dùng cho lịch, ô giờ đổi lịch, hạn xác nhận, hạn khiếu nại, đồng hồ bài kiểm tra. Đăng nhập, mã email và hạn token giữ `Date.now()`.

### Điều khiển

- Mỗi service theo đồng hồ có, dưới tiền tố API của nó: `GET .../demo/clock` (người đã đăng nhập; thanh giờ demo dùng), `PUT .../internal/demo/clock` và `POST .../internal/demo/jobs/run?last=` (chỉ token SERVICE).
- Admin gọi `POST /api/v1/identity/admin/demo/clock` với `advanceMinutes` hoặc `to` (chỉ profile `demo`). identity tua **lần lượt từng mốc**: mốc kế = mốc sớm nhất trong đích và `nextDue` của mọi service; đặt shift cho mọi service; chạy job theo thứ tự booking → tutor → assessment → notification → care; lặp tới đích. Giới hạn 400 ngày và 2000 mốc mỗi lần tua. `POST .../clock/run-jobs` chạy job ngay mà không tua.
- Job theo hạn cài `DemoJob`: `runDue()` chạy việc đã đến hạn, `nextDue()` báo hạn kế tiếp để identity dừng đúng lúc, `afterJump()` chạy một lần ở mốc cuối.
  - booking: hết hạn giữ lịch, tự nghiệm thu, xác nhận vắng, hết hạn báo hủy, hết hạn đổi ca.
  - care: mốc 06:00 hằng ngày (giờ Việt Nam). Cron giờ thật vẫn giữ; ở profile `demo`, mỗi mốc tua bù đúng một lần mốc 06:00 gần nhất chưa chạy.
  - tutor: đồng bộ EXP sau khi tua.
- Chỉ cho tua tới, vì tua lùi để lại các bản ghi mang giờ tương lai. Muốn về giờ thật thì đặt lại demo: nút "Đặt lại demo" (có xác nhận) gọi `POST /api/v1/identity/admin/demo/clock/reset`; mỗi service chạy `demo/reset.sql` của mình trong một transaction rồi đặt shift = 0, cuối cùng identity xóa tài khoản ngoài bộ demo. `clean-non-demo.ps1` chạy đúng các file SQL đó (thêm `chat_turns` của ai-service).
- Chuyển trạng thái theo hạn ghi **thời điểm đến hạn**, không ghi lúc job chạy. Ví dụ buổi đến hạn tự nghiệm thu lúc 08:00 ngày 5: dù job chạy bù ngày 10, `confirmed_at` (và sau này `eligible_at`) vẫn là 08:00 ngày 5. Đã áp dụng cho tự nghiệm thu, hết hạn giữ lịch, hết hạn đổi ca.
- VNPay sandbox chạy giờ thật. Khi đồng hồ đi trước (shift > 0), màn trả tiền chỉ cho chọn `PARTNER_MOCK`: đối tác giả lập theo đồng hồ demo, nên hạn QR, `paidAt` và hạn giữ lịch cùng một mốc giờ. Webhook gửi muộn của đối tác là một hạn trong `nextDue` của đối tác, nên tua tới là webhook đến đúng lúc.
- Khi có payment: danh sách mốc thêm 23:59 ngày 8 và ngày 10. Tại mỗi mốc: chạy job booking → chờ outbox booking trống và payment đã tiêu thụ hết sự kiện → chạy job payment → chạy job các service khác. Nhờ vậy payment không chốt đợt trước khi nhận sự kiện nghiệm thu.

### Trang "Bảng điều khiển demo" (`/admin/demo`)

- Đồng hồ hệ thống hiện tại và độ lệch so với giờ thật.
- Nút tua: +15 phút, +1 giờ, +2 giờ, +24 giờ, tới 23:59 ngày 8, tới ngày 10.
- Nút "Chạy job ngay".
- Nút "Đặt lại demo": hiện danh sách dữ liệu sẽ xóa, bấm "Xóa và về giờ thật" mới chạy.
- Thanh trên cùng mọi trang làm việc ở profile `demo`, chỉ hiện khi đồng hồ đi trước: "Giờ demo: … (đi trước giờ thật …)". Thanh hỏi lại giờ mỗi 30 giây; giờ đổi thì trang tự tải lại, nên cửa sổ học sinh và gia sư mở song song cũng theo kịp.

### Kịch bản kiểm chứng

| Hội đồng muốn xem | Thao tác | Kết quả mong đợi |
|---|---|---|
| Kết thúc đúng giờ | Tua tới giờ buổi → gia sư Bắt đầu → +2 giờ → Kết thúc | Ghi 120 phút; học sinh có 24 giờ xác nhận |
| Kết thúc sớm | Bắt đầu → +1 giờ → Kết thúc, chọn bên muốn dừng, ghi lý do | Ghi 60 phút thực tế; học sinh xác nhận hoặc phản đối |
| Kết thúc muộn | Bắt đầu → +2 giờ 30 → Kết thúc | Ghi 150 phút, không đổi lịch đã chốt, ca sau vẫn giữ |
| Học sinh im lặng | Sau Kết thúc → +24 giờ | Buổi tự nghiệm thu, tiền buổi `ELIGIBLE` |
| Giữ lịch hết hạn | Gia sư gửi kế hoạch → +24 giờ | Plan `EXPIRED`, lịch được giải phóng |
| Bấm thanh toán hai lần | Bấm "Xác nhận và thanh toán", tải lại trang, bấm lần nữa | Cùng một charge, cùng thời hạn còn lại; đối tác chỉ có một giao dịch |
| Trả xong rồi đóng tab | Trả trên trang đối tác, đóng tab trước khi được chuyển về → mở lại kế hoạch | Trang trạng thái hiện đúng số đã thu và "Xem lịch học" |
| Trả muộn | `PARTNER_MOCK`: tạo charge → +15 phút → trả trên trang đối tác | Hoàn đúng số thực thu, lý do `LATE`, không chốt lịch; "Đang hoàn" rồi "Đã hoàn" |
| Trả kịp, cổng báo muộn | `PARTNER_MOCK`: tạo charge lúc 10:00 (hạn 10:10) → +9 phút → bấm "Trả, gửi xác nhận muộn" → +2 phút | Webhook đến 10:11 nhưng `paidAt` 10:09 → trong hạn; giữ tiền và chốt lịch vì kế hoạch còn hạn giữ |
| Dạy hết 1 tháng, tiền có về không | Seed sẵn kế hoạch 8 buổi trong tháng M, đã nghiệm thu 7; buổi cuối đặt muộn nhất ngày 28 tháng M → demo buổi cuối, nghiệm thu → tới 23:59 ngày 8 tháng M+1 → tới ngày 10 | Cả 8 buổi đủ 72 giờ tại mốc chốt; gia sư thấy `PAID_OUT` 1.360.000đ, admin thấy doanh thu 240.000đ |
| Vừa lỡ mốc chốt | Buổi dự kiến ngày 30 tháng M; gia sư báo kết thúc muộn lúc 08:00 ngày 5 tháng M+1, học sinh im lặng → tự nghiệm thu 08:00 ngày 6 → bấm thẳng "tới ngày 10" | Buổi đó chỉ đủ 72 giờ lúc 08:00 ngày 9, sau mốc chốt → không vào đợt này; gia sư nhận ít hơn đúng 170.000đ, dòng chờ đợt sau |
| Tua từng mốc và nhảy thẳng cho cùng kết quả | Chạy cùng bộ dữ liệu hai lần (reset giữa hai lần): lần 1 tua từng mốc tới ngày 10, lần 2 bấm thẳng "tới ngày 10" | Danh sách buổi trong đợt, `eligible_at` và số tiền từng gia sư giống hệt nhau (cũng là test tự động) |
| Tranh chấp giữa ngày 8 và ngày 10 | Bản chốt ngày 8 có 8 buổi → ngày 9 học sinh khiếu nại một buổi → tới ngày 10 | Gia sư nhận 1.190.000đ; 170.000đ "Đang chờ giải quyết"; bản chốt vẫn hiện đủ 8 buổi |
| Đối tác giữ tiền nhưng xác nhận muộn | Trả tiền → trên trang đối tác bấm "Giữ tiền thành công, gửi xác nhận muộn" → tua +24 giờ | Charge `HOLD_UNKNOWN` rồi được tra soát; kế hoạch đã hết hạn nên booking từ chối chốt; hoàn đúng một lần số thực thu |
| Sai số tiền | Kế hoạch 800.000đ, trên trang đối tác trả 750.000đ | Hoàn 750.000đ theo giao dịch gốc, lý do `MISMATCH`, lịch không chốt |
| Lỗi gia sư được hoàn | Mở vụ → +72 giờ không bằng chứng → admin kết luận | Buổi `REFUNDED`, học sinh thấy đã hoàn |

Dữ liệu seed cho kịch bản "1 tháng" nằm trong profile `demo`, cùng chỗ với seed hiện có.

## 9. Thứ tự làm

1. Đồng hồ demo (cần cho mọi bước sau).
2. Giá P15 theo từng buổi, charge, webhook, đối tác giả lập (màn trả tiền), **trang trạng thái thanh toán mở lại được từ kế hoạch** (làm đầu tiên trong giao diện học sinh), outbox/Kafka, chốt lịch; gia hạn.
3. VNPay sandbox adapter.
4. Sổ tiền theo buổi, sự kiện từ booking, hoàn tiền, nối vụ việc.
5. Đối soát ngày 8, chi ngày 10, tài khoản gia sư, thu hồi, CSV.
6. Thu bù khi đổi lịch.
7. Giao diện từng vai trò đi kèm mỗi bước.

## 10. Không làm

Tiền thật, ví nội bộ, quỹ dự phòng, phí cổng, thẻ quốc tế, hóa đơn điện tử, tua lùi đồng hồ.

## 11. Cần cập nhật

- `Tai lieu/Kien_truc_va_tich_hop_nen_tang_gia_su.docx`: thêm VNPay sandbox, đối tác giả lập, đồng hồ demo.
- `docs/mock-contract.md`: endpoint và payload của đối tác giả lập khi triển khai.
- Báo cáo DATN: ghi rõ Escrow do đối tác có giấy phép giữ; nền tảng chỉ ra lệnh giải ngân/hoàn; vận hành thật cần pháp nhân, key live, đối tác thu hộ – chi hộ.

## Rủi ro

- Còn sót một `now()` nghiệp vụ thì thời gian giữa các service lệch nhau khi tua.
- Quy trình đăng ký VNPay sandbox và thẻ test chưa kiểm tra lại; dự phòng là payOS test hoặc chỉ dùng `PARTNER_MOCK`.
- Kafka là phụ thuộc vận hành mới cho booking và payment.
