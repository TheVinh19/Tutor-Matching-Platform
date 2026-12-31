-- 60 self-written questions, SINH THCS. Written with AI and not reviewed by a person yet, so they wait as PENDING: only an admin's
-- approval lets an exam use them (P16, P17). Fixed ids, kept by demo/reset.sql. Safe to run again; rows edited in the app stay.
DROP TABLE IF EXISTS demo_questions;
CREATE TEMP TABLE demo_questions (n int, topic text, difficulty int, content text, ok text, w1 text, w2 text, w3 text, explanation text);
INSERT INTO demo_questions VALUES
 (1, 'Tế bào', 1, 'Đơn vị cấu trúc và chức năng cơ bản của cơ thể sống là', 'tế bào', 'mô', 'cơ quan', 'hệ cơ quan', 'Mọi cơ thể sống đều được cấu tạo từ một hoặc nhiều tế bào.'),
 (2, 'Tế bào', 1, 'Bào quan thực hiện quang hợp ở tế bào thực vật là', 'lục lạp', 'ti thể', 'không bào', 'nhân', 'Lục lạp chứa diệp lục, hấp thụ năng lượng ánh sáng để tổng hợp chất hữu cơ.'),
 (3, 'Tế bào', 1, 'Thành phần nào có ở tế bào thực vật mà không có ở tế bào động vật?', 'Thành cellulose', 'Màng tế bào', 'Chất tế bào', 'Nhân', 'Thành cellulose bao ngoài màng, giúp tế bào thực vật có hình dạng ổn định.'),
 (4, 'Tế bào', 1, 'Sinh vật nào sau đây là sinh vật đơn bào?', 'Trùng giày', 'Con giun đất', 'Cây rêu', 'Con châu chấu', 'Cơ thể trùng giày chỉ gồm một tế bào.'),
 (5, 'Tế bào', 1, 'Để quan sát tế bào biểu bì vảy hành, người ta dùng', 'kính hiển vi quang học', 'mắt thường', 'kính cận', 'kính viễn vọng', 'Tế bào vảy hành quá nhỏ, cần phóng to vài chục đến vài trăm lần.'),
 (6, 'Tế bào', 2, 'Từ một tế bào, sau $4$ lần phân chia liên tiếp tạo ra bao nhiêu tế bào?', '$16$', '$8$', '$4$', '$32$', 'Mỗi lần phân chia, số tế bào tăng gấp đôi: $2^4 = 16$.'),
 (7, 'Tế bào', 2, 'Tế bào nhân sơ khác tế bào nhân thực ở điểm nào?', 'Chưa có nhân hoàn chỉnh', 'Không có màng tế bào', 'Không có chất tế bào', 'Không có vật chất di truyền', 'Vùng nhân của tế bào nhân sơ không có màng nhân bao bọc.'),
 (8, 'Tế bào', 2, 'Thứ tự các cấp độ tổ chức trong cơ thể đa bào từ nhỏ đến lớn là', 'tế bào, mô, cơ quan, hệ cơ quan, cơ thể', 'mô, tế bào, cơ quan, hệ cơ quan, cơ thể', 'tế bào, cơ quan, mô, hệ cơ quan, cơ thể', 'tế bào, mô, hệ cơ quan, cơ quan, cơ thể', 'Các tế bào giống nhau tạo thành mô, nhiều mô tạo thành cơ quan, nhiều cơ quan tạo thành hệ cơ quan.'),
 (9, 'Tế bào', 2, 'Vì sao khi ngâm rau héo vào nước, rau tươi trở lại?', 'Nước thấm vào tế bào làm tế bào căng lên', 'Tế bào phân chia nhanh hơn', 'Nước làm tan thành tế bào', 'Rau quang hợp mạnh trong nước', 'Nước đi vào tế bào theo cơ chế thẩm thấu, tế bào no nước ép lên thành tế bào nên lá cứng lại.'),
 (10, 'Tế bào', 2, 'Ti thể có vai trò', 'hô hấp tế bào, giải phóng năng lượng', 'quang hợp', 'chứa vật chất di truyền của toàn bộ tế bào', 'bảo vệ tế bào', 'Ti thể phân giải chất hữu cơ, cung cấp năng lượng cho hoạt động của tế bào.'),
 (11, 'Tế bào', 2, 'Tế bào hồng cầu của người vận chuyển', 'khí oxygen', 'xung thần kinh', 'thức ăn chưa tiêu hóa', 'ánh sáng', 'Hồng cầu chứa huyết sắc tố kết hợp với oxygen.'),
 (12, 'Tế bào', 2, 'Vai trò của màng tế bào là', 'kiểm soát các chất đi vào và đi ra khỏi tế bào', 'tổng hợp chất hữu cơ từ ánh sáng', 'chứa toàn bộ vật chất di truyền', 'tạo ra năng lượng cho tế bào', 'Màng có tính thấm chọn lọc, chỉ cho một số chất đi qua.'),
 (13, 'Tế bào', 3, 'Một tế bào cứ $20$ phút phân chia một lần. Sau $2$ giờ, từ một tế bào ban đầu có số tế bào là', '$64$', '$12$', '$32$', '$128$', 'Có $120 : 20 = 6$ lần phân chia nên số tế bào là $2^6 = 64$.'),
 (14, 'Tế bào', 3, 'Đặt tế bào hồng cầu và tế bào vảy hành vào nước cất. Kết quả đúng là', 'hồng cầu có thể vỡ, tế bào vảy hành căng lên nhưng không vỡ', 'cả hai đều vỡ', 'cả hai đều co lại', 'tế bào vảy hành vỡ, hồng cầu co lại', 'Nước đi vào cả hai tế bào, nhưng tế bào vảy hành có thành cellulose giữ cho không bị vỡ.'),
 (15, 'Tế bào', 3, 'Kính hiển vi có thị kính $10\times$ và vật kính $40\times$. Một tế bào dài $0{,}05$ mm sẽ cho ảnh dài', '$20$ mm', '$2$ mm', '$50$ mm', '$2{,}5$ mm', 'Độ phóng đại là $10 \cdot 40 = 400$ lần nên ảnh dài $0{,}05 \cdot 400 = 20$ mm.'),
 (16, 'Cơ thể người', 1, 'Tim người có mấy ngăn?', '$4$', '$2$', '$3$', '$5$', 'Tim người có hai tâm nhĩ và hai tâm thất.'),
 (17, 'Cơ thể người', 1, 'Cơ quan nào thực hiện trao đổi khí với môi trường?', 'Phổi', 'Gan', 'Thận', 'Dạ dày', 'Khí oxygen và carbon dioxide trao đổi qua thành các phế nang của phổi.'),
 (18, 'Cơ thể người', 1, 'Quá trình tiêu hóa hóa học của tinh bột bắt đầu ở', 'khoang miệng', 'dạ dày', 'ruột già', 'thực quản', 'Enzyme amylase trong nước bọt biến đổi một phần tinh bột chín thành đường.'),
 (19, 'Cơ thể người', 1, 'Cơ quan lọc máu tạo nước tiểu là', 'thận', 'gan', 'tim', 'phổi', 'Thận loại bỏ chất thải và nước thừa trong máu thành nước tiểu.'),
 (20, 'Cơ thể người', 1, 'Hormone insulin do tuyến nào tiết ra?', 'Tuyến tụy', 'Tuyến giáp', 'Tuyến yên', 'Tuyến trên thận', 'Insulin làm giảm nồng độ đường trong máu.'),
 (21, 'Cơ thể người', 2, 'Người có nhóm máu O có thể truyền hồng cầu cho người có nhóm máu', 'O, A, B và AB', 'chỉ O', 'chỉ AB', 'chỉ A và B', 'Hồng cầu nhóm O không có kháng nguyên A và B nên không bị kháng thể của người nhận kết dính (xét riêng hệ ABO).'),
 (22, 'Cơ thể người', 2, 'Vai trò của vaccine là', 'giúp cơ thể tạo miễn dịch chủ động với mầm bệnh', 'tiêu diệt trực tiếp mọi vi khuẩn trong cơ thể', 'cung cấp vitamin', 'làm giảm đau ngay lập tức', 'Vaccine kích thích cơ thể tạo kháng thể và tế bào nhớ mà không gây bệnh.'),
 (23, 'Cơ thể người', 2, 'Thiếu iodine (iốt) kéo dài có thể gây bệnh', 'bướu cổ', 'còi xương', 'quáng gà', 'thiếu máu', 'Iodine là nguyên liệu tổng hợp hormone của tuyến giáp. Thiếu iodine làm tuyến giáp phì đại.'),
 (24, 'Cơ thể người', 2, 'Nơi hấp thụ chủ yếu các chất dinh dưỡng là', 'ruột non', 'dạ dày', 'ruột già', 'khoang miệng', 'Ruột non có nhiều nếp gấp và lông ruột làm tăng diện tích hấp thụ.'),
 (25, 'Cơ thể người', 2, 'Máu đỏ tươi, giàu oxygen, từ phổi trở về', 'tâm nhĩ trái', 'tâm nhĩ phải', 'tâm thất phải', 'tâm thất trái', 'Máu theo tĩnh mạch phổi về tâm nhĩ trái rồi xuống tâm thất trái để đi khắp cơ thể.'),
 (26, 'Cơ thể người', 2, 'Khi bị bỏng nhẹ do nước sôi, việc cần làm đầu tiên là', 'làm mát vết bỏng bằng nước sạch, mát', 'bôi kem đánh răng', 'chọc vỡ bọng nước', 'chườm đá trực tiếp lên da', 'Làm mát bằng nước sạch khoảng $15$ đến $20$ phút giúp giảm tổn thương. Các cách còn lại có thể làm vết bỏng nặng thêm.'),
 (27, 'Cơ thể người', 2, 'Vì sao trẻ em nên tắm nắng hợp lí vào buổi sáng?', 'Ánh nắng giúp da tổng hợp vitamin D, cần cho hấp thụ calcium', 'Ánh nắng cung cấp calcium cho xương', 'Ánh nắng làm tăng nhóm máu', 'Ánh nắng thay thế được bữa ăn', 'Thiếu vitamin D làm cơ thể khó hấp thụ calcium, có thể gây còi xương.'),
 (28, 'Cơ thể người', 3, 'Tim một người đập $75$ lần mỗi phút, mỗi lần đẩy ra $70$ mL máu. Lượng máu tim đẩy đi trong một phút là', '$5{,}25$ lít', '$52{,}5$ lít', '$1{,}07$ lít', '$4{,}9$ lít', '$75 \cdot 70 = 5250$ mL $= 5{,}25$ lít.'),
 (29, 'Cơ thể người', 3, 'Khi vận động mạnh, nhịp thở và nhịp tim đều tăng để', 'cung cấp đủ oxygen cho cơ và thải carbon dioxide nhanh hơn', 'làm giảm nhu cầu năng lượng của cơ', 'giữ lại carbon dioxide trong máu', 'giảm lượng máu tới cơ', 'Cơ hoạt động mạnh cần nhiều năng lượng nên hô hấp tế bào tăng.'),
 (30, 'Cơ thể người', 3, 'Một người có nhóm máu A cần truyền hồng cầu. Người cho phù hợp có nhóm máu', 'A hoặc O', 'chỉ AB', 'B hoặc O', 'A hoặc AB', 'Người nhóm máu A có kháng thể chống B nên không nhận được hồng cầu nhóm B và AB (xét riêng hệ ABO).'),
 (31, 'Di truyền', 1, 'Người đặt nền móng cho di truyền học với thí nghiệm trên đậu hà lan là', 'Mendel', 'Darwin', 'Morgan', 'Pasteur', 'Gregor Mendel tìm ra các quy luật di truyền cơ bản từ thí nghiệm lai đậu hà lan.'),
 (32, 'Di truyền', 1, 'Bộ nhiễm sắc thể lưỡng bội của người là', '$2n = 46$', '$2n = 23$', '$2n = 48$', '$2n = 44$', 'Tế bào sinh dưỡng của người có $23$ cặp nhiễm sắc thể.'),
 (33, 'Di truyền', 1, 'Cặp nhiễm sắc thể giới tính của nam giới là', 'XY', 'XX', 'YY', 'XO', 'Nữ giới có cặp XX, nam giới có cặp XY.'),
 (34, 'Di truyền', 1, 'Bốn loại nucleotide cấu tạo nên DNA là', 'A, T, G, C', 'A, U, G, C', 'A, T, U, G', 'T, U, G, C', 'RNA có U thay cho T.'),
 (35, 'Di truyền', 1, 'Kiểu gene nào sau đây là đồng hợp trội?', 'AA', 'Aa', 'aa', 'Ab', 'Đồng hợp trội gồm hai allele trội giống nhau.'),
 (36, 'Di truyền', 2, 'Trên một mạch DNA có trình tự 5''-ATGC-3''. Trình tự mạch bổ sung viết theo chiều 3'' đến 5'' là', '3''-TACG-5''', '3''-ATGC-5''', '3''-UACG-5''', '3''-GCAT-5''', 'A liên kết với T, G liên kết với C.'),
 (37, 'Di truyền', 2, 'Cho cây đậu Aa tự thụ phấn. Tỉ lệ kiểu gene ở đời con là', '$1$ AA : $2$ Aa : $1$ aa', '$3$ AA : $1$ aa', '$1$ Aa : $1$ aa', '$1$ AA : $1$ Aa', 'Mỗi bên cho hai loại giao tử A và a với tỉ lệ bằng nhau.'),
 (38, 'Di truyền', 2, 'Lai cây thân cao Aa với cây thân thấp aa, biết A (cao) trội hoàn toàn so với a. Tỉ lệ kiểu hình đời con là', '$1$ cao : $1$ thấp', '$3$ cao : $1$ thấp', 'toàn cao', 'toàn thấp', 'Đời con gồm $\frac{1}{2}$ Aa và $\frac{1}{2}$ aa. Đây là phép lai phân tích.'),
 (39, 'Di truyền', 2, 'Kết quả của giảm phân từ một tế bào mẹ $2n$ là', 'bốn tế bào con có bộ nhiễm sắc thể $n$', 'hai tế bào con có bộ nhiễm sắc thể $2n$', 'bốn tế bào con có bộ nhiễm sắc thể $2n$', 'hai tế bào con có bộ nhiễm sắc thể $n$', 'Nhiễm sắc thể nhân đôi một lần nhưng tế bào phân chia hai lần.'),
 (40, 'Di truyền', 2, 'Hội chứng Down ở người do', 'có ba nhiễm sắc thể số $21$', 'thiếu một nhiễm sắc thể số $21$', 'có ba nhiễm sắc thể giới tính', 'đột biến gene trên nhiễm sắc thể X', 'Người mắc hội chứng Down có $47$ nhiễm sắc thể trong tế bào sinh dưỡng.'),
 (41, 'Di truyền', 2, 'Xác suất sinh con gái trong mỗi lần sinh về lí thuyết là', '$\frac{1}{2}$', '$\frac{1}{4}$', '$\frac{3}{4}$', '$1$', 'Bố cho hai loại tinh trùng X và Y với tỉ lệ bằng nhau, mẹ chỉ cho trứng X.'),
 (42, 'Di truyền', 2, 'Phân tử mang thông tin từ gene đến ribosome để tổng hợp protein là', 'mRNA', 'tRNA', 'rRNA', 'DNA', 'mRNA được phiên mã từ gene rồi ra ribosome làm khuôn dịch mã.'),
 (43, 'Di truyền', 3, 'Hai người da bình thường sinh con đầu lòng bị bạch tạng (do allele lặn a trên nhiễm sắc thể thường). Xác suất con tiếp theo bị bệnh là', '$\frac{1}{4}$', '$\frac{1}{2}$', '$\frac{3}{4}$', '$0$', 'Con đầu có kiểu gene aa nên bố mẹ đều là Aa, xác suất sinh con aa ở mỗi lần là $\frac{1}{2} \cdot \frac{1}{2}$.'),
 (44, 'Di truyền', 3, 'Một đoạn DNA có $3000$ nucleotide, trong đó A $= 900$. Số nucleotide loại G là', '$600$', '$900$', '$1200$', '$2100$', '$A + G = 1500$ nên $G = 1500 - 900 = 600$.'),
 (45, 'Di truyền', 3, 'Cho cây AaBb tự thụ phấn, hai cặp gene phân li độc lập, trội hoàn toàn. Tỉ lệ cây có kiểu hình lặn về cả hai tính trạng là', '$\frac{1}{16}$', '$\frac{1}{4}$', '$\frac{3}{16}$', '$\frac{9}{16}$', '$\frac{1}{4}$ aa nhân $\frac{1}{4}$ bb bằng $\frac{1}{16}$.'),
 (46, 'Sinh thái', 2, 'Hươu và nai cùng ăn cỏ trên một đồng cỏ hẹp, khi cỏ khan hiếm giữa chúng có quan hệ', 'cạnh tranh', 'cộng sinh', 'kí sinh', 'hội sinh', 'Hai loài cùng tranh một nguồn thức ăn có hạn nên cả hai đều bị ảnh hưởng.'),
 (47, 'Sinh thái', 1, 'Trong một chuỗi thức ăn, sinh vật sản xuất thường là', 'thực vật', 'động vật ăn cỏ', 'động vật ăn thịt', 'nấm', 'Thực vật tự tổng hợp chất hữu cơ nhờ quang hợp.'),
 (48, 'Sinh thái', 1, 'Nhân tố nào sau đây là nhân tố vô sinh?', 'Ánh sáng', 'Cỏ', 'Sâu bọ', 'Vi khuẩn', 'Nhân tố vô sinh là các yếu tố không sống của môi trường.'),
 (49, 'Sinh thái', 1, 'Tập hợp các cá thể cùng loài, sống trong cùng một khu vực, vào một thời điểm và có khả năng sinh sản tạo con cháu là', 'quần thể', 'quần xã', 'hệ sinh thái', 'sinh quyển', 'Quần xã gồm nhiều quần thể thuộc các loài khác nhau.'),
 (50, 'Sinh thái', 1, 'Nhóm sinh vật phân giải xác chết và chất thải là', 'vi khuẩn và nấm', 'cây xanh', 'chim ăn thịt', 'thú ăn cỏ', 'Chúng biến chất hữu cơ thành chất vô cơ trả lại môi trường.'),
 (51, 'Sinh thái', 1, 'Khí nào là nguyên nhân chính làm tăng hiệu ứng nhà kính do hoạt động của con người?', 'Carbon dioxide', 'Oxygen', 'Nitrogen', 'Argon', 'Đốt nhiên liệu hóa thạch và phá rừng làm tăng lượng $\text{CO}_2$ trong khí quyển.'),
 (52, 'Sinh thái', 2, 'Trong chuỗi thức ăn: cỏ, châu chấu, ếch, rắn, sinh vật tiêu thụ bậc hai là', 'ếch', 'châu chấu', 'rắn', 'cỏ', 'Châu chấu ăn cỏ là sinh vật tiêu thụ bậc một, ếch ăn châu chấu là bậc hai.'),
 (53, 'Sinh thái', 2, 'Địa y gồm nấm và tảo (hoặc vi khuẩn lam) sống cùng nhau, cả hai cùng có lợi. Đây là quan hệ', 'cộng sinh', 'kí sinh', 'cạnh tranh', 'hội sinh', 'Nấm hút nước và muối khoáng, tảo quang hợp tạo chất hữu cơ cho cả hai.'),
 (54, 'Sinh thái', 2, 'Giun đũa sống trong ruột người là quan hệ', 'kí sinh', 'cộng sinh', 'hội sinh', 'hợp tác', 'Giun lấy chất dinh dưỡng của người và gây hại cho người.'),
 (55, 'Sinh thái', 2, 'Nếu số lượng rắn trong một cánh đồng giảm mạnh, số lượng chuột ngay sau đó thường', 'tăng', 'giảm', 'không đổi', 'bằng không', 'Rắn ăn chuột, mất vật ăn thịt thì chuột sinh sôi nhiều hơn.'),
 (56, 'Sinh thái', 2, 'Biện pháp nào góp phần bảo vệ đa dạng sinh học?', 'Lập khu bảo tồn thiên nhiên', 'Săn bắt động vật hoang dã', 'Đốt rừng làm nương rẫy', 'Thả sinh vật ngoại lai ra tự nhiên', 'Khu bảo tồn giữ môi trường sống của các loài. Ba việc còn lại làm giảm đa dạng sinh học.'),
 (57, 'Sinh thái', 2, 'Cá rô phi ở Việt Nam sống được trong khoảng $5{,}6\,^\circ\text{C}$ đến $42\,^\circ\text{C}$. Khoảng này gọi là', 'giới hạn sinh thái về nhiệt độ', 'khoảng thuận lợi', 'điểm gây chết', 'ổ sinh thái', 'Ngoài khoảng này cá không tồn tại được. Khoảng thuận lợi hẹp hơn và nằm bên trong.'),
 (58, 'Sinh thái', 3, 'Sinh vật sản xuất tích lũy $12\,000$ kcal. Mỗi bậc sau nhận được $10\%$ năng lượng của bậc trước. Sinh vật tiêu thụ bậc hai nhận được', '$120$ kcal', '$1200$ kcal', '$12$ kcal', '$2400$ kcal', 'Bậc một nhận $1200$ kcal, bậc hai nhận $120$ kcal.'),
 (59, 'Sinh thái', 3, 'Vì sao chuỗi thức ăn trong tự nhiên thường không quá dài?', 'Năng lượng bị mất phần lớn qua mỗi bậc dinh dưỡng', 'Sinh vật ở cuối chuỗi quá nhỏ', 'Sinh vật sản xuất không đủ loài', 'Các loài không ăn lẫn nhau', 'Phần lớn năng lượng mất qua hô hấp và chất thải nên bậc cao nhận được rất ít.'),
 (60, 'Sinh thái', 3, 'Khu đất rộng $50$ m² có $400$ cây cải. Mật độ của quần thể cải là', '$8$ cây/m²', '$80$ cây/m²', '$0{,}125$ cây/m²', '$20$ cây/m²', 'Mật độ bằng số cá thể chia cho diện tích: $400 : 50 = 8$.');

