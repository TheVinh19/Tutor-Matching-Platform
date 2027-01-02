# Luồng hoạt động

Theo code hiện tại của `booking-service`, `payment-service`, `tutor-service`, `identity-service`. Mỗi bước gửi thông báo được lưu vào outbox cùng thay đổi, rồi `notification-service` nhận qua Kafka (`notification.requests`), ghi hộp thông báo và gửi email nếu loại đó cần.

Bản ảnh PNG/SVG: thư mục [docs/diagrams/](../diagrams/).

## 1. Đăng ký, đăng nhập, duyệt hồ sơ gia sư

```mermaid
flowchart TD
    A([Bắt đầu]) --> B[Đăng ký<br/>POST /auth/register]
    B --> V[Xác minh mã email và đăng nhập<br/>POST /auth/verify-email]
    A --> C[Đăng nhập<br/>POST /auth/login]
    A --> S[Google hoặc Facebook, chưa gửi role<br/>POST /auth/google, /auth/facebook]
    S -->|đã có tài khoản| D
    S -->|ROLE_REQUIRED: email mới hoặc chưa từng xác minh| X[Người dùng xác nhận tạo tài khoản<br/>gửi lại kèm role]
    X -->|Google| D
    X -->|Facebook| Y[Nhập mã gửi tới email]
    S -->|Facebook chưa liên kết| Y
    Y --> D
    V --> D
    C --> D{Vai trò?}
    D -->|LEARNER| L([Tìm gia sư])
    D -->|ADMIN| AD([Trang quản trị])
    D -->|TUTOR| E[Khai hồ sơ: môn/cấp, phạm vi dạy, hình thức<br/>PUT /api/v1/tutors/me/profile]
    E --> F[Gửi duyệt<br/>POST /me/profile/submit<br/>DRAFT sang PENDING]
    F --> G{Admin duyệt}
    G -->|approve| H[APPROVED<br/>hiện trong tìm kiếm]
    G -->|reject + lý do| I[REJECTED]
    I --> E
    H --> J[Khai lịch nhận dạy<br/>PUT /api/v1/bookings/availability/me<br/>08:00-22:00, mỗi khung ≥ 120 phút]
    J --> K([Sẵn sàng nhận học sinh])
```

## 2. Đặt học: yêu cầu, lập kế hoạch, thanh toán

```mermaid
flowchart TD
    S([Học sinh]) --> A[Tìm gia sư<br/>POST /api/v1/tutors/search<br/>môn, cấp, Hạng, hình thức, nơi học, lịch]
    A --> B[Xem hồ sơ, nhận xét]
    B --> B1[Xem học phí dự kiến<br/>GET /api/v1/tutors/id/tuition] --> C[Gửi yêu cầu học<br/>POST /api/v1/bookings/plans<br/>số buổi/tuần, số tuần, ngày bắt đầu, ô lịch mong muốn,<br/>địa điểm nếu học trực tiếp]
    C --> V1{Gia sư dạy môn/cấp<br/>và hình thức này?}
    V1 -->|không| X1[Lỗi SUBJECT_NOT_OFFERED<br/>hoặc MODE_NOT_OFFERED]
    V1 -->|có| V0{Học trực tiếp: nơi học<br/>trong phạm vi gia sư nhận?}
    V0 -->|không| X0[Lỗi OUT_OF_TRAVEL_RANGE,<br/>không tạo yêu cầu] --> C
    V0 -->|có, hoặc học online| V2{Ca trong lịch nhận dạy, mọi buổi của kỳ<br/>không trùng lịch gia sư, cách ≥ 60 phút,<br/>và không trùng lịch học sinh?}
    V2 -->|không| X3[Lỗi OUTSIDE_AVAILABILITY /<br/>SCHEDULE_CONFLICT, không tạo yêu cầu] --> C
    V2 -->|có, chưa giữ lịch| R[Plan REQUESTED<br/>báo gia sư]
    R --> T{Gia sư xử lý}
    R -->|học sinh hủy| CN[CANCELLED]
    T -->|từ chối + lý do| RJ[REJECTED<br/>báo học sinh]
    T -->|lập kế hoạch<br/>POST /plans/id/propose| P1{Ca nằm trong ô học sinh chọn,<br/>trong lịch nhận dạy,<br/>không trùng lịch, cách ≥ 60 phút?}
    P1 -->|không| X2[Lỗi NOT_PREFERRED_SLOT /<br/>OUTSIDE_AVAILABILITY /<br/>SCHEDULE_CONFLICT]
    X2 --> T
    P1 -->|có| P2[Sinh sessions HELD<br/>Plan PROPOSED, giữ lịch 24h<br/>báo học sinh]
    P2 --> Q{Học sinh}
    Q -->|thanh toán đủ trong 24h<br/>POST /payments/plans/id/charges| OK[Plan CONFIRMED<br/>sessions SCHEDULED<br/>Lumi giữ tiền học]
    Q -->|hủy| CN2[CANCELLED<br/>sessions RELEASED]
    Q -->|quá 24h, HoldJobs| EX[EXPIRED<br/>sessions RELEASED]
    OK --> Z([Vào lịch học])
```

