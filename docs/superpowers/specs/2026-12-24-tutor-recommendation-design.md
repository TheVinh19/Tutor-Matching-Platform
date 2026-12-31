# Gợi ý gia sư và đánh giá bằng Precision@5

Ngày: 2026-12-24. Trạng thái: **đã duyệt**, đã sửa theo hai lần phản biện của Codex. Nguồn: đề cương, nội dung thực hiện số 5.

Đây là phần mở rộng theo đề cương. Tìm kiếm thông thường giữ các cách sắp xếp hiện có (tên, phổ biến, mới nhất, kinh nghiệm, Hạng); gợi ý là một khối riêng.

## Mục đích

Người thuê nhập nhu cầu và nhận 5 gia sư phù hợp nhất, kèm lý do. Tìm kiếm hiện tại chỉ lọc và sắp xếp theo một tiêu chí mỗi lần, nên người thuê phải tự so từng hồ sơ.

Phần đánh giá trả lời một câu hỏi: xếp theo điểm phù hợp có đưa nhiều gia sư phù hợp vào 5 vị trí đầu hơn xếp theo đánh giá không?

## Phạm vi

Làm:

- Lọc điều kiện bắt buộc, chấm điểm có trọng số theo sáu tiêu chí của đề cương, lý do gợi ý.
- Xử lý người thuê mới và gia sư mới, gồm một chỗ dành cho gia sư mới trong 5 gợi ý.
- Bộ dữ liệu giả lập có nhãn, hiệu chỉnh trọng số, báo cáo Precision@5.
- Khối "Phù hợp nhất với bạn" trên trang `/tutors`.

Không làm:

- Lọc theo giá. Ngân sách chỉ ảnh hưởng điểm, không loại gia sư (giữ P01).
- Thêm số sao (giữ DG02, P12).
- Học máy, lọc cộng tác, gợi ý theo lịch sử xem hồ sơ.
- Chấm điểm "Mục tiêu học tập". Tài liệu yêu cầu ghi mục này chỉ để trao đổi.
- Đổi cách sắp xếp của `/api/v1/tutors/search`. Dự định thêm sắp xếp `RELEVANCE` vào tìm kiếm được bỏ: khối riêng mới có chỗ cho lý do, lưu ý và gia sư mới, và đúng với "tối đa 5 gia sư" trong kế hoạch.

## Các hướng đã cân nhắc

| Hướng | Ưu điểm | Nhược điểm |
|---|---|---|
| **A. Chấm điểm bằng hàm Java thuần trong tutor-service (đề xuất)** | Lý do lấy thẳng từ điểm thành phần. Bài đánh giá gọi đúng hàm chạy thật. | Phải nạp mọi ứng viên vào bộ nhớ. |
| B. Chấm điểm trong SQL | Nhanh khi có nhiều gia sư. | Lịch và giá thuộc service khác. Khó kiểm thử và khó giải thích. |
| C. Lọc cộng tác hoặc học máy | Tự học từ hành vi. | Chưa có dữ liệu hành vi. Không giải quyết được người dùng mới. |

### "Đánh giá" lấy từ đâu

Nền tảng không có số sao, nên cần một đại lượng khác. Người dùng đã chốt ngày 2026-12-24: dùng điểm uy tín, và sửa mục 5 của đề cương từ "đánh giá" thành "điểm uy tín".

| Hướng | Nhận xét |
|---|---|
| **Điểm uy tín tính từ buổi hoàn thành và gia hạn (đã chọn)** | Dùng bảng `tutor_stats` sẵn có, không trái quy tắc nào. |
| Thêm số sao vào nhận xét | Trái DG02 và P12, phải sửa quy tắc đã thống nhất, database và giao diện. |
| Dùng Hạng | Hạng quyết định giá, nên tiêu chí này sẽ kéo ngược tiêu chí học phí. |

Trong báo cáo cần ghi rõ: "đánh giá" là điểm uy tín R, không phải số sao do người thuê chấm. Công thức R được chốt trước khi hiệu chỉnh trọng số.

## Đầu vào

| Trường | Bắt buộc | Ghi chú |
|---|---|---|
| `subjects` | Có | 1 môn trở lên |
| `level` | Có | Một cấp học |
| `mode` | Không | `ONLINE` hoặc `OFFLINE` |
| `modeFlexible` | Không | `true`: hình thức kia cũng được. Mặc định `false` |
| `lat`, `lng` | Không | Địa điểm học trực tiếp, gửi bằng POST (từ 2027-01-01, thay `area`) |
| `ranks` | Không | Như tìm kiếm |
| `day` + `from` | Không | Lặp theo cặp, tối đa 7 buổi. Mỗi ngày một buổi 120 phút, trong 08:00–22:00 |
| `budget` | Không | Số nguyên VND cho một buổi 120 phút |