INSERT INTO questions (id, subject_code, level_code, grade, topic_id, topic, difficulty, content, option_a, option_b, option_c, option_d, correct,
                       explanation, source, origin, status, created_by)
SELECT ('20000000-0000-0000-0000-' || lpad((62000 + q.n)::text, 12, '0'))::uuid, 'SINH', 'THCS', t.grade, t.id, t.name, q.difficulty, q.content,
       o.a[1], o.a[2], o.a[3], o.a[4], substr('ABCD', q.n % 4 + 1, 1), q.explanation, 'Câu mẫu do AI soạn, chờ duyệt', 'AI', 'PENDING',
       '00000000-0000-0000-0000-000000000001'
FROM demo_questions q
CROSS JOIN LATERAL (SELECT CASE q.n % 4 WHEN 0 THEN ARRAY[ok, w1, w2, w3] WHEN 1 THEN ARRAY[w1, ok, w2, w3]
                                        WHEN 2 THEN ARRAY[w1, w2, ok, w3] ELSE ARRAY[w1, w2, w3, ok] END AS a) o
JOIN LATERAL (SELECT coalesce(m.id, x.id) AS id, coalesce(m.name, x.name) AS name, coalesce(m.grade, x.grade) AS grade
              FROM topics x LEFT JOIN topics m ON m.id = x.merged_into
              WHERE x.subject_code = 'SINH' AND x.level_code = 'THCS' AND topic_key(x.name) = topic_key(q.topic) LIMIT 1) t ON true
ON CONFLICT (id) DO NOTHING;

DROP TABLE demo_questions;
