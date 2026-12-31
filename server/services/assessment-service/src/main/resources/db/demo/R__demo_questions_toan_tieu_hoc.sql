-- 60 self-written questions, TOAN TIEU_HOC. Written with AI and not reviewed by a person yet, so they wait as PENDING: only an admin's
-- approval lets an exam use them (P16, P17). Fixed ids, kept by demo/reset.sql. Safe to run again; rows edited in the app stay.
DROP TABLE IF EXISTS demo_questions;
CREATE TEMP TABLE demo_questions (n int, topic text, difficulty int, content text, ok text, w1 text, w2 text, w3 text, explanation text);
INSERT INTO demo_questions VALUES
 (1, 'Số tự nhiên và phép tính', 1, 'Số gồm $5$ nghìn, $3$ trăm và $7$ đơn vị viết là', '$5307$', '$5370$', '$537$', '$5037$', 'Hàng chục không có đơn vị nào nên viết chữ số $0$ ở hàng chục.'),
 (2, 'Số tự nhiên và phép tính', 1, 'Kết quả của phép tính $245 + 378$ là', '$623$', '$613$', '$523$', '$633$', '$5 + 8 = 13$, viết $3$ nhớ $1$. $4 + 7 + 1 = 12$, viết $2$ nhớ $1$. $2 + 3 + 1 = 6$.'),
 (3, 'Số tự nhiên và phép tính', 1, 'Số liền sau của số $9999$ là', '$10000$', '$9998$', '$99910$', '$1000$', 'Số liền sau lớn hơn số đã cho $1$ đơn vị: $9999 + 1 = 10000$.'),
 (4, 'Số tự nhiên và phép tính', 1, 'Kết quả của phép tính $36 \times 4$ là', '$144$', '$124$', '$142$', '$40$', '$6 \times 4 = 24$, viết $4$ nhớ $2$. $3 \times 4 = 12$, thêm $2$ bằng $14$.'),
 (5, 'Số tự nhiên và phép tính', 2, 'Giá trị của biểu thức $120 - 20 \times 3$ là', '$60$', '$300$', '$100$', '$57$', 'Thực hiện phép nhân trước: $20 \times 3 = 60$, rồi $120 - 60 = 60$.'),
 (6, 'Số tự nhiên và phép tính', 2, 'Phép chia $157 : 6$ có số dư là', '$1$', '$5$', '$26$', '$3$', '$6 \times 26 = 156$ và $157 - 156 = 1$.'),
 (7, 'Số tự nhiên và phép tính', 2, 'Số nào sau đây chia hết cho cả $2$ và $5$?', '$430$', '$435$', '$432$', '$403$', 'Số chia hết cho cả $2$ và $5$ có chữ số tận cùng là $0$.'),
 (8, 'Số tự nhiên và phép tính', 2, 'Tìm số thích hợp điền vào chỗ trống: $\ldots \times 8 = 336$', '$42$', '$44$', '$328$', '$48$', 'Muốn tìm một thừa số, ta lấy tích chia cho thừa số kia: $336 : 8 = 42$.'),
 (9, 'Số tự nhiên và phép tính', 2, 'Làm tròn số $47\,682$ đến hàng nghìn được', '$48\,000$', '$47\,000$', '$47\,700$', '$50\,000$', 'Chữ số hàng trăm là $6$, lớn hơn $5$, nên làm tròn lên.'),
 (10, 'Số tự nhiên và phép tính', 2, 'Cách tính nhanh nhất cho $25 \times 17 \times 4$ là', '$(25 \times 4) \times 17 = 1700$', '$(25 + 4) \times 17 = 493$', '$25 \times 17 + 4 = 429$', '$(25 \times 4) + 17 = 117$', 'Đổi chỗ và nhóm các thừa số: $25 \times 4 = 100$, rồi $100 \times 17 = 1700$.'),
 (11, 'Số tự nhiên và phép tính', 3, 'Tổng của hai số là $100$, hiệu của hai số là $24$. Số lớn là', '$62$', '$38$', '$76$', '$74$', 'Số lớn là $(100 + 24) : 2 = 62$.'),
 (12, 'Số tự nhiên và phép tính', 3, 'Chữ số thích hợp thay vào dấu $*$ để số $57*$ chia hết cho cả $2$ và $3$ là', '$0$ hoặc $6$', '$3$ hoặc $9$', '$2$ hoặc $8$', '$4$', 'Chữ số tận cùng phải chẵn, và $5 + 7 + * = 12 + *$ chia hết cho $3$, nên $*$ là $0$ hoặc $6$.'),
 (13, 'Phân số và số thập phân', 1, 'Phân số chỉ phần đã tô màu khi tô $3$ trong $8$ phần bằng nhau của một hình là', '$\frac{3}{8}$', '$\frac{8}{3}$', '$\frac{3}{5}$', '$\frac{5}{8}$', 'Mẫu số là số phần bằng nhau, tử số là số phần đã tô.'),
 (14, 'Phân số và số thập phân', 1, 'Phân số nào sau đây bằng phân số $\frac{2}{3}$?', '$\frac{6}{9}$', '$\frac{4}{9}$', '$\frac{3}{2}$', '$\frac{6}{6}$', 'Nhân cả tử số và mẫu số của $\frac{2}{3}$ với $3$ được $\frac{6}{9}$.'),
 (15, 'Phân số và số thập phân', 1, 'Số thập phân gồm $4$ đơn vị và $7$ phần trăm viết là', '$4{,}07$', '$4{,}7$', '$40{,}7$', '$0{,}47$', 'Hàng phần mười không có đơn vị nào nên viết $0$ ở hàng phần mười.'),
 (16, 'Phân số và số thập phân', 1, 'Kết quả của phép tính $\frac{2}{7} + \frac{3}{7}$ là', '$\frac{5}{7}$', '$\frac{5}{14}$', '$\frac{6}{7}$', '$\frac{1}{7}$', 'Hai phân số cùng mẫu số thì cộng hai tử số và giữ nguyên mẫu số.'),
 (17, 'Phân số và số thập phân', 2, 'Kết quả của phép tính $\frac{1}{2} + \frac{1}{3}$ là', '$\frac{5}{6}$', '$\frac{2}{5}$', '$\frac{1}{5}$', '$\frac{2}{6}$', 'Quy đồng mẫu số: $\frac{3}{6} + \frac{2}{6} = \frac{5}{6}$.'),
 (18, 'Phân số và số thập phân', 2, 'Số lớn nhất trong các số $3{,}45$; $3{,}5$; $3{,}405$; $3{,}054$ là', '$3{,}5$', '$3{,}45$', '$3{,}405$', '$3{,}054$', 'Phần nguyên bằng nhau nên so sánh hàng phần mười: $5$ là chữ số lớn nhất.'),
 (19, 'Phân số và số thập phân', 2, 'Kết quả của phép tính $2{,}5 \times 1{,}2$ là', '$3$', '$30$', '$0{,}3$', '$3{,}7$', '$25 \times 12 = 300$. Hai thừa số có tất cả hai chữ số ở phần thập phân nên tích là $3{,}00 = 3$.'),
 (20, 'Phân số và số thập phân', 2, '$25\%$ của $80$ kg là', '$20$ kg', '$25$ kg', '$32$ kg', '$55$ kg', '$80 \times 25 : 100 = 20$ kg.'),
 (21, 'Phân số và số thập phân', 2, 'Hỗn số $2\frac{3}{4}$ viết dưới dạng phân số là', '$\frac{11}{4}$', '$\frac{6}{4}$', '$\frac{23}{4}$', '$\frac{9}{4}$', '$\frac{2 \times 4 + 3}{4} = \frac{11}{4}$.'),
 (22, 'Phân số và số thập phân', 2, 'Kết quả của phép tính $\frac{3}{4} : \frac{2}{5}$ là', '$\frac{15}{8}$', '$\frac{6}{20}$', '$\frac{8}{15}$', '$\frac{5}{9}$', 'Chia cho một phân số là nhân với phân số đảo ngược: $\frac{3}{4} \times \frac{5}{2} = \frac{15}{8}$.'),
 (23, 'Phân số và số thập phân', 3, 'Một lớp có $40$ học sinh, trong đó có $18$ bạn nữ. Số bạn nam chiếm bao nhiêu phần trăm số học sinh cả lớp?', '$55\%$', '$45\%$', '$22\%$', '$60\%$', 'Số bạn nam là $40 - 18 = 22$. Tỉ số phần trăm là $22 : 40 = 0{,}55 = 55\%$.'),
 (24, 'Phân số và số thập phân', 3, 'Tổng $\frac{1}{2} + \frac{1}{4} + \frac{1}{8} + \frac{1}{16}$ bằng', '$\frac{15}{16}$', '$\frac{4}{30}$', '$1$', '$\frac{7}{8}$', 'Quy đồng mẫu số $16$: $\frac{8 + 4 + 2 + 1}{16} = \frac{15}{16}$.'),
 (25, 'Đo lường', 1, '$3$ km bằng bao nhiêu mét?', '$3000$ m', '$300$ m', '$30$ m', '$30\,000$ m', '$1$ km bằng $1000$ m nên $3$ km bằng $3000$ m.'),
 (26, 'Đo lường', 1, '$2$ giờ $15$ phút bằng bao nhiêu phút?', '$135$ phút', '$215$ phút', '$75$ phút', '$120$ phút', '$1$ giờ bằng $60$ phút: $2 \times 60 + 15 = 135$.'),
 (27, 'Đo lường', 1, 'Đơn vị thích hợp để đo khối lượng của một con voi là', 'Tấn', 'Gam', 'Mét', 'Lít', 'Voi rất nặng nên dùng tấn. Mét đo độ dài, lít đo dung tích.'),
 (28, 'Đo lường', 1, '$5$ kg $40$ g bằng', '$5040$ g', '$540$ g', '$5400$ g', '$50\,040$ g', '$5$ kg bằng $5000$ g, thêm $40$ g được $5040$ g.'),
 (29, 'Đo lường', 2, '$2{,}5$ m² bằng', '$250$ dm²', '$25$ dm²', '$2500$ dm²', '$2{,}05$ dm²', '$1$ m² bằng $100$ dm² nên $2{,}5$ m² bằng $250$ dm².'),
 (30, 'Đo lường', 2, 'Một ô tô đi $150$ km trong $3$ giờ. Vận tốc của ô tô là', '$50$ km/giờ', '$450$ km/giờ', '$147$ km/giờ', '$45$ km/giờ', 'Vận tốc bằng quãng đường chia cho thời gian: $150 : 3 = 50$.'),
 (31, 'Đo lường', 2, 'Một bộ phim bắt đầu lúc $19$ giờ $45$ phút và kéo dài $1$ giờ $30$ phút. Phim kết thúc lúc', '$21$ giờ $15$ phút', '$20$ giờ $75$ phút', '$21$ giờ $5$ phút', '$20$ giờ $15$ phút', '$19$ giờ $45$ phút thêm $1$ giờ $30$ phút là $20$ giờ $75$ phút, tức là $21$ giờ $15$ phút.'),
 (32, 'Đo lường', 2, '$1$ m³ bằng bao nhiêu lít?', '$1000$ lít', '$100$ lít', '$10$ lít', '$1$ lít', '$1$ lít bằng $1$ dm³, và $1$ m³ bằng $1000$ dm³.'),
 (33, 'Đo lường', 2, '$4$ tấn $5$ tạ bằng', '$4500$ kg', '$4050$ kg', '$450$ kg', '$4005$ kg', '$4$ tấn bằng $4000$ kg, $5$ tạ bằng $500$ kg.'),
 (34, 'Đo lường', 3, 'Hai xe khởi hành cùng lúc từ hai nơi cách nhau $180$ km và đi ngược chiều nhau, vận tốc là $40$ km/giờ và $50$ km/giờ. Sau bao lâu hai xe gặp nhau?', '$2$ giờ', '$18$ giờ', '$4$ giờ', '$1$ giờ $30$ phút', 'Mỗi giờ hai xe đi được $40 + 50 = 90$ km. Thời gian gặp nhau là $180 : 90 = 2$ giờ.'),
 (35, 'Đo lường', 3, 'Một vòi nước chảy mỗi phút $25$ lít vào bể có dung tích $1{,}5$ m³ đang cạn. Bể đầy sau', '$60$ phút', '$6$ phút', '$37{,}5$ phút', '$600$ phút', '$1{,}5$ m³ bằng $1500$ lít, nên cần $1500 : 25 = 60$ phút.'),
 (36, 'Đo lường', 3, 'Trên bản đồ tỉ lệ $1 : 50\,000$, quãng đường dài $4$ cm. Độ dài thật của quãng đường là', '$2$ km', '$20$ km', '$200$ m', '$12{,}5$ km', '$4 \times 50\,000 = 200\,000$ cm, bằng $2000$ m, tức là $2$ km.'),
 (37, 'Hình học', 1, 'Hình tam giác có bao nhiêu cạnh?', '$3$ cạnh', '$4$ cạnh', '$2$ cạnh', '$5$ cạnh', 'Hình tam giác có $3$ cạnh, $3$ góc và $3$ đỉnh.'),
 (38, 'Hình học', 1, 'Chu vi của hình vuông cạnh $6$ cm là', '$24$ cm', '$36$ cm', '$12$ cm', '$10$ cm', 'Chu vi hình vuông bằng cạnh nhân $4$: $6 \times 4 = 24$.'),
 (39, 'Hình học', 1, 'Diện tích hình chữ nhật có chiều dài $9$ cm, chiều rộng $5$ cm là', '$45$ cm²', '$28$ cm²', '$14$ cm²', '$90$ cm²', 'Diện tích hình chữ nhật bằng chiều dài nhân chiều rộng: $9 \times 5 = 45$.'),
 (40, 'Hình học', 1, 'Góc nào sau đây lớn hơn góc vuông?', 'Góc tù', 'Góc nhọn', 'Góc $60^\circ$', 'Góc $90^\circ$', 'Góc tù lớn hơn $90^\circ$ và nhỏ hơn $180^\circ$.'),
 (41, 'Hình học', 2, 'Diện tích hình tam giác có đáy $8$ cm và chiều cao $5$ cm là', '$20$ cm²', '$40$ cm²', '$13$ cm²', '$26$ cm²', 'Diện tích là $8 \times 5 : 2 = 20$.'),
 (42, 'Hình học', 2, 'Một hình chữ nhật có chu vi $30$ cm, chiều dài $9$ cm. Chiều rộng là', '$6$ cm', '$21$ cm', '$12$ cm', '$3$ cm', 'Nửa chu vi là $30 : 2 = 15$ cm, nên chiều rộng là $15 - 9 = 6$ cm.'),
 (43, 'Hình học', 2, 'Thể tích hình hộp chữ nhật có chiều dài $5$ cm, chiều rộng $4$ cm, chiều cao $3$ cm là', '$60$ cm³', '$12$ cm³', '$47$ cm³', '$94$ cm³', 'Thể tích là $5 \times 4 \times 3 = 60$.'),
 (44, 'Hình học', 2, 'Chu vi hình tròn có đường kính $10$ cm (lấy số pi là $3{,}14$) là', '$31{,}4$ cm', '$62{,}8$ cm', '$78{,}5$ cm', '$15{,}7$ cm', 'Chu vi hình tròn bằng đường kính nhân $3{,}14$: $10 \times 3{,}14 = 31{,}4$.'),
 (45, 'Hình học', 2, 'Diện tích hình thang có hai đáy $7$ cm và $5$ cm, chiều cao $4$ cm là', '$24$ cm²', '$48$ cm²', '$16$ cm²', '$140$ cm²', 'Diện tích là $(7 + 5) \times 4 : 2 = 24$.'),
 (46, 'Hình học', 3, 'Tăng cạnh của một hình vuông lên gấp $3$ lần thì diện tích hình vuông tăng lên gấp', '$9$ lần', '$3$ lần', '$6$ lần', '$12$ lần', 'Diện tích mới là $(3 \times a) \times (3 \times a) = 9 \times a \times a$.'),
 (47, 'Hình học', 3, 'Một mảnh đất hình chữ nhật dài $20$ m, rộng $12$ m, ở giữa có một cái ao hình vuông cạnh $5$ m. Diện tích phần đất còn lại là', '$215$ m²', '$240$ m²', '$220$ m²', '$235$ m²', 'Diện tích mảnh đất là $240$ m², diện tích ao là $25$ m², còn lại $240 - 25 = 215$ m².'),
 (48, 'Hình học', 3, 'Diện tích toàn phần của hình lập phương là $96$ cm². Cạnh của hình lập phương là', '$4$ cm', '$16$ cm', '$6$ cm', '$8$ cm', 'Diện tích một mặt là $96 : 6 = 16$ cm², mà $4 \times 4 = 16$ nên cạnh là $4$ cm.'),
 (49, 'Giải toán có lời văn', 1, 'Lan có $15$ quyển vở, mẹ mua thêm cho Lan $8$ quyển. Lan có tất cả bao nhiêu quyển vở?', '$23$ quyển', '$7$ quyển', '$22$ quyển', '$120$ quyển', 'Số vở có tất cả là $15 + 8 = 23$ quyển.'),
 (50, 'Giải toán có lời văn', 1, 'Có $24$ cái kẹo chia đều cho $6$ bạn. Mỗi bạn được', '$4$ cái kẹo', '$18$ cái kẹo', '$30$ cái kẹo', '$3$ cái kẹo', 'Mỗi bạn được $24 : 6 = 4$ cái kẹo.'),
 (51, 'Giải toán có lời văn', 1, 'Mỗi hộp có $12$ chiếc bút. $5$ hộp như thế có bao nhiêu chiếc bút?', '$60$ chiếc', '$17$ chiếc', '$50$ chiếc', '$72$ chiếc', 'Số bút là $12 \times 5 = 60$ chiếc.'),
 (52, 'Giải toán có lời văn', 2, 'Mua $3$ quyển vở hết $24\,000$ đồng. Mua $7$ quyển vở như thế hết', '$56\,000$ đồng', '$48\,000$ đồng', '$168\,000$ đồng', '$28\,000$ đồng', 'Một quyển vở giá $24\,000 : 3 = 8000$ đồng. $7$ quyển hết $8000 \times 7 = 56\,000$ đồng.'),
 (53, 'Giải toán có lời văn', 2, 'Trung bình cộng của ba số $12$, $15$ và $18$ là', '$15$', '$45$', '$16$', '$14$', '$(12 + 15 + 18) : 3 = 45 : 3 = 15$.'),
 (54, 'Giải toán có lời văn', 2, 'Năm nay mẹ $36$ tuổi, gấp $4$ lần tuổi con. Mẹ hơn con', '$27$ tuổi', '$9$ tuổi', '$32$ tuổi', '$40$ tuổi', 'Tuổi con là $36 : 4 = 9$. Mẹ hơn con $36 - 9 = 27$ tuổi.'),
 (55, 'Giải toán có lời văn', 2, 'Một cửa hàng có $250$ kg gạo, buổi sáng bán $75$ kg, buổi chiều bán $60$ kg. Cửa hàng còn lại', '$115$ kg', '$135$ kg', '$175$ kg', '$125$ kg', 'Đã bán $75 + 60 = 135$ kg, còn lại $250 - 135 = 115$ kg.'),
 (56, 'Giải toán có lời văn', 2, '$6$ người làm xong một công việc trong $4$ ngày. Nếu có $8$ người làm với sức làm như nhau thì xong công việc đó trong', '$3$ ngày', '$6$ ngày', '$2$ ngày', '$5$ ngày', 'Một người làm cần $6 \times 4 = 24$ ngày. $8$ người làm cần $24 : 8 = 3$ ngày.'),
 (57, 'Giải toán có lời văn', 3, 'Hai lớp trồng được $84$ cây. Số cây lớp 5A trồng bằng $\frac{3}{4}$ số cây lớp 5B trồng. Lớp 5A trồng được', '$36$ cây', '$48$ cây', '$63$ cây', '$21$ cây', 'Tổng số phần bằng nhau là $3 + 4 = 7$. Lớp 5A trồng $84 : 7 \times 3 = 36$ cây.'),
 (58, 'Giải toán có lời văn', 3, 'Một cửa hàng giảm giá $20\%$ cho chiếc áo giá $150\,000$ đồng. Giá chiếc áo sau khi giảm là', '$120\,000$ đồng', '$130\,000$ đồng', '$30\,000$ đồng', '$125\,000$ đồng', 'Số tiền giảm là $150\,000 \times 20 : 100 = 30\,000$ đồng, còn lại $120\,000$ đồng.'),
 (59, 'Giải toán có lời văn', 3, 'Vừa gà vừa thỏ có $10$ con, đếm được $28$ chân. Số con thỏ là', '$4$ con', '$6$ con', '$7$ con', '$5$ con', 'Nếu cả $10$ con là gà thì có $20$ chân. Mỗi con thỏ thêm $2$ chân, nên số thỏ là $(28 - 20) : 2 = 4$.'),
 (60, 'Giải toán có lời văn', 3, 'Hai anh em có tổng cộng $30$ tuổi. Anh hơn em $6$ tuổi. Tuổi của em là', '$12$ tuổi', '$18$ tuổi', '$24$ tuổi', '$15$ tuổi', 'Tuổi em là $(30 - 6) : 2 = 12$.');