Quy tắc đầu vào:

- Môn trùng được gộp trước khi tính điểm, để không làm sai mẫu số.
- Mã môn, cấp hoặc địa bàn không có trong danh mục: 400.
- `modeFlexible=true` mà thiếu `mode`: 400.
- Thiếu `mode`: xét cả hai hình thức, không tính tiêu chí hình thức.
- Thiếu địa điểm: không xét khoảng cách, kể cả phương án trực tiếp.

## Bước 1: lọc bắt buộc

### Lọc gia sư

Gia sư bị loại nếu vi phạm bất kỳ điều kiện nào:

1. Hồ sơ `APPROVED` và có ít nhất một video công khai.
2. Dạy ít nhất một môn yêu cầu, ở đúng cấp học, và cặp môn/cấp đó đã duyệt.
3. Thuộc các Hạng đã chọn, nếu có.
4. Đang được nhận kế hoạch mới. Gia sư bị xét lại Hạng (`RankFlags.underReview`) bị loại, vì booking từ chối đặt lịch với lỗi `RANK_UNDER_REVIEW`.

### Lọc phương án

Mỗi gia sư còn lại có một hoặc hai **phương án**, mỗi phương án là một hình thức: `ONLINE`, `OFFLINE`, hoặc cả hai nếu gia sư dạy `FLEX`. Giá, lịch, địa bàn và lý do luôn thuộc cùng một phương án, vì một kế hoạch học chỉ có một hình thức. Phương án bị loại nếu:

5. Khác `mode` khi `modeFlexible=false`.
6. Là `OFFLINE` nhưng địa điểm học nằm ngoài bán kính của gia sư. Phương án `ONLINE` không xét khoảng cách.
7. Rảnh dưới 50% số buổi muốn học, nếu có nhập lịch.

Gia sư không còn phương án nào thì bị loại.

Gợi ý và tìm kiếm chỉ dùng chung phần lọc 1 đến 3. Phần này được tách khỏi `SearchController`. Lọc hình thức và địa bàn của tìm kiếm giữ nguyên, vì tìm kiếm xét theo hồ sơ: gia sư `FLEX` ngoài địa bàn bị loại dù dạy online được.

### Thế nào là rảnh

Một buổi muốn học được tính là rảnh khi đủ cả ba điều kiện:

- Khung nhận dạy phủ trọn 120 phút, có hiệu lực suốt kỳ, và có hình thức `FLEX` hoặc trùng phương án.
- Không chạm buổi đã chốt hoặc đang tạm giữ của gia sư, kể cả khoảng cách 60 phút (P02).
- Rảnh ở **cả bốn tuần**. Bận một tuần thì buổi đó không được tính.

Kỳ xét là 28 ngày, từ ngày mai đến hết ngày thứ 28 theo `AppTime`. Ngày mai là ngày bắt đầu sớm nhất mà booking chấp nhận.

Lịch bận của chính người thuê không được xét, vì API dùng được khi chưa đăng nhập. Booking vẫn kiểm tra lại khi chốt lịch.

Hạn xác nhận 12 giờ trước buổi đầu không được xét. Khi gia sư lập kế hoạch, booking tự bỏ các buổi đã quá gần và giữ các buổi sau, nên kỳ học có thể ít hơn một buổi nhưng yêu cầu vẫn hợp lệ.

Khớp một phần lịch vẫn được gợi ý, nhưng bị trừ điểm và có lưu ý. Booking đòi mọi ca đã chọn nằm trong giờ dạy, nên người thuê phải đổi các ca chưa khớp trước khi gửi yêu cầu.

## Bước 2: điểm thành phần

Điểm được tính cho từng phương án. Mỗi điểm nằm trong khoảng 0 đến 1.

| Tiêu chí | Công thức | Được tính khi |
|---|---|---|
| Môn học | số môn yêu cầu gia sư dạy đúng cấp / số môn yêu cầu | Luôn luôn |
| Cấp độ | 0,5 + 0,5 × (số môn có video công khai đúng môn và cấp / số môn yêu cầu) | Luôn luôn |
| Học phí | 1 nếu giá ≤ ngân sách; ngược lại max(0, 1 − (giá − ngân sách) / (0,5 × ngân sách)) | Có `budget` |
| Lịch rảnh | số buổi rảnh / số buổi muốn học | Có nhập lịch |
| Hình thức | 1 nếu phương án đúng `mode`, 0 nếu là hình thức kia | Có `mode` và `modeFlexible=true` |
| Đánh giá | điểm uy tín R, xem bên dưới | Luôn luôn |

