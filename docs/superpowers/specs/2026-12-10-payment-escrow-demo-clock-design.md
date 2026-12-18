# Thanh toán giữ tiền hộ (Escrow) và đồng hồ demo

Ngày: 2026-12-10, cập nhật 2026-12-17. Người dùng chốt: làm thanh toán "thật nhất có thể" khi chưa có công ty hay key live; những gì thiếu thì tự dựng thay thế. Kèm đồng hồ demo để hội đồng kiểm chứng các luồng phụ thuộc thời gian (kết thúc sớm/muộn, tự nghiệm thu, đối soát ngày 8, chi ngày 10).

Bản cập nhật 2026-12-17 đổi ba điểm so với bản đầu: thu tiền qua **SePay Sandbox** thay VNPay; **Lumi là bên giữ tiền** thay cho đối tác giả lập, nên không còn lệnh giữ tiền `HOLD`; phí hệ thống là tỷ lệ lưu trên từng hóa đơn thay cho 85/15 cố định.

Áp dụng P02, P03, P05, P06, P07, P11, P14, P15. Không tiền thật.

Làm theo hai đợt. **Đợt 1**: thu, giữ và hoàn tiền. **Đợt 2**: kết toán từng buổi, hủy và phạt, đối soát, chi trả. Chỗ thuộc đợt 2 có ghi nhãn.

## 1. Hướng đi

- Người học chuyển khoản vào tài khoản thử nghiệm của chủ Lumi. **SePay Sandbox** ghi nhận tiền vào và báo cho payment-service bằng webhook.
- **Lumi là bên thứ ba giữ tiền** giữa người học và gia sư. Tiền nằm trong tài khoản chủ Lumi; payment-service ghi sổ phần đang giữ của từng buổi.
- `mock/payment-provider` (đối tác giả lập) chỉ **thực hiện lệnh hoàn và lệnh chi** từ tài khoản Lumi. Nó không giữ tiền. Nó chạy như một công ty riêng: container, database và API key riêng; webhook có chữ ký HMAC.
- `PARTNER_MOCK` vẫn là kênh thu dự phòng: khi không có mạng, khi cần tạo ca lỗi, hoặc khi đồng hồ demo đi trước giờ thật.
- Nhận giữ tiền thật cho người khác cần kiểm tra yêu cầu pháp lý trước khi vận hành thật.

| Thành phần | Cổng | Database | Ghi chú |
|---|---|---|---|
| payment-service | 8084 | `payment_db` | Hóa đơn, giao dịch thu, lệnh hoàn, sổ tiền |
| mock/payment-provider (đối tác giả lập) | 9000 | `partner_db` | Trang trả tiền giả lập, thực hiện lệnh hoàn (đợt 1) và chi (đợt 2) |
| SePay Sandbox | bên ngoài | — | Chạy local: SePay CLI (`sepay webhook listen`) chuyển webhook về 8088, không cần tunnel. Triển khai thật cần URL HTTPS công khai |

## 2. Thiếu gì, thay bằng gì

| Thiếu | Thay bằng |
|---|---|
| Công ty, tài khoản ngân hàng nối thật | SePay chế độ thử nghiệm: giao dịch được mô phỏng từ trang quản trị SePay |
| API hoàn tiền và chi hộ | Đối tác giả lập nhận lệnh, trả kết quả qua webhook hoặc tra cứu |
| eKYC gia sư **[Đợt 2]** | Gia sư khai tên chủ tài khoản và số tài khoản; đối tác giả lập "xác minh" (khớp tên, có thể từ chối) trước khi cho nhận tiền |
| File đối soát **[Đợt 2]** | Đối tác giả lập xuất CSV hằng ngày; job của payment-service so với sổ |
| Ca lỗi khó tạo bằng cổng thật | Trang đối tác giả lập có khu vực demo: trả thiếu, thiếu số dư, trả kịp nhưng báo muộn, thất bại, gửi lại webhook, từ chối hoàn, hoàn xong nhưng báo muộn |
| Thuế | Dòng khấu trừ theo tỷ lệ cấu hình, mặc định 0%; báo cáo ghi cần kế toán xác định |

Người học chọn kênh khi tạo hóa đơn: `SEPAY_SANDBOX` hoặc `PARTNER_MOCK`.

## 3. Giao tiếp với bên ngoài

| Việc | `SEPAY_SANDBOX` | `PARTNER_MOCK` |
|---|---|---|
| Hiện cách trả | QR có sẵn tài khoản nhận, số tiền và mã hóa đơn | Trang `/pay/{chargeId}` của đối tác |
| Báo tiền vào | `POST /api/v1/payments/webhooks/sepay`, HMAC-SHA256 trên `{timestamp}.{raw body}` | `POST /api/v1/payments/webhooks/partner`, HMAC-SHA256 trên raw body |
| Mã giao dịch | `id` của SePay (`referenceCode` có thể rỗng) | `providerRef` |
| Nhận ra hóa đơn | Mã hóa đơn trong nội dung chuyển khoản | `chargeId` |
| Lúc người học trả | `transactionDate` (giờ Việt Nam, giờ thật) | `paidAt` (theo đồng hồ demo) |
| Hoàn tiền | Lệnh `REFUND` gửi đối tác giả lập, kèm kênh và mã giao dịch gốc | Như bên trái |

Ba loại mã khác nhau, không dùng lẫn:

