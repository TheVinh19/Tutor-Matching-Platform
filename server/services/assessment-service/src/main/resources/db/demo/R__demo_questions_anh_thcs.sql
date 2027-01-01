-- 60 self-written questions, ANH THCS. Written with AI and not reviewed by a person yet, so they wait as PENDING: only an admin's
-- approval lets an exam use them (P16, P17). Fixed ids, kept by demo/reset.sql. Safe to run again; rows edited in the app stay.
DROP TABLE IF EXISTS demo_questions;
CREATE TEMP TABLE demo_questions (n int, topic text, difficulty int, content text, ok text, w1 text, w2 text, w3 text, explanation text);
INSERT INTO demo_questions VALUES
 (1, 'Từ vựng', 1, 'We should ... water by turning off the tap while brushing our teeth.', 'save', 'waste', 'spend', 'pollute', 'Save water là tiết kiệm nước. Waste water là lãng phí nước.'),
 (2, 'Từ vựng', 1, 'A place where you can see old and valuable things is a', 'museum', 'stadium', 'supermarket', 'pharmacy', 'Museum là bảo tàng, nơi trưng bày hiện vật.'),
 (3, 'Từ vựng', 1, 'My father is very ... He always makes people laugh.', 'funny', 'shy', 'serious', 'lazy', 'Người hay làm người khác cười là người hài hước, funny.'),
 (4, 'Từ vựng', 2, 'Plastic bags are harmful ... the environment.', 'to', 'with', 'of', 'at', 'Cấu trúc be harmful to something nghĩa là có hại cho cái gì.'),
 (5, 'Từ vựng', 2, 'The word CLOSEST in meaning to "famous" is', 'well-known', 'unknown', 'ordinary', 'expensive', 'Famous và well-known đều nghĩa là nổi tiếng.'),
 (6, 'Từ vựng', 2, 'He is interested in ... stamps from different countries.', 'collecting', 'collect', 'collection', 'collected', 'Sau giới từ in dùng danh động từ collecting.'),
 (7, 'Từ vựng', 2, 'The word OPPOSITE in meaning to "ancient" is', 'modern', 'old', 'historic', 'large', 'Ancient là cổ xưa, trái nghĩa là modern (hiện đại).'),
 (8, 'Từ vựng', 2, 'The ... of the city has increased quickly because many people move there.', 'population', 'pollution', 'position', 'tradition', 'Population là dân số, tăng lên khi nhiều người chuyển đến.'),
 (9, 'Từ vựng', 3, 'She was ... because she had worked for ten hours without a break.', 'exhausted', 'exhausting', 'exhaust', 'exhaustion', 'Tính từ đuôi -ed tả cảm giác của người: exhausted là kiệt sức.'),
 (10, 'Từ vựng', 3, 'Please ... the form with your name and address.', 'fill in', 'look after', 'give up', 'turn down', 'Fill in a form là điền vào mẫu đơn. Look after là chăm sóc, give up là từ bỏ, turn down là từ chối hoặc vặn nhỏ.'),
 (11, 'Từ vựng', 3, 'Scientists are looking for new ... of energy such as wind and sunlight.', 'sources', 'resorts', 'roots', 'starts', 'Sources of energy là cụm từ cố định nghĩa là các nguồn năng lượng.'),
 (12, 'Từ vựng', 3, 'The heavy rain ... the football match, so we stayed at home.', 'put an end to', 'took part in', 'got on with', 'looked forward to', 'Put an end to là làm chấm dứt. Take part in là tham gia, look forward to là mong đợi.'),
 (13, 'Ngữ pháp', 1, 'She ... in this school since 2020.', 'has studied', 'studies', 'studied', 'is studying', 'Since 2020 là dấu hiệu của thì hiện tại hoàn thành.'),
 (14, 'Ngữ pháp', 1, 'This film is ... than the one we saw last week.', 'more interesting', 'most interesting', 'interesting', 'interestinger', 'So sánh hơn của tính từ dài dùng more và than.'),
 (15, 'Ngữ pháp', 1, 'If it rains tomorrow, we ... at home.', 'will stay', 'staying', 'would stay', 'stayed', 'Câu điều kiện loại 1: If + hiện tại đơn, mệnh đề chính dùng will.'),
 (16, 'Ngữ pháp', 1, 'I enjoy ... to music in my free time.', 'listening', 'listen', 'to listen', 'listened', 'Sau enjoy dùng động từ dạng V-ing.'),
 (17, 'Ngữ pháp', 2, 'The letter ... by my grandfather in 1990.', 'was written', 'wrote', 'is written', 'has written', 'Bị động ở quá khứ đơn: was/were + phân từ hai.'),
 (18, 'Ngữ pháp', 2, 'I wish I ... a car now.', 'had', 'have', 'will have', 'has', 'Điều ước trái với hiện tại dùng động từ ở quá khứ đơn.'),
 (19, 'Ngữ pháp', 2, 'The girl ... is talking to the teacher is my cousin.', 'who', 'which', 'whose', 'whom', 'Đại từ quan hệ who thay cho người và làm chủ ngữ.'),
 (20, 'Ngữ pháp', 2, 'He asked me where I ...', 'lived', 'live', 'do live', 'did live', 'Câu tường thuật lùi thì và không đảo trợ động từ.'),
 (21, 'Ngữ pháp', 2, 'While my mother ... dinner, the phone rang.', 'was cooking', 'cooked', 'is cooking', 'cooks', 'Hành động đang diễn ra trong quá khứ thì có hành động khác xen vào: dùng quá khứ tiếp diễn.'),
 (22, 'Ngữ pháp', 3, 'You have finished your homework, ...?', 'haven''t you', 'have you', 'don''t you', 'didn''t you', 'Câu chính khẳng định với have nên câu hỏi đuôi là haven''t you.'),
 (23, 'Ngữ pháp', 3, 'It is the first time I ... such a beautiful place.', 'have visited', 'visit', 'visited', 'am visiting', 'It is the first time đi với thì hiện tại hoàn thành.'),
 (24, 'Ngữ pháp', 3, '... the bad weather, they went camping.', 'Despite', 'Although', 'Because of', 'Because', 'Sau Despite là cụm danh từ, nghĩa là mặc dù. Although đi với mệnh đề.'),
 (25, 'Đọc hiểu', 1, 'Read: "Recycling means using old things again. Paper, glass and cans can all be recycled." What does recycling mean?', 'Using old things again', 'Buying new things', 'Burning old things', 'Throwing things away', 'Câu đầu nêu định nghĩa: using old things again.'),
 (26, 'Đọc hiểu', 1, 'Read: "The bus leaves at 7:15 and the trip takes 40 minutes." When does the bus arrive?', 'At 7:55', 'At 7:40', 'At 8:15', 'At 7:45', '7:15 cộng 40 phút là 7:55.'),
 (27, 'Đọc hiểu', 1, 'Read: "Mai joined the art club because she loves painting." Why did Mai join the club?', 'Because she loves painting', 'Because her friends did', 'Because it is free', 'Because she likes music', 'Lí do nằm ở mệnh đề sau because.'),
 (28, 'Đọc hiểu', 2, 'Read: "Many teenagers use smartphones for more than three hours a day. Doctors say this can hurt their eyes and sleep." What is the passage mainly about?', 'The effects of using smartphones too much', 'How to buy a smartphone', 'The history of smartphones', 'Jobs for doctors', 'Bài nói việc dùng điện thoại nhiều giờ và tác hại tới mắt, giấc ngủ.'),
 (29, 'Đọc hiểu', 2, 'Read: "The village used to be quiet. Since the new road opened, hundreds of tourists have come every week." How has the village changed?', 'It is busier now.', 'It is quieter now.', 'It has lost its road.', 'Nobody visits it.', 'Used to be quiet là trước đây yên tĩnh, còn nay có hàng trăm khách mỗi tuần.'),
 (30, 'Đọc hiểu', 2, 'Read: "Sea turtles often eat plastic bags because they look like jellyfish." The word "they" refers to', 'plastic bags', 'sea turtles', 'jellyfish', 'people', 'Túi ni lông trông giống con sứa nên rùa ăn nhầm. They thay cho plastic bags.'),
 (31, 'Đọc hiểu', 2, 'Read: "Tickets cost 50,000 VND for adults and half price for children under 12." How much do two adults and one child of 10 pay?', '125,000 VND', '150,000 VND', '100,000 VND', '75,000 VND', 'Hai người lớn trả 100.000 đồng, trẻ em trả 25.000 đồng.'),
 (32, 'Đọc hiểu', 2, 'Read: "Ann wanted to give up learning the piano, but her teacher encouraged her to continue. Last month she won a prize." What can we infer?', 'Ann continued to learn the piano.', 'Ann stopped learning the piano.', 'Ann''s teacher won a prize.', 'Ann never liked music.', 'Ann được cô giáo động viên và sau đó đoạt giải, nên đã học tiếp.'),
 (33, 'Đọc hiểu', 2, 'Read: "The museum is open daily except Mondays." On which day is it closed?', 'Monday', 'Sunday', 'Saturday', 'Tuesday', 'Except Mondays nghĩa là trừ các ngày thứ Hai.'),
 (34, 'Đọc hiểu', 3, 'Read: "Although the experiment failed, the team was not discouraged. They learned what did not work and tried again." The word "discouraged" is closest in meaning to', 'disappointed and less confident', 'excited', 'surprised', 'satisfied', 'Not discouraged nghĩa là không nản lòng, vì họ đã thử lại.'),
 (35, 'Đọc hiểu', 3, 'Read: "Some people think zoos protect rare animals. Others argue that animals should live in the wild." What is the writer doing?', 'Giving two different opinions', 'Asking people to close zoos', 'Describing one rare animal', 'Telling a personal story', 'Bài nêu ý kiến của Some people và Others, không nghiêng về bên nào.'),
 (36, 'Đọc hiểu', 3, 'Read: "In 2010 the school had 400 students. By 2020 the number had doubled." How many students were there in 2020?', '800', '400', '600', '1,000', 'Double là tăng gấp đôi: 400 × 2 = 800.'),
 (37, 'Phát âm và trọng âm', 1, 'Choose the word whose "ed" is pronounced /t/.', 'watched', 'played', 'needed', 'cleaned', 'Sau âm vô thanh /tʃ/, đuôi -ed đọc là /t/.'),
 (38, 'Phát âm và trọng âm', 1, 'Choose the word whose "-s" is pronounced /s/.', 'books', 'pens', 'dogs', 'boys', 'Sau âm vô thanh /k/, -s đọc là /s/.'),
 (39, 'Phát âm và trọng âm', 1, 'Choose the word that has the stress on the first syllable.', 'happy', 'begin', 'arrive', 'believe', 'Happy /ˈhæpi/ nhấn âm đầu. Ba động từ còn lại nhấn âm thứ hai.'),
 (40, 'Phát âm và trọng âm', 1, 'Choose the word whose "ed" is pronounced /ɪd/.', 'wanted', 'helped', 'opened', 'laughed', 'Sau âm /t/ hoặc /d/, đuôi -ed đọc là /ɪd/.'),
 (41, 'Phát âm và trọng âm', 2, 'Choose the word whose "ch" is pronounced differently: "chemistry, church, chair, cheap".', 'chemistry', 'church', 'chair', 'cheap', 'Trong chemistry, ch đọc là /k/, ba từ còn lại đọc là /tʃ/.'),
 (42, 'Phát âm và trọng âm', 2, 'Choose the word that has a different stress pattern: "computer, tomorrow, important, hospital".', 'hospital', 'computer', 'tomorrow', 'important', 'Hospital nhấn âm thứ nhất, ba từ còn lại nhấn âm thứ hai.'),
 (43, 'Phát âm và trọng âm', 2, 'Choose the word whose "a" is pronounced differently: "cake, name, date, map".', 'map', 'cake', 'name', 'date', 'Map có âm /æ/, ba từ còn lại có âm /eɪ/.'),
 (44, 'Phát âm và trọng âm', 2, 'Choose the word with the stress on the third syllable.', 'engineer', 'beautiful', 'computer', 'family', 'Từ có đuôi -eer thường nhấn vào chính đuôi đó: engineer /ˌendʒɪˈnɪə/.'),
 (45, 'Phát âm và trọng âm', 2, 'Choose the word whose "th" is pronounced /ð/.', 'weather', 'thirsty', 'health', 'month', 'Weather có âm /ð/, ba từ còn lại có âm /θ/.'),
 (46, 'Phát âm và trọng âm', 2, 'Choose the word whose "ou" is pronounced differently: "house, about, cloud, young".', 'young', 'house', 'about', 'cloud', 'Young có âm /ʌ/, ba từ còn lại có âm /aʊ/.'),
 (47, 'Phát âm và trọng âm', 3, 'Choose the word that has the stress on the second syllable.', 'environment', 'necessary', 'interesting', 'vegetable', 'Environment /ɪnˈvaɪrənmənt/ nhấn âm thứ hai, ba từ còn lại nhấn âm đầu.'),
 (48, 'Phát âm và trọng âm', 3, 'Choose the word whose "ea" is pronounced differently: "bread, head, heavy, clean".', 'clean', 'bread', 'head', 'heavy', 'Clean có âm /iː/, ba từ còn lại có âm /e/.'),
 (49, 'Viết lại câu', 1, '"My house is bigger than Lan''s house." This means:', 'Lan''s house is smaller than my house.', 'Lan''s house is bigger than my house.', 'My house is as big as Lan''s house.', 'My house is smaller than Lan''s house.', 'Đổi chủ ngữ và dùng tính từ trái nghĩa big – small.'),
 (50, 'Viết lại câu', 1, '"Let''s go to the cinema." This means:', 'Shall we go to the cinema?', 'We went to the cinema.', 'We don''t like the cinema.', 'Do we go to the cinema?', 'Let''s và Shall we đều dùng để rủ, đề nghị.'),
 (51, 'Viết lại câu', 2, '"She started learning English five years ago." This means:', 'She has learnt English for five years.', 'She learnt English for five years.', 'She has learnt English since five years.', 'She will learn English for five years.', 'Việc bắt đầu trong quá khứ và còn tiếp tục dùng hiện tại hoàn thành với for + khoảng thời gian.'),
 (52, 'Viết lại câu', 2, '"They built this bridge in 2015." This means:', 'This bridge was built in 2015.', 'This bridge built in 2015.', 'This bridge is built in 2015.', 'This bridge has built in 2015.', 'Chuyển sang bị động ở quá khứ đơn: was built.'),
 (53, 'Viết lại câu', 2, '"I am too short to reach the shelf." This means:', 'I am not tall enough to reach the shelf.', 'I am tall enough to reach the shelf.', 'I am so short to reach the shelf.', 'I am short enough to reach the shelf.', 'Too short to = not tall enough to: không đủ cao để làm gì.'),
 (54, 'Viết lại câu', 2, '"Study hard or you will fail the exam." This means:', 'If you don''t study hard, you will fail the exam.', 'If you study hard, you will fail the exam.', 'If you didn''t study hard, you will fail the exam.', 'Unless you fail the exam, you will study hard.', 'Câu mệnh lệnh + or được viết lại bằng câu điều kiện phủ định loại 1.'),
 (55, 'Viết lại câu', 2, '"I last saw him in June." This means:', 'I haven''t seen him since June.', 'I have seen him since June.', 'I didn''t see him in June.', 'I haven''t seen him for June.', 'Lần cuối gặp là tháng Sáu, tức là từ đó đến nay chưa gặp: since + mốc thời gian.'),
 (56, 'Viết lại câu', 2, '"''I am busy,'' said Tom." This means:', 'Tom said that he was busy.', 'Tom said that he is busy now.', 'Tom said that I was busy.', 'Tom told that he was busy.', 'Câu gián tiếp đổi I thành he và lùi thì am thành was. Told cần có tân ngữ.'),
 (57, 'Viết lại câu', 2, '"It is a pity that I can''t speak French." This means:', 'I wish I could speak French.', 'I wish I can speak French.', 'I wish I spoke not French.', 'I hope I couldn''t speak French.', 'Ước điều trái với hiện tại: wish + could.'),
 (58, 'Viết lại câu', 3, '"The coffee was so hot that I couldn''t drink it." This means:', 'It was such hot coffee that I couldn''t drink it.', 'It was such a hot coffee that I could drink it.', 'The coffee was hot enough for me to drink.', 'The coffee was too hot that I couldn''t drink it.', 'So + tính từ + that đổi thành such + (tính từ) danh từ + that. Coffee không đếm được nên không có a.'),
 (59, 'Viết lại câu', 3, '"Although he was tired, he finished the work." This means:', 'In spite of being tired, he finished the work.', 'In spite of he was tired, he finished the work.', 'Because he was tired, he finished the work.', 'Despite he being tired, he didn''t finish the work.', 'In spite of đi với danh từ hoặc V-ing.'),
 (60, 'Viết lại câu', 3, '"Nobody in the class is more intelligent than Mai." This means:', 'Mai is the most intelligent in the class.', 'Mai is less intelligent than the class.', 'Mai is as intelligent as everybody in the class.', 'Somebody in the class is more intelligent than Mai.', 'Không ai thông minh hơn Mai nghĩa là Mai thông minh nhất lớp.');