### Đổi địa điểm học

Người học đề nghị nơi mới từ một ngày; gia sư trả lời trong 24 giờ hoặc trước buổi đầu tiên bị ảnh hưởng, tùy mốc nào tới trước. Mỗi kỳ chỉ có một đề nghị đang mở, tính chung với đổi giờ hằng tuần. Đồng ý thì các buổi trực tiếp chưa dạy, gồm buổi đang chờ xếp bù, chuyển sang nơi mới; từ chối hoặc quá hạn thì giữ nơi cũ. Học phí không đổi.

Gia sư tới nơi mà không tìm được địa chỉ (đã bắt đầu buổi và chờ 15 phút) hoặc thấy không an toàn thì báo qua `POST /sessions/id/place-problem`: buổi chuyển DISPUTED, mở vụ việc `PLACE`, tiền được giữ và chưa ai bị phạt tới khi admin kết luận.

### Bằng chứng và liên hệ khi gia sư vắng

- Hai bên nộp liên kết, hoặc tệp PDF, JPG, PNG (10 MB mỗi tệp, 5 tệp mỗi lần, 30 tệp mỗi bên mỗi vụ). Chỉ hai bên, CSKH và admin tải được; mỗi lần tải được ghi lại. Tệp bị xóa sau 90 ngày kể từ khi kỳ và mọi vụ của kỳ đã xong; tên tệp và lịch sử nộp còn lại.
- Vụ `TUTOR_ABSENT` có hai mốc riêng. 24 giờ từ lúc báo: CSKH phải liên hệ gia sư ít nhất hai lần, thiếu thì CSKH và admin thấy cảnh báo. 72 giờ từ khi gia sư nhận được thông báo: hạn nộp bằng chứng. Hết mốc nào cũng không tự kết luận.
- Admin có thể tạm chặn đơn mới của gia sư trước khi kết luận vụ việc, rồi chọn từng buổi cần hủy, kể cả buổi của kỳ gia hạn đã trả tiền. Buổi không chọn và tiền của đơn khác không đổi.

## 3. Buổi học: dạy, nghiệm thu, phản đối

```mermaid
flowchart TD
    A([Buổi SCHEDULED]) --> B{Trước giờ học}
    B -->|gia sư đổi link Meet<br/>PUT /sessions/id/meet-link| A
    B -->|một bên báo bận/hủy<br/>POST /sessions/id/cancel| CR([Sang luồng hủy và xếp bù])
    B -->|đến giờ học, học viên không đến<br/>POST /sessions/id/learner-absent| AB[LEARNER_ABSENT_PENDING<br/>24h để phản đối, từ lúc giao thông báo]
    AB -->|đồng ý, hoặc im lặng và<br/>có nhật ký liên hệ| CR
    AB -->|quá hạn, thiếu nhật ký| X
    AB -->|phản đối| G
    B -->|đến giờ học| C[Gia sư kết thúc buổi và nộp báo cáo<br/>POST /sessions/id/complete]
    C --> D[COMPLETED_PENDING_CONFIRM<br/>báo học sinh, hạn xác nhận 24h<br/>tính từ lúc giao thông báo]
    D --> E{Học sinh trong 24h}
    E -->|xác nhận| F[CONFIRMED]
    E -->|phản đối + lý do| G[DISPUTED<br/>báo gia sư]
    E -->|im lặng quá 24h<br/>HoldJobs| H[CONFIRMED<br/>auto_confirmed = true]
    D -->|gửi lỗi, email bị trả lại| X[Buổi cần xác minh<br/>tiền bị khóa, admin xem]
    E -->|im lặng quá 24h nhưng<br/>chưa có báo cáo| X
    X -->|gia sư nộp báo cáo<br/>tính lại 24h| D
    H -->|email bị trả lại sau đó| X
    X -->|giữ kết quả| F
    X -->|cần làm rõ| G
    F --> I{Hết buổi của plan?}
    H --> I
    I -->|có| J[Plan COMPLETED<br/>học sinh được viết nhận xét<br/>POST /api/v1/tutors/reviews]
    I -->|chưa| A
```

### Điểm danh và trang buổi học

Mỗi buổi có trang riêng `/{learner,tutor}/sessions/{id}`, dùng từ trước giờ học tới khi nghiệm thu. Bốn thao tác có nghĩa khác nhau:

| Thao tác | Ai | Khi nào | Nghĩa |
|---|---|---|---|
| Sẵn sàng | mỗi bên tự bấm | từ 60 phút trước giờ học tới hết giờ | sẽ vào học |
| Đã có mặt | mỗi bên tự bấm | từ 15 phút trước giờ học tới hết giờ | đã vào lớp hoặc đã tới nơi, theo lời người bấm |
| Bắt đầu dạy | gia sư | từ 15 phút trước giờ học tới hết giờ | buổi chuyển IN_PROGRESS, ghi luôn gia sư có mặt |
| Xác nhận đã học | người học | sau khi có báo cáo | nghiệm thu |

