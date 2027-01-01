-- 63 self-written questions, TOAN THPT. Written with AI and not reviewed by a person yet, so they wait as PENDING: only an admin's
-- approval lets an exam use them (P16, P17). Fixed ids, kept by demo/reset.sql. Safe to run again; rows edited in the app stay.
DROP TABLE IF EXISTS demo_questions;
CREATE TEMP TABLE demo_questions (n int, topic text, difficulty int, content text, ok text, w1 text, w2 text, w3 text, explanation text);
INSERT INTO demo_questions VALUES
 (1, 'Hàm số và đồ thị', 1, 'Tập xác định của hàm số $y = \frac{1}{x - 4}$ là', '$\mathbb{R} \setminus \{4\}$', '$\mathbb{R}$', '$(4; +\infty)$', '$\mathbb{R} \setminus \{-4\}$', 'Mẫu số phải khác $0$, nên $x \ne 4$.'),
 (2, 'Hàm số và đồ thị', 1, 'Đồ thị hàm số $y = x^2 - 6x + 5$ có trục đối xứng là đường thẳng', '$x = 3$', '$x = -3$', '$x = 6$', '$y = 3$', 'Trục đối xứng của parabol là $x = -\frac{b}{2a} = \frac{6}{2} = 3$.'),
 (3, 'Hàm số và đồ thị', 1, 'Điểm nào sau đây thuộc đồ thị hàm số $y = 2x^2 - 1$?', '$(2; 7)$', '$(2; 3)$', '$(-1; -3)$', '$(0; 1)$', 'Thay $x = 2$: $y = 2 \cdot 4 - 1 = 7$.'),
 (4, 'Hàm số và đồ thị', 2, 'Tọa độ đỉnh của parabol $y = -x^2 + 4x + 1$ là', '$(2; 5)$', '$(-2; -11)$', '$(4; 1)$', '$(2; 13)$', 'Hoành độ đỉnh là $x = \frac{-4}{2 \cdot (-1)} = 2$, tung độ là $-4 + 8 + 1 = 5$.'),
 (5, 'Hàm số và đồ thị', 2, 'Tập xác định của hàm số $y = \sqrt{6 - 2x}$ là', '$(-\infty; 3]$', '$[3; +\infty)$', '$(-\infty; 3)$', '$(-\infty; -3]$', 'Cần $6 - 2x \ge 0$, tức là $x \le 3$.'),
 (6, 'Hàm số và đồ thị', 2, 'Hàm số $y = x^2 + 2x - 3$ đồng biến trên khoảng nào?', '$(-1; +\infty)$', '$(-\infty; -1)$', '$(1; +\infty)$ và $(-\infty; -3)$', '$\mathbb{R}$', 'Hệ số $a = 1 > 0$ nên hàm số đồng biến bên phải hoành độ đỉnh $x = -1$.'),
 (7, 'Hàm số và đồ thị', 2, 'Tập nghiệm của bất phương trình $x^2 - 5x + 6 < 0$ là', '$(2; 3)$', '$[2; 3]$', '$(-\infty; 2) \cup (3; +\infty)$', '$(-3; -2)$', 'Tam thức có hai nghiệm $2$ và $3$, hệ số $a > 0$ nên âm ở giữa hai nghiệm.'),
 (8, 'Hàm số và đồ thị', 3, 'Có bao nhiêu giá trị nguyên của $m$ để $x^2 + 2mx + 9 > 0$ với mọi $x$?', '$5$', '$7$', '$6$', '$3$', 'Cần $\Delta'' = m^2 - 9 < 0$, tức là $-3 < m < 3$. Các số nguyên là $-2; -1; 0; 1; 2$.'),
 (9, 'Hàm số và đồ thị', 3, 'Một quả bóng được ném lên, độ cao sau $t$ giây là $h = -5t^2 + 20t + 1$ (mét). Độ cao lớn nhất của quả bóng là', '$21$ m', '$20$ m', '$41$ m', '$16$ m', 'Hàm số bậc hai đạt giá trị lớn nhất tại $t = \frac{20}{10} = 2$, khi đó $h = -20 + 40 + 1 = 21$.'),
 (10, 'Lượng giác', 1, 'Góc $\frac{\pi}{3}$ rad có số đo bằng độ là', '$60^\circ$', '$30^\circ$', '$90^\circ$', '$120^\circ$', '$\pi$ rad ứng với $180^\circ$, nên $\frac{\pi}{3}$ rad ứng với $60^\circ$.'),
 (11, 'Lượng giác', 1, 'Giá trị của $\sin \frac{5\pi}{6}$ là', '$\frac{1}{2}$', '$-\frac{1}{2}$', '$\frac{\sqrt{3}}{2}$', '$-\frac{\sqrt{3}}{2}$', '$\sin \frac{5\pi}{6} = \sin\left(\pi - \frac{\pi}{6}\right) = \sin \frac{\pi}{6} = \frac{1}{2}$.'),
 (12, 'Lượng giác', 1, 'Hàm số $y = \cos x$ tuần hoàn với chu kì', '$2\pi$', '$\pi$', '$\frac{\pi}{2}$', '$4\pi$', '$\cos(x + 2\pi) = \cos x$ với mọi $x$ và $2\pi$ là số dương nhỏ nhất có tính chất này.'),
 (13, 'Lượng giác', 2, 'Cho $\sin a = \frac{3}{5}$ và $0 < a < \frac{\pi}{2}$. Giá trị của $\cos a$ là', '$\frac{4}{5}$', '$-\frac{4}{5}$', '$\frac{2}{5}$', '$\frac{16}{25}$', '$\cos^2 a = 1 - \frac{9}{25} = \frac{16}{25}$, mà $a$ là góc nhọn nên $\cos a > 0$.'),
 (14, 'Lượng giác', 2, 'Cho $\cos a = \frac{1}{3}$. Giá trị của $\cos 2a$ là', '$-\frac{7}{9}$', '$\frac{7}{9}$', '$\frac{2}{3}$', '$-\frac{8}{9}$', '$\cos 2a = 2\cos^2 a - 1 = \frac{2}{9} - 1 = -\frac{7}{9}$.'),
 (15, 'Lượng giác', 2, 'Giá trị lớn nhất của hàm số $y = 3\sin x - 2$ là', '$1$', '$3$', '$-5$', '$5$', '$\sin x \le 1$ nên $y \le 3 - 2 = 1$, đạt được khi $\sin x = 1$.'),
 (16, 'Lượng giác', 2, 'Nghiệm của phương trình $2\cos x = 1$ là', '$x = \pm\frac{\pi}{3} + k2\pi$', '$x = \pm\frac{\pi}{6} + k2\pi$', '$x = \frac{\pi}{3} + k\pi$', '$x = \pm\frac{2\pi}{3} + k2\pi$', '$\cos x = \frac{1}{2} = \cos \frac{\pi}{3}$ nên $x = \pm\frac{\pi}{3} + k2\pi$ với $k$ nguyên.'),
 (17, 'Lượng giác', 3, 'Số nghiệm của phương trình $\sin 2x = \frac{1}{2}$ trên khoảng $(0; 2\pi)$ là', '$4$', '$2$', '$1$', '$8$', '$2x = \frac{\pi}{6} + k2\pi$ hoặc $2x = \frac{5\pi}{6} + k2\pi$. Mỗi họ cho $2$ nghiệm trong khoảng $(0; 2\pi)$.'),
 (18, 'Lượng giác', 3, 'Biết $\tan a = 2$. Giá trị của $\frac{\sin a + \cos a}{\sin a - \cos a}$ là', '$3$', '$-3$', '$\frac{1}{3}$', '$2$', 'Chia cả tử và mẫu cho $\cos a \ne 0$: $\frac{\tan a + 1}{\tan a - 1} = \frac{3}{1} = 3$.'),
 (19, 'Đạo hàm và ứng dụng', 1, 'Đạo hàm của hàm số $y = x^4$ là', '$4x^3$', '$x^3$', '$4x^4$', '$\frac{x^5}{5}$', 'Áp dụng $(x^n)'' = nx^{n-1}$ với $n = 4$.'),
 (20, 'Đạo hàm và ứng dụng', 1, 'Đạo hàm của hàm số $y = \sin x + 5$ là', '$\cos x$', '$-\cos x$', '$\cos x + 5$', '$\sin x$', '$(\sin x)'' = \cos x$ và đạo hàm của hằng số bằng $0$.'),
 (21, 'Đạo hàm và ứng dụng', 1, 'Hệ số góc của tiếp tuyến của đồ thị $y = x^2$ tại điểm có hoành độ $3$ là', '$6$', '$9$', '$3$', '$2$', '$y'' = 2x$ nên hệ số góc là $y''(3) = 6$.'),
 (22, 'Đạo hàm và ứng dụng', 2, 'Đạo hàm của hàm số $y = \frac{x + 1}{x - 2}$ là', '$\frac{-3}{(x - 2)^2}$', '$\frac{3}{(x - 2)^2}$', '$\frac{-1}{(x - 2)^2}$', '$\frac{2x - 1}{(x - 2)^2}$', '$y'' = \frac{(x - 2) - (x + 1)}{(x - 2)^2} = \frac{-3}{(x - 2)^2}$.'),
 (23, 'Đạo hàm và ứng dụng', 2, 'Hàm số $y = x^3 - 3x + 2$ đạt cực tiểu tại', '$x = 1$', '$x = -1$', '$x = 0$', '$x = 3$', '$y'' = 3x^2 - 3 = 0$ khi $x = \pm 1$. $y''$ đổi dấu từ âm sang dương khi qua $x = 1$.'),
 (24, 'Đạo hàm và ứng dụng', 2, 'Phương trình tiếp tuyến của đồ thị $y = x^3 - x$ tại điểm có hoành độ $1$ là', '$y = 2x - 2$', '$y = 2x$', '$y = 2x + 2$', '$y = 3x - 3$', '$y(1) = 0$ và $y''(1) = 3 - 1 = 2$, nên tiếp tuyến là $y = 2(x - 1)$.'),
 (25, 'Đạo hàm và ứng dụng', 2, 'Giá trị lớn nhất của hàm số $y = x^3 - 3x^2 + 1$ trên đoạn $[-1; 1]$ là', '$1$', '$-3$', '$-1$', '$5$', '$y'' = 3x^2 - 6x$ có nghiệm $x = 0$ trên đoạn. So sánh $y(-1) = -3$, $y(0) = 1$, $y(1) = -1$.'),
 (26, 'Đạo hàm và ứng dụng', 3, 'Tìm tất cả giá trị của $m$ để hàm số $y = x^3 - 3mx^2 + 3x + 1$ đồng biến trên $\mathbb{R}$.', '$-1 \le m \le 1$', '$-1 < m < 1$', '$m \ge 1$', '$m \le -1$ hoặc $m \ge 1$', '$y'' = 3x^2 - 6mx + 3 \ge 0$ với mọi $x$ khi $\Delta'' = 9m^2 - 9 \le 0$, tức là $-1 \le m \le 1$.'),
 (27, 'Đạo hàm và ứng dụng', 3, 'Từ một tấm bìa vuông cạnh $12$ cm, người ta cắt ở bốn góc bốn hình vuông bằng nhau cạnh $x$ cm rồi gấp thành hộp không nắp. Thể tích hộp lớn nhất khi', '$x = 2$', '$x = 3$', '$x = 4$', '$x = 6$', '$V = x(12 - 2x)^2$ với $0 < x < 6$. $V'' = (12 - 2x)(12 - 6x) = 0$ khi $x = 2$, và $V$ đạt lớn nhất tại đó.'),
 (28, 'Nguyên hàm và tích phân', 1, 'Họ nguyên hàm của hàm số $f(x) = 3x^2$ là', '$x^3 + C$', '$6x + C$', '$3x^3 + C$', '$\frac{x^3}{3} + C$', '$(x^3)'' = 3x^2$.'),
 (29, 'Nguyên hàm và tích phân', 1, 'Họ nguyên hàm của hàm số $f(x) = e^x$ là', '$e^x + C$', '$\frac{e^{x+1}}{x+1} + C$', '$xe^{x-1} + C$', '$\ln x + C$', 'Hàm số $e^x$ có đạo hàm bằng chính nó.'),
 (30, 'Nguyên hàm và tích phân', 1, 'Giá trị của $\int_0^2 2x\,dx$ là', '$4$', '$2$', '$8$', '$0$', '$\int_0^2 2x\,dx = x^2 \Big|_0^2 = 4$.'),
 (31, 'Nguyên hàm và tích phân', 2, 'Giá trị của $\int_1^e \frac{1}{x}\,dx$ là', '$1$', '$e$', '$e - 1$', '$0$', '$\ln x \Big|_1^e = \ln e - \ln 1 = 1$.'),
 (32, 'Nguyên hàm và tích phân', 2, 'Biết $F(x)$ là một nguyên hàm của $f(x) = 2x + 1$ và $F(0) = 3$. Giá trị của $F(2)$ là', '$9$', '$6$', '$5$', '$8$', '$F(x) = x^2 + x + C$, $F(0) = 3$ nên $C = 3$ và $F(2) = 4 + 2 + 3 = 9$.'),
 (33, 'Nguyên hàm và tích phân', 2, 'Cho $\int_0^3 f(x)\,dx = 5$ và $\int_0^3 g(x)\,dx = 2$. Giá trị của $\int_0^3 [2f(x) - g(x)]\,dx$ là', '$8$', '$3$', '$12$', '$6$', 'Tích phân có tính chất tuyến tính: $2 \cdot 5 - 2 = 8$.'),
 (34, 'Nguyên hàm và tích phân', 2, 'Diện tích hình phẳng giới hạn bởi đồ thị $y = x^2$, trục hoành và hai đường thẳng $x = 0$, $x = 3$ là', '$9$', '$27$', '$3$', '$\frac{9}{2}$', '$S = \int_0^3 x^2\,dx = \frac{x^3}{3}\Big|_0^3 = 9$.'),
 (35, 'Nguyên hàm và tích phân', 3, 'Diện tích hình phẳng giới hạn bởi hai đồ thị $y = x^2$ và $y = 2x$ là', '$\frac{4}{3}$', '$\frac{8}{3}$', '$4$', '$\frac{20}{3}$', 'Hai đồ thị cắt nhau tại $x = 0$ và $x = 2$. $S = \int_0^2 (2x - x^2)\,dx = 4 - \frac{8}{3} = \frac{4}{3}$.'),
 (36, 'Nguyên hàm và tích phân', 3, 'Một ô tô đang chạy với vận tốc $20$ m/s thì phanh, sau đó vận tốc là $v(t) = 20 - 5t$ (m/s). Quãng đường ô tô đi thêm đến khi dừng là', '$40$ m', '$80$ m', '$20$ m', '$100$ m', 'Xe dừng khi $t = 4$ giây. $S = \int_0^4 (20 - 5t)\,dt = 80 - 40 = 40$ m.'),
 (37, 'Tổ hợp và xác suất', 1, 'Số cách xếp $5$ học sinh thành một hàng dọc là', '$120$', '$25$', '$5$', '$60$', 'Mỗi cách xếp là một hoán vị của $5$ phần tử: $5! = 120$.'),
 (38, 'Tổ hợp và xác suất', 1, 'Số cách chọn $2$ học sinh từ một nhóm $10$ học sinh là', '$45$', '$90$', '$20$', '$100$', 'Không kể thứ tự nên số cách là $C_{10}^2 = \frac{10 \cdot 9}{2} = 45$.'),
 (39, 'Tổ hợp và xác suất', 1, 'Gieo một con xúc xắc cân đối. Xác suất xuất hiện mặt có số chấm chia hết cho $3$ là', '$\frac{1}{3}$', '$\frac{1}{6}$', '$\frac{1}{2}$', '$\frac{2}{3}$', 'Có $2$ mặt thỏa mãn là $3$ và $6$, nên xác suất là $\frac{2}{6} = \frac{1}{3}$.'),
 (40, 'Tổ hợp và xác suất', 2, 'Từ các chữ số $1; 2; 3; 4; 5$ lập được bao nhiêu số có ba chữ số đôi một khác nhau?', '$60$', '$10$', '$125$', '$15$', 'Có kể thứ tự nên số các số là $A_5^3 = 5 \cdot 4 \cdot 3 = 60$.'),
 (41, 'Tổ hợp và xác suất', 2, 'Hệ số của $x^3$ trong khai triển $(1 + x)^6$ là', '$20$', '$15$', '$6$', '$18$', 'Hệ số của $x^3$ là $C_6^3 = 20$.'),
 (42, 'Tổ hợp và xác suất', 2, 'Gieo đồng thời hai con xúc xắc cân đối. Xác suất để tổng số chấm bằng $7$ là', '$\frac{1}{6}$', '$\frac{7}{36}$', '$\frac{1}{12}$', '$\frac{5}{36}$', 'Có $6$ kết quả thuận lợi trong $36$ kết quả đồng khả năng.'),
 (43, 'Tổ hợp và xác suất', 2, 'Hộp có $4$ bi đỏ và $6$ bi xanh. Lấy ngẫu nhiên đồng thời $2$ bi. Xác suất để cả hai bi đều đỏ là', '$\frac{2}{15}$', '$\frac{4}{25}$', '$\frac{2}{5}$', '$\frac{1}{3}$', 'Xác suất là $\frac{C_4^2}{C_{10}^2} = \frac{6}{45} = \frac{2}{15}$.'),
 (44, 'Tổ hợp và xác suất', 3, 'Một đội có $6$ nam và $4$ nữ. Số cách chọn $3$ người có ít nhất một nữ là', '$100$', '$120$', '$20$', '$60$', 'Lấy tất cả trừ đi số cách chọn toàn nam: $C_{10}^3 - C_6^3 = 120 - 20 = 100$.'),
 (45, 'Tổ hợp và xác suất', 3, 'Hai xạ thủ bắn độc lập vào một bia, xác suất trúng lần lượt là $0{,}7$ và $0{,}8$. Xác suất để có đúng một người bắn trúng là', '$0{,}38$', '$0{,}56$', '$0{,}94$', '$0{,}5$', '$0{,}7 \cdot 0{,}2 + 0{,}3 \cdot 0{,}8 = 0{,}14 + 0{,}24 = 0{,}38$.'),
 (46, 'Hình học không gian', 1, 'Thể tích khối lập phương cạnh $3$ cm là', '$27$ cm³', '$9$ cm³', '$54$ cm³', '$18$ cm³', 'Thể tích bằng lập phương độ dài cạnh: $3^3 = 27$.'),
 (47, 'Hình học không gian', 1, 'Qua ba điểm phân biệt không thẳng hàng có bao nhiêu mặt phẳng?', 'Đúng một mặt phẳng', 'Vô số mặt phẳng', 'Đúng ba mặt phẳng', 'Không có mặt phẳng nào', 'Đây là một tính chất thừa nhận của hình học không gian.'),
 (48, 'Hình học không gian', 1, 'Khối chóp có diện tích đáy $12$ và chiều cao $5$ thì có thể tích là', '$20$', '$60$', '$30$', '$17$', '$V = \frac{1}{3}Sh = \frac{1}{3} \cdot 12 \cdot 5 = 20$.'),
 (49, 'Hình học không gian', 2, 'Cho hình chóp $S.ABCD$ có đáy là hình vuông và $SA$ vuông góc với đáy. Khẳng định nào sau đây đúng?', '$CD \perp (SAD)$', '$SC \perp (ABCD)$', '$AC \perp (SBC)$', '$SB \perp (SCD)$', '$CD \perp AD$ vì đáy là hình vuông, $CD \perp SA$ vì $SA$ vuông góc với đáy, nên $CD \perp (SAD)$.'),
 (50, 'Hình học không gian', 2, 'Độ dài đường chéo của hình hộp chữ nhật có ba kích thước $2; 3; 6$ là', '$7$', '$11$', '$\sqrt{13}$', '$49$', '$d = \sqrt{2^2 + 3^2 + 6^2} = \sqrt{49} = 7$.'),
 (51, 'Hình học không gian', 2, 'Thể tích khối lăng trụ đứng có đáy là tam giác đều cạnh $2$ và chiều cao $3$ là', '$3\sqrt{3}$', '$\sqrt{3}$', '$6\sqrt{3}$', '$\frac{3\sqrt{3}}{2}$', 'Diện tích đáy là $\frac{2^2\sqrt{3}}{4} = \sqrt{3}$, nên $V = \sqrt{3} \cdot 3 = 3\sqrt{3}$.'),
 (52, 'Hình học không gian', 2, 'Cho hình chóp $S.ABCD$ có đáy là hình bình hành tâm $O$. Giao tuyến của hai mặt phẳng $(SAC)$ và $(SBD)$ là đường thẳng', '$SO$', '$SA$', '$AC$', '$SC$', 'Hai mặt phẳng có chung điểm $S$ và điểm $O = AC \cap BD$.'),
 (53, 'Hình học không gian', 3, 'Hình chóp tứ giác đều có cạnh đáy $4$ và cạnh bên $\sqrt{17}$. Thể tích khối chóp là', '$16$', '$48$', '$\frac{16\sqrt{17}}{3}$', '$8$', 'Nửa đường chéo đáy là $2\sqrt{2}$, chiều cao là $\sqrt{17 - 8} = 3$, nên $V = \frac{1}{3} \cdot 16 \cdot 3 = 16$.'),
 (54, 'Hình học không gian', 3, 'Cho hình chóp $S.ABC$ có $SA \perp (ABC)$, $SA = 3$, đáy $ABC$ vuông tại $B$ với $AB = 4$. Khoảng cách từ $A$ đến mặt phẳng $(SBC)$ là', '$\frac{12}{5}$', '$\frac{5}{12}$', '$5$', '$\frac{7}{5}$', 'Kẻ $AH \perp SB$. Vì $BC \perp (SAB)$ nên $AH \perp (SBC)$. $AH = \frac{SA \cdot AB}{SB} = \frac{12}{5}$.'),
 (55, 'Phương pháp tọa độ', 1, 'Trong mặt phẳng $Oxy$, cho $A(1; 2)$ và $B(4; 6)$. Độ dài đoạn $AB$ là', '$5$', '$7$', '$25$', '$\sqrt{7}$', '$AB = \sqrt{3^2 + 4^2} = 5$.'),
 (56, 'Phương pháp tọa độ', 1, 'Trong mặt phẳng $Oxy$, trung điểm của đoạn nối $A(2; -1)$ và $B(6; 5)$ là', '$(4; 2)$', '$(8; 4)$', '$(2; 3)$', '$(4; 3)$', 'Tọa độ trung điểm là trung bình cộng tọa độ hai đầu mút: $\left(\frac{2 + 6}{2}; \frac{-1 + 5}{2}\right)$.'),
 (57, 'Phương pháp tọa độ', 1, 'Đường thẳng $2x - 3y + 1 = 0$ có một vectơ pháp tuyến là', '$(2; -3)$', '$(3; 2)$', '$(2; 3)$', '$(-3; 1)$', 'Đường thẳng $ax + by + c = 0$ có vectơ pháp tuyến $(a; b)$.'),
 (58, 'Phương pháp tọa độ', 2, 'Đường tròn $(x - 1)^2 + (y + 2)^2 = 9$ có tâm và bán kính là', '$I(1; -2)$, $R = 3$', '$I(-1; 2)$, $R = 3$', '$I(1; -2)$, $R = 9$', '$I(-1; 2)$, $R = 9$', 'Phương trình $(x - a)^2 + (y - b)^2 = R^2$ có tâm $(a; b)$ và bán kính $R$.'),
 (59, 'Phương pháp tọa độ', 2, 'Tích vô hướng của $\vec{a} = (2; 3)$ và $\vec{b} = (-1; 4)$ là', '$10$', '$14$', '$5$', '$-10$', '$\vec{a} \cdot \vec{b} = 2 \cdot (-1) + 3 \cdot 4 = 10$.'),
 (60, 'Phương pháp tọa độ', 2, 'Khoảng cách từ điểm $M(1; 2)$ đến đường thẳng $3x + 4y - 1 = 0$ là', '$2$', '$10$', '$\frac{11}{5}$', '$\frac{2}{5}$', '$d = \frac{|3 \cdot 1 + 4 \cdot 2 - 1|}{\sqrt{3^2 + 4^2}} = \frac{10}{5} = 2$.'),
 (61, 'Phương pháp tọa độ', 2, 'Đường thẳng đi qua $A(1; 3)$ và song song với $d: y = 2x - 5$ có phương trình là', '$y = 2x + 1$', '$y = 2x + 3$', '$y = -\frac{1}{2}x + \frac{7}{2}$', '$y = 2x - 1$', 'Đường thẳng có dạng $y = 2x + b$. Thay $A$: $3 = 2 + b$ nên $b = 1$.'),
 (62, 'Phương pháp tọa độ', 3, 'Trong mặt phẳng $Oxy$, tiếp tuyến của đường tròn $x^2 + y^2 = 25$ tại điểm $M(3; 4)$ có phương trình là', '$3x + 4y - 25 = 0$', '$4x - 3y = 0$', '$3x + 4y + 25 = 0$', '$4x + 3y - 24 = 0$', 'Tiếp tuyến vuông góc với $\overrightarrow{OM} = (3; 4)$ và đi qua $M$: $3(x - 3) + 4(y - 4) = 0$.'),
 (63, 'Phương pháp tọa độ', 3, 'Elip $\frac{x^2}{25} + \frac{y^2}{9} = 1$ có tiêu cự bằng', '$8$', '$4$', '$16$', '$10$', '$c^2 = a^2 - b^2 = 25 - 9 = 16$ nên $c = 4$, tiêu cự là $2c = 8$.');

