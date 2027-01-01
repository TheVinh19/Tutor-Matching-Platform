# Hợp đồng với bên thu, hoàn và chi tiền

Tài liệu này mô tả hai bên mà payment-service nói chuyện: đối tác giả lập (`mock/payment-provider`) và SePay Sandbox. Mô hình tiền và các bảng trạng thái nằm trong đặc tả `docs/superpowers/specs/2026-12-10-payment-escrow-demo-clock-design.md`. Không dùng tiền thật.

## Ranh giới

- Lumi giữ tiền và ghi sổ trong payment-service. Đối tác giả lập **không giữ tiền**: nó có trang trả tiền dự phòng và thực hiện lệnh hoàn, lệnh chi.
- Đối tác giả lập là ứng dụng riêng, cổng 9000, database `partner_db`; không dùng chung code hay database với nền tảng.
- Không tin số tiền do phía khách nhập: payment so số bên thu báo đã nhận với số tiền đã chốt theo buổi.
- Bên thu không quyết định chốt lịch, EXP hay vụ việc. Booking chỉ nhận sự kiện `PaymentSucceeded` mà payment phát sau khi kiểm tra.

## Đối tác giả lập: API cho nền tảng

Mọi lệnh gửi header `X-Api-Key` (`PARTNER_API_KEY` trong `.env`). Sai key → 401.

| Lệnh | Payload | Trả về |
|---|---|---|
| `POST /api/charges` | `chargeId`, `amount`, `expiresAt`, `returnUrl`, `webhookUrl`, `code` (mã hóa đơn Lumi, hiện trên trang; có thể thiếu) | `payUrl`. Cùng `chargeId` gửi lại không tạo giao dịch mới |
| `GET /api/charges/{id}` | | `status` (`PENDING`, `PAID`, `FAILED`), `providerRef`, `paidAmount`, `paidAt`, `reason` (lý do khi `FAILED`). Dùng cho nút "Kiểm tra trạng thái" |
| `POST /api/commands` | Xem bảng lệnh bên dưới | `ACCEPTED`; kết quả về bằng webhook. Cùng `commandId` chỉ thực hiện một lần, lần sau trả kết quả lần trước |
| `GET /api/commands/{id}` | | `result`: `OK`, `REJECTED` hoặc `NOT_FOUND` (chưa nhận lệnh); `reference`: mã giao dịch của lệnh chi |
| `GET /api/statement?from&to` | Hai mốc giờ ISO, gồm `from`, không gồm `to` | CSV `type,id,order,amount,status,at`, xem mục "Sao kê" |
| `POST /api/accounts/verify` | `bankCode`, `accountNo`, `holder` | `result`: `VERIFIED` hoặc `REJECTED` |
| `PUT /api/demo/clock`, `POST /api/demo/reset` | `shiftMillis` | Đồng hồ demo và đặt lại dữ liệu, do payment-service gọi |

### Lệnh

| `kind` | Payload | Ghi chú |
|---|---|---|
| `REFUND` | `commandId`, `provider`, `providerTxn`, `amount`, `webhookUrl`, tùy chọn `account` (`bankCode`, `accountNo`, `holder`) | Hoàn theo giao dịch gốc. Có `account` thì tiền về tài khoản ngân hàng học sinh đã khai trong Hồ sơ, bất kể ai đã trả. Học sinh đã khai PayPal thì không dùng lệnh này, xem mục PayPal Sandbox. Giao dịch gốc có thể của SePay: đối tác không bắt buộc có giao dịch đó trong dữ liệu của mình. `amount` > 0 |
| `PAYOUT` | `commandId`, `tutorId`, `account` (`bankCode`, `accountNo`, `holder`), `amount`, `lines` (`sessionId`, `amount`), `webhookUrl` | Chi cho gia sư từ tài khoản Lumi. Một lệnh gộp nhiều buổi của một gia sư; `amount` = tổng `lines`, lệch thì 400 |