- Mở link Meet không ghi gì. Chưa điểm danh không phải là vắng: vắng chỉ có khi một bên báo sau 15 phút. Điểm danh không đổi tiền, EXP hay trạng thái buổi.
- Điểm danh gắn với giờ học lúc bấm, nên dời lịch thì điểm danh cũ không còn tính.
- Nhật ký liên hệ không phải là báo vắng. Form báo vắng lấy sẵn lần liên hệ gần nhất, gia sư vẫn tự gửi.
- Gia sư quên bấm bắt đầu: hai bên đều đã báo có mặt và đã hết giờ thì gia sư nộp được báo cáo muộn kèm giải thích. Giờ bắt đầu để trống nên buổi không tự nghiệm thu; người học im lặng quá 24 giờ thì buổi vào danh sách admin xác minh, và không có EXP đúng giờ.
- Hệ thống nhắc gia sư một lần cho mỗi giờ học: quá giờ 10 phút mà hai bên có mặt nhưng chưa bắt đầu, và hết giờ 15 phút mà chưa kết thúc.
- Báo cáo trừ số phút gián đoạn khỏi thời lượng thực học.

### Học thử

```mermaid
flowchart TD
    A[Gia sư bật nhận học thử] --> B[Người học chọn giờ trống<br/>REQUESTED, chưa giữ chỗ]
    B -->|gia sư nhận| C[ACCEPTED<br/>giữ 60 phút trong lịch]
    B -->|từ chối| D[DECLINED]
    B -->|24 giờ hoặc tới giờ học| E[EXPIRED]
    B -->|người học rút| F[CANCELLED]
    C -->|một bên hủy trước giờ học| F
    C -->|hết giờ| G[DONE<br/>phản hồi riêng hai bên]
    G -->|học tiếp| H([Form đặt lịch bình thường])
    G -->|dừng| I([Kết thúc])
```

Chỗ trong lịch là một dòng `sessions` trạng thái `TRIAL`, không có `plan_id`, nên ràng buộc chống trùng lịch bảo vệ cả học thử lẫn kỳ chính thức. Các truy vấn buổi của kỳ, tiền, EXP và CSKH lọc bỏ dòng này. Payment không tham gia.

### Buổi ngắn hơn 120 phút

Buổi ngắn không tự bị phạt hay hoàn tiền. Gia sư khai giờ dạy thực tế và lý do, rồi có thể hẹn dạy bù phần thiếu vào một buổi sau. Ba mốc giờ được lưu riêng: giờ dự kiến (`sessions.start_at`, `end_at`), giờ máy chủ lúc bấm nút (`started_at`, `completed_at`) và giờ gia sư khai (`session_reports`).

```mermaid
flowchart TD
    A[Báo cáo dưới 120 phút] --> B[Gia sư hẹn bù vào buổi sau]
    B --> C{Học viên}
    C -->|đồng ý| D[Buổi sau dạy hơn 120 phút]
    C -->|không đồng ý| B
    D --> E[Học viên xác nhận số phút đã bù]
    E --> F([Đủ giờ: không thêm học phí, buổi hay EXP])
    A --> G[Học viên yêu cầu kiểm tra<br/>vụ SHORT, khóa tiền của buổi]
    D -->|không dạy thêm| G
    G --> H{Admin kết luận}
    H -->|thiếu do gia sư| I[PARTIAL_REFUND<br/>hoàn giá buổi × phút thiếu / 120]
    H -->|đủ, hoặc không do gia sư| J[CONFIRMED]
```

Xác nhận bù và kết luận hoàn khóa cùng một buổi, nên một phút chỉ được bù hoặc được hoàn.

### Kết quả buổi dẫn tới đâu

| Kết quả buổi | Kỳ đóng ở trạng thái | Nhận xét | EXP | Tỷ lệ lỗi gia sư (Hạng) | Tiền của buổi |
|---|---|---|---|---|---|
| CONFIRMED | `HOAN_TAT_NGHIA_VU` nếu mọi buổi đều vậy | Mở | +10 nếu bấm bắt đầu đúng phút dự kiến; kỳ +30, gia hạn +50 | Không tính lỗi | Trả gia sư 85% |
| PARTIAL_REFUND | `KET_THUC_CO_HOAN_MOT_PHAN` | Mở | Không +10; kỳ không +30 và không giúp +50 | Tính một buổi lỗi | Hoàn phần thiếu, gia sư nhận 85% phần còn lại |
| FAILED_TUTOR | `KET_THUC_CO_HOAN_MOT_PHAN` | Mở | Không cộng; kỳ không +30, +50 | Tính một buổi lỗi | Hoàn cả buổi |
| CANCELLED | `KET_THUC_CO_HOAN_MOT_PHAN` | Mở | Không cộng; kỳ không +30, +50 | Không tính lỗi | Hoàn cả buổi |
| LEARNER_ABSENT, FORFEITED | Không ảnh hưởng | Theo các buổi khác | Không +10 | Không tính lỗi | Trả gia sư 85% |
| Còn vụ việc hoặc buổi cần xác minh | Chưa đóng | Chưa mở | Chưa xét buổi đó | Chặn lên Hạng | Khóa |