INSERT INTO questions (id, subject_code, level_code, grade, topic_id, topic, difficulty, content, option_a, option_b, option_c, option_d, correct,
                       explanation, source, origin, status, created_by)
SELECT ('20000000-0000-0000-0000-' || lpad((13000 + q.n)::text, 12, '0'))::uuid, 'TOAN', 'THPT', t.grade, t.id, t.name, q.difficulty, q.content,
       o.a[1], o.a[2], o.a[3], o.a[4], substr('ABCD', q.n % 4 + 1, 1), q.explanation, 'Câu mẫu do AI soạn, chờ duyệt', 'AI', 'PENDING',
       '00000000-0000-0000-0000-000000000001'
FROM demo_questions q
CROSS JOIN LATERAL (SELECT CASE q.n % 4 WHEN 0 THEN ARRAY[ok, w1, w2, w3] WHEN 1 THEN ARRAY[w1, ok, w2, w3]
                                        WHEN 2 THEN ARRAY[w1, w2, ok, w3] ELSE ARRAY[w1, w2, w3, ok] END AS a) o
JOIN LATERAL (SELECT coalesce(m.id, x.id) AS id, coalesce(m.name, x.name) AS name, coalesce(m.grade, x.grade) AS grade
              FROM topics x LEFT JOIN topics m ON m.id = x.merged_into
              WHERE x.subject_code = 'TOAN' AND x.level_code = 'THPT' AND topic_key(x.name) = topic_key(q.topic) LIMIT 1) t ON true
ON CONFLICT (id) DO NOTHING;

DROP TABLE demo_questions;