- **Mã hóa đơn** (`charges.code`, dạng `LUMI` + 10 ký tự): người học ghi trong nội dung chuyển khoản.
- **Mã giao dịch** (`receipts.provider_txn`): do bên thu cấp cho từng lần chuyển. Khóa chống ghi trùng là `(provider, provider_txn)`.
- **Mã lệnh** (`refunds.id`, đợt 2 thêm `payouts.id`): do payment-service tạo và lưu trước khi gửi. Gửi lại cùng mã thì đối tác trả kết quả lần trước, không làm lại. Chỉ khi đối tác xác nhận thất bại mới tạo lệnh mới với mã khác.

Chi tiết payload: `docs/mock-contract.md`. Khóa bí mật chỉ ở `.env`.

## 4. Luồng

### 4.1 Trả tiền kỳ học

1. Gia sư gửi kế hoạch → plan `PROPOSED`, giữ lịch tối đa 24 giờ, không vượt giờ buổi đầu trừ 12 giờ (P03).
2. Người học bấm "Xác nhận và thanh toán". payment-service chốt số tiền **đến từng buổi** trước khi tạo hóa đơn, lưu cùng phiên bản kế hoạch:
   - Mỗi buổi một dòng `charge_items` = đơn giá đ/ca của bảng P15 theo Hạng và hình thức lúc gửi kế hoạch. Ca dự kiến luôn 120 phút (P02, CA02), nên mọi buổi của một kế hoạch cùng đơn giá; giờ học thực tế dài hay ngắn không đổi số tiền (P04).
   - Tổng các dòng phải bằng số tiền hóa đơn; lệch thì không tạo. Số buổi phải >0, tổng tiền >0 (P02).
   - Tỷ lệ phí hệ thống được lưu trên hóa đơn lúc tạo (`fee_percent`, mặc định 15) và không đổi về sau.
3. Tạo hóa đơn hạn 10 phút, không vượt hạn giữ kế hoạch. Mỗi phiên bản kế hoạch chỉ có một hóa đơn đang chờ (khóa duy nhất).
   - Bấm lại hoặc tải lại trang khi hóa đơn còn chờ và còn hạn → trả lại đúng hóa đơn đó: cùng QR, cùng thời hạn còn lại.
   - Đổi kênh trả: hóa đơn cũ hết hạn ngay, hóa đơn mới theo kênh mới.
   - Hóa đơn cũ hết hạn hoặc thất bại thì mới tạo hóa đơn mới, không kéo dài hạn kế hoạch; QR cũ không dùng lại.
4. Người học trả theo QR SePay hoặc trên trang đối tác giả lập.
5. Webhook về payment-service (gateway mở riêng đường này, không cần JWT, bắt buộc chữ ký). Kiểm tra chữ ký trước khi đọc nội dung.
6. payment-service ghi **giao dịch thu** một lần theo `(provider, provider_txn)`. Giao dịch lặp lại thì trả OK và không làm gì thêm. Số ghi nhận luôn là **số thực thu**. Trong cùng transaction đó, giao dịch được quyết định theo bảng "Quyết định cho từng giao dịch thu" bên dưới.
7. Đúng hóa đơn: hóa đơn `PAID`, ghi khoản giữ cho từng buổi, ghi outbox `PaymentSucceeded`. Tất cả cùng một transaction, không có bước chờ bên thứ ba giữ tiền.
8. booking-service nhận `PaymentSucceeded` → kiểm tra hạn giữ kế hoạch còn hiệu lực và các buổi còn `HELD` → plan `CONFIRMED`, sessions `SCHEDULED`, phát `PlanConfirmed`. Không chốt được → phát `PlanConfirmFailed` kèm lý do.
9. payment nhận `PlanConfirmed` → ghi `plan_confirmed_at`. Nhận `PlanConfirmFailed` → hóa đơn `VOID`, các khoản giữ của hóa đơn chuyển sang hoàn.
10. Quá 10 phút chưa có câu trả lời của booking → gửi lại đúng sự kiện cũ (cùng `eventId`), lặp mỗi 10 phút và ghi cảnh báo.

Hạn trả xét theo **lúc người học trả**, không theo lúc webhook đến. Ví dụ QR hết hạn 10:10, trả lúc 10:09, webhook đến 10:11 → trong hạn. Hạn hóa đơn và hạn giữ lịch là hai việc riêng: lịch đã giải phóng thì booking từ chối và payment hoàn tiền.

Gia hạn dùng chung luồng này (hóa đơn loại `RENEWAL`).

#### Quyết định cho từng giao dịch thu

Xét từ trên xuống, dừng ở dòng đầu tiên khớp. Khóa dòng hóa đơn trước khi xét, nên hai giao dịch đến cùng lúc được xử lý lần lượt.

| Tình huống | Giao dịch thu | Hóa đơn | Lý do hoàn |
|---|---|---|---|
| Không tìm ra hóa đơn (thiếu mã, sai mã, dữ liệu đã đặt lại) | `REVIEW`, chờ admin | — | Admin hoàn tay: `MANUAL` |
| Hóa đơn đã có giao dịch khác thanh toán, kể cả khi lịch đã chốt | `REFUNDING` | Giữ nguyên | `DUPLICATE` |
| Trả sau hạn | `REFUNDING` | Giữ nguyên | `LATE` |
| Số tiền khác hóa đơn | `REFUNDING` | SePay: giữ nguyên, còn hạn thì vẫn trả lại đúng số được. `PARTNER_MOCK`: `FAILED`, vì trang đối tác chỉ nhận một lần trả; người học tạo yêu cầu mới | `MISMATCH` |
| Còn lại | `ALLOCATED` | `PAID` | — |