INSERT INTO questions (id, subject_code, level_code, grade, topic_id, topic, difficulty, content, option_a, option_b, option_c, option_d, correct,
                       explanation, source, origin, status, created_by)
SELECT ('20000000-0000-0000-0000-' || lpad((11000 + q.n)::text, 12, '0'))::uuid, 'TOAN', 'TIEU_HOC', t.grade, t.id, t.name, q.difficulty, q.content,
       o.a[1], o.a[2], o.a[3], o.a[4], substr('ABCD', q.n % 4 + 1, 1), q.explanation, 'Câu mẫu do AI soạn, chờ duyệt', 'AI', 'PENDING',
       '00000000-0000-0000-0000-000000000001'
FROM demo_questions q
CROSS JOIN LATERAL (SELECT CASE q.n % 4 WHEN 0 THEN ARRAY[ok, w1, w2, w3] WHEN 1 THEN ARRAY[w1, ok, w2, w3]
                                        WHEN 2 THEN ARRAY[w1, w2, ok, w3] ELSE ARRAY[w1, w2, w3, ok] END AS a) o
JOIN LATERAL (SELECT coalesce(m.id, x.id) AS id, coalesce(m.name, x.name) AS name, coalesce(m.grade, x.grade) AS grade
              FROM topics x LEFT JOIN topics m ON m.id = x.merged_into
              WHERE x.subject_code = 'TOAN' AND x.level_code = 'TIEU_HOC' AND topic_key(x.name) = topic_key(q.topic) LIMIT 1) t ON true
ON CONFLICT (id) DO NOTHING;

DROP TABLE demo_questions;