- **Cấp độ** đo bằng chứng dạy đúng cấp. Mọi ứng viên đều đã được duyệt cấp đó. Người có video đúng cấp cho mọi môn yêu cầu được 1, người chưa có video nào như vậy được 0,5. Số cấp gia sư khai không ảnh hưởng điểm. Nhiều video cùng một môn chỉ tính một lần. Video cũ chưa gắn môn/cấp không được tính. Mẫu số là số môn yêu cầu, nên dạy thêm một môn không bao giờ làm giảm điểm.
- **Học phí** lấy giá theo Hạng của gia sư và hình thức của phương án.
- **Hình thức** không tính điểm khi đã lọc cứng, vì khi đó mọi phương án bằng nhau.

### Điểm uy tín R

```text
hoàn_thành = (đã_dạy + 9) / (đã_dạy + lỗi_gia_sư + 10)
gia_hạn    = (min(số_gia_hạn, số_người_học) + 1) / (số_người_học + 4)
R          = 0,6 × kẹp((hoàn_thành − 0,8) / 0,2) + 0,4 × gia_hạn
```

`kẹp` giới hạn giá trị trong khoảng 0 đến 1. Các hằng số cộng thêm là mức giả định ban đầu: 90% hoàn thành trên 10 buổi, 25% gia hạn trên 4 người học. Khi số liệu thật nhiều lên, ảnh hưởng của mức giả định giảm dần.

`số_người_học` là số tài khoản người thuê khác nhau có kỳ `HOAN_TAT_NGHIA_VU`. `số_gia_hạn` là số lần gia hạn đủ điều kiện, không phải số người đã gia hạn. Vì vậy `gia_hạn` chỉ là chỉ số gần đúng. Phép `min` giới hạn tổng số lần được tính; nó không phân biệt một người gia hạn 10 lần với 10 người mỗi người gia hạn một lần. Gia sư chưa có dòng trong `tutor_stats` được tính như mọi số liệu bằng 0.

| Gia sư | Đã dạy | Lỗi | Người học | Gia hạn | R |
|---|---|---|---|---|---|
| Mới, chưa dạy | 0 | 0 | 0 | 0 | 0,400 |
| Ổn định | 60 | 1 | 5 | 3 | 0,693 |
| Lâu năm | 200 | 2 | 12 | 15 | 0,883 |
| Một người học, gia hạn nhiều | 30 | 0 | 1 | 4 | 0,685 |
| Hay lỗi | 20 | 5 | 4 | 0 | 0,136 |

## Bước 3: điểm tổng và thứ tự

```text
S = Σ(trọng_số × điểm) / Σ(trọng_số), chỉ tính các tiêu chí được áp dụng
```

Trọng số ban đầu, trước hiệu chỉnh:

| Môn học | Cấp độ | Học phí | Lịch rảnh | Hình thức | Đánh giá |
|---|---|---|---|---|---|
| 0,20 | 0,10 | 0,20 | 0,25 | 0,05 | 0,20 |

S làm tròn 4 chữ số. Mỗi gia sư giữ phương án có S cao nhất; bằng nhau thì ưu tiên hình thức đã chọn, rồi `ONLINE`. Sau đó xếp gia sư theo S giảm dần. Bằng điểm thì xét R, sau đó `account_id`. Cùng đầu vào, dữ liệu và ngày nghiệp vụ luôn cho cùng kết quả. Trả tối đa 5 gia sư; ít ứng viên hơn thì trả ít hơn, không độn thêm.

Ví dụ: cần Toán THPT, chỉ học online, ngân sách 300.000đ, hai buổi mỗi tuần. Gia sư A chưa có video cấp THPT, gia sư B đã có.

| Gia sư | Môn | Cấp | Học phí | Lịch | R | S |
|---|---|---|---|---|---|---|
| A: Hạng 2, giá 300.000đ, mới, rảnh 2/2 buổi | 1 | 0,5 | 1 | 1 | 0,400 | **0,8211** |
| B: Hạng 3, giá 440.000đ, lâu năm, rảnh 1/2 buổi | 1 | 1 | 0,067 | 0,5 | 0,883 | **0,6472** |

Xếp theo đánh giá đưa B lên trước. Xếp theo độ phù hợp đưa A lên trước.

## Người dùng mới

- **Người thuê mới:** thuật toán chỉ dùng nhu cầu vừa nhập, không cần lịch sử hay đăng nhập. Tiêu chí bỏ trống được bỏ khỏi công thức và trọng số được chia lại.
- **Gia sư chưa có dữ liệu:** nhận R = 0,4 thay vì 0, nên vẫn lên đầu được nếu khớp nhu cầu. Điểm S không được cộng thêm; cơ hội cho người mới nằm ở chỗ dành riêng bên dưới.

