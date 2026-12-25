-- FAQ get a category, a draft state and a reviewer, because /help shows them to everybody (P18).
ALTER TABLE faqs
    ADD COLUMN category    varchar(16) NOT NULL DEFAULT 'OTHER' CHECK (category IN ('ACCOUNT', 'PROFILE', 'TUTOR_APPROVAL', 'TUTOR_BOOKING',
        'STUDY_PLAN', 'SCHEDULE', 'CANCEL', 'ABSENCE', 'EXAM', 'PAYMENT', 'REFUND', 'PAYOUT', 'PLATFORM_FEE', 'RANK_EXP', 'DISPUTE', 'VIOLATION',
        'AI', 'TECHNICAL', 'OTHER')),
    ADD COLUMN replaces_id uuid REFERENCES faqs (id) ON DELETE SET NULL,
    ADD COLUMN updated_by  uuid;
ALTER TABLE faqs DROP CONSTRAINT faqs_status_check;
ALTER TABLE faqs ADD CONSTRAINT faqs_status_check CHECK (status IN ('DRAFT', 'PUBLISHED', 'HIDDEN'));
ALTER TABLE faqs ALTER COLUMN status SET DEFAULT 'DRAFT';

UPDATE faqs SET category = 'SCHEDULE' WHERE id = '10000000-0000-0000-0000-000000000003';
UPDATE faqs SET category = 'EXAM' WHERE id = '10000000-0000-0000-0000-000000000004';
UPDATE faqs SET category = 'PROFILE' WHERE id = '10000000-0000-0000-0000-000000000005';
UPDATE faqs SET answer = 'Vào mục Hỗ trợ rồi bấm Nhắn nhân viên, hoặc Gửi yêu cầu nếu muốn chọn nhóm vấn đề và gắn kỳ, buổi học. Nhân viên trả lời ngay trong yêu cầu đó; bạn có thể rời trang và quay lại sau.',
    updated_at = app_now()
WHERE id = '10000000-0000-0000-0000-000000000001' AND answer LIKE 'Vào mục Hỗ trợ, chọn nhóm vấn đề%';

-- Entries written by staff may hold details of one person or rules on money, and were never reviewed for the public: back to draft.
UPDATE faqs SET status = 'DRAFT' WHERE status = 'PUBLISHED' AND id::text NOT LIKE '10000000-0000-0000-0000-%';
