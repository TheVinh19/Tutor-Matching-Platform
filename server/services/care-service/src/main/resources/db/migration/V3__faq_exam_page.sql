-- Exams moved to their own page (menu "Bài kiểm tra"); keep the seeded answer the assistant quotes in line with the web.
UPDATE faqs SET answer = 'Vào mục Bài kiểm tra trên thanh menu: bài đầu kỳ, định kỳ và cuối kỳ của mọi kỳ học nằm ở đó, kèm bảng điểm từng kỳ. Bấm Bắt đầu để làm; mỗi bài làm một lần, có giới hạn thời gian, hết giờ bài tự nộp. Nộp xong xem được điểm theo chủ đề và lời giải thích.',
    updated_at = now()
WHERE id = '10000000-0000-0000-0000-000000000004'
  AND answer = 'Bài kiểm tra đầu kỳ, định kỳ và cuối kỳ hiện trong trang kỳ học. Bấm Bắt đầu để làm; mỗi bài làm một lần, có giới hạn thời gian. Nộp xong xem được điểm theo chủ đề và lời giải thích.';