Nhãn "Mới tham gia" là khái niệm khác: 30 ngày từ lần duyệt đầu tiên (P12). Nhãn này dùng lại quy tắc của trang hồ sơ và không ảnh hưởng điểm. Gia sư mới duyệt nhưng đã có buổi dạy vẫn được tính R theo số liệu thật.

### Chỗ dành cho gia sư mới

Khi các tiêu chí khác ngang nhau, gia sư lâu năm luôn đứng trước nhờ R. Nếu có từ 5 người như vậy, gia sư mới không bao giờ lọt vào gợi ý, nên cũng không có buổi dạy để tăng R. Quy tắc này giữ cho họ một cơ hội.

**Gia sư mới** ở đây là người đạt cả ba điều kiện:

- Được duyệt lần đầu trong 90 ngày qua.
- Đã dạy dưới 5 buổi.
- Không có buổi nào hỏng do lỗi gia sư.

Mốc 90 ngày và điều kiện không lỗi ngăn tài khoản bỏ không hoặc hay lỗi hưởng ưu tiên mãi. Đổi lại, người quá 90 ngày mà chưa dạy buổi nào sẽ hết ưu tiên.

Mức đáp ứng nhu cầu được so bằng **điểm phù hợp F**: tính như S nhưng bỏ tiêu chí đánh giá và chia lại trọng số. Nếu so bằng S, chính R sẽ chặn gia sư mới. Ví dụ chỉ nhập môn và cấp, hai người đều đạt trọn hai tiêu chí: gia sư lâu năm có S = 0,9530, gia sư mới có S = 0,76, nhưng F của cả hai đều bằng 1.

1. Xếp hạng theo S như bước 3.
2. Nếu 5 người đầu đã có gia sư mới, hoặc có không quá 5 ứng viên, giữ nguyên.
3. Nếu chưa có, xét các gia sư mới từ vị trí 6 trở đi có F không thấp hơn F của người thứ 5 quá 0,15.
4. Chọn người có ít buổi đã dạy nhất. Bằng nhau thì luân phiên theo ngày: lấy người có mã băm SHA-256 của chuỗi `ngày|account_id` nhỏ nhất, với ngày nghiệp vụ theo `AppTime`.
5. Người được chọn thay vị trí thứ 5. Không ai đạt thì giữ nguyên.

Bốn vị trí đầu không bao giờ bị thay đổi. Gia sư mới vẫn phải qua toàn bộ bước 1. Mức 0,15 là giả định ban đầu, đặt thành hằng số và không hiệu chỉnh trên tập đánh giá.

## Lý do gợi ý

Lý do về môn học luôn có và đứng đầu, nên không gia sư nào thiếu lý do. Tiếp theo là tối đa hai lý do khác, lấy theo `trọng_số × điểm` giảm dần. Mọi lưu ý đều được hiện.

| Tiêu chí | Lý do | Hiện lý do khi | Lưu ý khi chưa đạt |
|---|---|---|---|
| Môn học | Dạy Toán cấp THPT | Luôn luôn, liệt kê các môn dạy được | Chưa dạy Ngữ văn cấp THPT |
| Cấp độ | Có video dạy Toán cấp THPT | Điểm bằng 1 | |
| Học phí | 300.000đ/buổi, trong ngân sách | Điểm bằng 1 | Vượt ngân sách 140.000đ/buổi |
| Lịch rảnh | Rảnh đủ 2 buổi bạn chọn | Điểm bằng 1 | Rảnh 1/2 buổi, cần đổi ca Thứ Năm 19:00 |
| Hình thức | Dạy online như bạn muốn | Điểm bằng 1 | Chỉ phù hợp học trực tiếp |
| Đánh giá | Hoàn thành 60/61 buổi | R từ 0,6 và đã dạy ít nhất 5 buổi | |

Điểm R không hiện trên giao diện.

Gia sư vào bằng chỗ dành riêng có thêm dòng "Gia sư mới, phù hợp nhu cầu của bạn" ở đầu, để người thuê biết vì sao được giới thiệu. Dòng này không tính vào giới hạn 3 lý do.

## Thay đổi theo service