Không cộng dồn nhiều lần chuyển cho một hóa đơn.

#### Trạng thái

| Bản ghi | Trạng thái | Chuyển tới |
|---|---|---|
| Hóa đơn `charges` | `PENDING` | `PAID`, `EXPIRED`, `FAILED` |
| | `EXPIRED`, `FAILED` | `PAID` (trả trong hạn, báo muộn) |
| | `PAID` | `VOID` (booking từ chối chốt) |
| Giao dịch thu `receipts` | `ALLOCATED` | `REFUNDING` (khi hóa đơn `VOID`) |
| | `REFUNDING` | `REFUNDED` (đối tác xác nhận), `REVIEW` (đối tác từ chối hoàn) |
| | `REVIEW` | `REFUNDING` (admin hoàn tay, có ghi người thao tác) |
| Lệnh hoàn `refunds` | `PENDING` (chưa gửi) | `SENT` |
| | `SENT` | `DONE`, `FAILED`; đối tác chưa từng nhận thì về `PENDING` và gửi lại cùng mã |

Lệnh `SENT` quá 1 phút chưa có kết quả thì tra cứu mỗi phút. Chỉ báo người học "Đã hoàn" khi lệnh `DONE`.

### 4.2 Tiền theo buổi

Mỗi buổi đã trả có một dòng `session_funds` cho mỗi giao dịch thu. Một buổi có thể có nhiều dòng (tiền gốc và thu bù).

| Trạng thái | Ý nghĩa | Chuyển tới |
|---|---|---|
| `HELD` | Lumi đang giữ | `REFUNDING`; đợt 2 thêm `LOCKED`, `ELIGIBLE` |
| `REFUNDING` | Đã quyết định hoàn, có lệnh hoàn | `REFUNDED`, `REVIEW` |
| `REVIEW` **[Đợt 2]** | Đối tác từ chối hoàn riêng buổi này, chờ admin | `REFUNDING`, hoặc theo kết quả mới của buổi |
| `REFUNDED` | Đã hoàn | — |
| `LOCKED` **[Đợt 2]** | Đang có vụ việc hoặc chờ người học chọn đóng phạt | `HELD`, `ELIGIBLE`, `REFUNDING` |
| `ELIGIBLE` **[Đợt 2]** | Đủ điều kiện trả gia sư | `LOCKED`, `REFUNDING`, `PAYING` |
| `PAYING` **[Đợt 2]** | Nằm trong lệnh chi đã gửi | `PAID_OUT`, `ELIGIBLE` (đối tác xác nhận chi thất bại) |
| `PAID_OUT` **[Đợt 2]** | Gia sư đã nhận, kết toán xong | — |

- Trong đợt 1, buổi đã học hoặc đã hủy vẫn `HELD`. Việc đầu tiên của đợt 2 là lấy kết quả các buổi đó từ booking.
- Một buổi không bao giờ có lệnh hoàn và lệnh chi cùng chạy. Từ `PAYING` phải chờ kết quả lệnh chi rồi mới xét hoàn.
- Buổi đã `PAID_OUT` mà phải hoàn thì dòng tiền giữ nguyên `PAID_OUT` và tạo thêm hai bản ghi: lệnh hoàn đủ tiền cho người học, và khoản cần thu hồi `recoveries` (`DUE` → `RECOVERED` hoặc `HARD_TO_RECOVER`, thu được từng phần) bằng phần gia sư đã nhận. Lumi trả lại phần phí của mình.

Chia tiền: gia sư nhận = làm tròn đến đồng (giá buổi × (100 − `fee_percent`) / 100); phí Lumi = giá buổi − phần gia sư. Ví dụ 200.000đ, phí 15% → 170.000đ / 30.000đ.

#### Tiền theo từng kết quả buổi **[Đợt 2]**

Ví dụ một buổi 200.000đ, phí 15%, mức phạt 50%.

| Kết quả buổi | Tiền buổi | Người học nhận lại | Gia sư nhận | Phí Lumi |
|---|---|---|---|---|
| Nghiệm thu (bấm hoặc tự động sau 24 giờ) | `ELIGIBLE` | 0đ | 170.000đ | 30.000đ |
| Người học hủy sớm (từ 12 giờ, tối đa 2 lần), học bù xong | `HELD` đến khi học bù, rồi `ELIGIBLE` | 0đ | 170.000đ | 30.000đ |
| Hủy sát giờ, vắng, hoặc hủy từ lần thứ 3; đóng phạt và học bù | `LOCKED` → `HELD` → `ELIGIBLE` | 0đ | 170.000đ + 100.000đ tiền phạt | 30.000đ |
| Như trên nhưng bỏ buổi, quá 7 ngày, hoặc không xếp được lịch do người học | `LOCKED` → `ELIGIBLE` (mất buổi) | 0đ | 170.000đ | 30.000đ |
| Gia sư hủy, hoặc không xếp được lịch do gia sư | `REFUNDING` → `REFUNDED` | 200.000đ, cộng 100.000đ nếu đã đóng phạt | 0đ | 0đ |
| Kết luận `NO_FAULT` hoặc lỗi gia sư | `REFUNDING` → `REFUNDED` | 200.000đ | 0đ | 0đ |
| Không rõ lỗi do bên nào | `LOCKED`, chờ admin | Theo kết luận | Theo kết luận | Theo kết luận |
| Admin hủy do rủi ro gia sư (P06) | `REFUNDING` → `REFUNDED` từng buổi được liệt kê | 200.000đ mỗi buổi | 0đ | 0đ |
| Phải hoàn sau khi đã chi | `PAID_OUT` + khoản cần thu hồi 170.000đ | 200.000đ | −170.000đ khi thu hồi | −30.000đ |