Không còn lệnh `HOLD`. Lệnh `REFUND_CHARGE` cũ được thay bằng `REFUND`; lệnh cũ đã có kết quả thì tra cứu hoặc gửi lại cùng `commandId` vẫn nhận đúng kết quả đó.

Mất phản hồi thì tra cứu, hoặc gửi lại **cùng** `commandId`. Chỉ khi nhận `REJECTED` mới được tạo lệnh mới với `commandId` khác. Lệnh chi mà tra cứu trả `NOT_FOUND` được gửi lại cùng `commandId` nhưng bỏ các buổi vừa bị khóa vì vụ việc trong lúc chờ; số tiền giảm theo.

### Sao kê

Payment lấy sao kê mỗi ngày để đối soát. Mỗi dòng là một việc đối tác đã làm, theo giờ của đối tác (đồng hồ demo):

| `type` | `id` | `order` | `status` |
|---|---|---|---|
| `PAYMENT` | `providerRef` | `chargeId` | `PAID`. Có cả giao dịch đang giữ lại webhook |
| `REFUND` | `commandId` | `providerTxn` gốc | `OK`, `REJECTED` |
| `PAYOUT` | `commandId` | `reference`, trống khi bị từ chối | `OK`, `REJECTED` |

## Đối tác giả lập: webhook

`POST` tới `webhookUrl`, header `X-Partner-Signature` = HMAC-SHA256 (hex) của nguyên body với `PARTNER_WEBHOOK_SECRET`. Payment từ chối chữ ký sai (401).

- Kết quả thanh toán: `{"type":"PAYMENT","chargeId","providerRef","status","paidAmount","paidAt","reason"}`. `reason` chỉ có khi `FAILED`: `CARD_DECLINED_BALANCE`, `CARD_LOCKED`, `OTP_FAILED`, `CANCELLED`, `EXPIRED`, hoặc `null` (nút demo "Thanh toán thất bại", dữ liệu cũ). `paidAt` là lúc người học trả, nằm trong phần được ký; payment xét hạn theo mốc này. Cùng `providerRef` gửi lại thì payment bỏ qua.
- Kết quả lệnh: `{"type":"COMMAND","commandId","kind","result"}`, `result` là `OK` hoặc `REJECTED`. Lệnh chi có thêm `reference`. Cùng `commandId` gửi lại thì payment bỏ qua.

## Trang trả tiền và các ca lỗi

`/pay/{chargeId}` là trang checkout "Lumi Pay (giả lập)": bên trái thông tin đơn (số tiền, giá trị đơn, phí 0đ, mã hóa đơn, nhà cung cấp Lumi, hạn và đồng hồ đếm ngược theo giờ đối tác), bên phải các bước. Lumi không nhận và không lưu số thẻ.

| Bước | Cách chạy |
|---|---|
| Chọn phương thức | Một khung ở giữa: App Ngân hàng và Ví điện tử (QR), Thẻ nội địa và tài khoản ngân hàng, Thẻ thanh toán quốc tế. "Quay lại" về Lumi, giữ nguyên hóa đơn; "Hủy thanh toán" → `FAILED`, `CANCELLED`. Các bước sau có cột "Thông tin đơn hàng" bên trái |
| QR | Ảnh QR minh họa đóng gói sẵn (không cần mạng, không quét được), số tiền và mã hóa đơn. "Mô phỏng: đã quét và thanh toán" → trả đúng số tiền |
| Thẻ nội địa | Số thẻ, tên chủ thẻ, ngày phát hành `MM/YY` |
| Thẻ quốc tế | Số thẻ, tên, ngày hết hạn `MM/YY`, CVV 3 số |
| OTP | Chỉ mở sau khi thẻ hợp lệ. OTP thử `123456`. Số lần sai đếm theo hóa đơn (mọi tab dùng chung); sai lần thứ 3 → `FAILED`, `OTP_FAILED` |

Thẻ thử (kiểm tra định dạng và Luhn trước):