| Nơi | Thay đổi |
|---|---|
| tutor-service, package `recommend` | `Recommender`: hàm thuần lọc phương án, chấm điểm, xếp hạng, tạo lý do. `RecommendController`: lấy ứng viên, giá, lịch rồi gọi `Recommender`. Số liệu uy tín, tổng EXP và lịch sử phạt được nạp một lần cho mọi ứng viên, rồi xét lại Hạng bằng `RankRules.flag`. |
| tutor-service, `search` | Tách phần lọc hồ sơ, môn/cấp và Hạng để dùng chung. Kết quả API tìm kiếm giữ nguyên. |
| booking-service | `POST /api/v1/bookings/internal/availability/match`: nhận danh sách gia sư đã qua lọc, danh sách buổi, ngày bắt đầu, số tuần; trả các buổi rảnh theo từng cặp gia sư và hình thức. Dùng lại `FreeTime`. Một lần gọi cho mọi buổi. |
| payment-service | `GET /api/v1/payments/internal/rank-prices`: trả bảng `rank_prices`. |
| `infra/compose.yaml` | Thêm `PAYMENT_SERVICE_URL` cho tutor-service. |
| web | Trường ngân sách, ô "Gợi ý cả gia sư dạy trực tiếp" (hoặc "online") khi đã chọn hình thức, khối gợi ý. |

Không cần migration. Hai API nội bộ chỉ nhận vai trò `SERVICE`.

### API công khai

`GET /api/v1/tutors/recommendations`, cùng mức truy cập với tìm kiếm.

```json
{
  "items": [
    {
      "tutor": { "accountId": "…", "fullName": "…", "rank": 2 },
      "newcomer": true,
      "newTutorPick": false,
      "mode": "ONLINE",
      "score": 0.8211,
      "reasons": ["Dạy Toán cấp THPT", "Rảnh đủ 2 buổi bạn chọn", "300.000đ/buổi, trong ngân sách"],
      "notes": []
    }
  ],
  "candidates": 14
}
```

`tutor` có cùng cấu trúc với một mục của API tìm kiếm. `newTutorPick` là `true` khi gia sư vào bằng chỗ dành riêng. `mode` là hình thức của phương án được chọn; giá và lịch trong lý do thuộc hình thức này.

| Tình huống | Kết quả |
|---|---|
| Thiếu môn hoặc cấp, mã không tồn tại, ngân sách ≤ 0, `modeFlexible` thiếu `mode` | 400 theo mẫu lỗi chung |
| Hai buổi cùng ngày, ngoài 08:00–22:00, quá 7 buổi, giờ có giây, thứ hoặc giờ để trống | 400 `INVALID_SCHEDULE_FILTER` |
| Không có ứng viên | 200, danh sách rỗng |
| booking-service lỗi khi có nhập lịch | 503 `BOOKING_UNAVAILABLE`, như tìm kiếm |
| payment-service lỗi hoặc thiếu giá khi có ngân sách | 503 `PAYMENT_SERVICE_UNAVAILABLE` |

Khi một service lỗi, hệ thống không âm thầm bỏ tiêu chí, vì thứ tự sẽ đổi mà người thuê không biết. Trên trang `/tutors`, lỗi chỉ hiện trong khối gợi ý; danh sách tìm kiếm vẫn tải riêng.

### Giao diện

Khối hiện ở trang đầu kết quả khi người thuê đã chọn môn và cấp học. Danh sách tìm kiếm nằm bên dưới, giữ nguyên.

```text
Phù hợp nhất với bạn
┌──────────────────────────────┐ ┌──────────────────────────────┐
│ Gia sư A   Hạng 2 · Online   │ │ Gia sư B   Hạng 3 · Online   │
│ Mới tham gia                 │ │ ✓ Dạy Toán cấp THPT          │
│ ✓ Dạy Toán cấp THPT          │ │ ✓ Hoàn thành 200/202 buổi    │
│ ✓ Rảnh đủ 2 buổi bạn chọn    │ │ ✓ Có video dạy Toán cấp THPT │
│ ✓ 300.000đ, trong ngân sách  │ │ ! Vượt ngân sách 140.000đ    │
│ Xem hồ sơ →                  │ │ ! Rảnh 1/2 buổi, cần đổi ca  │
└──────────────────────────────┘ └──────────────────────────────┘

14 gia sư phù hợp
...
```

Nhãn trường ngân sách: "Ngân sách mỗi buổi (chỉ dùng để gợi ý, không lọc)". Dùng lại `TutorCard`, thêm phần lý do và lưu ý. Điểm S không hiện trên giao diện.

## Đánh giá thuật toán

### Dữ liệu

Lưu trong `server/services/tutor-service/src/test/resources/recommend/`, tách khỏi dữ liệu demo:

- `tutors.csv`: 120 gia sư giả lập, gồm giới thiệu, môn/cấp, môn/cấp của video, hình thức, Hạng, địa bàn, số liệu uy tín, số ngày từ lần duyệt đầu và trạng thái xét lại Hạng.
- `windows.csv`: khoảng rảnh hằng tuần theo gia sư và hình thức, đã trừ buổi bận.
- `prices.csv`: bản chụp bảng giá theo Hạng × hình thức. Đổi giá vận hành không làm đổi kết quả.
- `scenarios.csv`: 60 tình huống. Mỗi tình huống có nhu cầu dạng trường, một đoạn mô tả hoàn cảnh người thuê, nhóm và tập.
- `candidates.csv`: mã tình huống, mã gia sư, nhãn và hình thức được chấp nhận (`ONLINE`, `OFFLINE`, `BOTH`; để trống khi nhãn là 0). Mỗi tình huống đúng 15 ứng viên, tổng cộng 900 nhãn.