Kháng nghị đổi kết luận thì buổi, kỳ, EXP và tiền được tính lại theo kết luận mới, chỉ chuyển phần chênh. Tiền đã hoàn cho học viên không lấy lại: phần gia sư được hưởng mà còn thiếu là khoản `TO_TUTOR`, admin trả tay, và được tính lại từ đầu ở mỗi kết luận. Nếu admin đã trả tay mà kết luận sau cho gia sư ít hơn, phần chênh thành khoản gia sư phải hoàn, admin ghi đã thu hoặc khó thu hồi.

Nhận xét ở bảng trên chỉ mở khi kỳ không có buổi nào hoàn toàn bộ (FAILED_TUTOR, hoặc hủy không do học viên). Quy tắc này tính cho các kỳ đóng từ bản V18 của booking.

Gia hạn mất +50 khi kỳ cũ không còn `HOAN_TAT_NGHIA_VU`, hoặc khi mọi buổi của kỳ mới đều đã hoàn cho học viên. Hoàn một phần kỳ mới thì giữ +50.

### Chống gian lận EXP

```mermaid
flowchart TD
    A[Đồng bộ EXP của một gia sư] --> B{Có dấu hiệu?<br/>chung số điện thoại, chung tài khoản nhận tiền,<br/>từ 3 lần gia hạn trong 90 ngày}
    B -->|không| C[Cộng, đảo điểm như thường]
    B -->|có| D[REVIEWING<br/>EXP các kỳ liên quan đứng yên, chưa lên Hạng]
    M[Admin tự ghi] --> D
    D -->|admin gỡ| E[DISMISSED<br/>cộng phần còn thiếu]
    D -->|admin xác nhận| F[CONFIRMED<br/>đảo điểm, bỏ khỏi số liệu và nhận xét công khai]
    E <-->|đổi kết luận| F
```

Mỗi service tự so dữ liệu của mình và chỉ trả id bị trùng: identity so số điện thoại, payment so tài khoản nhận tiền. Địa chỉ IP không được dùng. Tiền không bị giữ ở bước nào. Admin cũng đánh dấu được kỳ thử (`plans.is_test`): kỳ này không vào EXP, Hạng, số liệu công khai và nhận xét.

## 4. Hủy buổi, đóng phạt và xếp bù

Mỗi lần hủy hoặc vắng là một dòng `session_incidents`; tiền phạt, các hạn và mốc nhắc gắn với dòng đó. Vụ việc đang mở thì mọi hạn dừng lại.

```mermaid
flowchart TD
    A([Buổi SCHEDULED]) --> B{Ai hủy, lúc nào?}
    B -->|học viên, từ 12 giờ,<br/>tối đa 2 lần mỗi buổi| M[MAKEUP_PENDING<br/>tiền vẫn giữ]
    B -->|học viên, dưới 12 giờ<br/>hoặc từ lần thứ 3| L[LOCKED<br/>phạt 50%, hạn 7 ngày]
    V([Vắng đã xác nhận]) --> L
    B -->|gia sư| C[CANCEL_REPORTED<br/>24 giờ để dời lịch]
    L -->|đóng phạt đúng hạn<br/>sự kiện PenaltyPaid| M
    L -->|bỏ buổi hoặc quá hạn| F([FORFEITED<br/>gia sư được trả như buổi vắng])
    M -->|xếp được lịch mới| S([SCHEDULED giờ mới])
    M -->|bỏ buổi, hoặc hết hạn mà<br/>chưa từng gửi lịch| F
    M -->|hết hạn, gia sư không trả lời lịch đã gửi| R([CANCELLED<br/>hoàn tiền buổi và tiền phạt])
    M -->|hết hạn, chưa rõ lỗi| K[Vụ việc MAKEUP<br/>admin kết luận]
    C -->|dời được| S
    C -->|hết hạn| R
```

Xếp lại lịch cho buổi CANCEL_REPORTED hoặc MAKEUP_PENDING:

```mermaid
flowchart TD
    A([Buổi chờ lịch mới]) --> B{Ai xếp lại?}
    B -->|Học sinh tự chọn| C[Xem ca trống của gia sư<br/>GET /sessions/id/reschedule/free]
    C --> D[Chọn 1 ca<br/>POST /sessions/id/reschedule]
    B -->|Học sinh gửi khung có thể học| E[Gửi offer: khoảng ngày + khung giờ theo tuần<br/>POST /sessions/id/reschedule/offer<br/>báo gia sư]
    E --> F{Gia sư}
    F -->|chọn 1 ca trong khung| D
    F -->|không xếp được + lý do<br/>POST /reschedule/decline| G[Báo học sinh] --> B
    D --> H{Ca còn trống?<br/>EXCLUDE constraint}
    H -->|không| X[Lỗi SLOT_NOT_AVAILABLE /<br/>SCHEDULE_CONFLICT] --> B
    H -->|có| OK[Buổi SCHEDULED giờ mới<br/>xóa offer<br/>báo bên còn lại]
```

