-- 60 self-written questions, VAN TIEU_HOC. Written with AI and not reviewed by a person yet, so they wait as PENDING: only an admin's
-- approval lets an exam use them (P16, P17). Fixed ids, kept by demo/reset.sql. Safe to run again; rows edited in the app stay.
DROP TABLE IF EXISTS demo_questions;
CREATE TEMP TABLE demo_questions (n int, topic text, difficulty int, content text, ok text, w1 text, w2 text, w3 text, explanation text);
INSERT INTO demo_questions VALUES
 (1, 'Đọc hiểu', 1, 'Đọc: "Sáng nay, Lan dậy sớm tưới cây giúp mẹ." Lan dậy sớm để làm gì?', 'Tưới cây', 'Nấu cơm', 'Đi chợ', 'Quét nhà', 'Trong câu có cụm từ "tưới cây giúp mẹ".'),
 (2, 'Đọc hiểu', 1, 'Đọc: "Chú mèo mướp nằm cuộn tròn bên bếp lửa." Chú mèo nằm ở đâu?', 'Bên bếp lửa', 'Trên mái nhà', 'Dưới gốc cây', 'Ngoài sân', 'Cụm từ "bên bếp lửa" trả lời câu hỏi Ở đâu.'),
 (3, 'Đọc hiểu', 1, 'Đọc: "Trời mưa to nên cả lớp ở lại trong phòng học." Vì sao cả lớp ở lại trong phòng?', 'Vì trời mưa to', 'Vì trời nắng', 'Vì đến giờ kiểm tra', 'Vì cô giáo ốm', 'Từ "nên" cho biết phần đứng trước là nguyên nhân.'),
 (4, 'Đọc hiểu', 1, 'Câu tục ngữ "Ăn quả nhớ kẻ trồng cây" khuyên chúng ta điều gì?', 'Biết ơn người đã giúp mình', 'Trồng thật nhiều cây', 'Ăn nhiều trái cây', 'Không hái quả xanh', 'Quả và người trồng cây là hình ảnh nói về thành quả và người tạo ra nó.'),
 (5, 'Đọc hiểu', 1, 'Trong truyện cổ tích Tấm Cám, ai là người hiền lành, chăm chỉ?', 'Tấm', 'Cám', 'Dì ghẻ', 'Nhà vua', 'Tấm chăm chỉ, thật thà nhưng bị mẹ con Cám đối xử tệ.'),
 (6, 'Đọc hiểu', 2, 'Đọc: "Ông cụ chống gậy qua đường. Minh chạy lại, nắm tay ông và dắt ông sang." Minh là người như thế nào?', 'Tốt bụng, biết giúp đỡ người già', 'Nhút nhát', 'Hay đùa nghịch', 'Lười biếng', 'Việc nắm tay dắt ông cụ qua đường cho thấy Minh biết quan tâm người khác.'),
 (7, 'Đọc hiểu', 2, 'Đọc: "Mùa xuân, cây bàng nảy lộc. Mùa hè, lá xanh um. Mùa thu, lá chuyển đỏ. Mùa đông, cây trụi lá." Lá bàng chuyển đỏ vào mùa nào?', 'Mùa thu', 'Mùa xuân', 'Mùa hè', 'Mùa đông', 'Bài viết có câu "Mùa thu, lá chuyển đỏ".'),
 (8, 'Đọc hiểu', 2, 'Truyện ngụ ngôn "Rùa và Thỏ" khuyên chúng ta điều gì?', 'Kiên trì, không chủ quan', 'Phải chạy thật nhanh', 'Nên ngủ nhiều', 'Không nên thi chạy', 'Thỏ chạy nhanh nhưng chủ quan nên thua, Rùa chậm mà kiên trì nên thắng.'),
 (9, 'Đọc hiểu', 2, 'Đọc: "Hà có $5$ quyển truyện. Bạn cho Nam mượn $2$ quyển và chưa lấy lại." Lúc này ở chỗ Hà có mấy quyển truyện?', '$3$ quyển', '$5$ quyển', '$7$ quyển', '$2$ quyển', '$5 - 2 = 3$ quyển.'),
 (10, 'Đọc hiểu', 2, 'Đọc: "Những hạt sương long lanh như những viên ngọc nhỏ." Hạt sương được so sánh với gì?', 'Những viên ngọc nhỏ', 'Những ngôi sao', 'Những giọt mưa', 'Những bông hoa', 'Từ "như" nối hai vật được so sánh: hạt sương và viên ngọc nhỏ.'),
 (11, 'Đọc hiểu', 2, 'Đọc: "Bà ngoại ở quê. Hè nào em cũng về thăm bà. Bà thường kể chuyện cổ tích cho em nghe." Đoạn văn nói chủ yếu về', 'tình cảm của em với bà ngoại', 'cảnh đồng quê', 'một câu chuyện cổ tích', 'kì nghỉ hè ở biển', 'Các câu đều nói về bà và những lần em về thăm bà.'),
 (12, 'Đọc hiểu', 3, 'Đọc: "Con kiến nhỏ tha hạt gạo to hơn mình. Nó ngã, đứng dậy, lại tha tiếp." Hành động của kiến cho thấy điều gì?', 'Sự kiên nhẫn, không bỏ cuộc', 'Sự tham lam', 'Sự nóng vội', 'Sự sợ hãi', 'Kiến ngã rồi vẫn đứng dậy làm tiếp, đó là sự kiên nhẫn.'),
 (13, 'Đọc hiểu', 3, 'Đọc: "Nam làm vỡ lọ hoa. Bạn định im lặng, nhưng rồi vào xin lỗi mẹ. Mẹ xoa đầu Nam." Vì sao mẹ xoa đầu Nam?', 'Vì Nam dũng cảm nhận lỗi', 'Vì Nam làm vỡ lọ hoa', 'Vì Nam im lặng', 'Vì lọ hoa đã cũ', 'Mẹ khen Nam vì biết nhận lỗi, không giấu việc mình làm.'),
 (14, 'Đọc hiểu', 3, 'Câu "Một con ngựa đau, cả tàu bỏ cỏ" nói về điều gì?', 'Tình thương yêu, chia sẻ trong tập thể', 'Cách chăm sóc ngựa', 'Ngựa không thích ăn cỏ', 'Phải làm việc chăm chỉ', 'Cả đàn ngựa không ăn khi một con bị đau, ý nói mọi người trong một tập thể biết thương nhau.'),
 (15, 'Đọc hiểu', 3, 'Đọc: "Bầu trời xám xịt. Gió thổi mạnh. Lũ kiến vội vàng chạy về tổ." Điều gì sắp xảy ra?', 'Trời sắp mưa', 'Trời sắp nắng to', 'Trời sắp sáng', 'Trời sắp có tuyết', 'Mây xám, gió mạnh và kiến về tổ là các dấu hiệu trời sắp mưa.'),
 (16, 'Chính tả', 1, 'Từ nào viết đúng chính tả?', 'nghỉ ngơi', 'ngỉ ngơi', 'nghỉ nghơi', 'ngỉ nghơi', 'Viết ngh trước i, e, ê và viết ng trước các chữ còn lại.'),
 (17, 'Chính tả', 1, 'Từ nào viết đúng chính tả?', 'con kiến', 'con ciến', 'con qiến', 'kon kiến', 'Âm "cờ" viết là k khi đứng trước i, e, ê.'),
 (18, 'Chính tả', 1, 'Điền vào chỗ trống: quả ...uối', 'ch', 'tr', 't', 'c', 'Từ viết đúng là "quả chuối".'),
 (19, 'Chính tả', 1, 'Tên riêng nào viết hoa đúng?', 'Nguyễn Thị Lan', 'nguyễn thị Lan', 'Nguyễn thị lan', 'nguyễn Thị Lan', 'Tên người Việt Nam viết hoa chữ cái đầu của tất cả các tiếng.'),
 (20, 'Chính tả', 1, 'Điền vào chỗ trống: "Mẹ ... đi chợ về."', 'vừa', 'dừa', 'vưa', 'vữa', '"Vừa" chỉ việc mới xảy ra. "Dừa" là tên một loại cây.'),
 (21, 'Chính tả', 2, 'Từ nào viết SAI chính tả?', 'xung sướng', 'sung túc', 'xung quanh', 'bổ sung', 'Từ viết đúng là "sung sướng".'),
 (22, 'Chính tả', 2, 'Điền "dành" hoặc "giành" vào câu: "Em ... tiền tiết kiệm để mua sách."', 'dành', 'giành', 'rành', 'danh', '"Dành" là để riêng cho một việc. "Giành" là cố lấy về cho mình, ví dụ giành chiến thắng.'),
 (23, 'Chính tả', 2, 'Nhóm từ nào viết đúng chính tả tất cả?', 'chăm chỉ, trong trẻo, trồng trọt', 'trăm chỉ, trong trẻo, trồng trọt', 'chăm chỉ, chong chẻo, trồng trọt', 'chăm chỉ, trong trẻo, chồng chọt', 'Các từ đúng là chăm chỉ (ch), trong trẻo (tr) và trồng trọt (tr).'),
 (24, 'Chính tả', 2, 'Điền vào chỗ trống: "Bé vẽ bức ... rất đẹp."', 'tranh', 'chanh', 'chành', 'trang', '"Bức tranh" là hình vẽ, còn "chanh" là một loại quả.'),
 (25, 'Chính tả', 2, 'Tên địa lí nước ngoài nào viết đúng theo cách phiên âm có gạch nối?', 'Lốt Ăng-giơ-lét', 'lốt ăng-giơ-lét', 'Lốt ăng-Giơ-lét', 'Lốt Ăng-Giơ-Lét', 'Viết hoa chữ cái đầu của mỗi bộ phận tên, các tiếng trong một bộ phận nối bằng gạch nối.'),
 (26, 'Chính tả', 2, 'Từ nào có dấu thanh đặt đúng?', 'nghĩ ngợi', 'nghỉ ngợi', 'nghị ngợi', 'nghì ngợi', '"Nghĩ ngợi" là suy nghĩ nhiều, viết dấu ngã. "Nghỉ" với dấu hỏi có nghĩa là nghỉ ngơi.'),
 (27, 'Chính tả', 2, 'Điền "xôi" hoặc "sôi": "Nước đã ..., mẹ pha trà."', 'sôi', 'xôi', 'sồi', 'xối', 'Nước sôi viết với s. "Xôi" là món ăn nấu từ gạo nếp.'),
 (28, 'Chính tả', 2, 'Cuối câu "Bạn tên là gì" cần đặt dấu câu nào?', 'Dấu chấm hỏi', 'Dấu chấm', 'Dấu phẩy', 'Dấu hai chấm', 'Đây là câu dùng để hỏi nên kết thúc bằng dấu chấm hỏi.'),
 (29, 'Chính tả', 3, 'Câu nào viết đúng chính tả tất cả các từ?', 'Dòng sông chảy lững lờ.', 'Dòng xông chảy lững lờ.', 'Giòng sông trảy lững lờ.', 'Dòng sông chảy nững nờ.', 'Các từ đúng là dòng, sông, chảy và lững lờ.'),
 (30, 'Chính tả', 3, 'Điền lần lượt vào câu: "Anh ấy ... dụng mọi ... gian để đọc sách."', 'sử – thời', 'xử – thời', 'sử – thơi', 'xử – thơi', '"Sử dụng" viết với s, còn "xử" dùng trong xử lí, xử sự. "Thời gian" viết dấu huyền.'),
 (31, 'Luyện từ và câu', 1, 'Từ nào chỉ hoạt động?', 'chạy', 'bàn', 'đẹp', 'xanh', '"Chạy" là động từ. "Bàn" là danh từ, "đẹp" và "xanh" là tính từ.'),
 (32, 'Luyện từ và câu', 1, 'Từ trái nghĩa với "cao" là', 'thấp', 'to', 'dài', 'rộng', 'Cao và thấp là hai từ có nghĩa trái ngược nhau.'),
 (33, 'Luyện từ và câu', 1, 'Từ đồng nghĩa với "chăm chỉ" là', 'siêng năng', 'lười biếng', 'nhanh nhẹn', 'vui vẻ', 'Chăm chỉ và siêng năng đều chỉ người cố gắng làm việc đều đặn.'),
 (34, 'Luyện từ và câu', 1, 'Câu "Bạn Hoa là học sinh giỏi." thuộc mẫu câu nào?', 'Ai là gì?', 'Ai làm gì?', 'Ai thế nào?', 'Ở đâu?', 'Phần sau từ "là" giới thiệu Hoa là ai.'),
 (35, 'Luyện từ và câu', 1, 'Trong câu "Đàn chim bay về tổ.", từ nào là danh từ?', 'chim', 'bay', 'về', 'nhanh', '"Chim" chỉ con vật nên là danh từ. "Bay" và "về" là động từ.'),
 (36, 'Luyện từ và câu', 2, 'Bộ phận trả lời câu hỏi "Khi nào?" trong câu "Buổi sáng, em tập thể dục." là', 'Buổi sáng', 'em', 'tập', 'thể dục', '"Buổi sáng" là trạng ngữ chỉ thời gian.'),
 (37, 'Luyện từ và câu', 2, 'Từ nào là từ láy?', 'lung linh', 'nhà cửa', 'sách vở', 'quần áo', '"Lung linh" lặp lại phụ âm đầu l. Ba từ còn lại là từ ghép.'),
 (38, 'Luyện từ và câu', 2, 'Câu nào có hình ảnh nhân hóa?', 'Ông mặt trời thức dậy, mỉm cười với em.', 'Mặt trời mọc ở phía đông.', 'Mặt trời tròn như cái đĩa.', 'Hôm nay trời nắng.', 'Mặt trời được gọi là "ông" và biết thức dậy, mỉm cười như người.'),
 (39, 'Luyện từ và câu', 2, 'Chủ ngữ trong câu "Những bông hoa cúc nở vàng rực." là', 'Những bông hoa cúc', 'nở', 'vàng rực', 'Những bông', 'Chủ ngữ trả lời câu hỏi "Cái gì nở vàng rực?".'),
 (40, 'Luyện từ và câu', 2, 'Chọn cặp từ nối phù hợp: "... trời mưa to ... chúng em vẫn đi học đúng giờ."', 'Tuy – nhưng', 'Vì – nên', 'Nếu – thì', 'Không những – mà còn', 'Hai vế có ý trái ngược nhau nên dùng Tuy – nhưng.'),
 (41, 'Luyện từ và câu', 2, 'Từ "chân" trong câu nào mang nghĩa gốc?', 'Em bé bị đau chân.', 'Chân bàn làm bằng gỗ.', 'Mặt trời lặn ở phía chân trời.', 'Ngôi nhà nằm dưới chân núi.', 'Nghĩa gốc của "chân" là bộ phận của cơ thể dùng để đi, đứng.'),
 (42, 'Luyện từ và câu', 2, 'Dấu hai chấm trong câu "Mẹ mua: rau, cá và trứng." dùng để', 'báo hiệu phần liệt kê', 'kết thúc câu', 'hỏi mẹ mua gì', 'thể hiện sự ngạc nhiên', 'Sau dấu hai chấm là danh sách các thứ mẹ mua.'),
 (43, 'Luyện từ và câu', 3, 'Câu nào là câu ghép?', 'Gió thổi mạnh và lá rơi đầy sân.', 'Gió thổi rất mạnh.', 'Lá vàng rơi đầy sân trường.', 'Buổi chiều, gió thổi nhẹ trên cánh đồng.', 'Câu có hai vế "Gió thổi mạnh" và "lá rơi đầy sân", mỗi vế có chủ ngữ, vị ngữ riêng.'),
 (44, 'Luyện từ và câu', 3, 'Từ nào KHÔNG cùng nhóm nghĩa với các từ còn lại: bao la, mênh mông, bát ngát, tí hon?', 'tí hon', 'bao la', 'mênh mông', 'bát ngát', 'Ba từ còn lại chỉ sự rộng lớn, còn "tí hon" chỉ sự nhỏ bé.'),
 (45, 'Luyện từ và câu', 3, 'Hai từ "đá" trong câu "Em đá bóng cạnh tảng đá." là', 'từ đồng âm', 'từ đồng nghĩa', 'từ trái nghĩa', 'từ nhiều nghĩa', 'Hai từ phát âm giống nhau nhưng một từ là hành động, một từ là vật, nghĩa không liên quan.'),
 (46, 'Tập làm văn', 2, 'Trong bài văn tả con vật, câu nào nêu được tình cảm của người viết?', 'Em coi chú chó Vàng như người bạn nhỏ trong nhà.', 'Chú chó có bốn chân.', 'Chú chó có bộ lông màu vàng.', 'Tai chú chó luôn vểnh lên.', 'Ba câu còn lại chỉ tả hình dáng, còn câu này cho thấy sự gắn bó với con vật.'),
 (47, 'Tập làm văn', 1, 'Một bài văn thường gồm mấy phần chính?', '$3$ phần', '$2$ phần', '$4$ phần', '$5$ phần', 'Ba phần là mở bài, thân bài và kết bài.'),
 (48, 'Tập làm văn', 1, 'Khi viết thư cho bạn, phần đầu thư thường ghi', 'nơi viết, ngày tháng và lời chào', 'lời chúc và chữ kí', 'tên người nhận ở cuối trang', 'lời kết bài', 'Lời chúc, lời hứa hẹn và chữ kí nằm ở phần cuối thư.'),
 (49, 'Tập làm văn', 1, 'Trong bài văn tả con mèo, chi tiết nào phù hợp?', 'Bộ lông mượt, đôi tai nhỏ vểnh lên', 'Đôi cánh dài, bay rất cao', 'Thân cây to, vỏ xù xì', 'Bốn bánh lăn trên đường', 'Các chi tiết khác tả chim, cây và xe.'),
 (50, 'Tập làm văn', 1, 'Phần mở bài của bài văn tả cây cối dùng để', 'giới thiệu cây định tả', 'tả từng bộ phận của cây', 'nêu cảm nghĩ cuối cùng', 'kể một câu chuyện dài', 'Phần thân bài mới tả từng bộ phận, phần kết bài nêu cảm nghĩ.'),
 (51, 'Tập làm văn', 1, 'Em làm hỏng đồ chơi của bạn. Em nên nói câu nào?', 'Mình xin lỗi, để mình sửa lại giúp bạn nhé.', 'Đồ chơi của bạn xấu quá.', 'Không phải việc của mình.', 'Bạn tự sửa đi.', 'Khi làm sai cần xin lỗi và tìm cách sửa.'),
 (52, 'Tập làm văn', 2, 'Trình tự nào phù hợp khi tả một người?', 'Ngoại hình, tính tình, hoạt động', 'Kết bài, thân bài, mở bài', 'Hoạt động, lời chào, chữ kí', 'Rễ, thân, lá', 'Người viết thường tả hình dáng bên ngoài, rồi tới tính tình và việc làm.'),
 (53, 'Tập làm văn', 2, 'Câu nào phù hợp làm câu mở đoạn cho đoạn văn tả cánh đồng lúa chín?', 'Vào mùa gặt, cánh đồng quê em như tấm thảm vàng.', 'Em rất thích ăn kem.', 'Bố em lái xe rất giỏi.', 'Lớp em có ba mươi bạn.', 'Câu mở đoạn cần giới thiệu đúng cảnh được tả.'),
 (54, 'Tập làm văn', 2, 'Trong bài văn kể chuyện, phần nào kể diễn biến của câu chuyện?', 'Thân bài', 'Mở bài', 'Kết bài', 'Tên bài', 'Mở bài giới thiệu câu chuyện, kết bài nêu kết thúc và cảm nghĩ.'),
 (55, 'Tập làm văn', 2, 'Khi viết đơn xin nghỉ học, nội dung bắt buộc phải có là', 'lí do và thời gian xin nghỉ', 'kể một câu chuyện vui', 'tả ngôi trường', 'danh sách bạn trong lớp', 'Người nhận đơn cần biết em nghỉ vì sao và nghỉ khi nào.'),
 (56, 'Tập làm văn', 2, 'Câu văn nào tả cảnh sinh động nhất?', 'Nắng sớm rót mật vàng óng lên những tán lá.', 'Trời có nắng.', 'Lá cây có màu xanh.', 'Buổi sáng có mặt trời.', 'Câu này dùng từ gợi hình ảnh và màu sắc: rót mật, vàng óng.'),
 (57, 'Tập làm văn', 2, 'Để viết bài văn tả cảnh tốt, trước tiên em cần', 'quan sát kĩ cảnh định tả', 'viết ngay phần kết bài', 'chép bài văn mẫu', 'viết thật dài', 'Quan sát kĩ giúp em tìm được những chi tiết riêng của cảnh.'),
 (58, 'Tập làm văn', 3, 'Sắp xếp các câu thành đoạn văn: (1) Em nhặt lên và mang đến phòng bảo vệ. (2) Trên đường đi học, em thấy một chiếc ví. (3) Bác bảo vệ khen em thật thà.', '(2), (1), (3)', '(1), (2), (3)', '(3), (2), (1)', '(2), (3), (1)', 'Thấy ví trước, rồi mang đến phòng bảo vệ và cuối cùng được khen.'),
 (59, 'Tập làm văn', 3, 'Câu nào lạc ý trong đoạn: "(1) Chú gà trống có bộ lông rực rỡ. (2) Mào chú đỏ chót. (3) Hôm qua em được điểm mười. (4) Sáng nào chú cũng gáy vang."?', 'Câu (3)', 'Câu (1)', 'Câu (2)', 'Câu (4)', 'Đoạn văn tả gà trống, còn câu (3) nói về điểm của em.'),
 (60, 'Tập làm văn', 3, 'Kết bài nào là kết bài mở rộng cho bài văn tả cây phượng?', 'Mỗi lần thấy hoa phượng nở, em lại nhớ thầy cô, bạn bè và tự hứa sẽ chăm sóc cây.', 'Em rất thích cây phượng.', 'Cây phượng ở sân trường em.', 'Hoa phượng có màu đỏ.', 'Kết bài mở rộng nêu thêm suy nghĩ, liên hệ hoặc việc làm của người viết.');

