-- 60 self-written questions, ANH TIEU_HOC. Written with AI and not reviewed by a person yet, so they wait as PENDING: only an admin's
-- approval lets an exam use them (P16, P17). Fixed ids, kept by demo/reset.sql. Safe to run again; rows edited in the app stay.
DROP TABLE IF EXISTS demo_questions;
CREATE TEMP TABLE demo_questions (n int, topic text, difficulty int, content text, ok text, w1 text, w2 text, w3 text, explanation text);
INSERT INTO demo_questions VALUES
 (1, 'Từ vựng', 1, 'What colour is a ripe banana?', 'Yellow', 'Blue', 'Purple', 'Black', 'Chuối chín có màu vàng, tiếng Anh là yellow.'),
 (2, 'Từ vựng', 1, '"Con mèo" trong tiếng Anh là', 'cat', 'dog', 'bird', 'fish', 'Cat là con mèo, dog là con chó, bird là con chim, fish là con cá.'),
 (3, 'Từ vựng', 1, 'Which word is a day of the week?', 'Monday', 'March', 'Morning', 'Summer', 'Monday là thứ Hai. March là tháng Ba, morning là buổi sáng, summer là mùa hè.'),
 (4, 'Từ vựng', 1, 'My mother''s mother is my', 'grandmother', 'aunt', 'sister', 'cousin', 'Mẹ của mẹ là bà ngoại, tiếng Anh là grandmother.'),
 (5, 'Từ vựng', 1, 'You write with a', 'pen', 'plate', 'shoe', 'door', 'Em dùng bút (pen) để viết.'),
 (6, 'Từ vựng', 1, 'Which animal can fly?', 'A bird', 'A cow', 'A pig', 'An elephant', 'Chim (bird) biết bay, ba con vật còn lại thì không.'),
 (7, 'Từ vựng', 2, 'Choose the word that does NOT belong: apple, orange, carrot, banana.', 'carrot', 'apple', 'orange', 'banana', 'Carrot (cà rốt) là rau củ, ba từ còn lại chỉ trái cây.'),
 (8, 'Từ vựng', 2, 'A person who teaches at a school is a', 'teacher', 'doctor', 'farmer', 'driver', 'Teach là dạy, thêm đuôi -er thành teacher là giáo viên.'),
 (9, 'Từ vựng', 2, 'It is raining. You need an', 'umbrella', 'ice cream', 'eraser', 'apple', 'Trời mưa thì em cần ô, tiếng Anh là umbrella.'),
 (10, 'Từ vựng', 2, 'The opposite of "big" is', 'small', 'tall', 'long', 'fat', 'Big là to, trái nghĩa là small (nhỏ).'),
 (11, 'Từ vựng', 2, 'Which month comes after April?', 'May', 'March', 'June', 'July', 'Thứ tự các tháng là March, April, May, June.'),
 (12, 'Từ vựng', 2, 'We borrow books from the', 'library', 'bakery', 'hospital', 'zoo', 'Library là thư viện, nơi cho mượn sách. Bakery là tiệm bánh.'),
 (13, 'Từ vựng', 2, 'In which room do people usually cook?', 'The kitchen', 'The bedroom', 'The bathroom', 'The garden', 'Kitchen là nhà bếp, nơi nấu ăn.'),
 (14, 'Từ vựng', 3, 'Read the clue: "It has a long neck, eats leaves and lives in Africa." It is a', 'giraffe', 'tiger', 'penguin', 'crocodile', 'Hươu cao cổ (giraffe) có cổ dài và ăn lá cây.'),
 (15, 'Từ vựng', 3, 'Lan has a toothache. She should see a', 'dentist', 'pilot', 'singer', 'cook', 'Toothache là đau răng nên cần gặp nha sĩ (dentist).'),
 (16, 'Ngữ pháp', 1, 'Choose the correct word: "This ... my book."', 'is', 'are', 'am', 'be', 'Chủ ngữ This là số ít nên dùng is.'),
 (17, 'Ngữ pháp', 1, 'Choose the correct word: "I ... ten years old."', 'am', 'is', 'are', 'have', 'Chủ ngữ I đi với am. Tiếng Anh nói tuổi bằng động từ to be.'),
 (18, 'Ngữ pháp', 1, 'Choose the correct word: "She has ... apple."', 'an', 'a', 'two', 'some of', 'Apple bắt đầu bằng một nguyên âm nên dùng an.'),
 (19, 'Ngữ pháp', 1, 'Choose the correct sentence.', 'They are students.', 'They is students.', 'They am students.', 'They be students.', 'They là số nhiều nên dùng are.'),
 (20, 'Ngữ pháp', 1, 'Choose the correct word: "There are three ... on the table."', 'books', 'book', 'a book', 'bookes', 'Có ba quyển nên danh từ thêm -s: books.'),
 (21, 'Ngữ pháp', 2, 'Choose the correct word: "He ... football every Sunday."', 'plays', 'play', 'playing', 'is play', 'Thói quen dùng thì hiện tại đơn, chủ ngữ he nên động từ thêm -s.'),
 (22, 'Ngữ pháp', 2, 'Choose the correct word: "Look! The baby ..."', 'is sleeping', 'sleeps', 'sleep', 'slept', 'Look! cho biết việc đang xảy ra nên dùng hiện tại tiếp diễn is sleeping.'),
 (23, 'Ngữ pháp', 2, 'Choose the correct word: "My birthday is ... May."', 'in', 'on', 'at', 'to', 'Trước tên tháng dùng giới từ in.'),
 (24, 'Ngữ pháp', 2, 'Choose the correct question: "...?" – "I''m fine, thank you."', 'How are you', 'How old are you', 'What is your name', 'Where are you', 'Câu I''m fine trả lời cho câu hỏi thăm sức khỏe How are you?'),
 (25, 'Ngữ pháp', 2, 'Choose the correct word: "... you swim?" – "Yes, I can."', 'Can', 'Do', 'Are', 'Is', 'Câu trả lời dùng can nên câu hỏi cũng bắt đầu bằng Can.'),
 (26, 'Ngữ pháp', 2, 'The plural of "child" is', 'children', 'childs', 'childes', 'childrens', 'Child là danh từ có dạng số nhiều đặc biệt là children.'),
 (27, 'Ngữ pháp', 2, 'Choose the correct word: "Yesterday we ... to the zoo."', 'went', 'go', 'goes', 'going', 'Yesterday chỉ quá khứ. Quá khứ của go là went.'),
 (28, 'Ngữ pháp', 2, 'Choose the correct word: "This is my brother. ... name is Nam."', 'His', 'Her', 'He', 'My', 'Brother là nam nên dùng his nghĩa là "của anh ấy".'),
 (29, 'Ngữ pháp', 3, 'Put the words in order: "do / what / you / time / get up / ?"', 'What time do you get up?', 'What do time you get up?', 'What time you do get up?', 'Do what time you get up?', 'Câu hỏi giờ bắt đầu bằng What time, sau đó tới trợ động từ do rồi chủ ngữ.'),
 (30, 'Ngữ pháp', 3, 'Choose the correct sentence.', 'She doesn''t like milk.', 'She don''t like milk.', 'She doesn''t likes milk.', 'She not like milk.', 'Chủ ngữ she dùng doesn''t, sau đó động từ ở nguyên mẫu.'),
 (31, 'Đọc hiểu', 1, 'Read: "Tom has a red bike. He rides it to school." What colour is Tom''s bike?', 'Red', 'Blue', 'Green', 'Yellow', 'Trong bài có a red bike nên xe màu đỏ.'),
 (32, 'Đọc hiểu', 1, 'Read: "Hoa is in the kitchen. She is making a cake." What is Hoa making?', 'A cake', 'A kite', 'Tea', 'Soup', 'Bài viết She is making a cake.'),
 (33, 'Đọc hiểu', 1, 'Read: "My cat is Mimi. It is white and very small." Who is Mimi?', 'A cat', 'A dog', 'A girl', 'A doll', 'Câu đầu cho biết Mimi là con mèo.'),
 (34, 'Đọc hiểu', 1, 'Read: "It is hot today. We are at the beach." Where are they?', 'At the beach', 'At school', 'At home', 'At the zoo', 'At the beach nghĩa là ở bãi biển.'),
 (35, 'Đọc hiểu', 2, 'Read: "Nam gets up at six. He has breakfast at half past six and goes to school at seven." When does Nam have breakfast?', 'At 6:30', 'At 6:00', 'At 7:00', 'At 7:30', 'Half past six là sáu giờ rưỡi, tức là 6:30.'),
 (36, 'Đọc hiểu', 2, 'Read: "Linh likes maths and music, but she doesn''t like PE." Which subject does Linh NOT like?', 'PE', 'Maths', 'Music', 'Maths and music', 'But she doesn''t like PE: Linh không thích môn thể dục.'),
 (37, 'Đọc hiểu', 2, 'Read: "There are four people in my family: my father, my mother, my brother and me." How many children are there?', 'Two', 'Four', 'Three', 'One', 'Hai người con là người viết và anh (em) trai. Hai người còn lại là bố và mẹ.'),
 (38, 'Đọc hiểu', 2, 'Read: "Peter is tall. Ben is taller than Peter. Sam is shorter than Peter." Who is the tallest?', 'Ben', 'Peter', 'Sam', 'Peter and Sam', 'Ben cao hơn Peter, Peter cao hơn Sam nên Ben cao nhất.'),
 (39, 'Đọc hiểu', 2, 'Read: "Mai can sing and dance, but she can''t swim. Her sister can swim." Who can swim?', 'Mai''s sister', 'Mai', 'Both of them', 'Nobody', 'Mai can''t swim, còn her sister can swim.'),
 (40, 'Đọc hiểu', 2, 'Read: "Dear Anna, thank you for the book. I read it every night." What did Anna give?', 'A book', 'A letter', 'A pen', 'A bed', 'Người viết cảm ơn Anna vì quyển sách.'),
 (41, 'Đọc hiểu', 2, 'Read the sign: "NO FOOD OR DRINK IN THE LIBRARY." You can''t ... there.', 'eat', 'read', 'sit', 'study', 'Biển báo không cho mang đồ ăn, thức uống vào thư viện nên không được ăn ở đó.'),
 (42, 'Đọc hiểu', 3, 'Read: "Minh has 10 stickers. He gives 3 to Lan and 2 to Hung." How many stickers does Minh have now?', '5', '10', '7', '8', 'Minh cho đi 3 + 2 = 5 nhãn dán nên còn 10 – 5 = 5.'),
 (43, 'Đọc hiểu', 3, 'Read: "On sunny days, Ben walks to school. On rainy days, his dad drives him. Today Ben has his raincoat on." How does Ben go to school today?', 'By car', 'On foot', 'By bus', 'By bike', 'Ben mặc áo mưa nên hôm nay mưa, bố lái xe đưa đi.'),
 (44, 'Đọc hiểu', 3, 'Read: "The shop opens at 8 a.m. and closes at 5 p.m. It is closed on Sundays." When can you buy things there?', 'On Monday at 9 a.m.', 'On Sunday at 9 a.m.', 'On Monday at 6 p.m.', 'On Tuesday at 7 a.m.', 'Cửa hàng mở từ 8 giờ sáng đến 5 giờ chiều, nghỉ Chủ nhật.'),
 (45, 'Đọc hiểu', 3, 'Read: "Kate was sad because she lost her doll. Her brother found it under the bed. Now she is smiling." Why is Kate smiling?', 'She has her doll again.', 'She has a new bed.', 'She lost her brother.', 'She bought a doll.', 'Anh (em) trai tìm thấy búp bê dưới gầm giường nên Kate vui trở lại.'),
 (46, 'Phát âm', 1, 'Which word rhymes with "cat"?', 'hat', 'cup', 'dog', 'pen', 'Cat và hat đều kết thúc bằng âm /æt/.'),
 (47, 'Phát âm', 1, 'Which word begins with the same sound as "fish"?', 'phone', 'ship', 'very', 'think', 'Chữ ph trong phone đọc là /f/ giống f trong fish.'),
 (48, 'Phát âm', 1, 'Which word begins with a vowel sound?', 'egg', 'book', 'table', 'milk', 'Egg bắt đầu bằng nguyên âm /e/.'),
 (49, 'Phát âm', 1, 'How many syllables does "banana" have?', '3', '2', '1', '4', 'Ba-na-na có ba âm tiết.'),
 (50, 'Phát âm', 1, 'Which word rhymes with "tree"?', 'bee', 'pie', 'cow', 'day', 'Tree và bee đều có âm /iː/ ở cuối.'),
 (51, 'Phát âm', 2, 'Which word has a different vowel sound: "sit, big, fish, like"?', 'like', 'sit', 'big', 'fish', 'Like có âm /aɪ/, ba từ còn lại có âm /ɪ/.'),
 (52, 'Phát âm', 2, 'In which word is the letter "k" silent?', 'knife', 'kite', 'milk', 'desk', 'Chữ k đứng trước n ở đầu từ không được phát âm: knife /naɪf/.'),
 (53, 'Phát âm', 2, 'Which word begins with the same sound as "city"?', 'sun', 'cat', 'cake', 'cold', 'Chữ c trong city đọc là /s/ giống sun. Ba từ còn lại có âm /k/.'),
 (54, 'Phát âm', 2, 'How is the final "-s" in "dogs" pronounced?', '/z/', '/s/', '/ɪz/', '/ʃ/', 'Sau âm hữu thanh /g/, -s đọc là /z/.'),
 (55, 'Phát âm', 2, 'Which word has the stress on the first syllable?', 'teacher', 'hello', 'today', 'guitar', 'Teacher /ˈtiːtʃə/ nhấn âm đầu, ba từ còn lại nhấn âm thứ hai.'),
 (56, 'Phát âm', 2, 'Which pair of words has the same sound?', 'two – too', 'ship – sheep', 'pen – pan', 'cat – cut', 'Two và too đều đọc là /tuː/. Các cặp khác có nguyên âm khác nhau.'),
 (57, 'Phát âm', 2, 'Which word has the sound /θ/ as in "three"?', 'thank', 'this', 'mother', 'they', 'Thank có âm /θ/, ba từ còn lại có âm /ð/.'),
 (58, 'Phát âm', 2, 'Which word has a silent "h"?', 'hour', 'house', 'happy', 'hand', 'Hour /ˈaʊə/ không đọc chữ h, vì vậy nói an hour.'),
 (59, 'Phát âm', 3, 'Which word has a different vowel sound: "moon, food, book, school"?', 'book', 'moon', 'food', 'school', 'Book có âm ngắn /ʊ/, ba từ còn lại có âm dài /uː/.'),
 (60, 'Phát âm', 3, 'Which word ends with the sound /ɪz/ in the plural?', 'boxes', 'cups', 'pens', 'cars', 'Box kết thúc bằng âm /ks/ nên đuôi -es đọc là /ɪz/.');