## 5. Thanh toán kỳ học

`payment-service` và `booking-service` nói chuyện bằng sự kiện Kafka ghi qua outbox. Trạng thái tiền đầy đủ: spec `docs/superpowers/specs/2026-12-10-payment-escrow-demo-clock-design.md`.

```mermaid
flowchart TD
    A([Học sinh bấm thanh toán]) --> B[Hóa đơn PENDING, hạn 10 phút<br/>mã LUMI + 10 ký tự]
    B -->|hết hạn| X[EXPIRED]
    B --> C[Kênh thu báo có giao dịch<br/>webhook ký HMAC]
    C --> D{Khớp hóa đơn nào?}
    D -->|không| R[Giao dịch chờ xử lý<br/>admin hoàn tay]
    D -->|có| E{Đúng hạn, đúng số tiền,<br/>chưa trả trước đó?}
    E -->|không| H[Hoàn toàn bộ vào PayPal hoặc ngân hàng học sinh đã khai<br/>chưa khai: về giao dịch gốc]
    E -->|có| G[Hóa đơn PAID, giữ tiền theo từng buổi<br/>sự kiện PaymentSucceeded]
    G --> K{Booking: kế hoạch còn giữ lịch,<br/>đúng phiên bản?}
    K -->|có| OK([PlanConfirmed<br/>plan CONFIRMED])
    K -->|không| V[PlanConfirmFailed<br/>hóa đơn VOID] --> H
    H -->|đối tác từ chối| R
    H -->|xong| Z([Đã hoàn, báo học sinh])
```

Sau khi lịch đã chốt, kết quả từng buổi quyết định tiền của buổi đó. Chốt sổ 23:59 ngày 8, chi 00:00 ngày 10:

```mermaid
stateDiagram-v2
    [*] --> HELD: học viên trả
    HELD --> LOCKED: vụ việc, vắng,<br/>hủy sát giờ
    LOCKED --> HELD: đóng phạt, xếp lịch bù
    HELD --> ELIGIBLE: nghiệm thu
    LOCKED --> ELIGIBLE: gia sư đúng, mất buổi
    ELIGIBLE --> LOCKED: khiếu nại, kháng nghị
    HELD --> REFUNDING: buổi hủy do gia sư
    LOCKED --> REFUNDING: gia sư có lỗi, không ai có lỗi
    ELIGIBLE --> REFUNDING: đảo kết luận
    REFUNDING --> REFUNDED: đối tác xác nhận
    REFUNDING --> REVIEW: đối tác từ chối, admin hoàn tay
    REVIEW --> REFUNDING
    ELIGIBLE --> PAYING: ngày 10, đủ 72 giờ,<br/>booking xác nhận không có vụ việc
    PAYING --> ELIGIBLE: đối tác từ chối, admin chi lại
    PAYING --> PAID_OUT: đối tác xác nhận
    PAID_OUT --> [*]
    note right of PAID_OUT: phải hoàn sau khi chi:<br/>hoàn đủ cho học viên,<br/>tạo khoản thu hồi với gia sư
```

## 6. Trạng thái kế hoạch (plans.status)

```mermaid
stateDiagram-v2
    [*] --> REQUESTED: học sinh gửi yêu cầu
    REQUESTED --> PROPOSED: gia sư lập kế hoạch, giữ lịch 24h
    REQUESTED --> REJECTED: gia sư từ chối
    REQUESTED --> CANCELLED: học sinh hủy
    PROPOSED --> CONFIRMED: học sinh thanh toán đủ
    PROPOSED --> CANCELLED: học sinh hủy
    PROPOSED --> EXPIRED: quá hạn giữ lịch
    CONFIRMED --> COMPLETED: mọi buổi đã nghiệm thu
    REJECTED --> [*]
    CANCELLED --> [*]
    EXPIRED --> [*]
    COMPLETED --> [*]
```

## 7. Trạng thái buổi học (sessions.status)