Quy tắc phạt khác P05 ("không thêm phí chờ hay phạt vào đơn mới"): người dùng chốt ngày 2026-12-17, tiền phạt là hóa đơn riêng loại `PENALTY`, gia sư nhận toàn bộ.

Hai mốc thời gian của mỗi dòng tiền, không gộp **[Đợt 2]**:

- `service_date`: dòng thuộc tháng đối soát nào (tháng dương lịch Việt Nam, P05).
- `eligible_at`: thời điểm khoản đủ điều kiện (nghiệm thu, xác nhận vắng, mất buổi, hoặc admin kết luận vụ việc). Mốc 72 giờ của P11 tính từ đây. Mở vụ rồi kết luận cho gia sư → đặt lại bằng lúc kết luận.

#### Sổ tiền

`ledger_entries` chỉ thêm, database chặn sửa và xóa từng dòng. Mỗi dòng là một lần chuyển `amount` từ trạng thái này sang trạng thái khác, kèm thời điểm nghiệp vụ, nên dựng lại được số dư tại một mốc bất kỳ.

| Việc xảy ra | Từ | Đến |
|---|---|---|
| Tiền vào, thanh toán đúng hóa đơn (mỗi buổi một dòng) | `EXTERNAL` | `HELD` |
| Tiền vào, phải hoàn | `EXTERNAL` | `REFUNDING` |
| Tiền vào, chưa rõ hóa đơn | `EXTERNAL` | `REVIEW` |
| Không chốt được lịch (mỗi buổi một dòng) | `HELD` | `REFUNDING` |
| Đối tác xác nhận đã hoàn | `REFUNDING` | `REFUNDED` |
| Đối tác từ chối hoàn | `REFUNDING` | `REVIEW` |
| Admin hoàn tay | `REVIEW` | `REFUNDING` |
| Khóa, mở khóa, đủ điều kiện **[Đợt 2]** | `HELD` / `LOCKED` / `ELIGIBLE` | `HELD` / `LOCKED` / `ELIGIBLE` |
| Gửi lệnh chi **[Đợt 2]** | `ELIGIBLE` | `PAYING` |
| Chi xong **[Đợt 2]** | `PAYING` | `PAID_OUT` (phần gia sư), `FEE` (phần Lumi) |
| Hoàn sau khi chi **[Đợt 2]** | `RECEIVABLE` (phần gia sư), `FEE` (phần Lumi) | `REFUNDING` |
| Thu hồi được **[Đợt 2]** | `EXTERNAL` | `RECEIVABLE` |
| Không thu hồi được **[Đợt 2]** | `LOSS` | `RECEIVABLE` |
| Lumi trả gia sư ngoài đợt chi (`TO_TUTOR`) **[Đợt 2]** | `LOSS` | `PAID_OUT` |

Số dư một trạng thái = tổng vào − tổng ra. `RECEIVABLE` và `LOSS` âm khi gia sư còn nợ hoặc khi Lumi chịu lỗ. Phí Lumi được ghi nhận lúc đối tác xác nhận đã chi, không ghi khi mới thu; gia sư nhận 0đ (phí 100%) thì ghi ngay lúc kết toán.

### 4.3 Đối soát và chi **[Đợt 2]**

1. 23:59 ngày 8 tháng M+1 (giờ Việt Nam, theo đồng hồ hệ thống) là mốc chốt `cutoff`. Job tạo `payout_batch` gồm các dòng `ELIGIBLE` có `service_date` thuộc tháng M hoặc trước đó và `eligible_at + 72 giờ ≤ cutoff`. Dòng chưa đủ sang đợt sau, không lùi ngày (P11).
   - Điều kiện luôn xét tại `cutoff`, không xét tại `app_now()`. Chạy bù thì dựng lại trạng thái tại mốc đó từ sổ tiền, nên vẫn cho ra cùng một đợt.
   - Mỗi `cutoff` chỉ tạo một đợt (khóa duy nhất theo tháng). Bỏ lỡ nhiều tháng thì chốt và chi lần lượt từ tháng cũ nhất.
   - Trước khi chốt và trước khi chi, payment hỏi booking các kết quả còn thiếu. Booking không trả lời thì hoãn, thử lại sau một phút.
2. Đợt chốt ngày 8 là **bản chốt cố định**: danh sách buổi và số tiền không sửa sau mốc, dùng để đối chiếu.
3. Tranh chấp mở sau mốc chốt, trước khi chi (ví dụ ngày 9): dòng của buổi đó chuyển `LOCKED`, vẫn nằm trong bản chốt nhưng không được chi. Kết luận cho gia sư → `eligible_at` đặt lại lúc kết luận, vào đợt sau. Kết luận lỗi gia sư → hoàn buổi đó.
4. Ngày 10, ngay trước khi chi: hỏi lại booking về trạng thái buổi và vụ việc còn mở; chỉ dòng không bị khóa mới vào lệnh chi. Mỗi gia sư một lệnh chi gộp nhiều buổi.
   - Ví dụ: bản chốt có 8 buổi; ngày 9 người học khiếu nại một buổi → ngày 10 gia sư nhận 1.190.000đ cho 7 buổi, 170.000đ hiện "Đang chờ giải quyết".
