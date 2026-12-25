-- Demo topics for every subject and level the platform teaches, and 64 self-written lower-secondary Maths questions (grade 9).
-- Fixed question ids 20000000-0000-0000-0000-*, kept by demo/reset.sql. Idempotent: safe to re-run; rows edited in the app stay.
DROP TABLE IF EXISTS demo_topics;
CREATE TEMP TABLE demo_topics (subject text, level text, grade int, names text);
INSERT INTO demo_topics VALUES
 ('TOAN', 'THCS',      9,    'Căn bậc hai|Hệ phương trình bậc nhất hai ẩn|Phương trình bậc hai|Hệ thức lượng và đường tròn'),
 ('TOAN', 'THCS',      NULL, 'Biểu thức đại số|Hàm số bậc nhất|Tam giác và tứ giác|Thống kê và xác suất'),
 ('TOAN', 'TIEU_HOC',  NULL, 'Số tự nhiên và phép tính|Phân số và số thập phân|Đo lường|Hình học|Giải toán có lời văn'),
 ('TOAN', 'THPT',      NULL, 'Hàm số và đồ thị|Lượng giác|Đạo hàm và ứng dụng|Nguyên hàm và tích phân|Tổ hợp và xác suất|Hình học không gian|Phương pháp tọa độ'),
 ('TOAN', 'LUYEN_THI', NULL, 'Khảo sát hàm số|Mũ và lôgarit|Nguyên hàm và tích phân|Xác suất và thống kê|Hình học không gian|Tọa độ trong không gian'),
 ('VAN',  'TIEU_HOC',  NULL, 'Đọc hiểu|Chính tả|Luyện từ và câu|Tập làm văn'),
 ('VAN',  'THCS',      NULL, 'Đọc hiểu văn bản|Tiếng Việt|Nghị luận xã hội|Nghị luận văn học'),
 ('VAN',  'THPT',      NULL, 'Đọc hiểu văn bản|Tiếng Việt|Nghị luận xã hội|Nghị luận văn học'),
 ('VAN',  'LUYEN_THI', NULL, 'Đọc hiểu văn bản|Tiếng Việt|Nghị luận xã hội|Nghị luận văn học'),
 ('ANH',  'TIEU_HOC',  NULL, 'Từ vựng|Ngữ pháp|Đọc hiểu|Phát âm'),
 ('ANH',  'THCS',      NULL, 'Từ vựng|Ngữ pháp|Đọc hiểu|Phát âm và trọng âm|Viết lại câu'),
 ('ANH',  'THPT',      NULL, 'Từ vựng|Ngữ pháp|Đọc hiểu|Phát âm và trọng âm|Viết lại câu'),
 ('ANH',  'LUYEN_THI', NULL, 'Từ vựng|Ngữ pháp|Đọc hiểu|Phát âm và trọng âm|Viết lại câu'),
 ('LY',   'THCS',      NULL, 'Cơ học|Nhiệt học|Quang học|Điện học'),
 ('LY',   'THPT',      NULL, 'Động lực học|Dao động và sóng|Điện trường và dòng điện|Từ trường|Vật lí hạt nhân'),
 ('LY',   'LUYEN_THI', NULL, 'Vật lí nhiệt|Khí lí tưởng|Từ trường|Vật lí hạt nhân'),
 ('HOA',  'THCS',      NULL, 'Chất và biến đổi chất|Acid, base và muối|Kim loại|Hợp chất hữu cơ'),
 ('HOA',  'THPT',      NULL, 'Cấu tạo nguyên tử|Liên kết hóa học|Tốc độ phản ứng và cân bằng|Hydrocarbon|Dẫn xuất hydrocarbon|Kim loại'),
 ('HOA',  'LUYEN_THI', NULL, 'Ester và lipid|Carbohydrate|Hợp chất chứa nitrogen|Polymer|Pin điện và điện phân|Kim loại'),
 ('SINH', 'THCS',      NULL, 'Tế bào|Cơ thể người|Di truyền|Sinh thái'),
 ('SINH', 'THPT',      NULL, 'Tế bào|Trao đổi chất|Di truyền|Tiến hóa|Sinh thái'),
 ('SINH', 'LUYEN_THI', NULL, 'Cơ chế di truyền|Quy luật di truyền|Di truyền quần thể|Tiến hóa|Sinh thái'),
 ('SU',   'THCS',      NULL, 'Lịch sử thế giới|Việt Nam thời cổ trung đại|Việt Nam thời cận đại|Việt Nam hiện đại'),
 ('SU',   'THPT',      NULL, 'Thế giới hiện đại|Chiến tranh giải phóng dân tộc|Việt Nam từ 1945 đến nay|Văn minh thế giới'),
 ('SU',   'LUYEN_THI', NULL, 'Thế giới sau năm 1945|ASEAN|Cách mạng tháng Tám và kháng chiến|Công cuộc Đổi mới'),
 ('DIA',  'THCS',      NULL, 'Địa lí tự nhiên đại cương|Địa lí các châu lục|Địa lí tự nhiên Việt Nam|Dân cư và kinh tế Việt Nam'),
 ('DIA',  'THPT',      NULL, 'Địa lí tự nhiên|Địa lí dân cư|Địa lí kinh tế|Bản đồ và biểu đồ'),
 ('DIA',  'LUYEN_THI', NULL, 'Địa lí tự nhiên Việt Nam|Địa lí dân cư|Địa lí kinh tế|Các vùng kinh tế|Biểu đồ và bảng số liệu');

