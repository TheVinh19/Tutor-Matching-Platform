# Sơ đồ dự án

Sơ đồ Mermaid (xem được trên GitHub, VS Code). Bản ảnh PNG/SVG: [docs/diagrams/](../diagrams/). Bản ảnh xuất từ tháng 12/2026 nên cũ hơn sơ đồ ở đây.

## 1. Triển khai (Docker Compose)

```mermaid
flowchart LR
    U[Người dùng<br/>Người thuê / Gia sư / Admin] --> N[Nginx :8088]
    N --> W[web<br/>Next.js :3000]
    N --> G[api-gateway<br/>Spring Cloud Gateway :8080]
    W --> G

    subgraph svc[Services - Spring Boot 4 / Java 25, mỗi service một database PostgreSQL 17]
        I[identity :8081<br/>account_db]
        T[tutor :8082<br/>tutor_db]
        B[booking :8083<br/>learning_db]
        P[payment :8084<br/>payment_db]
        F[notification :8085<br/>notification_db]
        A[assessment :8086<br/>assessment_db]
        C[care :8087<br/>care_db]
        AI[ai :8089<br/>ai_db]
    end

    G -->|identity| I
    G -->|tutors| T
    G -->|bookings| B
    G -->|payments| P
    G -->|notifications| F
    G -->|assessments| A
    G -->|care| C
    G -->|ai| AI

    svc --- K[[Kafka]]
    F --> M[[Mailpit hoặc SMTP]]
    P --> X[Đối tác giả lập, VNPAY, SePay, PayPal Sandbox]
    AI --> Y[Mock, Gemini, OpenAI hoặc Claude]
```

## 2. Gọi nội bộ giữa service (REST + JWT nội bộ)

```mermaid
flowchart LR
    B[booking] -->|hồ sơ, Hạng, tên| T[tutor]
    B -->|hồ sơ học sinh, ảnh, điện thoại| I[identity]
    B -->|giá theo Hạng| P[payment]
    T -->|lịch rảnh, kỳ học, nguồn EXP| B
    T -->|dùng chung số điện thoại| I
    T -->|giá, dùng chung tài khoản nhận tiền| P
    P -->|kế hoạch cần trả, kết quả buổi| B
    F[notification] -->|địa chỉ email lúc gửi| I
    A[assessment] -->|kỳ học và người tham gia| B
    A -->|soạn câu, nhận xét, giải thích| AI[ai]
    C[care] -->|tra cứu cho CSKH| I & T & B & P
    C -->|mở vụ việc| B
    AI -->|FAQ, tạo yêu cầu| C
    I -->|mã qua email| F
    I -->|đồng hồ demo| T & B & P & F & A & C
```

Mọi service trừ identity còn hỏi identity danh sách nhân viên đã bị khóa.

### Sự kiện Kafka

| Topic | Bên gửi | Sự kiện | Bên nhận |
|---|---|---|---|
| `booking.events` | booking | `PlanConfirmed`, `PlanConfirmFailed`, `SessionOutcome`, `PenaltyOutcome`, `PriceDropped` | payment |
| `booking.events` | booking | `CaseDecided`, `CaseAppealed` | care |
| `booking.classes` | booking | `ClassChanged` (kỳ hoặc buổi vừa đổi, chỉ có mã) | assessment |
| `payment.events` | payment | `PaymentSucceeded`, `TopUpPaid`, `PenaltyPaid`, `PaymentRefunded` | booking |
| `notification.requests` | booking, payment, care, assessment (tài liệu và bài tập) | Yêu cầu gửi thông báo | notification |
| `notification.events` | notification | `NoticeDelivered`, `NoticeFailed`, `NoticeReturned` | booking |
| `tutor.events` | tutor | `REVIEW_DECIDED` | notification |
| `assessment.events` | assessment | `EXAM_ASSIGNED`, `EXAM_SUBMITTED`, `EXAM_GRADED`, `EXAM_SCORE_CHANGED`, `EXAM_REVIEW_ASKED`, `EXAM_REVIEW_KEPT`, `EXAM_CANCELLED`, `REPORT_PUBLISHED`, `MISTAKES_DUE` | notification |

JWT do `identity-service` phát (`JwtIssuer`); gateway chuyển tiếp nguyên vẹn, mỗi service tự kiểm tra (`common-core`).

## 3. Dữ liệu theo service

Bảng và khóa ngoại của cả tám database ở [erd.md](../database/erd.md). Liên kết giữa các database chỉ qua ID, không có khóa ngoại.

## 4. Luồng đặt học chính

```mermaid
sequenceDiagram
    actor L as Người thuê
    actor Tu as Gia sư
    participant W as web
    participant G as gateway
    participant B as booking
    participant T as tutor
    participant F as notification

    Tu->>W: Khai lịch rảnh
    W->>G: PUT /api/v1/bookings/availability/me
    G->>B: lưu availability_slots
    L->>W: Tìm gia sư, xem hồ sơ
    W->>G: /api/v1/tutors/**
    G->>T: tìm kiếm / hồ sơ
    T->>B: lọc theo lịch rảnh (internal)
    L->>W: Tạo kế hoạch học
    W->>G: POST /api/v1/bookings/plans
    G->>B: tạo plan
    B->>T: kiểm tra hồ sơ, môn/cấp
    B->>F: báo gia sư
    Tu->>B: xác nhận plan
    B->>B: sinh sessions, giữ lịch
    B->>F: báo người thuê
    participant P as payment
    L->>P: trả đủ trong hạn giữ lịch
    P->>B: PaymentSucceeded
    B->>P: PlanConfirmed, lịch đã chốt
    Note over B: Đổi lịch: RescheduleController,<br/>session_offer_windows
```