5. Đối tác xác nhận → `PAID_OUT`; xác nhận thất bại → về `ELIGIBLE`, admin tạo lệnh mới với mã khác. Mất phản hồi thì tra cứu lệnh cũ trước.
6. Gia sư chưa có tài khoản đã xác minh → không chi, chuyển đợt sau; báo gia sư khai thông tin. Phần gia sư bằng 0đ (phí 100%) thì kết toán luôn, không gọi đối tác.
7. Đã chi rồi mới có kết luận hoàn → tạo khoản cần thu hồi (P11), xem mục 4.2.

#### Quy tắc đối soát

- **Đợt 1**, đúng ở mọi thời điểm: tổng thực thu = đang giữ + đang hoàn + đã hoàn + chờ admin xử lý. Với mỗi hóa đơn `PAID`: tổng khoản giữ theo buổi = số thực thu = số tiền hóa đơn. Với mỗi giao dịch thu: tổng lệnh hoàn chưa thất bại ≤ số thực thu.
- **Đợt 2**: tổng thu + đã thu hồi − đã hoàn − đã chi = tiền còn giữ (gồm khoản chờ chi, chờ hoàn) + phí Lumi đã ghi nhận + khoản chờ xử lý − khoản còn phải thu hồi − khoản khó thu hồi.
- **Đợt 2**, hằng ngày: so từng giao dịch thu của SePay và của `PARTNER_MOCK`, từng lệnh hoàn và chi của đối tác với sổ theo mã. Thiếu ở một bên, lệch số tiền hoặc lệch kết quả thì tạo cảnh báo cho admin. Không tự sửa sổ.
  - Chạy sau 01:00 cho mọi ngày đã kết thúc mà chưa so, nên tua đồng hồ hoặc service nghỉ vài ngày vẫn cho cùng kết quả. Bên kia không trả lời thì ngày đó ghi `FAILED` và thử lại sau một phút.
  - Báo cáo chỉ bị mất (webhook không tới) được ghi nhận bằng đúng đường xử lý webhook, không phải cảnh báo. Giao dịch SePay không có mã ngân hàng thì chỉ cảnh báo.
  - Mỗi ngày so thêm số dư từng trạng thái trong sổ với các bản ghi, và hỏi lại booking kết quả của mọi buổi còn giữ tiền.
  - Cảnh báo tự đóng khi lần so sau đã khớp, hoặc admin đóng kèm ghi chú.
- Không so với số dư hiển thị trên SePay: lệnh hoàn và chi là giả lập nên không trừ số dư đó.

### 4.4 Đổi lịch có thu bù **[Đợt 2]**

Hóa đơn loại `TOP_UP` đúng số chênh dương, hạn 10 phút. Lịch cũ giữ nguyên, lịch mới tạm giữ. Trả đủ thì booking chốt lịch mới và giải phóng lịch cũ trong một transaction; thất bại/hết hạn thì bỏ giữ mới; tiền muộn hoàn (P03, P08).

Đã làm như sau:

- Giá chỉ đổi khi đổi hình thức ONLINE/OFFLINE: kỳ đã trả giữ Hạng và bảng giá của lúc trả (G06, GS05). Payment tính chênh từng buổi qua `GET /internal/plans/{id}/mode-prices`; người đề nghị xác nhận đúng tổng chênh (`expectedAmount`), lệch thì `409 PRICE_CHANGED`.
- Chấp nhận với chênh dương: booking giữ giờ mới bằng các dòng `CHANGE_HELD` trỏ về buổi gốc, đề nghị chuyển `AWAITING_PAYMENT`. Hạn đóng là min(24h sau khi chấp nhận, giờ bắt đầu sớm nhất của buổi cũ hoặc mới). Mỗi hóa đơn vẫn hạn 10 phút trong khoảng đó, được tạo lại.
- Hóa đơn `TOP_UP` lấy % phí của hóa đơn gốc của kỳ, không phải phí hiện tại. Tiền đóng thêm chỉ theo buổi sau khi booking chốt (`PlanConfirmed`); trước đó kết quả buổi không đụng tới nó.
- Chênh âm: dời ngay, booking phát `PriceDropped`, payment hoàn phần chênh, lấy từ khoản đóng thêm mới nhất trước. Hoàn một phần khoản tiền thì ghi `refunds.partial`, khoản tiền giảm số, giữ trạng thái.
- Tiền phạt tính trên giá hiện tại của buổi (tiền kỳ cộng tiền đóng thêm đã chốt, chưa hoàn).

## 5. Dữ liệu (`payment_db`)