INSERT INTO topics (subject_code, level_code, grade, name)
SELECT subject, level, grade, n FROM demo_topics, unnest(string_to_array(names, '|')) n
ON CONFLICT DO NOTHING;

-- t: topic number in the list above. ok: the right answer; w1..w3: the wrong ones. The position of the right answer follows n.
DROP TABLE IF EXISTS demo_questions;
CREATE TEMP TABLE demo_questions (n int, t int, difficulty int, content text, ok text, w1 text, w2 text, w3 text, explanation text);
INSERT INTO demo_questions VALUES
 (1, 1, 1, 'Căn bậc hai số học của $81$ là', '$9$', '$-9$', '$\pm 9$', '$6561$', 'Căn bậc hai số học của $81$ là số không âm có bình phương bằng $81$, tức là $9$.'),
 (2, 1, 1, 'Giá trị của $\sqrt{49} + \sqrt{16}$ là', '$11$', '$\sqrt{65}$', '$33$', '$3$', '$\sqrt{49} = 7$ và $\sqrt{16} = 4$ nên tổng bằng $11$. Không được cộng hai số dưới dấu căn.'),
 (3, 1, 1, 'Biểu thức $\sqrt{x - 3}$ có nghĩa khi', '$x \ge 3$', '$x > 3$', '$x \le 3$', '$x \ne 3$', 'Biểu thức dưới dấu căn phải không âm: $x - 3 \ge 0$.'),
 (4, 1, 1, 'Giá trị của $\sqrt{(-5)^2}$ là', '$5$', '$-5$', '$25$', '$-25$', '$\sqrt{a^2} = |a|$ nên $\sqrt{(-5)^2} = |-5| = 5$.'),
 (5, 1, 1, 'So sánh $3$ và $\sqrt{8}$ ta được', '$3 > \sqrt{8}$', '$3 < \sqrt{8}$', '$3 = \sqrt{8}$', 'Không so sánh được', '$3 = \sqrt{9}$ mà $9 > 8$ nên $3 > \sqrt{8}$.'),
 (6, 1, 2, 'Rút gọn $\sqrt{50} - \sqrt{18}$ được', '$2\sqrt{2}$', '$\sqrt{32}$', '$8\sqrt{2}$', '$2$', '$\sqrt{50} = 5\sqrt{2}$ và $\sqrt{18} = 3\sqrt{2}$ nên hiệu là $2\sqrt{2}$.'),
 (7, 1, 2, 'Trục căn thức ở mẫu của $\frac{6}{\sqrt{3}}$ được', '$2\sqrt{3}$', '$3\sqrt{2}$', '$6\sqrt{3}$', '$\sqrt{3}$', 'Nhân cả tử và mẫu với $\sqrt{3}$: $\frac{6\sqrt{3}}{3} = 2\sqrt{3}$.'),
 (8, 1, 2, 'Giá trị của $\sqrt{(2 - \sqrt{5})^2}$ là', '$\sqrt{5} - 2$', '$2 - \sqrt{5}$', '$2 + \sqrt{5}$', '$9 - 4\sqrt{5}$', 'Vì $2 < \sqrt{5}$ nên $|2 - \sqrt{5}| = \sqrt{5} - 2$.'),
 (9, 1, 2, 'Nghiệm của phương trình $\sqrt{x + 1} = 3$ là', '$x = 8$', '$x = 2$', '$x = 10$', '$x = 9$', 'Bình phương hai vế: $x + 1 = 9$ nên $x = 8$. Thử lại thỏa mãn.'),
 (10, 1, 2, 'Kết quả của $\sqrt{12} \cdot \sqrt{3}$ là', '$6$', '$\sqrt{15}$', '$36$', '$3\sqrt{2}$', '$\sqrt{12} \cdot \sqrt{3} = \sqrt{36} = 6$.'),
 (11, 1, 2, 'Kết quả của $(\sqrt{7} - \sqrt{3})(\sqrt{7} + \sqrt{3})$ là', '$4$', '$10$', '$2$', '$40$', 'Dùng hằng đẳng thức hiệu hai bình phương: $7 - 3 = 4$.'),
 (12, 1, 2, 'Với $a < 0$, rút gọn $\sqrt{9a^2}$ được', '$-3a$', '$3a$', '$9a$', '$-9a$', '$\sqrt{9a^2} = 3|a|$ và $|a| = -a$ khi $a < 0$.'),
 (13, 1, 2, 'Biểu thức $\sqrt{\frac{1}{2x - 4}}$ xác định khi', '$x > 2$', '$x \ge 2$', '$x \ne 2$', '$x < 2$', 'Cần $2x - 4 > 0$: mẫu phải khác $0$ và phân số phải không âm.'),
 (14, 1, 3, 'Giá trị của $\frac{1}{\sqrt{2} + 1} + \frac{1}{\sqrt{3} + \sqrt{2}}$ là', '$\sqrt{3} - 1$', '$\sqrt{3} + 1$', '$1$', '$\sqrt{3}$', 'Trục căn thức từng số hạng: $(\sqrt{2} - 1) + (\sqrt{3} - \sqrt{2}) = \sqrt{3} - 1$.'),
 (15, 1, 3, 'Giá trị nhỏ nhất của $\sqrt{x^2 - 4x + 13}$ là', '$3$', '$\sqrt{13}$', '$9$', '$0$', '$x^2 - 4x + 13 = (x - 2)^2 + 9 \ge 9$ nên giá trị nhỏ nhất là $\sqrt{9} = 3$, khi $x = 2$.'),
 (16, 1, 3, 'Rút gọn $\sqrt{7 + 4\sqrt{3}}$ được', '$2 + \sqrt{3}$', '$\sqrt{7} + 2\sqrt{3}$', '$2 - \sqrt{3}$', '$1 + 2\sqrt{3}$', '$7 + 4\sqrt{3} = 4 + 4\sqrt{3} + 3 = (2 + \sqrt{3})^2$.'),
 (17, 2, 1, 'Cặp số nào là nghiệm của phương trình $2x + y = 5$?', '$(2; 1)$', '$(1; 2)$', '$(3; 1)$', '$(0; 4)$', 'Thay $x = 2$, $y = 1$: $2 \cdot 2 + 1 = 5$.'),
 (18, 2, 1, 'Hệ gồm hai phương trình $x + y = 7$ và $x - y = 1$ có nghiệm là', '$(4; 3)$', '$(3; 4)$', '$(5; 2)$', '$(6; 1)$', 'Cộng hai phương trình: $2x = 8$ nên $x = 4$, suy ra $y = 3$.'),
 (19, 2, 1, 'Hệ gồm hai phương trình $x = 2$ và $x + y = 6$ có nghiệm là', '$(2; 4)$', '$(4; 2)$', '$(2; 8)$', '$(2; 3)$', 'Thay $x = 2$ vào phương trình sau: $y = 6 - 2 = 4$.'),
 (20, 2, 1, 'Phương trình nào là phương trình bậc nhất hai ẩn?', '$3x - 2y = 1$', '$x^2 + y = 1$', '$xy = 4$', '$\frac{1}{x} + y = 2$', 'Phương trình bậc nhất hai ẩn có dạng $ax + by = c$ với $a$, $b$ không đồng thời bằng $0$.'),
 (21, 2, 1, 'Hai đường thẳng biểu diễn hai phương trình của một hệ cắt nhau tại một điểm. Khi đó hệ', 'Có một nghiệm duy nhất', 'Vô nghiệm', 'Có vô số nghiệm', 'Có đúng hai nghiệm', 'Tọa độ giao điểm là nghiệm chung duy nhất của hai phương trình.'),
 (22, 2, 2, 'Hệ gồm hai phương trình $2x + 3y = 12$ và $x - y = 1$ có nghiệm là', '$(3; 2)$', '$(2; 1)$', '$(4; 3)$', '$(6; 0)$', 'Từ phương trình sau $x = y + 1$, thay vào: $2(y + 1) + 3y = 12$ nên $y = 2$, $x = 3$.'),
 (23, 2, 2, 'Hệ gồm hai phương trình $x + 2y = 3$ và $2x + 4y = 5$', 'Vô nghiệm', 'Có nghiệm duy nhất', 'Có vô số nghiệm', 'Có nghiệm $(1; 1)$', 'Nhân phương trình đầu với $2$ được $2x + 4y = 6$, mâu thuẫn với $2x + 4y = 5$.'),
 (24, 2, 2, 'Hệ gồm hai phương trình $x - 3y = 2$ và $-2x + 6y = -4$', 'Có vô số nghiệm', 'Vô nghiệm', 'Có nghiệm duy nhất', 'Có đúng hai nghiệm', 'Nhân phương trình đầu với $-2$ được đúng phương trình sau, nên hai đường thẳng trùng nhau.'),
 (25, 2, 2, 'Tổng hai số là $20$, hiệu hai số là $4$. Số lớn là', '$12$', '$8$', '$16$', '$10$', 'Gọi hai số là $x > y$: $x + y = 20$, $x - y = 4$. Cộng lại: $2x = 24$ nên $x = 12$.'),
 (26, 2, 2, 'Mua 2 cái bút và 3 quyển vở hết 34 nghìn đồng. Mua 1 cái bút và 1 quyển vở hết 13 nghìn đồng. Giá một cái bút là', '5 nghìn đồng', '8 nghìn đồng', '6 nghìn đồng', '7 nghìn đồng', 'Gọi giá bút là $x$, giá vở là $y$: $2x + 3y = 34$ và $x + y = 13$. Suy ra $y = 34 - 2 \cdot 13 = 8$, $x = 5$.'),
 (27, 2, 2, 'Đường thẳng $y = ax + b$ đi qua hai điểm $(0; 2)$ và $(1; 5)$. Khi đó', '$a = 3$, $b = 2$', '$a = 2$, $b = 3$', '$a = 5$, $b = 2$', '$a = -3$, $b = 2$', 'Thay $(0; 2)$ được $b = 2$. Thay $(1; 5)$ được $a + 2 = 5$ nên $a = 3$.'),
 (28, 2, 2, 'Cho hệ gồm $3x + y = 10$ và $x + y = 4$. Giá trị của $x$ là', '$3$', '$2$', '$1$', '$7$', 'Trừ hai phương trình vế theo vế: $2x = 6$ nên $x = 3$.'),
 (29, 2, 2, 'Với giá trị nào của $m$ thì $(1; 2)$ là nghiệm của phương trình $mx + y = 5$?', '$m = 3$', '$m = 2$', '$m = 5$', '$m = 7$', 'Thay $x = 1$, $y = 2$: $m + 2 = 5$ nên $m = 3$.'),
 (30, 2, 3, 'Hệ gồm hai phương trình $x + my = 1$ và $mx + y = 1$ vô nghiệm khi', '$m = -1$', '$m = 1$', '$m = 0$', '$m = 2$', 'Với $m = -1$ hệ thành $x - y = 1$ và $-x + y = 1$, cộng lại được $0 = 2$. Với $m = 1$ hệ có vô số nghiệm.'),
 (31, 2, 3, 'Hai vòi nước cùng chảy vào bể cạn thì đầy sau 6 giờ. Riêng vòi thứ nhất chảy đầy bể trong 10 giờ. Riêng vòi thứ hai chảy đầy bể trong', '15 giờ', '12 giờ', '16 giờ', '4 giờ', 'Mỗi giờ vòi thứ hai chảy được $\frac{1}{6} - \frac{1}{10} = \frac{1}{15}$ bể.'),
 (32, 2, 3, 'Hệ gồm $\frac{1}{x} + \frac{1}{y} = 5$ và $\frac{2}{x} - \frac{1}{y} = 1$ có nghiệm là', '$\left(\frac{1}{2}; \frac{1}{3}\right)$', '$(2; 3)$', '$\left(\frac{1}{3}; \frac{1}{2}\right)$', '$(3; 2)$', 'Đặt $u = \frac{1}{x}$, $v = \frac{1}{y}$: $u + v = 5$ và $2u - v = 1$ nên $u = 2$, $v = 3$.'),
 (33, 3, 1, 'Phương trình $x^2 - 5x + 6 = 0$ có hai nghiệm là', '$2$ và $3$', '$-2$ và $-3$', '$1$ và $6$', '$-1$ và $-6$', 'Tổng hai nghiệm là $5$, tích là $6$ nên hai nghiệm là $2$ và $3$.'),
 (34, 3, 1, 'Biệt thức $\Delta$ của phương trình $x^2 + 3x + 1 = 0$ bằng', '$5$', '$13$', '$9$', '$-5$', '$\Delta = b^2 - 4ac = 9 - 4 = 5$.'),
 (35, 3, 1, 'Phương trình $x^2 = 16$ có nghiệm là', '$4$ và $-4$', 'Chỉ có $4$', '$8$ và $-8$', 'Vô nghiệm', 'Hai số có bình phương bằng $16$ là $4$ và $-4$.'),
 (36, 3, 1, 'Các hệ số $a$, $b$, $c$ của phương trình $2x^2 - x + 7 = 0$ lần lượt là', '$2$; $-1$; $7$', '$2$; $1$; $7$', '$2$; $0$; $7$', '$7$; $-1$; $2$', '$-x = -1 \cdot x$ nên $b = -1$.'),
 (37, 3, 1, 'Phương trình $x^2 + 4 = 0$ có bao nhiêu nghiệm thực?', '$0$', '$1$', '$2$', '$4$', '$x^2 + 4 \ge 4 > 0$ với mọi $x$ nên phương trình vô nghiệm.'),
 (38, 3, 2, 'Tổng hai nghiệm của phương trình $2x^2 - 8x + 3 = 0$ là', '$4$', '$8$', '$-4$', '$\frac{3}{2}$', 'Theo định lí Viète, tổng hai nghiệm là $-\frac{b}{a} = \frac{8}{2} = 4$.'),
 (39, 3, 2, 'Tích hai nghiệm của phương trình $3x^2 + 5x - 6 = 0$ là', '$-2$', '$2$', '$-\frac{5}{3}$', '$-6$', 'Theo định lí Viète, tích hai nghiệm là $\frac{c}{a} = \frac{-6}{3} = -2$.'),
 (40, 3, 2, 'Phương trình $x^2 - 6x + m = 0$ có nghiệm kép khi', '$m = 9$', '$m = 6$', '$m = 36$', '$m = -9$', '$\Delta'' = 9 - m = 0$ nên $m = 9$.'),
 (41, 3, 2, 'Phương trình $x^2 - 2x - 8 = 0$ có hai nghiệm là', '$4$ và $-2$', '$-4$ và $2$', '$8$ và $-1$', '$4$ và $2$', '$x^2 - 2x - 8 = (x - 4)(x + 2)$.'),
 (42, 3, 2, 'Phương trình nào có hai nghiệm là $1$ và $-4$?', '$x^2 + 3x - 4 = 0$', '$x^2 - 3x - 4 = 0$', '$x^2 + 3x + 4 = 0$', '$x^2 - 3x + 4 = 0$', 'Tổng hai nghiệm là $-3$, tích là $-4$ nên phương trình là $x^2 + 3x - 4 = 0$.'),
 (43, 3, 2, 'Phương trình $5x^2 - 7x + 2 = 0$ có một nghiệm bằng $1$. Nghiệm còn lại là', '$\frac{2}{5}$', '$-\frac{2}{5}$', '$\frac{5}{2}$', '$\frac{7}{5}$', 'Vì $a + b + c = 0$ nên nghiệm còn lại là $\frac{c}{a} = \frac{2}{5}$.'),
 (44, 3, 2, 'Một khu vườn hình chữ nhật có chiều dài hơn chiều rộng 5 m và diện tích 84 m². Chiều rộng là', '7 m', '12 m', '6 m', '14 m', 'Gọi chiều rộng là $x$: $x(x + 5) = 84$ nên $x = 7$ (loại $x = -12$).'),
 (45, 3, 2, 'Phương trình $x^2 - 4x + m + 1 = 0$ có hai nghiệm phân biệt khi', '$m < 3$', '$m > 3$', '$m \le 3$', '$m < 4$', '$\Delta'' = 4 - (m + 1) = 3 - m > 0$ nên $m < 3$.'),
 (46, 3, 3, 'Gọi $x_1$, $x_2$ là hai nghiệm của $x^2 - 3x + 1 = 0$. Giá trị của $x_1^2 + x_2^2$ là', '$7$', '$9$', '$11$', '$8$', '$x_1^2 + x_2^2 = (x_1 + x_2)^2 - 2x_1x_2 = 9 - 2 = 7$.'),
 (47, 3, 3, 'Phương trình $x^4 - 5x^2 + 4 = 0$ có bao nhiêu nghiệm?', '$4$', '$2$', '$1$', '$3$', 'Đặt $t = x^2 \ge 0$ được $t = 1$ hoặc $t = 4$, nên $x = \pm 1$ hoặc $x = \pm 2$.'),
 (48, 3, 3, 'Hai xe cùng đi quãng đường 120 km. Xe thứ nhất nhanh hơn xe thứ hai 10 km/h nên đến sớm hơn 1 giờ. Vận tốc của xe thứ hai là', '30 km/h', '40 km/h', '20 km/h', '24 km/h', 'Gọi vận tốc xe thứ hai là $x$: $\frac{120}{x} - \frac{120}{x + 10} = 1$ nên $x^2 + 10x - 1200 = 0$, $x = 30$.'),
 (49, 4, 1, 'Tam giác vuông có hai cạnh góc vuông dài 3 cm và 4 cm. Cạnh huyền dài', '5 cm', '7 cm', '25 cm', '1 cm', 'Theo định lí Pythagore: $\sqrt{3^2 + 4^2} = \sqrt{25} = 5$.'),
 (50, 4, 1, 'Giá trị của $\sin 30^\circ$ là', '$\frac{1}{2}$', '$\frac{\sqrt{3}}{2}$', '$\frac{\sqrt{2}}{2}$', '$1$', 'Trong tam giác vuông có góc $30^\circ$, cạnh đối diện góc đó bằng nửa cạnh huyền.'),
 (51, 4, 1, 'Góc nội tiếp chắn nửa đường tròn có số đo bằng', '$90^\circ$', '$180^\circ$', '$60^\circ$', '$45^\circ$', 'Góc nội tiếp bằng nửa số đo cung bị chắn: $180^\circ : 2 = 90^\circ$.'),
 (52, 4, 1, 'Đường tròn có bán kính 5 cm thì đường kính dài', '10 cm', '2,5 cm', '25 cm', '$10\pi$ cm', 'Đường kính gấp đôi bán kính. $10\pi$ cm là chu vi của đường tròn.'),
 (53, 4, 1, 'Tiếp tuyến của đường tròn vuông góc với', 'Bán kính đi qua tiếp điểm', 'Mọi dây cung', 'Mọi bán kính', 'Mọi đường kính', 'Đây là tính chất của tiếp tuyến tại tiếp điểm.'),
 (54, 4, 2, 'Tam giác $ABC$ vuông tại $A$, đường cao $AH$, có $BH = 4$ cm và $CH = 9$ cm. Độ dài $AH$ là', '6 cm', '36 cm', '13 cm', '5 cm', '$AH^2 = BH \cdot CH = 36$ nên $AH = 6$.'),
 (55, 4, 2, 'Tam giác $ABC$ vuông tại $A$ có $AB = 6$ cm, $BC = 10$ cm. Giá trị của $\cos B$ là', '$\frac{3}{5}$', '$\frac{4}{5}$', '$\frac{3}{4}$', '$\frac{5}{3}$', '$\cos B$ bằng cạnh kề chia cạnh huyền: $\frac{AB}{BC} = \frac{6}{10} = \frac{3}{5}$.'),
 (56, 4, 2, 'Một cái thang dài 4 m dựa vào tường, tạo với mặt đất góc $60^\circ$. Độ cao của điểm thang chạm tường là', '$2\sqrt{3}$ m', '$2$ m', '$4\sqrt{3}$ m', '$2\sqrt{2}$ m', 'Độ cao là $4 \cdot \sin 60^\circ = 4 \cdot \frac{\sqrt{3}}{2} = 2\sqrt{3}$ m.'),
 (57, 4, 2, 'Dây $AB$ dài 8 cm của đường tròn bán kính 5 cm. Khoảng cách từ tâm tới dây $AB$ là', '3 cm', '4 cm', '$\sqrt{41}$ cm', '1 cm', 'Đường vuông góc từ tâm chia đôi dây, nên khoảng cách là $\sqrt{5^2 - 4^2} = 3$ cm.'),
 (58, 4, 2, 'Một góc ở tâm có số đo $80^\circ$. Góc nội tiếp cùng chắn cung đó có số đo', '$40^\circ$', '$80^\circ$', '$160^\circ$', '$100^\circ$', 'Góc nội tiếp bằng nửa góc ở tâm cùng chắn một cung.'),
 (59, 4, 2, 'Độ dài cung $90^\circ$ của đường tròn bán kính 6 cm là', '$3\pi$ cm', '$6\pi$ cm', '$9\pi$ cm', '$12\pi$ cm', 'Cung $90^\circ$ bằng một phần tư đường tròn: $\frac{2\pi \cdot 6}{4} = 3\pi$ cm.'),
 (60, 4, 2, 'Tứ giác $ABCD$ nội tiếp đường tròn có góc $A$ bằng $75^\circ$. Góc $C$ có số đo', '$105^\circ$', '$75^\circ$', '$15^\circ$', '$285^\circ$', 'Tổng hai góc đối của tứ giác nội tiếp bằng $180^\circ$.'),
 (61, 4, 2, 'Hình tròn có chu vi $10\pi$ cm thì diện tích là', '$25\pi$ cm²', '$100\pi$ cm²', '$10\pi$ cm²', '$5\pi$ cm²', 'Bán kính là $5$ cm nên diện tích là $\pi \cdot 5^2 = 25\pi$ cm².'),
 (62, 4, 3, 'Từ điểm $M$ nằm ngoài đường tròn tâm $O$ bán kính 6 cm, kẻ tiếp tuyến $MA$ ($A$ là tiếp điểm). Biết $OM = 10$ cm, độ dài $MA$ là', '8 cm', '4 cm', '$2\sqrt{34}$ cm', '16 cm', 'Tam giác $OAM$ vuông tại $A$ nên $MA = \sqrt{10^2 - 6^2} = 8$ cm.'),
 (63, 4, 3, 'Từ điểm cách chân tháp 50 m, người ta nhìn thấy đỉnh tháp với góc nâng $30^\circ$. Bỏ qua chiều cao của người, tháp cao khoảng', '28,9 m', '25 m', '43,3 m', '86,6 m', 'Chiều cao là $50 \cdot \tan 30^\circ \approx 28{,}9$ m.'),
 (64, 4, 3, 'Tam giác $ABC$ vuông tại $A$ có $AB = 6$ cm, $AC = 8$ cm. Bán kính đường tròn nội tiếp tam giác là', '2 cm', '5 cm', '4 cm', '3 cm', '$BC = 10$ cm nên $r = \frac{AB + AC - BC}{2} = 2$ cm.');