INSERT INTO questions (id, subject_code, level_code, grade, topic_id, topic, difficulty, content, option_a, option_b, option_c, option_d, correct,
                       explanation, source, origin, status, created_by)
SELECT ('20000000-0000-0000-0000-' || lpad((21000 + q.n)::text, 12, '0'))::uuid, 'VAN', 'TIEU_HOC', t.grade, t.id, t.name, q.difficulty, q.content,
       o.a[1], o.a[2], o.a[3], o.a[4], substr('ABCD', q.n % 4 + 1, 1), q.explanation, 'Câu mẫu do AI soạn, chờ duyệt', 'AI', 'PENDING',
       '00000000-0000-0000-0000-000000000001'
FROM demo_questions q
CROSS JOIN LATERAL (SELECT CASE q.n % 4 WHEN 0 THEN ARRAY[ok, w1, w2, w3] WHEN 1 THEN ARRAY[w1, ok, w2, w3]
                                        WHEN 2 THEN ARRAY[w1, w2, ok, w3] ELSE ARRAY[w1, w2, w3, ok] END AS a) o
JOIN LATERAL (SELECT coalesce(m.id, x.id) AS id, coalesce(m.name, x.name) AS name, coalesce(m.grade, x.grade) AS grade
              FROM topics x LEFT JOIN topics m ON m.id = x.merged_into
              WHERE x.subject_code = 'VAN' AND x.level_code = 'TIEU_HOC' AND topic_key(x.name) = topic_key(q.topic) LIMIT 1) t ON true
ON CONFLICT (id) DO NOTHING;

DROP TABLE demo_questions;
