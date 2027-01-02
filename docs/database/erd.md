# ERD cơ sở dữ liệu

Sinh từ migration Flyway (`server/services/*/src/main/resources/db/migration`). Mỗi service một database riêng trên cùng instance PostgreSQL.

- Nét liền: khóa ngoại thật trong cùng database.
- Không vẽ bảng kỹ thuật `outbox`, `processed_events`, `demo_clock`, và hai bảng cũ `webhook_events`, `charges_legacy` của payment (chỉ để đối chiếu), các bảng cũ `care_*` của care.
- Nét đứt: liên kết logic bằng ID, không có khóa ngoại (khác database hoặc cố ý không ràng buộc).

Bản ảnh: [erd.png](../diagrams/erd.png), [erd.svg](../diagrams/erd.svg); ảnh cũ hơn sơ đồ bên dưới: chưa có `assessment_db`, `ai_db`, `care_db` và các bảng thêm từ cuối tháng 12/2026.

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
        varchar(10) phone
        timestamptz email_verified_at
        varchar(100) full_name
        varchar(128) facebook_subject UK
        date birth_date
    }

    saved_addresses {
        uuid id PK
        uuid account_id FK
        varchar(50) name
        varchar(200) line
        varchar(300) detail
        varchar(100) ward
        varchar(100) province
        double lat
        double lng
        boolean is_default "mỗi tài khoản một"
        timestamptz created_at
        timestamptz updated_at
    }
    account_photos {
        uuid id PK
        uuid account_id FK
        varchar(8) kind
        bytea data
        timestamptz created_at
    }
    email_codes {
        uuid account_id PK, FK
        varchar(16) purpose PK
        varchar(100) code_hash
        timestamptz created_at
        timestamptz expires_at
        int attempts
    }
    learner_profiles {
        uuid account_id PK, FK
        varchar(500) bio
        varchar(100) area
        varchar(8) learner_kind
        varchar(100) student_name
        smallint grade
        varchar(500) goal
        text[] interests
        varchar(8) preferred_mode
        varchar(16) cover_preset
        timestamptz updated_at
        varchar(120) headline
        varchar(200) hobbies
        varchar(120) school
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
        varchar(32) code PK "không còn dùng từ V13"
        varchar(100) province
        varchar(100) name
    }
    tutor_profiles {
        uuid account_id PK "= accounts.id"
        varchar(100) full_name
        text bio
        text experience
        varchar(16) teaching_mode "ONLINE | OFFLINE | FLEX"
        double origin_lat "riêng tư"
        double origin_lng "riêng tư"
        varchar(100) origin_ward
        varchar(100) origin_province
        integer travel_radius_km "2-20"
        double match_lat "làm tròn 0,002 độ, sinh tự động"
        double match_lng "làm tròn 0,002 độ, sinh tự động"
        smallint rank
        varchar(16) status "DRAFT | PENDING | APPROVED | REJECTED"
        text reject_reason
        timestamptz submitted_at
        timestamptz reviewed_at
        uuid reviewed_by
        timestamptz updated_at
        timestamptz rank_since
        boolean entry_rank2
        text education
        text teaching_method
        text[] languages
        varchar(16) cover_preset
        uuid avatar_id FK
        uuid cover_id FK
        varchar(120) headline
        smallint teaching_since
    }
    tutor_subjects {
        uuid account_id PK, FK
        varchar(32) subject_code PK, FK
        varchar(32) level_code PK, FK
        varchar(16) status
        text reject_reason
        uuid reviewed_by
        timestamptz reviewed_at
    }
    tutor_areas {
        uuid account_id PK, FK "không còn dùng từ V13"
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
        text reply
        timestamptz replied_at
        text report_reason
        timestamptz reported_at
        boolean excluded
    }
    evidence_subjects {
        bigint evidence_id PK, FK
        varchar(32) subject_code PK, FK
    }
    exp_ledger {
        uuid id PK
        uuid tutor_id FK
        varchar(100) source_key
        varchar(24) type
        int points
        varchar(16) ref_type
        uuid ref_id
        text reason
        uuid actor_id
        timestamptz occurred_at
        timestamptz created_at
    }
    fraud_decisions {
        bigint id PK
        uuid flag_id FK
        varchar(12) outcome
        varchar(1000) reason
        uuid actor_id
        timestamptz created_at
    }
    fraud_flag_plans {
        uuid flag_id PK, FK
        uuid plan_id PK
    }
    fraud_flags {
        uuid id PK
        uuid tutor_id FK
        varchar(24) kind
        text sign
        varchar(1000) basis
        varchar(12) status
        uuid raised_by
        timestamptz created_at
    }
    item_decisions {
        bigint id PK
        uuid account_id FK
        varchar(16) item_type
        varchar(80) item_id
        varchar(16) status
        text reason
        uuid actor_id
        varchar(255) actor_email
        timestamptz created_at
    }
    profile_revisions {
        bigint id PK
        uuid account_id FK
        varchar(100) full_name
        text bio
        text experience
        text education
        text teaching_method
        uuid avatar_id FK
        uuid cover_id FK
        varchar(16) status
        text reject_reason
        uuid reviewed_by
        timestamptz reviewed_at
        timestamptz created_at
        varchar(120) headline
        smallint teaching_since
    }
    rank_decisions {
        bigint id PK
        uuid account_id FK
        smallint from_rank
        smallint to_rank
        text reason
        uuid actor_id
        timestamptz created_at
    }
    review_moderation {
        bigint id PK
        uuid review_id FK
        varchar(8) action
        text reason
        uuid actor_id
        timestamptz created_at
    }
    tutor_evidence {
        bigint id PK
        uuid account_id FK
        varchar(16) kind
        varchar(500) url
        text note
        timestamptz created_at
        varchar(150) title
        varchar(16) status
        text reject_reason
        uuid reviewed_by
        timestamptz reviewed_at
    }
    tutor_photos {
        uuid id PK
        uuid account_id
        varchar(8) kind
        bytea data
        timestamptz created_at
    }
    tutor_stats {
        uuid account_id PK, FK
        int taught_sessions
        int tutor_fault_failed
        int distinct_learners
        int renewals
        int open_issues
        timestamptz synced_at
        int recent_learners
    }
    tutor_videos {
        uuid id PK
        uuid account_id FK
        varchar(300) url
        varchar(16) status
        text reject_reason
        uuid reviewed_by
        timestamptz reviewed_at
        timestamptz created_at
        varchar(150) title
        varchar(32) subject_code FK
        varchar(32) level_code FK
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
        uuid place_id FK "nơi học từ nay về sau"
        timestamptz created_at
        timestamptz proposed_at
        timestamptz confirmed_at
        timestamptz closed_at
        timestamptz updated_at
        uuid renewed_from FK
        timestamptz renewal_reminded_at
        timestamptz renewal_qualified_at
        smallint tutor_rank
        text learner_name
        varchar(10) learner_kind
        text student_name
        int grade
        text goal
        text area
        uuid learner_avatar_id
        boolean is_test
        boolean review_closed
    }
    study_places {
        uuid id PK
        uuid plan_id FK
        varchar(200) line
        varchar(300) detail
        varchar(100) ward
        varchar(100) province
        double lat
        double lng
        int straight_km "lúc gửi"
        boolean within_range "lúc gửi"
        timestamptz created_at
    }
    place_changes {
        uuid id PK
        uuid plan_id FK
        uuid requested_by
        uuid to_place_id FK
        date effective_from
        varchar(16) status "PENDING | ACCEPTED | DECLINED | EXPIRED | CANCELLED"
        text decline_reason
        timestamptz expires_at
        timestamptz created_at
        timestamptz decided_at
    }
    place_change_items {
        uuid change_id PK, FK
        uuid session_id PK, FK
        uuid old_place_id FK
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
        uuid place_id FK "chỉ buổi trực tiếp"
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
        timestamptz started_at
        int late_minutes
        varchar(8) early_end_by
        text early_end_note
        text absent_note
        timestamptz absent_deadline
        timestamptz cancel_deadline
        timestamptz reminded_60_at
        timestamptz reminded_30_at
        boolean report_required
        int refund_minutes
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
        timestamptz created_at
        varchar(8) contact_channel
        timestamptz contacted_at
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
        int minutes
        bigint price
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
    case_contacts {
        bigint id PK
        uuid case_id FK
        uuid actor_id
        varchar(8) party
        varchar(16) channel
        boolean reached
        text note
        timestamptz created_at
    }
    case_events {
        bigint id PK
        uuid case_id FK
        varchar(24) action
        uuid actor_id
        text note
        timestamptz created_at
    }
    case_evidence {
        bigint id PK
        uuid case_id FK
        uuid submitted_by
        varchar(8) party
        varchar(500) url
        text note
        timestamptz created_at
    }
    case_file_reads {
        bigint id PK
        uuid file_id FK
        uuid actor_id
        timestamptz read_at
    }
    case_files {
        uuid id PK
        bigint evidence_id FK, UK
        uuid case_id FK
        uuid submitted_by
        uuid batch_id
        uuid client_id
        varchar(150) name
        varchar(40) mime
        int size
        bytea data
        timestamptz purged_at
    }
    cases {
        uuid id PK
        uuid session_id FK
        uuid plan_id FK
        uuid learner_id
        uuid tutor_id
        varchar(16) kind
        varchar(16) status
        text reason
        timestamptz evidence_deadline
        varchar(16) outcome
        text decision_reason
        uuid decided_by
        timestamptz decided_at
        timestamptz created_at
        timestamptz updated_at
        varchar(16) proposed_outcome
        text proposal_reason
        uuid proposed_by
        timestamptz proposed_at
        uuid opened_by
        varchar(32) before_status
        uuid incident_id FK
    }
    contact_views {
        bigint id PK
        uuid case_id FK "booking; bản của care là dữ liệu cũ"
        uuid actor_id
        uuid account_id
        timestamptz created_at
    }
    deadline_notices {
        uuid notice_id PK
        varchar(8) purpose
        uuid subject_id
        uuid session_id FK
        uuid recipient_id
        varchar(9) status
        timestamptz status_at
        text reason
        uuid actor_id
        timestamptz created_at
    }
    learner_strikes {
        bigint id PK
        uuid learner_id
        varchar(16) kind
        uuid case_id FK
        uuid session_id FK
        text reason
        uuid actor_id
        timestamptz restricted_until
        timestamptz revoked_at
        timestamptz created_at
        uuid incident_id FK
    }
    minute_promises {
        uuid id PK
        uuid from_session FK
        uuid to_session FK
        int minutes
        text note
        varchar(16) status
        timestamptz proposed_at
        timestamptz answered_at
        text answer_note
        int done_minutes
        timestamptz done_at
    }
    plan_test_marks {
        uuid id PK
        uuid plan_id FK
        boolean is_test
        varchar(1000) reason
        uuid marked_by
        timestamptz marked_at
    }
    session_checks {
        uuid id PK
        uuid session_id FK
        varchar(16) reason
        timestamptz opened_at
        timestamptz closed_at
        varchar(8) result
        uuid closed_by
        text note
    }
    session_reports {
        uuid session_id PK, FK
        int version PK
        text content
        timestamptz actual_start
        timestamptz actual_end
        int minutes
        text length_note
        text time_note
        text edit_reason
        uuid author_id
        timestamptz created_at
    }
    slot_change_items {
        uuid change_id PK, FK
        uuid session_id PK, FK
        timestamptz old_start
        timestamptz new_start
        bigint amount
    }
    slot_changes {
        uuid id PK
        uuid plan_id FK
        uuid requested_by
        smallint from_day
        time from_time
        smallint to_day
        time to_time
        date effective_from
        varchar(16) status
        text decline_reason
        timestamptz expires_at
        timestamptz created_at
        timestamptz decided_at
        varchar(16) to_mode
        bigint amount
        uuid charge_id
        uuid to_place_id FK
    }
    strike_proposals {
        bigint id PK
        uuid learner_id
        varchar(16) kind
        uuid session_id FK
        text reason
        uuid proposed_by
        varchar(16) status
        uuid decided_by
        text decision_note
        timestamptz created_at
        timestamptz decided_at
        uuid incident_id FK
    }
    tutor_blocks {
        uuid id PK
        uuid tutor_id
        text reason
        uuid blocked_by
        timestamptz blocked_at
        uuid lifted_by
        timestamptz lifted_at
        text lift_reason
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
    deliveries {
        uuid notice_id PK, FK
        varchar(8) channel PK
        uuid recipient_id
        varchar(8) status
        int attempts
        timestamptz next_try_at
        timestamptz sent_at
        varchar(32) error
        timestamptz created_at
        timestamptz returned_at
        uuid returned_by
        varchar(500) return_reason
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
        timestamptz created_at
        timestamptz updated_at
        varchar(32) fail_reason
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
        text content
        text payload
        timestamptz created_at
        timestamptz updated_at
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
        text note
        timestamptz sent_at
        timestamptz created_at
        timestamptz updated_at
        varchar(127) account_no
        varchar(64) paypal_batch
        numeric(12_2) usd
        varchar(16) bank_code
        varchar(100) holder
        uuid retried_by FK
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
        timestamptz updated_at
        bigint short_back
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
        uuid plan_id
        uuid learner_id
        uuid tutor_id
        int minutes
        bigint price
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
        timestamptz updated_at
    }
    payout_batches {
        uuid id PK
        date month UK
        timestamptz cutoff "23h59 ngày 8"
        timestamptz pay_at "00h00 ngày 10"
        timestamptz paid_at
        timestamptz created_at
    }
    payouts {
        uuid id PK "mã lệnh gửi đối tác"
        uuid batch_id FK
        uuid tutor_id
        bigint amount
        varchar(16) status "PENDING | SENT | DONE | FAILED"
        varchar(64) reference
        uuid requested_by "admin, nullable"
        varchar(16) bank_code
        varchar(127) account_no
        varchar(100) holder
        timestamptz sent_at
        timestamptz created_at
        timestamptz updated_at
        varchar(64) paypal_batch
        numeric(12_2) usd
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
        varchar(16) kind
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
        timestamptz created_at
        timestamptz updated_at
    }
    recovery_entries {
        bigint id PK
        uuid recovery_id FK
        varchar(16) kind
        bigint amount
        text note
        uuid admin_id
        timestamptz at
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
        varchar(32) reason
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
        text detail
        timestamptz found_at
    }
    learner_refund_accounts {
        uuid learner_id PK
        varchar(127) account_no
        timestamptz updated_at
        varchar(16) bank_code
        varchar(100) holder
    }

    %% ===== assessment_db (assessment-service) =====
    topics {
        uuid id PK
        varchar(32) subject_code
        varchar(32) level_code
        smallint grade "nullable, trống: mọi lớp"
        varchar(100) name
        varchar(8) status "ACTIVE | HIDDEN"
        uuid merged_into FK "nullable, chủ đề đích khi đã gộp"
        timestamptz created_at
    }
    questions {
        uuid id PK
        varchar(32) subject_code
        varchar(32) level_code
        varchar(100) topic
        smallint difficulty
        text content
        text option_a "nullable"
        text option_b "nullable"
        text option_c "nullable"
        text option_d "nullable"
        char(1) correct "nullable, A | B | C | D"
        text explanation
        varchar(300) source
        varchar(8) origin "MANUAL | IMPORT | AI | TUTOR"
        varchar(16) status "PENDING | APPROVED | REJECTED"
        uuid owner_tutor_id "nullable, trống: ngân hàng chung"
        uuid created_by
        uuid reviewed_by "nullable"
        text review_note "nullable"
        timestamptz created_at
        timestamptz reviewed_at "nullable"
        uuid topic_id FK "nullable"
        smallint grade "nullable"
        varchar(16) type
        jsonb body
        text passage
        varchar(8) passage_format
        text text_key "nullable"
        uuid folder_id FK "nullable"
        text[] tags
        boolean starred
        timestamptz deleted_at "nullable"
        uuid deleted_with "nullable"
    }
    exam_drafts {
        uuid id PK
        uuid tutor_id
        uuid plan_id "nullable, trống: đề chưa gắn kỳ"
        varchar(200) title
        varchar(16) kind "PLACEMENT | PERIODIC | MIDTERM | FINAL | CUSTOM"
        varchar(32) subject_code
        varchar(32) level_code
        smallint grade "nullable"
        text instructions
        smallint duration_minutes
        jsonb config
        integer revision "chống ghi đè"
        varchar(16) status "ACTIVE | ARCHIVED"
        timestamptz created_at
        timestamptz updated_at
        jsonb layout "nullable"
        jsonb paper "nullable"
        uuid folder_id FK "nullable"
        text[] tags
        boolean starred
        timestamptz deleted_at "nullable"
        uuid deleted_with "nullable"
    }
    draft_questions {
        uuid id PK
        uuid draft_id FK
        smallint position
        varchar(16) type "MULTIPLE_CHOICE | ESSAY"
        numeric(6_2) max_points "nullable, chỉ bài viết"
        uuid topic_id FK "nullable"
        smallint difficulty
        text content
        text option_a "nullable"
        text option_b "nullable"
        text option_c "nullable"
        text option_d "nullable"
        char(1) correct "nullable, A | B | C | D"
        text explanation
        integer version "chống ghi đè"
        boolean locked "AI không được sửa"
        boolean reviewed
        varchar(8) origin "MANUAL | AI | BANK | REUSED"
        varchar(8) last_changed_by "TUTOR | AI"
        boolean edited_by_tutor
        uuid source_question_id "nullable"
        uuid ai_task_id "nullable"
        jsonb body
        uuid section_id "nullable"
        uuid stimulus_id "nullable"
        boolean pinned
        text[] problems
    }
    draft_versions {
        uuid id PK
        uuid draft_id FK
        integer no
        varchar(16) reason "MANUAL | BEFORE_AI | BEFORE_RESTORE | ASSIGNED"
        varchar(200) note "nullable"
        jsonb snapshot "cả đề tại thời điểm lưu"
        timestamptz created_at
    }
    exams {
        uuid id PK
        uuid plan_id
        uuid tutor_id
        uuid learner_id
        varchar(16) kind "PLACEMENT | PERIODIC | MIDTERM | FINAL | CUSTOM"
        varchar(32) subject_code
        varchar(32) level_code
        varchar(200) title
        text topics "nullable"
        smallint question_count
        smallint duration_minutes
        timestamptz created_at
        timestamptz open_at "nullable"
        timestamptz due_at "nullable"
        text instructions
        varchar(16) answer_policy "AFTER_SUBMIT | WHEN_RELEASED"
        timestamptz answers_released_at "nullable"
        boolean shuffle_options
        timestamptz cancelled_at "nullable"
        text tutor_comment "nullable"
        timestamptz snapshot_at "nullable"
        uuid chain_id "nullable, chuỗi kỳ gia hạn"
        uuid draft_version_id FK "nullable"
        uuid client_request_id "nullable, giao hai lần vẫn là một bài"
        text client_request "nullable"
        jsonb layout "nullable"
        timestamptz answers_visible_at "nullable"
        timestamptz explanations_visible_at "nullable"
        timestamptz answers_opened_once_at "nullable"
        jsonb paper "nullable"
        integer max_attempts
        varchar(16) retake_rule
        numeric(4_2) retake_below "nullable"
        integer retake_wait_minutes
        varchar(8) official_rule
        uuid official_attempt_id FK "nullable"
        timestamptz ended_at "nullable"
        varchar(16) score_policy
        varchar(16) explanation_policy
        boolean watch
    }
    exam_questions {
        uuid id PK
        uuid exam_id FK
        smallint position
        uuid source_question_id "nullable"
        uuid topic_id FK "nullable"
        varchar(100) topic
        smallint difficulty
        varchar(16) type
        numeric(6_2) max_points "nullable, chỉ bài viết"
        text content
        text option_a "nullable"
        text option_b "nullable"
        text option_c "nullable"
        text option_d "nullable"
        char(1) correct "nullable"
        text explanation
        jsonb body
        text passage
        varchar(8) passage_format
        text text_key "nullable"
        uuid section_id "nullable"
        uuid stimulus_id "nullable"
        boolean pinned
    }
    attempts {
        uuid id PK
        uuid exam_id FK, UK
        uuid learner_id
        timestamptz started_at
        timestamptz deadline_at
        timestamptz submitted_at "nullable"
        boolean late
        integer correct_count "nullable"
        integer total
        varchar(8) submit_kind "nullable, LEARNER | AUTO"
        timestamptz last_saved_at "nullable"
        numeric(4_2) score "nullable, thang 10, trống khi còn chờ chấm"
        timestamptz score_visible_at "nullable"
        integer no
        varchar(8) variant_code "nullable"
        timestamptz returned_at "nullable"
    }
    attempt_items {
        uuid attempt_id PK, FK
        smallint position PK
        uuid question_id "nullable"
        varchar(26) option_order "thứ tự phương án đã đảo"
        text answer "nullable"
        boolean correct "nullable"
        uuid exam_question_id FK
        integer answer_version "chống ghi đè giữa hai máy"
        varchar(40) answer_id "nullable"
        text answer_text "nullable, bài viết"
        numeric(6_2) essay_points "nullable"
        varchar(2000) essay_comment "nullable"
        timestamptz graded_at "nullable"
        float8 credit "nullable"
        varchar(8) outcome "nullable"
        numeric(6_2) override_points "nullable"
        uuid id
        integer files_version
        jsonb criteria "nullable"
        integer grade_version
    }
    answer_explanations {
        uuid exam_question_id PK, FK
        text chosen PK
        text text
        timestamptz created_at
        boolean with_solution PK
    }
    learning_reports {
        uuid id PK
        uuid plan_id
        uuid tutor_id
        uuid learner_id
        uuid[] exam_ids UK
        jsonb metrics
        jsonb ai_content "nullable, chỉ gia sư thấy"
        uuid ai_log_ref "nullable"
        jsonb tutor_content
        text[] sections
        varchar(16) status "DRAFT | PUBLISHED"
        jsonb published_content "nullable, phần học sinh thấy"
        timestamptz published_at "nullable"
        timestamptz created_at
        timestamptz updated_at
    }
    practice_sessions {
        uuid id PK
        uuid learner_id
        varchar(16) mode "PRACTICE | MOCK_EXAM"
        varchar(32) subject_code
        varchar(32) level_code
        smallint grade "nullable"
        jsonb config
        varchar(16) status "GENERATING | IN_PROGRESS | DONE | FAILED"
        varchar(500) note "nullable"
        timestamptz deadline_at "nullable"
        integer correct_count "nullable"
        numeric(4_2) score "nullable"
        uuid source_session_id FK "nullable"
        timestamptz created_at
        timestamptz finished_at "nullable"
        varchar(8) origin
        text source_key "nullable"
        varchar(16) source_kind "nullable"
        uuid source_ref "nullable"
        uuid source_item "nullable"
    }
    practice_questions {
        uuid id PK
        uuid session_id FK
        smallint position
        varchar(8) source "BANK | AI"
        uuid source_question_id "nullable"
        uuid topic_id FK "nullable"
        varchar(100) topic
        smallint difficulty
        text content
        text option_a "nullable"
        text option_b "nullable"
        text option_c "nullable"
        text option_d "nullable"
        char(1) correct "nullable, A | B | C | D"
        text explanation
        varchar(26) option_order
        text answer "nullable, A | B | C | D"
        boolean is_correct "nullable"
        timestamptz answered_at "nullable"
        jsonb turns
        varchar(500) reported_reason "nullable"
        timestamptz reported_at "nullable"
        timestamptz report_resolved_at "nullable"
        varchar(16) type
        jsonb body
        text passage
        varchar(8) passage_format
        text text_key "nullable"
        uuid source_ref "nullable"
        uuid source_item "nullable"
        float8 credit "nullable"
        varchar(8) outcome "nullable"
    }
    ai_tasks {
        uuid id PK
        uuid owner_id
        uuid draft_id FK "nullable"
        varchar(16) kind "GENERATE | ADD | REPLACE | ADJUST | DISTRACTORS | EXPLANATION | METADATA | REVIEW | REPORT | PRACTICE | MATERIAL"
        uuid client_request_id "cùng owner_id"
        jsonb request
        varchar(16) status "RUNNING | SUCCEEDED | PARTIAL | FAILED | CANCELLED"
        smallint requested
        smallint produced
        jsonb result
        varchar(32) error_code "nullable"
        varchar(500) message "nullable"
        varchar(16) provider "nullable"
        varchar(100) model "nullable"
        timestamptz created_at
        timestamptz finished_at "nullable"
        uuid report_id FK "nullable"
        uuid practice_id FK "nullable"
        uuid library_item_id FK "nullable"
        uuid analysis_id FK "nullable"
    }
    ai_proposals {
        uuid id PK
        uuid task_id FK
        smallint no
        varchar(8) op "ADD | UPDATE"
        uuid question_id "nullable"
        text[] fields
        jsonb before "nullable, câu lúc nhờ AI"
        jsonb after
        varchar(8) status "PENDING | ACCEPTED | REJECTED | STALE"
        timestamptz decided_at "nullable"
    }
    files {
        uuid id PK
        uuid owner_id
        uuid client_id
        varchar(150) name
        varchar(100) mime
        bigint size
        char(64) sha256
        bytea data "nullable"
        timestamptz created_at
        timestamptz purged_at "nullable"
        timestamptz source_at "nullable"
    }
    file_quotas {
        uuid account_id PK
        bigint max_bytes
        uuid updated_by
        timestamptz updated_at
    }
    file_uses {
        varchar(20) kind PK
        uuid ref_id PK
        uuid file_id PK, FK
        smallint position
        varchar(500) note
        timestamptz expired_at "nullable"
    }
    class_plans {
        uuid plan_id PK
        uuid course_id
        uuid learner_id
        uuid tutor_id
        varchar(32) subject_code
        varchar(32) level_code
        varchar(32) status
        date start_date "nullable"
        date end_date "nullable"
        timestamptz closed_at "nullable"
        timestamptz seen_at
        timestamptz files_expired_at "nullable"
    }
    class_sessions {
        uuid session_id PK
        uuid plan_id FK
        timestamptz start_at
        timestamptz end_at
        varchar(32) status
        boolean taught
    }
    library_folders {
        uuid id PK
        uuid tutor_id
        uuid parent_id FK "nullable"
        varchar(100) name
        boolean starred
        timestamptz created_at
        timestamptz deleted_at "nullable"
        uuid deleted_with "nullable"
    }
    library_items {
        uuid id PK
        uuid tutor_id
        uuid folder_id FK "nullable"
        varchar(8) kind
        varchar(160) title
        varchar(1000) description
        varchar(300) source
        varchar(32) subject_code "nullable"
        varchar(32) level_code "nullable"
        uuid topic_id FK "nullable"
        text[] tags
        boolean starred
        boolean in_library
        jsonb content "nullable"
        integer revision
        bigint size
        timestamptz created_at
        timestamptz updated_at
        timestamptz deleted_at "nullable"
        uuid deleted_with "nullable"
        timestamptz purged_at "nullable"
    }
    item_versions {
        uuid id PK
        uuid item_id FK
        integer no
        varchar(2000) url "nullable"
        timestamptz created_at
    }
    material_shares {
        uuid id PK
        uuid batch_id
        uuid tutor_id
        uuid learner_id
        uuid item_id FK
        uuid version_id FK
        varchar(8) scope
        uuid course_id
        uuid plan_id FK "nullable"
        uuid session_id FK "nullable"
        varchar(16) mode
        timestamptz release_at "nullable"
        integer offset_minutes
        boolean can_download
        timestamptz due_at "nullable"
        timestamptz released_at "nullable"
        varchar(20) stopped_reason "nullable"
        timestamptz revoked_at "nullable"
        timestamptz created_at
    }
    material_views {
        uuid share_id PK, FK
        uuid learner_id
        integer opens
        integer downloads
        timestamptz first_opened_at "nullable"
        timestamptz last_opened_at "nullable"
        timestamptz read_at "nullable"
        boolean starred
    }
    session_lessons {
        uuid session_id PK, FK
        uuid plan_id FK
        uuid tutor_id
        uuid source_item_id FK "nullable"
        jsonb content
        integer revision
        jsonb published "nullable"
        timestamptz published_at "nullable"
        uuid[] published_ids
        uuid[] taught
        timestamptz updated_at
    }
    homework {
        uuid id PK
        uuid batch_id
        uuid plan_id FK
        uuid course_id
        uuid session_id FK "nullable"
        uuid tutor_id
        uuid learner_id
        uuid source_item_id FK "nullable"
        varchar(160) title
        integer version
        varchar(16) grading
        numeric(5_2) max_points "nullable"
        varchar(8) answer_mode
        integer max_submissions
        varchar(16) due_mode
        uuid due_session_id FK "nullable"
        boolean due_waiting
        timestamptz due_at "nullable"
        timestamptz due_set_at "nullable"
        boolean remind
        varchar(8) late_policy
        timestamptz late_until "nullable"
        varchar(16) solution_policy
        timestamptz solution_released_at "nullable"
        varchar(16) status
        timestamptz open_at "nullable"
        timestamptz opened_at "nullable"
        timestamptz closed_at "nullable"
        timestamptz cancelled_at "nullable"
        uuid replaces_id FK "nullable"
        timestamptz next_at "nullable"
        timestamptz created_at
    }
    homework_versions {
        uuid id PK
        uuid homework_id FK
        integer no
        varchar(160) title
        jsonb content
        varchar(1000) note
        timestamptz created_at
    }
    homework_events {
        bigint id PK
        uuid homework_id FK
        uuid actor_id "nullable"
        varchar(20) kind
        jsonb detail
        timestamptz created_at
    }
    homework_reminders {
        uuid homework_id PK, FK
        varchar(16) kind PK
        timestamptz due_at PK
    }
    homework_drafts {
        uuid homework_id PK, FK
        integer revision
        jsonb answers
        text text
        timestamptz saved_at
    }
    submissions {
        uuid id PK
        uuid homework_id FK
        integer no
        uuid client_id
        integer version_no
        jsonb answers
        text text
        uuid actor_id
        timestamptz submitted_at
        boolean late
        varchar(12) state
        jsonb auto_marks "nullable"
        timestamptz returned_at "nullable"
        uuid redo_id FK, UK "nullable"
    }
    grade_drafts {
        uuid submission_id PK, FK
        integer revision
        jsonb marks
        timestamptz saved_at
    }
    grade_versions {
        uuid id PK
        uuid submission_id FK
        integer no
        numeric(5_2) score "nullable"
        jsonb marks
        uuid actor_id "nullable"
        varchar(500) reason "nullable"
        timestamptz created_at
    }
    redo_requests {
        uuid id PK
        uuid homework_id FK
        uuid submission_id FK, UK
        uuid[] question_ids
        jsonb notes
        varchar(5000) comment
        timestamptz due_at "nullable"
        timestamptz set_at
        timestamptz created_at
        timestamptz withdrawn_at "nullable"
    }
    homework_comments {
        uuid id PK
        uuid homework_id FK
        integer submission_no "nullable"
        uuid author_id
        uuid client_id
        varchar(2000) body
        timestamptz created_at
    }
    homework_comment_reads {
        uuid homework_id PK, FK
        uuid account_id PK
        timestamptz read_at
    }
    attempt_events {
        uuid attempt_id PK, FK
        uuid client_id PK
        varchar(16) kind
        timestamptz device_at "nullable"
        timestamptz received_at
    }
    attempt_times {
        uuid attempt_id PK, FK
        varchar(40) tab_id PK
        integer position PK
        integer seconds
        timestamptz updated_at
    }
    exam_import_reads {
        uuid import_id PK, FK
        integer no PK
        varchar(8) status
        varchar(64) error_code "nullable"
        varchar(500) message "nullable"
        integer draft_revision
        jsonb blocks "nullable"
        jsonb parsed "nullable"
        timestamptz created_at
        timestamptz started_at "nullable"
    }
    exam_imports {
        uuid id PK
        uuid tutor_id
        uuid client_request_id
        uuid draft_id FK
        varchar(8) kind
        uuid topic_id FK "nullable"
        integer applied_no "nullable"
        timestamptz created_at
    }
    exam_variants {
        uuid exam_id PK, FK
        varchar(8) code PK
        jsonb places
    }
    import_questions {
        uuid import_id PK, FK
        uuid question_id PK
        text[] refs
        text[] blocks
        text suggested "nullable"
    }
    mistake_analyses {
        uuid id PK
        uuid learner_id
        varchar(16) source
        uuid source_ref
        uuid source_item "nullable"
        jsonb content "nullable"
        boolean with_solution
        boolean simulated
        timestamptz created_at
    }
    mistake_notes {
        uuid learner_id PK
        text text_key PK
        varchar(2000) note
        timestamptz self_checked_at "nullable"
    }
    question_versions {
        uuid question_id PK, FK
        integer no PK
        jsonb snapshot
        timestamptz created_at
    }
    review_settings {
        uuid learner_id PK
        boolean enabled
        date last_sent_on "nullable"
    }
    score_changes {
        uuid id PK
        uuid attempt_id FK
        integer position
        uuid actor_id
        uuid review_id FK "nullable"
        numeric(6_2) before
        numeric(6_2) after
        varchar(1000) reason
        timestamptz created_at
    }
    score_reviews {
        uuid id PK
        uuid attempt_id FK
        integer position
        uuid learner_id
        varchar(1000) reason
        varchar(8) status
        varchar(1000) answer "nullable"
        uuid decided_by "nullable"
        timestamptz created_at
        timestamptz decided_at "nullable"
    }

    %% ===== ai_db (ai-service) =====
    ai_config {
        smallint id PK "một dòng"
        varchar(20) provider "OPENAI | GEMINI | CLAUDE | MOCK"
        varchar(100) model
        numeric(3_2) temperature "nullable"
        integer max_tokens
        integer daily_limit_per_user
        boolean enabled
        uuid updated_by "nullable"
        timestamptz updated_at
        varchar(13) rollout "TEST_ACCOUNTS | EVERYONE"
        boolean has_minors
        numeric(8_2) daily_cost_limit_usd "nullable"
    }
    ai_config_history {
        bigint id PK
        jsonb snapshot
        uuid changed_by
        timestamptz changed_at
    }
    ai_features {
        varchar(20) feature PK "CHAT | GENERATE | EDIT | REVIEW | REPORT | PRACTICE | EXPLAIN | SUPPORT_REPLY | SUPPORT_SUMMARY | SUPPORT_TRIAGE | SUPPORT_FAQ"
        varchar(8) role PK "LEARNER | TUTOR | SUPPORT"
        boolean enabled
        integer daily_limit
        integer max_items "nullable"
        integer max_output_tokens "nullable"
    }
    ai_prompts {
        uuid id PK
        varchar(20) feature "CHAT | GENERATE | EDIT | REVIEW | REPORT | PRACTICE | EXPLAIN | SUPPORT_REPLY | SUPPORT_SUMMARY | SUPPORT_TRIAGE | SUPPORT_FAQ"
        integer version
        varchar(4000) guidance
        varchar(8) status "DRAFT | ACTIVE | ARCHIVED"
        varchar(500) note "nullable"
        uuid created_by "nullable"
        timestamptz created_at
    }
    ai_provider_rules {
        varchar(20) provider PK "OPENAI | GEMINI | CLAUDE | MOCK"
        varchar(16) minors_rule "NOT_ALLOWED | GUARDIAN_CONSENT | SAFEGUARDS | NONE"
        varchar(500) terms_url "nullable"
        date reviewed_on "nullable"
        varchar(1000) note "nullable"
        uuid confirmed_by "nullable"
        timestamptz confirmed_at "nullable"
    }
    ai_model_prices {
        varchar(20) provider PK "OPENAI | GEMINI | CLAUDE"
        varchar(100) model PK
        numeric(10_4) input_usd_per_million
        numeric(10_4) output_usd_per_million
        date effective_from PK
    }
    ai_daily_cost {
        date usage_date PK
        numeric(14_8) cost_usd
    }
    ai_test_accounts {
        uuid account_id PK
        uuid added_by
        timestamptz added_at
    }
    ai_blocked_accounts {
        uuid account_id PK
        varchar(500) reason
        uuid blocked_by
        timestamptz blocked_at
    }
    ai_consents {
        bigint id PK
        uuid account_id
        varchar(8) kind "ADULT | GUARDIAN"
        varchar(20) text_version
        timestamptz agreed_at
        timestamptz revoked_at "nullable"
    }
    ai_usage {
        uuid user_id PK
        date usage_date PK
        integer used "số lượt trong ngày"
        varchar(20) feature PK
    }
    ai_operations {
        uuid operation_id PK
        uuid user_id
        varchar(20) feature
        date usage_date
        varchar(8) status "HELD | COUNTED | REFUNDED, giữ, dùng hoặc trả lượt"
        text[] steps
        timestamptz held_at
    }
    ai_logs {
        bigint id PK
        uuid user_id
        varchar(20) feature "CHAT | GENERATE | EDIT | REVIEW | REPORT | PRACTICE | EXPLAIN | TEST | SUPPORT_REPLY | SUPPORT_SUMMARY | SUPPORT_TRIAGE | SUPPORT_FAQ"
        varchar(20) provider
        varchar(100) model
        text prompt_masked "đã che thông tin cá nhân"
        text response "nullable"
        integer tokens_in "nullable"
        integer tokens_out "nullable"
        integer latency_ms "nullable"
        varchar(10) status "OK | ERROR | INVALID | BLOCKED"
        varchar(500) error_message "nullable"
        timestamptz created_at
        varchar(20) step "nullable"
        uuid operation_id "nullable"
        varchar(8) account_role "nullable"
        integer tokens_thinking "nullable"
        integer prompt_version "nullable"
        boolean out_of_scope
    }
    chat_turns {
        uuid id PK
        uuid conversation_id
        uuid account_id
        varchar(8) account_role
        text question
        text answer
        boolean helpful "nullable"
        uuid ticket_id "nullable"
        timestamptz created_at
        varchar(12) scope "ANSWERED | NO_DATA | OUT_OF_SCOPE | UNSURE"
        jsonb sources
    }

    tickets {
        uuid id PK
        bigint no UK "hiện là HT-000123"
        uuid author_id
        varchar(8) author_role "LEARNER | TUTOR"
        varchar(120) author_name "nullable"
        varchar(16) category
        varchar(200) subject
        varchar(8) priority "NORMAL | HIGH | URGENT"
        varchar(16) status "NEW | IN_PROGRESS | WAITING_USER | WAITING_ADMIN | RESOLVED | CLOSED"
        varchar(8) source "WEB | CHAT | CHATBOT"
        uuid assignee_id "nullable"
        uuid plan_id "nullable"
        uuid session_id "nullable"
        uuid charge_id "nullable"
        uuid case_id "nullable"
        varchar(16) case_status "nullable"
        varchar(2000) case_draft "nullable"
        timestamptz case_confirming_at "nullable, giờ thật"
        varchar(8) admin_wait "ANSWER | CASE | null"
        uuid previous_id FK "nullable"
        uuid client_id UK "nullable"
        uuid source_ref UK "nullable, lượt hỏi trợ lý AI"
        timestamptz first_due_at "nullable"
        timestamptz reply_due_at "nullable"
        timestamptz waiting_since "nullable"
        timestamptz first_response_at "nullable"
        timestamptz resolved_at "nullable"
        uuid resolved_by "nullable"
        timestamptz closed_at "nullable"
        bigint author_read_id
        bigint staff_read_id
        timestamptz author_seen_at "nullable, giờ thật"
        integer reopen_count
        integer version
        timestamptz created_at
        timestamptz updated_at
    }
    ticket_messages {
        bigint id PK
        uuid ticket_id FK
        uuid author_id "nullable"
        varchar(8) author_role "LEARNER | TUTOR | SUPPORT | SYSTEM | BOT"
        text body
        uuid client_id UK "nullable"
        timestamptz created_at
    }
    ticket_files {
        uuid id PK
        uuid ticket_id FK
        bigint message_id FK
        varchar(200) name
        varchar(32) mime
        integer size
        bytea data "nullable sau khi dọn"
        timestamptz purged_at "nullable"
        timestamptz created_at
    }
    ticket_events {
        bigint id PK
        uuid ticket_id FK
        uuid actor_id "nullable"
        varchar(16) action
        text note "nullable, chỉ nhân viên đọc"
        timestamptz created_at
    }
    ticket_ratings {
        uuid ticket_id PK
        smallint stars
        varchar(1000) comment
        boolean bad_attitude
        boolean unresolved
        timestamptz created_at
        timestamptz updated_at
    }
    support_staff {
        uuid account_id PK
        varchar(254) name
        boolean accepting
        timestamptz last_seen_at "giờ thật"
    }
    support_access_log {
        bigint id PK
        uuid staff_id
        varchar(8) staff_role
        uuid ticket_id FK
        varchar(16) resource
        varchar(100) target "nullable"
        boolean allowed
        timestamptz created_at
    }
    faqs {
        uuid id PK
        varchar(500) question
        text answer
        varchar(300) tags
        varchar(16) category
        varchar(16) status "DRAFT | PUBLISHED | HIDDEN"
        uuid source_ticket_id "nullable"
        uuid replaces_id FK "nullable"
        timestamptz created_at
        timestamptz updated_at
        uuid created_by
        uuid updated_by
    }
    faq_gaps {
        bigint id PK
        text question
        varchar(16) reason "NO_ANSWER | UNHELPFUL"
        uuid account_id "nullable"
        boolean resolved
        timestamptz created_at
    }

    %% Khóa ngoại thật
    tickets ||--o{ ticket_messages : "trao đổi"
    ticket_messages ||--o| ticket_files : "tệp"
    tickets ||--o{ ticket_events : "ghi chú, lịch sử"
    tickets ||--o| ticket_ratings : "đánh giá"
    tickets ||--o{ support_access_log : "lượt tra cứu"
    tickets |o--o{ tickets : "tiếp nối"
    faqs |o--o{ faqs : "thay thế"
    tutor_profiles ||--o{ tutor_subjects : "dạy"
    subjects ||--o{ tutor_subjects : ""
    levels ||--o{ tutor_subjects : ""
    tutor_profiles ||--o{ tutor_areas : "khu vực"
    areas ||--o{ tutor_areas : ""
    tutor_profiles ||--o{ approval_history : "lịch sử duyệt"
    accounts ||--o{ saved_addresses : "địa chỉ học"
    plans ||--o{ study_places : "nơi học"
    plans ||--o{ place_changes : "đổi nơi học"
    place_changes ||--o{ place_change_items : ""
    study_places ||--o{ sessions : ""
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

    topics ||--o{ questions : "chủ đề"
    topics |o--o{ topics : "gộp vào"
    topics |o--o{ draft_questions : ""
    topics |o--o{ exam_questions : ""
    topics ||--o{ practice_questions : ""
    exam_drafts ||--o{ draft_questions : "câu trong đề nháp"
    exam_drafts ||--o{ draft_versions : "phiên bản"
    draft_versions |o--o{ exams : "bản đã giao"
    exams ||--o{ exam_questions : "bản chụp câu hỏi"
    exams ||--o| attempts : "một lượt làm"
    attempts ||--o{ attempt_items : "câu trả lời"
    exam_questions ||--o{ attempt_items : ""
    questions |o--o{ attempt_items : "bài cũ"
    exam_questions ||--o{ answer_explanations : "AI giải thích"
    practice_sessions ||--o{ practice_questions : "câu luyện tập"
    practice_sessions |o--o{ practice_sessions : "làm lại từ"
    exam_drafts |o--o{ ai_tasks : "soạn đề"
    learning_reports |o--o{ ai_tasks : "viết nhận xét"
    practice_sessions |o--o{ ai_tasks : "viết câu luyện"
    ai_tasks ||--o{ ai_proposals : "đề xuất"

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
    plans ||..o{ exams : "plan_id"
    plans |o..o{ exam_drafts : "plan_id"
    plans ||..o{ learning_reports : "plan_id"
    exams ||..o{ learning_reports : "exam_ids"
    draft_questions ||..o{ ai_proposals : "question_id"
    tutor_profiles ||..o{ exam_drafts : "tutor_id"
    accounts ||..o{ practice_sessions : "learner_id"
    accounts ||..o{ ai_usage : "user_id"
    accounts ||..o{ ai_logs : "user_id"
    accounts ||..o{ ai_consents : "account_id"
    accounts ||..o{ chat_turns : "account_id"
    ai_features ||..o{ ai_usage : "feature"
    ai_operations ||..o{ ai_logs : "operation_id"
    ai_prompts ||..o{ ai_logs : "feature, prompt_version"

    %% ===== khóa ngoại khác =====
    library_folders ||--o{ questions : "folder_id"
    attempts ||--o{ exams : "official_attempt_id"
    library_folders ||--o{ exam_drafts : "folder_id"
    mistake_analyses ||--o{ ai_tasks : "analysis_id"
    topics ||--o{ exam_imports : "topic_id"
    exam_drafts ||--o{ exam_imports : "draft_id"
    exam_imports ||--o{ exam_import_reads : "import_id"
    exam_imports ||--o{ import_questions : "import_id"
    questions ||--o{ question_versions : "question_id"
    exams ||--o{ exam_variants : "exam_id"
    attempts ||--o{ score_reviews : "attempt_id"
    attempts ||--o{ score_changes : "attempt_id"
    score_reviews ||--o{ score_changes : "review_id"
    attempts ||--o{ attempt_events : "attempt_id"
    attempts ||--o{ attempt_times : "attempt_id"
    files ||--o{ file_uses : ""
    class_plans ||--o{ class_sessions : ""
    library_folders ||--o{ library_folders : "parent_id"
    library_folders ||--o{ library_items : ""
    topics ||--o{ library_items : ""
    library_items ||--o{ item_versions : ""
    library_items ||--o{ material_shares : ""
    item_versions ||--o{ material_shares : ""
    class_plans ||--o{ material_shares : ""
    class_sessions ||--o{ material_shares : ""
    material_shares ||--o{ material_views : ""
    class_sessions ||--o{ session_lessons : ""
    class_plans ||--o{ session_lessons : ""
    library_items ||--o{ session_lessons : ""
    class_plans ||--o{ homework : ""
    class_sessions ||--o{ homework : "session_id"
    library_items ||--o{ homework : ""
    class_sessions ||--o{ homework : "due_session_id"
    homework ||--o{ homework : "replaces_id"
    homework ||--o{ homework_versions : ""
    homework ||--o{ homework_events : ""
    homework ||--o{ homework_reminders : ""
    homework ||--o{ homework_drafts : ""
    homework ||--o{ submissions : ""
    redo_requests ||--o{ submissions : ""
    submissions ||--o{ grade_drafts : ""
    submissions ||--o{ grade_versions : ""
    homework ||--o{ redo_requests : ""
    submissions ||--o{ redo_requests : ""
    homework ||--o{ homework_comments : ""
    homework ||--o{ homework_comment_reads : ""
    library_items ||--o{ ai_tasks : ""
    accounts ||--o{ account_photos : ""
    accounts ||--o{ email_codes : ""
    accounts ||--o{ learner_profiles : ""
    subjects ||--o{ evidence_subjects : ""
    tutor_evidence ||--o{ evidence_subjects : ""
    tutor_profiles ||--o{ exp_ledger : ""
    fraud_flags ||--o{ fraud_decisions : ""
    fraud_flags ||--o{ fraud_flag_plans : ""
    tutor_profiles ||--o{ fraud_flags : ""
    tutor_profiles ||--o{ item_decisions : ""
    tutor_photos ||--o{ profile_revisions : ""
    tutor_profiles ||--o{ profile_revisions : ""
    tutor_profiles ||--o{ rank_decisions : ""
    reviews ||--o{ review_moderation : ""
    tutor_profiles ||--o{ tutor_evidence : ""
    tutor_photos ||--o{ tutor_profiles : ""
    tutor_profiles ||--o{ tutor_stats : ""
    levels ||--o{ tutor_videos : ""
    subjects ||--o{ tutor_videos : ""
    tutor_profiles ||--o{ tutor_videos : ""
    plans ||--o{ plan_test_marks : ""
    sessions ||--o{ session_checks : ""
    study_places ||--o{ place_changes : ""
    plans ||--o{ session_incidents : ""
    sessions ||--o{ session_reports : ""
    cases ||--o{ case_evidence : ""
    sessions ||--o{ sessions : ""
    cases ||--o{ case_tickets : ""
    plans ||--o{ slot_changes : ""
    cases ||--o{ case_files : ""
    cases ||--o{ contact_views : ""
    sessions ||--o{ minute_promises : ""
    plans ||--o{ cases : ""
    session_incidents ||--o{ strike_proposals : ""
    study_places ||--o{ place_change_items : ""
    sessions ||--o{ learner_strikes : ""
    sessions ||--o{ slot_change_items : ""
    cases ||--o{ case_contacts : ""
    case_evidence ||--o{ case_files : ""
    cases ||--o{ case_events : ""
    cases ||--o{ learner_strikes : ""
    study_places ||--o{ slot_changes : ""
    plans ||--o{ plans : ""
    sessions ||--o{ place_change_items : ""
    session_incidents ||--o{ learner_strikes : ""
    session_incidents ||--o{ cases : ""
    sessions ||--o{ strike_proposals : ""
    sessions ||--o{ deadline_notices : ""
    case_files ||--o{ case_file_reads : ""
    slot_changes ||--o{ slot_change_items : ""
    sessions ||--o{ cases : ""
    notifications ||--o{ deliveries : ""
    refunds ||--o{ refunds : ""
    payouts ||--o{ session_funds : ""
    tickets ||--o{ faqs : ""
    tickets ||--o{ ticket_files : ""
```