Số buổi rảnh và học phí được tính lại từ các file trên khi chạy, không nhập tay. Bài đánh giá chạy độc lập, không gọi service nào. Nó đo bước lọc phương án và xếp hạng; truy vấn SQL và API lịch có test riêng.

Không dùng 40 hồ sơ demo vì hai lý do. Mỗi cặp môn/cấp chỉ có khoảng 4–10 gia sư trước khi lọc tiếp: nếu chỉ còn 5 người, mọi cách xếp đều cho cùng Precision@5. Ngoài ra `ExpSyncJob` ghi đè `tutor_stats` từ booking, nên gia sư demo chưa có buổi học đều có R = 0,4.

60 tình huống gồm năm nhóm, mỗi nhóm 12: đủ thông tin, thiếu ngân sách, thiếu lịch, nhiều môn, và nhiều gia sư mới. Mỗi nhóm có ít nhất 2 tình huống `modeFlexible=true`, chia đều hai tập; nếu không có, trọng số hình thức không hiệu chỉnh được.

Dữ liệu gia sư phải nhất quán với quy tắc thật:

- Trạng thái xét lại Hạng được tính bằng `RankRules.flag` từ số liệu, không nhập tay. Vì vậy `tutors.csv` có thêm EXP, cờ Hạng 2 đầu vào, số ngày giữ Hạng, vụ việc mở và lịch sử phạt.
- Video chỉ thuộc môn/cấp gia sư đã được duyệt.
- Số người học không vượt số buổi đã dạy. Gia sư chưa có người học nào hoàn tất kỳ thì số gia hạn bằng 0.
- Môn tiểu học chỉ gồm Toán, Ngữ văn, Tiếng Anh.

### Chọn 15 ứng viên

Việc này xong trước khi gắn nhãn và không dùng S, R hoặc nhãn:

1. Áp dụng toàn bộ bước 1 lên 120 gia sư.
2. Xếp người đạt theo mã gia sư, rồi lấy ngẫu nhiên 15 người với seed cố định ghi trong code.
3. Nếu có dưới 15 người đạt, sửa tình huống rồi chọn lại. Ghi lại số tình huống phải sửa để báo cáo.

Chạy thử bước này cho cả 60 tình huống trước khi gắn nhãn đầu tiên. Nếu quá nhiều tình huống thiếu người, bổ sung hồ sơ gia sư thay vì nới nhu cầu.

Nhóm "nhiều gia sư mới" được tạo bằng nhu cầu mà nhiều gia sư chưa có dữ liệu đáp ứng được, không phải bằng cách chọn tay ứng viên.

### Gắn nhãn

Nhãn là 1 (phù hợp) hoặc 0 (không phù hợp). Câu hỏi khi gắn: "Với hoàn cảnh này, người thuê có nên gửi yêu cầu cho gia sư này không?"

- Người gắn đọc mô tả hoàn cảnh và hồ sơ, gồm cả phần giới thiệu mà thuật toán không dùng.
- Không xem điểm S, R hoặc thứ tự xếp hạng. Ứng viên được xáo trộn trước khi gắn.
- Người gắn xem giá và các buổi rảnh theo từng hình thức. Khi gắn 1, ghi hình thức nào được chấp nhận.
- **Không sinh nhãn từ công thức chấm điểm.** Nếu làm vậy, thuật toán chỉ được so với chính nó và kết quả vô nghĩa.
- Nếu có người thứ hai, cả hai cùng gắn 10 tình huống và báo cáo Cohen's kappa.
- Nếu dùng AI gắn nháp, người làm phải duyệt từng nhãn và ghi rõ trong báo cáo.

Hướng dẫn cho các ca biên:

| Ca | Cách xử lý |
|---|---|
| Vượt ngân sách | Theo mô tả. "Tối đa 300.000đ" thì gắn 0. "Khoảng 300.000đ" thì vượt ít vẫn có thể gắn 1. |
| Thiếu một môn | Gắn 0 nếu mô tả cần một người dạy tất cả. Gắn 1 nếu môn còn lại là phụ. |
| Thiếu buổi | Gắn 0 nếu mô tả nói lịch cố định. Gắn 1 nếu người thuê đổi ca được. |
| Gia sư chưa có dữ liệu | Không tự động gắn 0. Xét giới thiệu và kinh nghiệm. |
| Nhiều buổi lỗi | Gắn 0 nếu mô tả cần sự ổn định. |