INSERT INTO questions (id, subject_code, level_code, grade, topic_id, topic, difficulty, content, option_a, option_b, option_c, option_d, correct,
                       explanation, source, origin, status, created_by)
SELECT ('20000000-0000-0000-0000-' || lpad((31000 + q.n)::text, 12, '0'))::uuid, 'ANH', 'TIEU_HOC', t.grade, t.id, t.name, q.difficulty, q.content,
       o.a[1], o.a[2], o.a[3], o.a[4], substr('ABCD', q.n % 4 + 1, 1), q.explanation, 'Câu mẫu do AI soạn, chờ duyệt', 'AI', 'PENDING',
       '00000000-0000-0000-0000-000000000001'
FROM demo_questions q
CROSS JOIN LATERAL (SELECT CASE q.n % 4 WHEN 0 THEN ARRAY[ok, w1, w2, w3] WHEN 1 THEN ARRAY[w1, ok, w2, w3]
                                        WHEN 2 THEN ARRAY[w1, w2, ok, w3] ELSE ARRAY[w1, w2, w3, ok] END AS a) o
JOIN LATERAL (SELECT coalesce(m.id, x.id) AS id, coalesce(m.name, x.name) AS name, coalesce(m.grade, x.grade) AS grade
              FROM topics x LEFT JOIN topics m ON m.id = x.merged_into
              WHERE x.subject_code = 'ANH' AND x.level_code = 'TIEU_HOC' AND topic_key(x.name) = topic_key(q.topic) LIMIT 1) t ON true
ON CONFLICT (id) DO NOTHING;

DROP TABLE demo_questions;
