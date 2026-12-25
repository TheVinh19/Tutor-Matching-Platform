-- Demo requests (profile demo), one in every state: learner1 (…0004), learner2 (…0005), tutor1 (…0002), staff support (…0006), admin (…0001).
-- A function, because demo/reset.sql has to write the same rows again and Flyway does not run an unchanged R__ file twice.
CREATE OR REPLACE FUNCTION demo_support_seed(at timestamptz) RETURNS void LANGUAGE plpgsql AS $$
DECLARE
    staff    constant uuid := '00000000-0000-0000-0000-000000000006';
    learner1 constant uuid := '00000000-0000-0000-0000-000000000004';
    learner2 constant uuid := '00000000-0000-0000-0000-000000000005';
    tutor1   constant uuid := '00000000-0000-0000-0000-000000000002';
    prefix   constant text := '10000000-0000-0000-0000-0000000001';
    seeds    constant uuid[] := ARRAY(SELECT (prefix || lpad(i::text, 2, '0'))::uuid FROM generate_series(1, 7) i);
BEGIN
    DELETE FROM ticket_ratings WHERE ticket_id = ANY (seeds);
    DELETE FROM ticket_files WHERE ticket_id = ANY (seeds);
    DELETE FROM support_access_log WHERE ticket_id = ANY (seeds);
    DELETE FROM ticket_events WHERE ticket_id = ANY (seeds);
    DELETE FROM ticket_messages WHERE ticket_id = ANY (seeds);
    UPDATE faqs SET source_ticket_id = NULL WHERE source_ticket_id = ANY (seeds);
    UPDATE tickets SET previous_id = NULL WHERE previous_id = ANY (seeds);
    DELETE FROM tickets WHERE id = ANY (seeds);

    INSERT INTO support_staff (account_id, name, accepting, last_seen_at) VALUES (staff, 'support@demo.giasu.vn', false, real_now() - interval '1 day') ON CONFLICT DO NOTHING;

    INSERT INTO tickets (id, author_id, author_role, author_name, category, priority, subject, status, source, plan_id, assignee_id, admin_wait, created_at, updated_at,
                         first_due_at, reply_due_at, first_response_at, waiting_since, resolved_at, resolved_by, closed_at)
    VALUES
    (seeds[1], learner1, 'LEARNER', NULL, 'PAYMENT', 'HIGH', 'Đã chuyển khoản nhưng kỳ học chưa xác nhận', 'NEW', 'WEB', NULL, NULL, NULL,
        at - interval '2 hours', at - interval '2 hours', at + interval '7 hours', at + interval '7 hours', NULL, NULL, NULL, NULL, NULL),
    (seeds[2], tutor1, 'TUTOR', NULL, 'PAYOUT', 'NORMAL', 'Khi nào nhận thu nhập tháng này?', 'NEW', 'CHAT', NULL, NULL, NULL,
        at - interval '1 hour', at - interval '1 hour', at + interval '8 hours', at + interval '8 hours', NULL, NULL, NULL, NULL, NULL),
    (seeds[3], learner1, 'LEARNER', NULL, 'SCHEDULE', 'NORMAL', 'Muốn đổi buổi thứ Năm sang cuối tuần', 'IN_PROGRESS', 'WEB', '10000000-0000-0000-0000-000000000001', staff, NULL,
        at - interval '1 day', at - interval '3 hours', at, at + interval '6 hours', at - interval '20 hours', NULL, NULL, NULL, NULL),
    (seeds[4], learner2, 'LEARNER', NULL, 'TECHNICAL', 'NORMAL', 'Không vào được lớp học online', 'WAITING_USER', 'CHAT', NULL, staff, NULL,
        at - interval '2 days', at - interval '1 day', at - interval '1 day', NULL, at - interval '1 day', at - interval '1 day', NULL, NULL, NULL),
    (seeds[5], tutor1, 'TUTOR', NULL, 'PLATFORM_FEE', 'NORMAL', 'Phí nền tảng tháng trước cao hơn dự tính', 'WAITING_ADMIN', 'WEB', NULL, staff, 'ANSWER',
        at - interval '3 days', at - interval '2 days', at - interval '2 days', NULL, at - interval '2 days', NULL, NULL, NULL, NULL),
    (seeds[6], learner1, 'LEARNER', NULL, 'EXAM', 'NORMAL', 'Không thấy bài kiểm tra định kỳ', 'RESOLVED', 'WEB', NULL, staff, NULL,
        at - interval '4 days', at - interval '1 day', at - interval '3 days', NULL, at - interval '3 days', NULL, at - interval '1 day', staff, NULL),
    (seeds[7], learner2, 'LEARNER', NULL, 'PROFILE', 'NORMAL', 'Đổi số điện thoại liên hệ', 'CLOSED', 'CHAT', NULL, staff, NULL,
        at - interval '20 days', at - interval '10 days', at - interval '19 days', NULL, at - interval '19 days', NULL, at - interval '18 days', staff, at - interval '11 days');

    INSERT INTO ticket_messages (ticket_id, author_id, author_role, body, created_at) VALUES
    (seeds[1], learner1, 'LEARNER', 'Tôi đã chuyển khoản sáng nay nhưng kỳ học vẫn báo chờ thanh toán. Nhờ kiểm tra giúp.', at - interval '2 hours'),
    (seeds[2], tutor1, 'TUTOR', 'Cho tôi hỏi khi nào hệ thống chi trả thu nhập tháng này?', at - interval '1 hour'),
    (seeds[3], learner1, 'LEARNER', 'Con tôi bận học thêm thứ Năm, muốn chuyển buổi đó sang cuối tuần.', at - interval '1 day'),
    (seeds[3], NULL, 'SYSTEM', 'Nhân viên đã tiếp nhận', at - interval '21 hours'),
    (seeds[3], staff, 'SUPPORT', 'Bạn mở Lịch học, chọn buổi thứ Năm và bấm Đổi lịch. Gia sư xác nhận là xong.', at - interval '20 hours'),
    (seeds[3], learner1, 'LEARNER', 'Tôi bấm rồi nhưng không thấy giờ cuối tuần nào để chọn.', at - interval '3 hours'),
    (seeds[4], learner2, 'LEARNER', 'Bấm Vào lớp học thì báo không có quyền tham gia.', at - interval '2 days'),
    (seeds[4], NULL, 'SYSTEM', 'Nhân viên đã tiếp nhận', at - interval '26 hours'),
    (seeds[4], staff, 'SUPPORT', 'Bạn đang dùng điện thoại hay máy tính? Gửi giúp mình ảnh màn hình báo lỗi nhé.', at - interval '1 day'),
    (seeds[5], tutor1, 'TUTOR', 'Phí nền tảng tháng trước cao hơn tôi tính, nhờ kiểm tra lại.', at - interval '3 days'),
    (seeds[5], NULL, 'SYSTEM', 'Nhân viên đã tiếp nhận', at - interval '50 hours'),
    (seeds[5], staff, 'SUPPORT', 'Mình đã nhận thông tin và đang nhờ bộ phận đối soát kiểm tra.', at - interval '2 days'),
    (seeds[5], NULL, 'SYSTEM', 'Yêu cầu cần Admin xử lý. Nhân viên sẽ báo lại bạn tại đây.', at - interval '2 days'),
    (seeds[6], learner1, 'LEARNER', 'Gia sư nói đã giao bài định kỳ nhưng tôi không thấy.', at - interval '4 days'),
    (seeds[6], NULL, 'SYSTEM', 'Nhân viên đã tiếp nhận', at - interval '73 hours'),
    (seeds[6], staff, 'SUPPORT', 'Bài nằm trong mục Bài kiểm tra trên thanh menu, bạn xem lại giúp mình nhé.', at - interval '3 days'),
    (seeds[6], NULL, 'SYSTEM', 'Nhân viên đánh dấu đã giải quyết', at - interval '1 day'),
    (seeds[7], learner2, 'LEARNER', 'Tôi muốn đổi số điện thoại liên hệ thì vào đâu?', at - interval '20 days'),
    (seeds[7], NULL, 'SYSTEM', 'Nhân viên đã tiếp nhận', at - interval '460 hours'),
    (seeds[7], staff, 'SUPPORT', 'Bạn vào trang kỳ học đã chốt, ô Liên hệ có mục sửa số điện thoại.', at - interval '19 days'),
    (seeds[7], NULL, 'SYSTEM', 'Nhân viên đánh dấu đã giải quyết', at - interval '18 days');

    INSERT INTO ticket_events (ticket_id, actor_id, action, note, created_at)
    SELECT id, staff, 'CLAIMED', NULL, first_response_at - interval '1 hour' FROM tickets WHERE id = ANY (seeds) AND assignee_id IS NOT NULL ORDER BY created_at;
    INSERT INTO ticket_events (ticket_id, actor_id, action, note, created_at) VALUES
    (seeds[3], staff, 'NOTE', 'Lịch rảnh cuối tuần của gia sư đang trống, cần nhắc gia sư cập nhật.', at - interval '19 hours'),
    (seeds[5], staff, 'ESCALATED', 'Gia sư thấy phí tháng trước cao hơn dự tính. Nhờ kiểm tra bậc phí theo Hạng ở thời điểm đặt.', at - interval '2 days'),
    (seeds[6], staff, 'RESOLVED', NULL, at - interval '1 day'),
    (seeds[7], staff, 'RESOLVED', NULL, at - interval '18 days'),
    (seeds[7], NULL, 'CLOSED', 'Quá 7 ngày sau khi giải quyết', at - interval '11 days');
    INSERT INTO ticket_ratings (ticket_id, stars, comment, created_at, updated_at) VALUES (seeds[7], 5, 'Trả lời nhanh, dễ hiểu', at - interval '17 days', at - interval '17 days');

    UPDATE tickets t SET staff_read_id = coalesce((SELECT max(m.id) FROM ticket_messages m WHERE m.ticket_id = t.id AND m.author_role = 'SUPPORT'), 0),
        author_read_id = coalesce((SELECT max(m.id) FROM ticket_messages m WHERE m.ticket_id = t.id AND m.author_role IN ('LEARNER', 'TUTOR')), 0)
    WHERE t.id = ANY (seeds);