| Số thẻ | Form | Kết quả |
|---|---|---|
| `9704000000000018` | Nội địa | Sang OTP, đúng OTP thì trả thành công |
| `9704000000000026` | Nội địa | `FAILED`, `CARD_DECLINED_BALANCE` |
| `9704000000000034` | Nội địa | `FAILED`, `CARD_LOCKED` |
| `4111111111111111` | Quốc tế | Sang OTP, đúng OTP thì trả thành công |
| Thẻ khác | | "Thẻ không hợp lệ", chưa tạo giao dịch, nhập lại được |

Thẻ bị từ chối, sai OTP 3 lần, hủy hoặc hết hạn: hóa đơn `FAILED`, mock gửi webhook kèm `reason` rồi chuyển về trang thanh toán của Lumi; người học bấm "Thử lại" để tạo hóa đơn mới. QR và OTP kiểm tra hạn bằng giờ đối tác tại lúc xác nhận, kể cả khi trang mở từ trước: quá hạn thì không ghi `PAID`, lý do `EXPIRED`.

Các nút dưới đây nằm trong khu vực "Tình huống kiểm thử" (ẩn). Chúng gửi `POST /pay/{id}` với `action=pay|underpay|poor|late|fail|send` như trước; script demo một tháng (`infra/demo/one-month.mjs`) và collection Postman `muc3` gọi thẳng `action=pay`:

| Nút | Kết quả phía nền tảng |
|---|---|
| Trả thiếu 50.000đ | Hoàn đúng số đã nhận, lý do `MISMATCH`; người học tạo yêu cầu mới |
| Thiếu số dư | Giao dịch không thành công, không báo gì cho nền tảng; trả lại được ngay |
| Trả, gửi xác nhận muộn | Chưa báo ngay; bấm "Gửi xác nhận" sau khi tua đồng hồ quá hạn: trả trong hạn vẫn được chốt, trả sau hạn thì hoàn `LATE` |
| Trả đúng (bỏ qua thẻ) | Như thanh toán thành công |
| Thanh toán thất bại | `FAILED` không có `reason`, người học tạo yêu cầu mới nếu kế hoạch còn giữ lịch |
| Gửi lại webhook | Cùng `providerRef`, không ghi tiền hai lần |
| Khi hoàn tiền: từ chối | Giao dịch vào danh sách chờ admin xử lý |
| Khi hoàn tiền: xong nhưng báo muộn | Không gửi webhook; payment tra `GET /api/commands/{id}` sau 1 phút |

Lệnh chi không có trang riêng, nên số tài khoản quyết định ca demo:

| Số tài khoản kết thúc bằng | Kết quả |
|---|---|
| `000` | Không xác minh được, gia sư phải nhập tài khoản khác |
| `999` | Lệnh chi đầu tiên và lệnh hoàn đầu tiên bị từ chối, lệnh sau chạy được: dùng để demo admin chi lại, hoàn lại |
| `888` | Chi hoặc hoàn xong nhưng không gửi webhook: payment tra cứu sau 1 phút |
| Khác | Chi thành công |

## SePay Sandbox

Nguồn: tài liệu webhook tại `developer.sepay.vn`, xem ngày 2026-12-17.

SePay gọi `POST /api/v1/payments/webhooks/sepay` mỗi khi tài khoản thử nghiệm có giao dịch. Khi chạy local, `sepay webhook listen` chuyển nguyên body và header về máy (xem `README.md`).

- Header `X-SePay-Signature: sha256=<hex>` = HMAC-SHA256 của `{timestamp}.{raw body}`; `X-SePay-Timestamp` là giây Unix. Payment từ chối chữ ký sai hoặc timestamp lệch quá 5 phút so với giờ thật (401).
- Trả HTTP 200 với `{"success": true}` trong 30 giây. Kết quả khác thì SePay gửi lại.