INSERT INTO questions (id, subject_code, level_code, grade, topic_id, topic, difficulty, content, option_a, option_b, option_c, option_d, correct,
                       explanation, source, origin, status, created_by)
SELECT ('20000000-0000-0000-0000-' || lpad((32000 + q.n)::text, 12, '0'))::uuid, 'ANH', 'THCS', t.grade, t.id, t.name, q.difficulty, q.content,
       o.a[1], o.a[2], o.a[3], o.a[4], substr('ABCD', q.n % 4 + 1, 1), q.explanation, 'Câu mẫu do AI soạn, chờ duyệt', 'AI', 'PENDING',
       '00000000-0000-0000-0000-000000000001'
FROM demo_questions q
CROSS JOIN LATERAL (SELECT CASE q.n % 4 WHEN 0 THEN ARRAY[ok, w1, w2, w3] WHEN 1 THEN ARRAY[w1, ok, w2, w3]
                                        WHEN 2 THEN ARRAY[w1, w2, ok, w3] ELSE ARRAY[w1, w2, w3, ok] END AS a) o
JOIN LATERAL (SELECT coalesce(m.id, x.id) AS id, coalesce(m.name, x.name) AS name, coalesce(m.grade, x.grade) AS grade
              FROM topics x LEFT JOIN topics m ON m.id = x.merged_into
              WHERE x.subject_code = 'ANH' AND x.level_code = 'THCS' AND topic_key(x.name) = topic_key(q.topic) LIMIT 1) t ON true
ON CONFLICT (id) DO NOTHING;

DROP TABLE demo_questions;