END $$;

-- The starter FAQ with their text after V12. Only demo/reset.sql calls it: a restart must not undo what staff edited.
CREATE OR REPLACE FUNCTION demo_faq_seed() RETURNS void LANGUAGE sql AS $$
    INSERT INTO faqs (id, question, answer, tags, category, status, created_by) VALUES
    ('10000000-0000-0000-0000-000000000001', 'Làm sao gửi yêu cầu hỗ trợ?',
     'Vào mục Hỗ trợ rồi bấm Nhắn nhân viên, hoặc Gửi yêu cầu nếu muốn chọn nhóm vấn đề và gắn kỳ, buổi học. Nhân viên trả lời ngay trong yêu cầu đó; bạn có thể rời trang và quay lại sau.',
     'hỗ trợ, phiếu, liên hệ, cskh', 'OTHER', 'PUBLISHED', '00000000-0000-0000-0000-000000000000'),
    ('10000000-0000-0000-0000-000000000002', 'Giờ làm việc của bộ phận hỗ trợ?',
     'Từ 08:00 đến 17:00, thứ Hai đến thứ Bảy. Phiếu gửi ngoài giờ vẫn được nhận; phản hồi ban đầu trong 1 ngày làm việc.',
     'giờ làm việc, hỗ trợ, thời gian phản hồi', 'OTHER', 'PUBLISHED', '00000000-0000-0000-0000-000000000000'),
    ('10000000-0000-0000-0000-000000000003', 'Tôi xem link học online ở đâu?',
     'Link Google Meet nằm ở thẻ buổi học trong Lịch học (nút Vào lớp học). Gia sư có thể đổi link từng buổi; bạn sẽ nhận thông báo khi link thay đổi.',
     'meet, link học, online, vào lớp', 'SCHEDULE', 'PUBLISHED', '00000000-0000-0000-0000-000000000000'),
    ('10000000-0000-0000-0000-000000000004', 'Làm bài kiểm tra gia sư giao ở đâu?',
     'Vào mục Bài kiểm tra trên thanh menu: bài đầu kỳ, định kỳ và cuối kỳ của mọi kỳ học nằm ở đó, kèm bảng điểm từng kỳ. Bấm Bắt đầu để làm; mỗi bài làm một lần, có giới hạn thời gian, hết giờ bài tự nộp. Nộp xong xem được điểm theo chủ đề và lời giải thích.',
     'bài kiểm tra, khảo thí, làm bài, điểm', 'EXAM', 'PUBLISHED', '00000000-0000-0000-0000-000000000000'),
    ('10000000-0000-0000-0000-000000000005', 'Làm sao cập nhật số điện thoại?',
     'Vào trang kỳ học đã chốt, ô Liên hệ có mục nhập số điện thoại của bạn (10 chữ số, bắt đầu bằng 0). Số chỉ hiện cho bên kia sau khi kế hoạch được chốt.',
     'số điện thoại, liên hệ, cập nhật', 'PROFILE', 'PUBLISHED', '00000000-0000-0000-0000-000000000000')
    ON CONFLICT (id) DO UPDATE SET question = excluded.question, answer = excluded.answer, tags = excluded.tags, category = excluded.category,
        status = excluded.status, source_ticket_id = NULL, replaces_id = NULL, updated_by = NULL;
$$;

SELECT demo_support_seed(app_now());