| Trường | Payment dùng để |
|---|---|
| `id` | Khóa chống trùng, không đổi giữa các lần gửi lại |
| `transferType` | Chỉ xử lý `in`; `out` trả thành công và bỏ qua |
| `accountNumber` | Phải đúng tài khoản nhận đã cấu hình; khác thì bỏ qua và ghi cảnh báo |
| `transferAmount` | Số thực thu |
| `code`, `content` | Tìm mã hóa đơn `LUMI` + 10 ký tự, không phân biệt hoa thường. Không có mã, hoặc có hai mã khác nhau, thì coi như không rõ hóa đơn |
| `transactionDate` | Lúc người học trả, giờ Việt Nam |
| `referenceCode` | Mã của ngân hàng, có thể trống. Dùng để nhận ra cùng một giao dịch khi hỏi API |

Giao dịch không tìm được hóa đơn vẫn được ghi nhận và chuyển cho admin.

Khi mất webhook, nút "Kiểm tra trạng thái" hỏi `GET https://userapi-sandbox.sepay.vn/v2/transactions?q={mã hóa đơn}&transfer_type=in` với token Test mode. API này đánh số giao dịch bằng UUID, khác `id` số nguyên trong webhook. Vì vậy payment coi hai báo cáo là một giao dịch khi trùng `reference_number`/`referenceCode`, số tiền và giây chuyển. Giao dịch không có mã ngân hàng thì không ghi nhận từ API; gửi lại webhook từ trang quản trị SePay hoặc bằng `sepay webhook replay`.

Đối soát hằng ngày dùng cùng API với `transaction_date_from`, `transaction_date_to` (gồm cả hai đầu, `yyyy-MM-dd HH:mm:ss` giờ Việt Nam), `transaction_date_sort=asc`, `per_page=100` và `page`; nguồn: trang "Danh sách giao dịch" của SePay API v2, xem ngày 2026-12-18. Không có `SEPAY_API_TOKEN` thì ngày đó ghi `SKIPPED`.

QR lấy từ `https://vietqr.app/img` của SePay, có sẵn số tài khoản, số tiền và mã hóa đơn. Dùng ngân hàng không bắt buộc tài khoản ảo, ví dụ ACB.

## VNPAY Sandbox

Nguồn: tài liệu PAY và querydr tại `sandbox.vnpayment.vn/apis/docs`, xem ngày 2026-12-23. Đây là kênh người học dùng trên web. Chỉ dùng merchant thử nghiệm.

**URL thanh toán.** Payment tạo URL tới `https://sandbox.vnpayment.vn/paymentv2/vpcpay.html` và lưu vào `pay_url`. Tham số xếp theo tên, URL-encode, ký `vnp_SecureHash` = HMAC-SHA512. `vnp_TxnRef` là mã hóa đơn, `vnp_Amount` = số tiền × 100, `vnp_CreateDate` và `vnp_ExpireDate` là lúc tạo và hạn của hóa đơn (giờ Việt Nam). `vnp_ReturnUrl` trỏ thẳng về trang thanh toán của kế hoạch, khoản phạt hoặc lần đổi lịch; VNPAY gắn kết quả có chữ ký vào địa chỉ này. Trang chuyển nguyên các tham số đó tới endpoint IPN bên dưới, payment kiểm chữ ký rồi xử lý như IPN. IPN và trang cùng báo thì chỉ ghi một lần. Nhờ vậy máy local, nơi IPN không tới được, vẫn nhận kết quả khi người học quay lại trang.

**IPN.** VNPAY gọi `GET /api/v1/payments/webhooks/vnpay`, cần HTTPS công khai. Luôn trả HTTP 200 với `{"RspCode","Message"}`:

| RspCode | Khi nào | VNPAY gửi lại |
|---|---|---|
| `00` | Đã ghi nhận thanh toán hoặc thất bại | Không |
| `02` | Đã ghi nhận trước đó | Không |
| `01` | Không có hóa đơn VNPAY với mã này | Có |
| `04` | Sai số tiền, không ghi nhận | Có |
| `97` | Sai chữ ký hoặc sai `vnp_TmnCode` | Có |
| `99` | Lỗi khác | Có |