| Bảng | Nội dung chính |
|---|---|
| `rank_prices` | Hạng, hình thức, đ/giờ, đ/ca (seed P15) |
| `charges` | Hóa đơn: mã `code`, plan, phiên bản kế hoạch (hóa đơn `PENALTY`: mã khoản phạt), loại `PLAN` / `RENEWAL` / `TOP_UP` / `PENALTY`, số tiền, `fee_percent`, provider, hạn, trạng thái, `plan_confirmed_at` |
| `charge_items` | charge, session, Hạng, hình thức, đơn giá đ/ca, số tiền; tổng các dòng = số tiền hóa đơn |
| `receipts` | Giao dịch thu: `(provider, provider_txn)` duy nhất, hóa đơn (trống nếu chưa rõ), số thực thu, lúc trả, nội dung, trạng thái, lý do chờ xử lý. Mỗi hóa đơn tối đa một giao dịch `ALLOCATED` |
| `refunds` | Lệnh hoàn: giao dịch thu gốc, buổi (trống nếu hoàn cả giao dịch), số tiền, lý do, trạng thái, admin tạo lệnh (trống nếu hệ thống tạo), ghi chú |
| `session_funds` | Khoản giữ theo buổi: hóa đơn, session, giao dịch thu, số tiền, trạng thái, loại `SESSION` / `TOP_UP` / `PENALTY`, `subject_id` (buổi hoặc khoản phạt quyết định dòng này), gia sư, `fee_percent`, `service_date`, `eligible_at` |
| `outcomes` | Kết quả mới nhất booking đã báo cho mỗi buổi hoặc khoản phạt, kèm `version` |
| `fee_settings` | Lịch sử phần trăm phí; dòng cuối là mức đang áp dụng |
| `ledger_entries` | Sổ chỉ thêm, xem mục 4.2 |
| `payout_batches`, `payout_lines` | Đợt chốt, mỗi tháng một đợt, và bản chốt: từng buổi với số tiền không đổi sau mốc. Ngày chi chỉ ghi thêm `result` và lệnh chi của từng dòng |
| `payouts` | Lệnh chi theo gia sư: số tiền, tài khoản tại lúc chi, trạng thái như lệnh hoàn, mã giao dịch của đối tác |
| `tutor_payout_accounts` | Tài khoản nhận tiền. Chỉ lưu tài khoản đối tác đã xác minh, che khi hiển thị |
| `recoveries`, `recovery_entries` | Khoản xử lý riêng với gia sư và các bước admin đã ghi. `FROM_TUTOR`: thu lại sau chi. `TO_TUTOR`: Lumi nợ gia sư vì học viên đã được hoàn rồi gia sư mới thắng kháng nghị |
| `reconciliations`, `reconciliation_issues` | Kết quả đối soát từng ngày theo nguồn, và các sai lệch kèm người đóng, ghi chú |
| `outbox`, `processed_events` | Sự kiện chờ gửi Kafka, sự kiện đã xử lý |

`partner_db` của đối tác giả lập: giao dịch trên trang trả tiền, lệnh đã nhận và kết quả. Hai database không đọc chéo.

### Chuyển dữ liệu cũ

Migration chuyển mỗi `charges` cũ theo bảng dưới và tự dừng nếu tổng tiền trước và sau khác nhau. Sao lưu `payment_db` bằng `pg_dump` trước khi nâng cấp; bảng `charges_legacy` giữ trạng thái cũ để so từng hóa đơn.

| Trạng thái cũ | Hóa đơn | Giao dịch thu | Khoản giữ theo buổi | Lệnh hoàn | Sự kiện |
|---|---|---|---|---|---|
| `PENDING`, `EXPIRED`, `FAILED` | Giữ nguyên | — | — | — | — |
| `PAID_AWAITING_HOLD`, `HOLD_UNKNOWN` | `PAID` | `ALLOCATED` | `HELD` từ `charge_items` | — | Ghi `PaymentSucceeded` vào outbox: trước đây chưa từng phát |
| `HELD`, đã có `plan_confirmed_at` | `PAID` | `ALLOCATED` | `HELD` | — | Không phát lại |
| `HELD`, chưa có kết quả chốt lịch | `PAID` | `ALLOCATED` | `HELD` | — | Job gửi lại sự kiện cũ, cùng `eventId` |
| `REFUNDING` | `VOID` nếu lý do `PLAN_EXPIRED`, `DUPLICATE` hoặc `HOLD_FAILED`; còn lại `EXPIRED` | `REFUNDING` | — | Giữ mã lệnh cũ, `SENT` hoặc `PENDING` theo `refund_sent_at` | — |
| `REFUNDED` | Như trên | `REFUNDED` | — | `DONE` | — |
| `REFUND_FAILED` | Như trên | `REVIEW` | — | `FAILED` | — |

## 6. Giao tiếp giữa service

- payment → booking: Kafka topic `payment.events` (`PaymentSucceeded`, `PaymentRefunded`), gửi qua outbox. Dạng sự kiện không đổi so với trước khi nâng cấp.
- booking → payment: topic `booking.events`, cũng qua outbox.

| Sự kiện booking | Nội dung | payment làm gì |
|---|---|---|
| `PlanConfirmed` | `planId`, `chargeId` | Ghi `plan_confirmed_at` |
| `PlanConfirmFailed` | `planId`, `chargeId`, `reason` | Hóa đơn `VOID`, hoàn toàn bộ |
| `SessionOutcome` **[Đợt 2]** | `subjectId` = `sessionId`, `planId`, `learnerId`, `tutorId`, `version`, `outcome`, `at`, `serviceDate`, `caseId` | Chuyển trạng thái tiền của buổi |
| `PenaltyOutcome` **[Đợt 2]** | Như trên, `subjectId` = mã lần hủy hoặc vắng, thêm `deadline` | `DUE`: cho tạo hóa đơn `PENALTY` tới hạn; `CLOSED`: không thu nữa; `LOCKED`: khóa; `KEEP`: giữ cho gia sư; `REFUND`: hoàn cho người học |