```mermaid
stateDiagram-v2
    [*] --> HELD: plan PROPOSED
    HELD --> SCHEDULED: plan CONFIRMED
    HELD --> RELEASED: plan hủy / hết hạn
    SCHEDULED --> CANCEL_REPORTED: gia sư hủy
    CANCEL_REPORTED --> SCHEDULED: đổi lịch thành công
    CANCEL_REPORTED --> CANCELLED: hết hạn, hoàn tiền
    SCHEDULED --> MAKEUP_PENDING: học viên hủy sớm
    SCHEDULED --> LOCKED: học viên hủy sát giờ
    LEARNER_ABSENT_PENDING --> LOCKED: vắng đã xác nhận
    LOCKED --> MAKEUP_PENDING: đóng phạt
    LOCKED --> FORFEITED: bỏ buổi / quá hạn
    MAKEUP_PENDING --> SCHEDULED: xếp được lịch bù
    MAKEUP_PENDING --> FORFEITED: hết hạn, lỗi học viên
    MAKEUP_PENDING --> CANCELLED: hết hạn, lỗi gia sư
    MAKEUP_PENDING --> DISPUTED: hết hạn, chưa rõ lỗi
    SCHEDULED --> IN_PROGRESS: gia sư bắt đầu
    SCHEDULED --> COMPLETED_PENDING_CONFIRM: báo cáo muộn, hai bên đã có mặt
    IN_PROGRESS --> LEARNER_ABSENT_PENDING: gia sư báo vắng
    IN_PROGRESS --> COMPLETED_PENDING_CONFIRM: gia sư báo đã dạy
    COMPLETED_PENDING_CONFIRM --> CONFIRMED: học sinh xác nhận / tự động sau 24h
    COMPLETED_PENDING_CONFIRM --> DISPUTED: học sinh phản đối, hoặc yêu cầu kiểm tra thời lượng
    DISPUTED --> PARTIAL_REFUND: thiếu giờ do gia sư
    CONFIRMED --> PARTIAL_REFUND: thiếu giờ do gia sư
    PARTIAL_REFUND --> [*]
    RELEASED --> [*]
    CONFIRMED --> [*]
    FORFEITED --> [*]
    CANCELLED --> [*]
    DISPUTED --> [*]: theo kết luận vụ việc
```

`TRIAL` là chỗ giữ của buổi học thử, không thuộc kỳ nào và không đi qua sơ đồ này.

## 8. Khảo thí và AI: soạn đề, làm bài, chấm, báo cáo

```mermaid
flowchart TD
    A[Gia sư tạo đề nháp cho kỳ đã chốt] --> B{Nguồn câu hỏi}
    B -->|tự soạn, ngân hàng, đề cũ| D[Đề nháp]
    B -->|nhờ AI| C[Tác vụ AI chạy nền]
    B -->|tệp Word, PDF, ảnh| N[Tách câu, gia sư đối chiếu với bản gốc]
    N --> D
    B -->|làm trên trang đề| P[Vẽ lại trang, che đáp án, lập phiếu trả lời]
    P --> D
    C -->|đề trống| D
    C -->|đề đã có câu: đề xuất| R{Gia sư duyệt từng đề xuất}
    R -->|nhận| D
    R -->|bỏ| D
    D --> V{Kiểm tra: đủ nội dung, câu AI viết đã đọc}
    V -->|còn lỗi| D
    V -->|đạt| E[Giao bài: chụp bản riêng của đề]
    E --> F[Học sinh làm bài, máy chủ lưu từng câu]
    F -->|nộp| G[Chấm trắc nghiệm]
    F -->|hết giờ: job tự nộp| G
    G -->|có bài viết| H[Gia sư chấm bài viết]
    G -->|chỉ trắc nghiệm| I[Có điểm]
    H --> I
    I --> J[Bảng điểm và so sánh qua các kỳ gia hạn]
    J --> K[Báo cáo: máy tính số liệu, AI viết nháp]
    K --> L[Gia sư sửa rồi công bố]
    L --> M[Học sinh đọc báo cáo]
    J -->|gợi ý đề tiếp theo| A
```

