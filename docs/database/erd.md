# ERD cơ sở dữ liệu

Sinh từ migration Flyway (`server/services/*/src/main/resources/db/migration`). Mỗi service một database riêng trên cùng instance PostgreSQL.

- Nét liền: khóa ngoại thật trong cùng database.
- Không vẽ bảng kỹ thuật `outbox`, `processed_events`, `demo_clock`, và hai bảng cũ `webhook_events`, `charges_legacy` của payment (chỉ để đối chiếu).
- Nét đứt: liên kết logic bằng ID, không có khóa ngoại (khác database hoặc cố ý không ràng buộc).

Bản ảnh: [erd.png](../diagrams/erd.png), [erd.svg](../diagrams/erd.svg).

```mermaid
erDiagram
    %% ===== account_db (identity-service) =====
    accounts {
        uuid id PK
        varchar(254) email UK "nullable, lowercase"
        varchar(50) username UK "nullable, lowercase"
        varchar(100) password_hash
        varchar(16) role "LEARNER | TUTOR | ADMIN"
        varchar(16) status "ACTIVE | RESTRICTED"
        timestamptz created_at
    }

    %% ===== tutor_db (tutor-service) =====
    subjects {
        varchar(32) code PK
        varchar(100) name
        boolean primary_school
    }
    levels {
        varchar(32) code PK
        varchar(100) name
        smallint sort_order
    }
    areas {
        varchar(32) code PK
        varchar(100) province
        varchar(100) name
    }
    tutor_profiles {
        uuid account_id PK "= accounts.id"
        varchar(100) full_name
        text bio
        text experience
        varchar(16) teaching_mode "ONLINE | OFFLINE | FLEX"
        smallint rank
        varchar(16) status "DRAFT | PENDING | APPROVED | REJECTED"
        text reject_reason
        timestamptz submitted_at
        timestamptz reviewed_at
        uuid reviewed_by
        timestamptz updated_at
    }
    tutor_subjects {
        uuid account_id PK, FK
        varchar(32) subject_code PK, FK
        varchar(32) level_code PK, FK
    }
    tutor_areas {
        uuid account_id PK, FK
        varchar(32) area_code PK, FK
    }
    approval_history {
        bigserial id PK
        uuid account_id FK
        varchar(16) action "SUBMIT | APPROVE | REJECT"
        text reason
        uuid actor_id
        timestamptz created_at
    }
    reviews {
        uuid id PK
        uuid plan_id UK
        uuid tutor_id
        uuid learner_id
        text content "10-2000 ký tự"
        boolean hidden
        timestamptz created_at
    }

    %% ===== learning_db (booking-service) =====
    availability_slots {
        uuid id PK
        uuid tutor_id
        smallint day_of_week "1-7"
        time start_time
        time end_time
        varchar(16) mode "ONLINE | OFFLINE | FLEX"
        date effective_from
        date effective_to
        timestamptz created_at
    }
    plans {
        uuid id PK
        uuid learner_id
        uuid tutor_id
        varchar(32) subject_code
        varchar(32) level_code
        varchar(16) mode "ONLINE | OFFLINE"
        text note
        varchar(16) status "REQUESTED | PROPOSED | CONFIRMED | ..."
        varchar(32) payment_status
        text reject_reason
        date start_date
        date end_date
        smallint sessions_per_week "1-7"
        smallint weeks "1-26"
        timestamptz hold_expires_at
        varchar(500) meet_link
        timestamptz created_at
        timestamptz proposed_at
        timestamptz confirmed_at
        timestamptz closed_at
        timestamptz updated_at
    }
    plan_preferred_slots {
        uuid plan_id PK, FK
        smallint day_of_week PK
        time start_time PK
    }
    sessions {
        uuid id PK
        uuid plan_id FK
        uuid tutor_id
        uuid learner_id
        timestamptz start_at
        timestamptz end_at
        timestamptz block_until "end_at + 60 phút"
        varchar(32) status "HELD | SCHEDULED | CANCEL_REPORTED | ..."
        varchar(500) meet_link
        text cancel_reason
        uuid cancelled_by
        timestamptz cancelled_at
        timestamptz completed_at
        timestamptz confirm_deadline
        timestamptz confirmed_at
        boolean auto_confirmed
        text dispute_reason
        date offer_from
        date offer_to
        bigint price "giá đã trả, để hiện tiền phạt"
        varchar(8) mode "trống: theo kế hoạch; ONLINE | OFFLINE sau khi đổi hình thức"
        uuid moves_session FK "chỉ dòng CHANGE_HELD: giờ mới giữ cho buổi này"
        timestamptz updated_at
    }
    session_incidents {
        uuid id PK "mã nghĩa vụ phạt"
        uuid session_id FK "một dòng chưa có result mỗi buổi"
        uuid plan_id FK
        uuid learner_id
        uuid tutor_id
        varchar(16) kind "LEARNER_EARLY | LEARNER_LATE | LEARNER_REPEAT | LEARNER_ABSENT | TUTOR_CANCEL"
        text reason
        timestamptz slot_start
        varchar(16) penalty "NONE | DUE | PAID | FORFEITED | WAIVED"
        timestamptz penalty_deadline
        timestamptz pick_deadline
        date makeup_until
        timestamptz offered_at
        timestamptz declined_at
        timestamptz paused_at "đang có vụ việc"
        varchar(16) result "RESCHEDULED | FORFEITED | CANCELLED | WITHDRAWN"
        timestamptz closed_at
    }
    incident_reminders {
        uuid incident_id PK, FK
        varchar(8) kind PK "PENALTY | PICK"
        timestamptz due_at PK
        timestamptz sent_at
    }
    money_outcomes {
        uuid subject_id PK "buổi hoặc session_incidents.id"
        int version PK
        varchar(8) subject "SESSION | PENALTY"
        uuid session_id FK
        varchar(24) outcome
        timestamptz at "giờ nghiệp vụ"
        date service_date
        timestamptz deadline
        uuid case_id
    }
    case_tickets {
        uuid ticket_id PK
        uuid case_id FK
    }
    session_offer_windows {
        uuid session_id PK, FK
        smallint day_of_week PK
        time start_time PK
        time end_time
    }

    %% ===== notification_db (notification-service) =====
    notifications {
        uuid id PK
        uuid recipient_id
        varchar(64) type
        varchar(200) title
        text body
        varchar(32) ref_type
        uuid ref_id
        timestamptz created_at
        timestamptz read_at
    }

    %% ===== payment_db (payment-service) =====
    rank_prices {
        int rank PK "1-3"
        varchar(16) mode PK "ONLINE | OFFLINE"
        bigint per_hour
        bigint per_session
    }
    charges {
        uuid id PK
        varchar(16) code UK "LUMI + 10 ký tự"
        uuid plan_id
        varchar(40) plan_version "PENALTY: mã khoản phạt"
        uuid learner_id
        uuid tutor_id
        varchar(16) kind "PLAN | RENEWAL | TOP_UP | PENALTY"
        bigint amount "VND"
        int fee_percent "chốt lúc tạo"
        varchar(16) provider "PARTNER_MOCK | SEPAY_SANDBOX | VNPAY_SANDBOX"
        text pay_url "PARTNER_MOCK, VNPAY_SANDBOX"
        timestamptz expires_at
        varchar(24) status "PENDING | EXPIRED | FAILED | PAID | VOID"
        timestamptz plan_confirmed_at
    }
    charge_items {
        uuid charge_id PK, FK
        uuid session_id PK
        timestamptz start_at
        int rank
        varchar(16) mode
        bigint unit_price
        bigint amount
    }
    receipts {
        uuid id PK
        varchar(16) provider UK "UK cùng provider_txn"
        varchar(64) provider_txn UK
        uuid charge_id FK "nullable"
        bigint amount
        timestamptz paid_at
        text reference "mã ngân hàng, SePay"
        varchar(16) status "ALLOCATED | REFUNDING | REFUNDED | REVIEW"
        varchar(16) review_reason "NO_INVOICE | REFUND_FAILED"
    }
    refunds {
        uuid id PK "mã lệnh gửi đối tác"
        uuid receipt_id FK
        uuid session_id "trống: hoàn cả giao dịch"
        bigint amount
        boolean partial "hoàn một phần tiền của buổi (PRICE_DROP)"
        varchar(16) reason
        varchar(16) status "PENDING | SENT | DONE | FAILED"
        uuid requested_by "admin, nullable"
    }
    session_funds {
        uuid receipt_id PK, FK
        uuid session_id PK
        uuid charge_id FK
        varchar(16) kind "SESSION | TOP_UP | PENALTY"
        uuid subject_id "buổi hoặc khoản phạt"
        uuid tutor_id
        bigint amount
        int fee_percent
        varchar(16) status "HELD | LOCKED | ELIGIBLE | PAYING | PAID_OUT | REFUNDING | REFUNDED | REVIEW"
        date service_date "tháng kết toán"
        timestamptz eligible_at "mốc 72 giờ"
        uuid payout_id FK "nullable"
        timestamptz returned_at "hoàn sau khi chi"
    }
    outcomes {
        uuid subject_id PK "buổi hoặc khoản phạt"
        int version
        varchar(16) subject "SESSION | PENALTY"
        uuid session_id
        varchar(24) outcome
        timestamptz at
        date service_date
        timestamptz deadline
        uuid case_id
    }
    fee_settings {
        bigint id PK "dòng cuối đang áp dụng"
        int percent
        int old_percent
        uuid changed_by
        timestamptz changed_at
    }
    tutor_payout_accounts {
        uuid tutor_id PK
        varchar(16) bank_code
        varchar(19) account_no
        varchar(100) holder
    }
    payout_batches {
        uuid id PK
        date month UK
        timestamptz cutoff "23h59 ngày 8"
        timestamptz pay_at "00h00 ngày 10"
        timestamptz paid_at
    }
    payouts {
        uuid id PK "mã lệnh gửi đối tác"
        uuid batch_id FK
        uuid tutor_id
        bigint amount
        varchar(16) status "PENDING | SENT | DONE | FAILED"
        varchar(64) reference
        uuid requested_by "admin, nullable"
    }
    payout_lines {
        uuid batch_id PK, FK
        uuid receipt_id PK, FK
        uuid session_id PK, FK
        uuid tutor_id
        bigint amount
        int fee_percent
        bigint tutor_amount
        date service_date
        timestamptz eligible_at
        varchar(16) result "PAYOUT | FEE_ONLY | LOCKED | CHANGED | NO_ACCOUNT"
        uuid payout_id FK
    }
    recoveries {
        uuid id PK
        uuid receipt_id FK
        uuid session_id FK
        uuid tutor_id
        varchar(16) direction "FROM_TUTOR | TO_TUTOR"
        bigint amount
        bigint recovered
        varchar(16) status "DUE | RECOVERED | HARD_TO_RECOVER | SETTLED"
        boolean appeal_won
    }
    recovery_entries {
        bigint id PK
        uuid recovery_id FK
        varchar(16) kind
        bigint amount
        text note
        uuid admin_id
    }
    ledger_entries {
        bigint id PK "chỉ thêm, không sửa"
        timestamptz at
        varchar(16) from_state
        varchar(16) to_state
        bigint amount
        uuid receipt_id FK
        uuid session_id
        uuid refund_id FK
        uuid payout_id FK
        uuid actor_id
    }
    reconciliations {
        date day PK
        varchar(16) source PK "PARTNER | SEPAY | VNPAY | LEDGER"
        varchar(16) status "OK | MISMATCH | FAILED | SKIPPED"
        int checked
        timestamptz ran_at
    }
    reconciliation_issues {
        bigint id PK
        date day
        varchar(16) source
        varchar(16) kind "MISSING_HERE | MISSING_THERE | AMOUNT | STATUS | BALANCE"
        varchar(64) ref "mã giao dịch, mã lệnh hoặc trạng thái sổ"
        bigint ours
        bigint theirs
        timestamptz resolved_at
        uuid resolved_by "admin, nullable"
        text note
    }

    %% Khóa ngoại thật
    tutor_profiles ||--o{ tutor_subjects : "dạy"
    subjects ||--o{ tutor_subjects : ""
    levels ||--o{ tutor_subjects : ""
    tutor_profiles ||--o{ tutor_areas : "khu vực"
    areas ||--o{ tutor_areas : ""
    tutor_profiles ||--o{ approval_history : "lịch sử duyệt"
    plans ||--o{ plan_preferred_slots : "ô lịch mong muốn"
    plans ||--o{ sessions : "sinh buổi"
    sessions ||--o{ session_offer_windows : "khung đổi lịch"
    sessions ||--o{ session_incidents : "hủy, vắng"
    session_incidents ||--o{ incident_reminders : "nhắc"
    sessions ||--o{ money_outcomes : "kết quả tiền"

    charges ||--o{ charge_items : "tiền từng buổi"
    charges ||--o{ receipts : "giao dịch nhận"
    receipts ||--o{ refunds : "lệnh hoàn"
    receipts ||--o{ session_funds : "tiền giữ"
    charges ||--o{ session_funds : ""
    receipts ||--o{ ledger_entries : "sổ cái"
    refunds ||--o{ ledger_entries : ""
    payouts ||--o{ ledger_entries : ""
    payout_batches ||--o{ payout_lines : "bản chốt"
    payout_batches ||--o{ payouts : "lệnh chi"
    payouts ||--o{ payout_lines : "gộp buổi"
    session_funds ||--o{ payout_lines : ""
    session_funds ||--o{ recoveries : "xử lý riêng"
    recoveries ||--o{ recovery_entries : "các bước"

    %% Liên kết logic (không FK)
    reconciliations ||..o{ reconciliation_issues : "day, source"
    plans ||..o{ charges : "plan_id"
    sessions ||..o{ charge_items : "session_id"
    sessions ||..o{ session_funds : "session_id"
    money_outcomes ||..o| outcomes : "kết quả mới nhất"
    tutor_profiles ||..o| tutor_payout_accounts : "tutor_id"
    accounts ||..o| tutor_profiles : "account_id"
    accounts ||..o{ plans : "learner_id"
    tutor_profiles ||..o{ plans : "tutor_id"
    tutor_profiles ||..o{ availability_slots : "tutor_id"
    plans ||..o| reviews : "plan_id"
    tutor_profiles ||..o{ reviews : "tutor_id"
    accounts ||..o{ notifications : "recipient_id"
```