Trước khi gắn chính thức, gắn thử 5 tình huống nằm ngoài bộ 60 để sửa hướng dẫn và đo thời gian. Từ đó chốt quy mô, rồi khóa hướng dẫn. Tổng khối lượng là 975 lượt gắn (75 thử, 900 chính thức), cộng 150 lượt nếu có người thứ hai. Không dùng kết quả xếp hạng để sửa hướng dẫn.

Tình huống có toàn nhãn 0 được giữ lại. Precision@5 của nó bằng 0 ở mọi cách xếp.

### Tách tập và hiệu chỉnh

Chia 30 tình huống hiệu chỉnh và 30 tình huống đánh giá, mỗi nhóm chia đôi. Cột `split` được chốt trước khi gắn nhãn.

Trọng số tìm bằng lưới trên tập hiệu chỉnh: bước 0,05, mỗi trọng số tối thiểu 0,05, tổng bằng 1. Có 11.628 bộ, tức khoảng 5,2 triệu lần chấm điểm. Chọn bộ có Precision@5 trung bình cao nhất; nếu bằng nhau, chọn bộ có tổng bình phương chênh lệch với trọng số ban đầu nhỏ nhất. Nếu vẫn bằng nhau, chọn bộ đứng trước theo thứ tự từ điển của sáu trọng số, theo thứ tự cột ở bảng trên. Lưới dùng số nguyên theo đơn vị 0,05 để tránh sai số.

Tập đánh giá chỉ chạy sau khi đã chốt trọng số. Không chỉnh lại trọng số, nhãn hoặc công thức sau khi xem kết quả.

### So sánh

Ba cách xếp hạng dùng cùng 15 ứng viên của mỗi tình huống:

- **Mốc so sánh (R):** xếp theo R giảm dần, bằng nhau thì theo `account_id`.
- **Thuật toán (S):** xếp theo S. Đây là cách dùng khi hiệu chỉnh trọng số.
- **Bản người dùng thấy (S + gia sư mới):** xếp theo S rồi áp dụng chỗ dành cho gia sư mới. Ngày dùng để luân phiên được cố định trong code.

```text
Precision@5 = số gia sư có nhãn 1 trong 5 vị trí đầu / 5
```

Báo cáo trên tập đánh giá gồm:

- Precision@5 trung bình của ba cách. Chênh lệch của S và của S + gia sư mới so với R.
- Số tình huống thắng, hòa, thua của từng cặp so sánh.
- Khoảng tin cậy 95% của từng chênh lệch: bootstrap theo cặp, 10.000 lần, hạt giống cố định.
- Hai mốc tham chiếu: mức chọn ngẫu nhiên và mức cao nhất có thể đạt. Tình huống chỉ có 3 gia sư phù hợp thì tối đa là 0,6.
- Kết quả theo từng nhóm tình huống.
- Precision@5 chặt cho hai cách dùng S: chỉ tính đúng khi nhãn là 1 và hình thức của phương án được chọn nằm trong hình thức được chấp nhận. R không chọn hình thức nên không có chỉ số này.
- Tác động của chỗ dành cho gia sư mới:
  - Số tình huống đã có sẵn gia sư mới, số lần thay, số lần không ai đạt.
  - Số lần thay làm mất hoặc thêm một nhãn 1.
  - Tỷ lệ tình huống có gia sư mới trong 5 người đầu, trước và sau.
  - Số gia sư mới khác nhau được giới thiệu.
- Số tình huống toàn nhãn 0, và kết quả phụ trên các tình huống có ít nhất một nhãn 1.

Kết quả được báo cáo đúng như đo được, kể cả khi thuật toán không hơn mốc so sánh. Nếu không có lần thay nào, báo cáo ghi rõ chưa đủ dữ liệu để đánh giá quy tắc gia sư mới; không sửa tập đánh giá để tạo ra lần thay.

### Giới hạn

Dữ liệu và nhãn là giả lập, cỡ mẫu 30 tình huống là nhỏ. Kết quả cho thấy thuật toán khớp với phán đoán của người gắn nhãn, chưa chứng minh hiệu quả với người dùng thật. Mọi tình huống đều có từ 15 ứng viên đạt điều kiện, nên kết quả không nói gì về nhu cầu hẹp có ít lựa chọn.

## Kiểm thử