- Đề đã giao là bản chụp: sửa đề nháp sau đó không đổi bài của học sinh. Xóa hẳn đề hoặc câu trong kho cũng vậy; đề đã giao chỉ bị ẩn khỏi kho vì bài còn trỏ tới phiên bản của nó.
- Giao nhiều lớp là nhiều lệnh giao, mỗi lớp một `clientRequestId` và cùng `revision`. Lớp lỗi thử lại riêng; đề đã sửa giữa chừng thì máy chủ trả `409 DRAFT_CHANGED` và gia sư chọn giao bản mới hoặc khôi phục bản đã giao.
- Lưu câu từ đề vào kho: câu trùng chắc chắn (cùng `text_key`) phải được chọn cách xử lý từng câu, cả loạt được lưu hoặc không câu nào được lưu.
- AI không tự sửa đề, không chấm bài viết và không công bố báo cáo. Câu đang khóa thì AI không đổi được.
- Lỗi của AI nằm ở tác vụ, đề giữ nguyên. Lượt AI được trả lại khi không có kết quả dùng được.
- Điểm, đáp án, lời giải mỗi thứ một chính sách: ngay khi làm xong, sau hạn nộp, hoặc khi gia sư mở. `Releases.settle` là nơi duy nhất đặt mốc mở; trước mốc, phần đó không có trong phản hồi của API.
- Bài có thể thi nhiều lượt. Đáp án chỉ mở khi học sinh không còn quyền làm tiếp (`Retakes.of`): hết lượt, đủ điểm, quá hạn, bỏ thi lại hoặc gia sư kết thúc. Đáp án đã mở một lần thì không ai thi lại nữa, kể cả khi đóng lại.
- Lượt có bài tự luận chỉ có điểm khi gia sư bấm "Trả bài" (`attempts.returned_at`). Trước đó điểm từng câu, tiêu chí, nhận xét và tệp đã chữa là bản nháp, không đường nào của học sinh trả về. Sau đó mỗi lần đổi điểm ghi vào `score_changes` kèm lý do, rồi tính lại điểm lượt, lượt chính thức và mốc mở trong cùng transaction.
- Học sinh xin xem lại điểm một lần cho mỗi câu, trong 7 ngày từ khi điểm của lượt đó mở. Báo cáo đã công bố không tự đổi theo điểm mới; gia sư bấm "Cập nhật số liệu".
- Gia sư xuất đề ra Word hoặc bản in, có hoặc không có đáp án, theo thứ tự gốc hoặc theo mã đề. Máy chủ bỏ đáp án khỏi bản cho học sinh; trình duyệt dựng tệp.
- Gia sư có thể bật ghi lúc học sinh rời trang, thoát toàn màn hình hoặc mất mạng; học sinh được báo trước khi bắt đầu. Hệ thống chỉ hiện mốc cho gia sư của bài, không kết luận, không trừ điểm. Thời gian mỗi câu đo ở mọi bài, chỉ để ước tính: tổng các tab vượt thời gian thật của lượt thì chia lại theo tỷ lệ (`AttemptTimes`).
- Mỗi yêu cầu của một lượt ghi rõ mã lượt, nên tab cũ của lượt 1 không ghi được vào lượt 2. Bảng điểm, so sánh và báo cáo dùng lượt chính thức.
- Tự luyện là luồng riêng của học sinh, không vào bảng điểm và bị chặn khi đang làm bài chính thức.
- Câu sai, đúng một phần hoặc bỏ trống tự vào sổ tay lỗi sai khi đáp án mở. Câu nắm vững khi đúng ba lần liên tiếp trong ít nhất hai ngày; sai lại thì tính lại từ đầu. Khoảng cách ôn theo số lần đúng liên tiếp: 1, 3, 7, 14, 30 ngày.
- Học sinh nhờ AI xem một lần sai hoặc viết 5 câu tương tự. AI chỉ nhận chữ của câu, đáp án, câu trả lời và lời giải đang mở; không nhận ảnh, tên, ghi chú, nhận xét của gia sư. Mốc mở đáp án được kiểm ngay trước khi gọi AI và trước khi lưu. Một phiên tương tự có từ 3 câu đã trả lời là một lần đúng (từ 80%) hoặc sai của câu nguồn; các câu trong phiên không tự vào sổ tay. Bài nguồn đóng đáp án thì phiên vẫn làm được nhưng không nói câu nguồn và không tính.
- Người thuê tự bật nhắc ôn. Lúc 18:00 giờ Việt Nam, hệ thống đếm câu đến hạn của từng người đã bật; có câu thì gửi một thông báo trên web, chỉ nói số câu. Không lưu lịch nhắc trước, nên đóng đáp án trước 18:00 thì câu đó không được tính.
- Thống kê đề được đếm khi đọc, từ kết quả từng câu của lượt đầu mỗi bài, nên sửa điểm là số đổi theo. Câu bị sửa giữa hai lần giao thành hai dòng. Tỷ lệ khắc phục đọc sổ tay của học sinh nhưng chỉ hiện số gộp từ 3 người.

## 9. Trạng thái bài kiểm tra (`state`, tính khi đọc)

```mermaid
stateDiagram-v2
    [*] --> SCHEDULED: giao, chưa tới giờ mở
    [*] --> OPEN: giao, mở ngay
    SCHEDULED --> OPEN: tới openAt
    SCHEDULED --> CANCELLED: gia sư thu hồi
    OPEN --> CANCELLED: gia sư thu hồi
    OPEN --> MISSED: quá dueAt, chưa làm
    MISSED --> OPEN: gia sư dời dueAt
    OPEN --> IN_PROGRESS: học sinh bắt đầu
    IN_PROGRESS --> SUBMITTED: nộp hoặc tự nộp, chỉ trắc nghiệm
    IN_PROGRESS --> GRADING: nộp hoặc tự nộp, còn bài viết
    GRADING --> SUBMITTED: gia sư bấm "Trả bài"
    SUBMITTED --> [*]
    CANCELLED --> [*]
```

## 10. Yêu cầu hỗ trợ (`tickets.status` ở care)