INSERT INTO questions (id, subject_code, level_code, grade, topic_id, topic, difficulty, content, option_a, option_b, option_c, option_d, correct,
                       explanation, source, origin, status, created_by)
SELECT ('20000000-0000-0000-0000-' || lpad(q.n::text, 12, '0'))::uuid, 'TOAN', 'THCS', 9, t.id, t.name, q.difficulty, q.content,
       o.a[1], o.a[2], o.a[3], o.a[4], substr('ABCD', q.n % 4 + 1, 1), q.explanation, 'Câu mẫu tự soạn', 'MANUAL', 'APPROVED',
       '00000000-0000-0000-0000-000000000001'
FROM demo_questions q
CROSS JOIN LATERAL (SELECT CASE q.n % 4 WHEN 0 THEN ARRAY[ok, w1, w2, w3] WHEN 1 THEN ARRAY[w1, ok, w2, w3]
                                        WHEN 2 THEN ARRAY[w1, w2, ok, w3] ELSE ARRAY[w1, w2, w3, ok] END AS a) o
JOIN LATERAL (SELECT coalesce(m.id, x.id) AS id, coalesce(m.name, x.name) AS name FROM topics x LEFT JOIN topics m ON m.id = x.merged_into
              WHERE x.subject_code = 'TOAN' AND x.level_code = 'THCS' AND x.grade = 9
                AND topic_key(x.name) = topic_key(split_part((SELECT names FROM demo_topics LIMIT 1), '|', q.t))) t ON true
ON CONFLICT (id) DO NOTHING;

DROP TABLE demo_topics;
DROP TABLE demo_questions;