- `RecommenderTest`:
  - Từng công thức, bảng R và ví dụ A/B ở trên.
  - Chia lại trọng số khi thiếu tiêu chí; thứ tự khi bằng điểm.
  - Gia sư `FLEX` rảnh Thứ Hai online, Thứ Tư trực tiếp: không phương án nào được báo đủ 2 buổi.
  - Mọi tổ hợp hình thức gia sư, `mode`, `modeFlexible` và địa bàn trong/ngoài.
  - Rảnh đúng 50% thì đạt, dưới 50% thì loại.
  - Chỗ dành riêng: ví dụ chỉ nhập môn và cấp ở trên thì gia sư mới được chọn; vẫn đúng khi trọng số đánh giá là 0,75.
  - Chỗ dành riêng: F chênh đúng 0,15 thì đạt, quá thì không; đã có người mới hoặc tối đa 5 ứng viên thì giữ nguyên; bốn vị trí đầu không đổi.
  - Định nghĩa gia sư mới: ngày thứ 90 và 91, 4 và 5 buổi, có một buổi lỗi. Hai người cùng số buổi được luân phiên khi đổi ngày.
  - Dạy thêm môn yêu cầu không làm giảm S với mọi bộ trọng số trên lưới. Môn trùng và nhiều video cùng môn không đổi điểm.
  - Mọi kết quả có ít nhất một lý do, kể cả gia sư mới chỉ dạy một trong hai môn.
- `RecommendEvaluationTest`:
  - Dữ liệu có 60 tình huống, chia 30/30, mỗi tình huống 15 mã gia sư không trùng và đều đạt bước 1.
  - Chọn lại ứng viên bằng seed cho đúng danh sách đã lưu.
  - Trọng số trong code trùng kết quả hiệu chỉnh.
  - In báo cáo. Không bắt buộc thuật toán phải thắng, để không có động cơ sửa dữ liệu cho test đạt.
- Test PostgreSQL ở tutor-service: gia sư đang xét lại Hạng bị loại; gia sư chưa có dòng `tutor_stats` vẫn xuất hiện; `newcomer` đúng mốc 30 ngày; kết quả tìm kiếm không đổi sau khi tách phần lọc; từng lỗi 400 ở phần đầu vào.
- Test PostgreSQL ở booking-service: buổi đã chốt, buổi tạm giữ, khoảng cách 60 phút, buổi đã hủy, khung hết hiệu lực giữa kỳ, bận một trong bốn tuần, buổi rơi vào hôm nay, ngày đầu và ngày cuối kỳ.
- Hai API nội bộ từ chối người gọi không có vai trò `SERVICE`.
- Web: hiển thị lý do, lưu ý, trạng thái rỗng và lỗi.

## Tài liệu cần sửa

Đề cương yêu cầu gợi ý, còn các chỗ sau đang loại trừ. Các file `docs/` được sửa cùng lúc với code. Các file DOCX chỉ sửa khi người dùng yêu cầu, và nên xong trước khi demo.

| File | Nội dung hiện tại |
|---|---|
| `Tai lieu/Yeu_cau_du_an_gia_su.docx`, P01 | "không xếp hạng gợi ý" |
| `Tai lieu/Luong_nghiep_vu_va_trang_thai_du_an_gia_su.docx` | "Không có lọc giá hoặc thuật toán xếp hạng" |
| `docs/architecture/domain-map.md` | Tìm kiếm "không có lọc giá hoặc thuật toán xếp hạng" |
| `docs/api/README.md` | Thêm ba API mới; bỏ hướng dẫn thêm sắp xếp `RELEVANCE` |
| `web/src/features/tutors/search-params.ts` | Bỏ câu chú thích về `RELEVANCE` |

Hai quy tắc giữ nguyên: không lọc giá (P01), không số sao (DG02, P12).

## Việc cần làm trước khi demo

Theo code, 11 gia sư demo Hạng 3 đang ở trạng thái xét lại Hạng. Hạng 3 cần ít nhất 8 người học và 6 lần gia hạn, còn dữ liệu demo chỉ có EXP. Hệ quả: booking từ chối yêu cầu học với họ, và điều kiện lọc 4 cũng loại họ khỏi gợi ý.

Cần bổ sung lịch sử học demo ở booking-service, vì `ExpSyncJob` lấy số liệu từ đó. Đây là việc riêng, không chặn phần thuật toán và đánh giá.

## Việc ngoài phạm vi

Tìm kiếm hiện tại chỉ so khung nhận dạy, chưa trừ buổi đã có người đặt, trong khi tài liệu yêu cầu đối chiếu cả lịch đã chốt và tạm giữ. API `availability/match` có thể dùng để sửa việc này sau.

## Cần xác nhận

Quy mô nhãn: chốt sau khi gắn thử 5 tình huống. Phần thuật toán có thể làm trước.

Nên báo giảng viên hướng dẫn về câu chữ mới ở mục 5, vì bản kế hoạch cũ đã nộp khoa.