- `SessionOutcome` dùng một loại sự kiện cho mọi kết quả của buổi. `outcome`: `ACCEPTED`, `ABSENCE_CONFIRMED`, `FORFEITED` → `ELIGIBLE`; `LOCKED` → `LOCKED`; `REOPENED` → `HELD`; `REFUND` → `REFUNDING`. `at` là thời điểm nghiệp vụ, không phải lúc job chạy.
- payment báo lại `PenaltyPaid` (`penaltyId`, `sessionId`, `paidAt`, `chargeId`) trên `payment.events` khi tiền phạt trả đúng hạn, xét theo giờ trả. Booking mở khóa buổi, kể cả buổi đã ghi mất vì webhook đến muộn.
- payment đọc lại các kết quả còn thiếu qua `POST /api/v1/bookings/internal/money-outcomes` trước khi chốt kỳ và trước khi chi.
- `version` tăng dần theo từng buổi. payment lưu version cuối và bỏ qua sự kiện có version nhỏ hơn hoặc bằng, nên sự kiện cũ đến muộn không ghi đè kết quả mới. Đảo kết luận là một version mới.
- Consumer lưu `event_id` đã xử lý trong cùng transaction với thay đổi, nhận lặp thì bỏ qua. Lỗi tạm thời được thử lại với khoảng cách tăng dần tới khi thành công; chỉ sự kiện hỏng hoặc bị luật nghiệp vụ từ chối mới ghi lỗi và bỏ qua (`EventRetry`).

## 7. Giao diện

- **Người học:** trang thanh toán (chọn kênh, QR hoặc chuyển sang trang đối tác, đồng hồ đếm 10 phút, thử lại), số tiền Lumi đang giữ, kết quả từng lần hoàn. Đợt 2 thêm tiến độ từng buổi.
- **Trang trạng thái thanh toán** (`/learner/plans/{id}/payment`), mở lại được từ trang kế hoạch bất cứ lúc nào. Trả xong rồi đóng tab, mở lại kế hoạch vẫn thấy đúng số đã thu và kết quả chốt lịch.

  | Tình huống | Người học thấy | Hệ thống xử lý |
  |---|---|---|
  | Bấm "Xác nhận và thanh toán" hai lần hoặc tải lại trang | Cùng một yêu cầu thanh toán, cùng thời hạn còn lại | Trả lại hóa đơn đang chờ của đúng phiên bản kế hoạch |
  | Trả xong, payment chưa nhận webhook | "Đang kiểm tra giao dịch", nút "Kiểm tra trạng thái" | Nút gọi `POST /api/v1/payments/charges/{id}/check`: payment hỏi bên thu và xử lý kết quả như webhook, trùng mã giao dịch thì bỏ qua |
  | Đã thu, booking còn xử lý | "Đã nhận tiền · Đang xác nhận lịch học" | Ẩn nút trả tiền. Có `plan_confirmed_at` thì hiện "Xem lịch học" |
  | Đã thu nhưng không chốt được lịch, trả trễ, sai tiền hoặc trả trùng | "Đang hoàn 800.000đ" kèm lý do và mã giao dịch | Chỉ hiện "Đã hoàn" khi đối tác xác nhận |

- **Admin, đợt 1:** danh sách giao dịch chờ xử lý (thiếu hoặc sai mã hóa đơn, hoàn thất bại), hoàn tay kèm ghi chú; hệ thống lưu người thao tác.
- **Gia sư [Đợt 2]:** trang "Thu nhập": khai tài khoản nhận tiền, khoản chờ, đủ điều kiện, đợt chi kế tiếp, đã chi.
- **Admin [Đợt 2]:** `/admin/finance` (tổng theo kỳ, số dư lúc này, danh sách thanh toán, hoàn, chi có bộ lọc, đối soát), chi tiết từng hóa đơn với dòng thời gian, `/admin/payouts` (chi lại lệnh lỗi, khoản cần thu hồi), cấu hình phí.
- **CSKH [Đợt 2]:** `/support/payments` tra cứu bằng đúng mã học viên đưa; không duyệt danh sách, không thấy phần gia sư và phí.
- **"Xem cách tính" [Đợt 2]** cạnh mọi số tiền chi (gia sư và admin): bấm vào 1.190.000đ thấy 7 buổi × 170.000đ (ngày dạy, lúc nghiệm thu, mốc đủ 72 giờ) và buổi thứ tám đang khóa vì vụ việc nào, kèm liên kết tới vụ. Dùng chính màn này để giải thích giữ tiền, đối soát và tranh chấp khi bảo vệ.
- **Trang đối tác giả lập** (`:9000`): màn trả tiền; các nút ca lỗi nằm trong khu vực demo riêng.

## 8. Đồng hồ demo

### Mục đích

Tua thời gian toàn hệ thống để hội đồng xem trong vài phút những luồng thật sự kéo dài hàng giờ đến hàng tuần.

### Cơ chế