```mermaid
stateDiagram-v2
    [*] --> NEW: người dùng gửi, từ trang Hỗ trợ hoặc từ trợ lý AI
    NEW --> IN_PROGRESS: nhân viên nhận, admin giao
    IN_PROGRESS --> NEW: trả về hàng chờ
    IN_PROGRESS --> WAITING_USER: gửi và chờ phản hồi, đề nghị mở vụ việc
    WAITING_USER --> IN_PROGRESS: người dùng nhắn, không mở vụ việc, hoặc nhận thay
    WAITING_USER --> RESOLVED: 7 ngày không phản hồi
    IN_PROGRESS --> WAITING_ADMIN: chuyển admin
    WAITING_USER --> WAITING_ADMIN: người dùng đồng ý mở vụ việc
    WAITING_ADMIN --> IN_PROGRESS: admin trả lời, hoặc vụ việc có kết luận
    IN_PROGRESS --> RESOLVED: nhân viên kết thúc
    RESOLVED --> IN_PROGRESS: mở lại trong 7 ngày
    RESOLVED --> WAITING_ADMIN: mở lại khi vụ việc đang bị kháng nghị
    RESOLVED --> CLOSED: người dùng bấm Đã xong, hoặc sau 7 ngày
    CLOSED --> [*]
```

- Hạn trả lời là một ngày làm việc trong giờ hỗ trợ (08:00–17:00, thứ 2 đến thứ 7). Người dùng nhắn liên tiếp không đẩy hạn ra xa hơn.
- Người dùng không thấy tên nhân viên, ghi chú nội bộ và mức ưu tiên. Admin trả lời nhân viên, không nhắn cho người dùng.
- Nhân viên phụ trách có thể nhờ AI soạn câu trả lời, tóm tắt, gợi ý phân loại hoặc nháp FAQ. AI chỉ chạy khi bấm nút và không tự gửi hay đổi gì; AI tắt thì các nút này ẩn, mọi bước còn lại vẫn chạy.

## 11. Từ yêu cầu hỗ trợ sang vụ việc

```mermaid
sequenceDiagram
    participant U as Người gửi
    participant S as Nhân viên
    participant C as care-service
    participant B as booking-service
    S->>C: đề nghị mở vụ việc, kèm nội dung bên kia sẽ đọc
    C-->>U: thẻ xác nhận trong hội thoại
    U->>C: đồng ý
    C->>C: bước 1, khóa nội dung (case_confirming_at)
    C->>B: bước 2, from-ticket (ngoài transaction)
    B-->>C: caseId
    C->>C: bước 3, WAITING_ADMIN và gắn vụ việc
    Note over C,B: Booking không trả lời thì CaseSync gọi lại, cùng ticketId nên không mở hai vụ
    B-->>C: CaseDecided, CaseAppealed (Kafka)
    C-->>U: báo kết quả trong hội thoại
```

Care hỏi lại trạng thái vụ việc theo chu kỳ để bù sự kiện bị lỡ. Yêu cầu đã đổi trong lúc chờ booking thì câu trả lời đó bị bỏ và Care hỏi lại, nên câu trả lời cũ không ghi đè trạng thái mới. Tiền của buổi học vẫn do booking và payment quyết định theo kết luận của admin.

## 12. Tài liệu và bài tập của lớp

```mermaid
sequenceDiagram
    participant B as booking-service
    participant A as assessment-service
    participant T as Gia sư
    participant H as Học sinh
    T->>A: chia sẻ tài liệu, giao bài theo buổi kế tiếp
    A->>B: đọc kỳ và buổi
    B-->>A: ClassChanged khi dời, hủy, gia hạn (Kafka)
    A->>B: đọc lại kỳ
    A->>A: tính lại giờ mở tài liệu và hạn nộp chưa qua
    A-->>H: báo tài liệu đã mở, bài mới, đổi hạn
    H->>A: lưu nháp theo số bản, nộp đúng bản nháp trên máy chủ
    A-->>T: báo có bài nộp
    T->>A: bắt đầu chấm (khóa nộp lại), lưu nháp điểm
    alt Trả bài
        A-->>H: điểm và nhận xét
    else Yêu cầu sửa
        A-->>H: câu cần sửa và hạn riêng
        H->>A: nộp bài sửa, không tính vào số lần nộp
    end
```

- Trạng thái bài giao: `DRAFT` hoặc `SCHEDULED` → `OPEN` → `CLOSED` → `ARCHIVED`; `CANCELLED` từ mọi trạng thái đang chạy. Bài chưa từng mở mà hủy thì bị xóa.
- Tiến độ của học sinh (chưa làm, đang làm, đã nộp, đang chấm, cần sửa, đã chấm, hoàn thành) được tính khi đọc, không lưu. "Quá hạn", "Sắp hết hạn", "Nộp muộn" là nhãn riêng.
- Đúng giờ hạn vẫn nhận; sau hạn theo cấu hình nộp muộn. Nháp không bao giờ tự nộp và luôn được giữ.
- Mỗi lần bấm nộp có một mã do trình duyệt tạo, nên gửi lại sau khi mất mạng không tạo bài thứ hai.
- Dời buổi làm đổi giờ mở và hạn phụ thuộc buổi đó. Hủy buổi thì tài liệu chưa mở dừng lại, hạn chờ lịch mới.
- Hết kỳ: dừng việc mở tài liệu và giao bài mới. Bài còn hạn vẫn nộp được, bài đã nộp vẫn chấm được.
- Dịch vụ này lỗi thì báo cáo buổi, xác nhận buổi và thanh toán vẫn chạy.