Thanh toán thành công khi `vnp_ResponseCode` và `vnp_TransactionStatus` đều là `00`. Khoản thu lấy `vnp_TransactionNo` làm mã giao dịch và `vnp_PayDate` làm lúc trả. Khi thất bại, `fail_reason` là: `24` → `CANCELLED`, `11` → `EXPIRED`, `51` → `CARD_DECLINED_BALANCE`, `12` → `CARD_LOCKED`, `13` và `79` → `OTP_FAILED`, mã khác giữ nguyên.

**Tra cứu.** Nút "Kiểm tra trạng thái" và đối soát hằng ngày gọi `querydr` tại `https://sandbox.vnpayment.vn/merchant_webapi/api/transaction`. Kết quả được xử lý như IPN. VNPAY không có API liệt kê, nên đối soát hỏi từng hóa đơn VNPAY tạo trong ngày. Ngày 2026-12-23, `querydr` của sandbox trả `99 Unexpected error` cho mọi yêu cầu, kể cả với mã website không tồn tại; khi đó payment trả `503 PARTNER_UNAVAILABLE`.

**Hoàn tiền** gửi qua đối tác giả lập theo mã giao dịch gốc, chưa gọi API hoàn của VNPAY. Học sinh đã khai PayPal thì hoàn qua PayPal Sandbox.

Thẻ thử: ngân hàng NCB, số `9704198526191432198`, tên `NGUYEN VAN A`, ngày phát hành `07/15`, OTP `123456`.

Mailpit nhận SMTP ở môi trường dev nên không cần email mock riêng. Meet là link gia sư nhập/cập nhật, không cần mock Meet.

Xem [API](api/README.md), [domain map](architecture/domain-map.md) và [tổng quan kiến trúc](architecture/overview.md).

## PayPal Sandbox

Nguồn: tài liệu Payouts tại `developer.paypal.com/api/payouts`, xem ngày 2026-12-24. Dùng để chi cho gia sư có tài khoản nhận là email PayPal (`bank_code = PAYPAL`). Tài khoản ngân hàng vẫn chi qua đối tác giả lập. Cũng dùng để hoàn tiền cho học sinh đã khai email PayPal trong Hồ sơ, bất kể ai đã trả hóa đơn; email được chốt vào lệnh lúc tạo lệnh. Địa chỉ API cố định là sandbox nên khóa Live không dùng được.

**Gửi lệnh.** `POST /v1/payments/payouts`, một lệnh một người nhận. `sender_batch_id` là mã lệnh chi hoặc lệnh hoàn: PayPal chỉ nhận mỗi mã một lần trong 30 ngày, gửi lại thì trả về lệnh cũ nên không chi hai lần. PayPal không có VND, số tiền đổi sang USD theo tỷ giá cố định `PAYPAL_VND_PER_USD` (mặc định 25.000), làm tròn 2 chữ số. Sổ cái vẫn ghi VND. Lỗi `401`, `403`, `408`, `429`, `5xx` hoặc mất mạng thì gửi lại sau một phút; lỗi `4xx` khác là lệnh thất bại.

**Kết quả.** Hỏi `GET /v1/payments/payouts/{id}` mỗi phút cho đến khi có kết quả cuối, không dùng webhook:

| `transaction_status` | Lệnh chi |
|---|---|
| `SUCCESS` | Thành công, `reference` là `transaction_id` của PayPal |
| `UNCLAIMED` | Email không có tài khoản PayPal: Lumi hủy khoản đó, lệnh thất bại, admin chi lại được |
| `FAILED`, `DENIED`, `BLOCKED`, `RETURNED`, `REFUNDED`, `REVERSED` | Thất bại |
| Còn lại | Chưa xong, hỏi tiếp |

Lệnh hoàn thất bại vào danh sách chờ admin và học sinh được báo kiểm tra lại tài khoản; admin hoàn lại thì lệnh mới lấy tài khoản hiện tại.

Đối soát hằng ngày chưa so với PayPal.