Áp dụng cho tutor, booking, payment, notification, assessment, care và đối tác giả lập.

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
- SePay chạy giờ thật. Khi đồng hồ đi trước (shift > 0), chỉ cho chọn `PARTNER_MOCK`, kiểm tra ở cả backend và giao diện: đối tác giả lập theo đồng hồ demo, nên hạn hóa đơn, `paidAt` và hạn giữ lịch cùng một mốc giờ.
- Không cho tua khi còn hóa đơn SePay đang chờ và còn hạn. identity hỏi payment trước khi đổi giờ bất kỳ service nào; payment đồng thời chặn tạo hóa đơn SePay mới trong lúc tua.
- Webhook của giao dịch cũ đến sau khi đặt lại demo không còn hóa đơn tương ứng, nên vào danh sách chờ admin.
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
| Dạy hết 1 tháng, tiền có về không | Chạy `infra/demo/one-month.mjs`: kế hoạch 8 buổi trong tháng M, đã nghiệm thu 7 → demo buổi cuối, nghiệm thu → tới 23:59 ngày 8 tháng M+1 → tới ngày 10 | Cả 8 buổi đủ 72 giờ tại mốc chốt; gia sư thấy `PAID_OUT` 1.360.000đ, admin thấy doanh thu 240.000đ |
| Vừa lỡ mốc chốt | Buổi dự kiến ngày 30 tháng M; gia sư báo kết thúc muộn lúc 08:00 ngày 5 tháng M+1, học sinh im lặng → tự nghiệm thu 08:00 ngày 6 → bấm thẳng "tới ngày 10" | Buổi đó chỉ đủ 72 giờ lúc 08:00 ngày 9, sau mốc chốt → không vào đợt này; gia sư nhận ít hơn đúng 170.000đ, dòng chờ đợt sau |
| Tua từng mốc và nhảy thẳng cho cùng kết quả | Chạy cùng bộ dữ liệu hai lần (reset giữa hai lần): lần 1 tua từng mốc tới ngày 10, lần 2 bấm thẳng "tới ngày 10" | Danh sách buổi trong đợt, `eligible_at` và số tiền từng gia sư giống hệt nhau (cũng là test tự động) |
| Tranh chấp giữa ngày 8 và ngày 10 | Bản chốt ngày 8 có 8 buổi → ngày 9 học sinh khiếu nại một buổi → tới ngày 10 | Gia sư nhận 1.190.000đ; 170.000đ "Đang chờ giải quyết"; bản chốt vẫn hiện đủ 8 buổi |
| Hoàn tiền nhưng đối tác báo muộn | Trên trang đối tác chọn "Hoàn xong, báo muộn" → trả thiếu → chờ 1 phút | "Đang hoàn", payment tra cứu lệnh rồi chuyển "Đã hoàn"; chỉ hoàn một lần |
| Đối tác từ chối hoàn | Trên trang đối tác chọn "Từ chối hoàn" → trả thiếu → admin mở danh sách chờ xử lý, hoàn tay | Giao dịch vào danh sách chờ; lệnh mới có mã khác, lưu người thao tác |
| Trả hai lần cho một hóa đơn | `SEPAY_SANDBOX`: mô phỏng hai giao dịch cùng mã hóa đơn | Lần đầu chốt lịch; lần hai hoàn, lý do `DUPLICATE`, lịch không đổi |
| Sai số tiền | Kế hoạch 800.000đ, trên trang đối tác trả 750.000đ | Hoàn 750.000đ theo giao dịch gốc, lý do `MISMATCH`, lịch không chốt |
| Lỗi gia sư được hoàn | Mở vụ → +72 giờ không bằng chứng → admin kết luận | Buổi `REFUNDED`, học sinh thấy đã hoàn |

Kịch bản "1 tháng" do `infra/demo/one-month.mjs` tạo qua API thật, không phải seed SQL: lịch học, sổ tiền và sao kê của đối tác nằm ở ba database, nên phải sinh từ cùng một luồng mới khớp khi đối soát. Cách chạy: `README.md`.

## 9. Thứ tự làm

Đã có: đồng hồ demo, giá P15 theo từng buổi, hóa đơn, trang trạng thái thanh toán, outbox/Kafka, chốt lịch, gia hạn.

**Đợt 1**

1. Transaction và cách nhận sự kiện Kafka.
2. Mô hình tiền, sự kiện, hợp đồng mock, quy tắc đối soát (tài liệu này).
3. Tách hóa đơn, giao dịch thu, lệnh hoàn; chuyển dữ liệu cũ; bỏ `HOLD`.
4. SePay Sandbox.

**Đợt 2**

5. Kết toán từng buổi, hủy và xếp bù, phạt, tranh chấp, chốt ngày 8, chi ngày 10, thu hồi, cấu hình phí.
6. Đối soát, dashboard, kiểm thử xuyên suốt.
7. Thu bù khi đổi lịch, xuất Excel.

## 10. Không làm

Tiền thật, ví nội bộ, quỹ dự phòng, phí cổng, thẻ quốc tế, hóa đơn điện tử, tua lùi đồng hồ.

## 11. Cần cập nhật

- `Tai lieu/Kien_truc_va_tich_hop_nen_tang_gia_su.docx`: thêm SePay Sandbox, đối tác giả lập, đồng hồ demo.
- Báo cáo DATN: ghi rõ Lumi giữ tiền hộ chỉ là mô phỏng; vận hành thật cần pháp nhân, kiểm tra yêu cầu pháp lý về giữ tiền hộ, tài khoản ngân hàng nối thật và dịch vụ chi hộ.

## Rủi ro

- Còn sót một `now()` nghiệp vụ thì thời gian giữa các service lệch nhau khi tua.
- SePay Sandbox cần mạng và URL công khai cho webhook; dự phòng là `PARTNER_MOCK`.
- Trang mô phỏng giao dịch của SePay cho sửa số tiền và nội dung, nên backend luôn đối chiếu với hóa đơn.
- Kafka là phụ thuộc vận hành mới cho booking và payment.
