-- 60 self-written questions, TOAN LUYEN_THI. Written with AI and not reviewed by a person yet, so they wait as PENDING: only an admin's
-- approval lets an exam use them (P16, P17). Fixed ids, kept by demo/reset.sql. Safe to run again; rows edited in the app stay.
DROP TABLE IF EXISTS demo_questions;
CREATE TEMP TABLE demo_questions (n int, topic text, difficulty int, content text, ok text, w1 text, w2 text, w3 text, explanation text);
INSERT INTO demo_questions VALUES
 (1, 'Khảo sát hàm số', 1, 'Đường tiệm cận ngang của đồ thị hàm số $y = \frac{3x - 1}{x + 2}$ là', '$y = 3$', '$x = -2$', '$y = -2$', '$x = 3$', '$\lim\limits_{x \to \pm\infty} \frac{3x - 1}{x + 2} = 3$ nên $y = 3$ là tiệm cận ngang.'),
 (2, 'Khảo sát hàm số', 1, 'Đường tiệm cận đứng của đồ thị hàm số $y = \frac{2x + 5}{x - 1}$ là', '$x = 1$', '$x = 2$', '$y = 2$', '$x = -\frac{5}{2}$', 'Mẫu số bằng $0$ tại $x = 1$ còn tử số khác $0$.'),
 (3, 'Khảo sát hàm số', 1, 'Hàm số $f(x)$ có đạo hàm $f''(x) = x(x - 2)$. Hàm số nghịch biến trên khoảng', '$(0; 2)$', '$(-\infty; 0)$', '$(2; +\infty)$', '$(-2; 0)$', '$f''(x) < 0$ khi $0 < x < 2$.'),
 (4, 'Khảo sát hàm số', 2, 'Số điểm cực trị của hàm số $f(x)$ có $f''(x) = x(x - 1)^2(x + 3)$ là', '$2$', '$3$', '$1$', '$4$', '$f''(x)$ chỉ đổi dấu qua $x = 0$ và $x = -3$; tại $x = 1$ là nghiệm bội chẵn nên không đổi dấu.'),
 (5, 'Khảo sát hàm số', 2, 'Giá trị cực đại của hàm số $y = -x^3 + 3x + 4$ là', '$6$', '$2$', '$1$', '$4$', '$y'' = -3x^2 + 3 = 0$ khi $x = \pm 1$. Cực đại tại $x = 1$, $y(1) = -1 + 3 + 4 = 6$.'),
 (6, 'Khảo sát hàm số', 2, 'Số giao điểm của đồ thị $y = x^3 - 3x$ với đường thẳng $y = 1$ là', '$3$', '$1$', '$2$', '$0$', 'Hàm số có cực đại $2$ và cực tiểu $-2$. Vì $-2 < 1 < 2$ nên đường thẳng cắt đồ thị tại $3$ điểm.'),
 (7, 'Khảo sát hàm số', 2, 'Giá trị nhỏ nhất của hàm số $y = x + \frac{4}{x}$ trên khoảng $(0; +\infty)$ là', '$4$', '$2$', '$5$', '$8$', '$y'' = 1 - \frac{4}{x^2} = 0$ khi $x = 2$. Giá trị nhỏ nhất là $y(2) = 2 + 2 = 4$.'),
 (8, 'Khảo sát hàm số', 3, 'Có bao nhiêu giá trị nguyên của $m$ để phương trình $x^3 - 3x^2 = m$ có ba nghiệm phân biệt?', '$3$', '$5$', '$4$', '$2$', 'Hàm số $y = x^3 - 3x^2$ có cực đại $0$, cực tiểu $-4$. Cần $-4 < m < 0$, nên $m \in \{-3; -2; -1\}$.'),
 (9, 'Khảo sát hàm số', 3, 'Tìm tất cả giá trị của $m$ để hàm số $y = \frac{x + m}{x - 1}$ nghịch biến trên từng khoảng xác định.', '$m > -1$', '$m < -1$', '$m \ge -1$', '$m > 1$', '$y'' = \frac{-1 - m}{(x - 1)^2} < 0$ khi $m > -1$. Khi $m = -1$ hàm số là hằng số.'),
 (10, 'Khảo sát hàm số', 3, 'Một nhà máy sản xuất $x$ sản phẩm mỗi ngày với lợi nhuận $P(x) = -x^2 + 80x - 700$ (nghìn đồng). Để có lãi, số sản phẩm mỗi ngày phải thuộc khoảng', '$(10; 70)$', '$(0; 40)$', '$(40; 80)$', '$(0; 80)$', '$P(x) > 0$ khi $x^2 - 80x + 700 < 0$, tức là $10 < x < 70$.'),
 (11, 'Mũ và lôgarit', 1, 'Giá trị của $\log_2 32$ là', '$5$', '$16$', '$6$', '$4$', '$2^5 = 32$ nên $\log_2 32 = 5$.'),
 (12, 'Mũ và lôgarit', 1, 'Nghiệm của phương trình $3^x = 81$ là', '$x = 4$', '$x = 27$', '$x = 3$', '$x = 9$', '$81 = 3^4$ nên $x = 4$.'),
 (13, 'Mũ và lôgarit', 1, 'Tập xác định của hàm số $y = \log_5(x - 2)$ là', '$(2; +\infty)$', '$[2; +\infty)$', '$(-\infty; 2)$', '$\mathbb{R} \setminus \{2\}$', 'Biểu thức dưới dấu lôgarit phải dương: $x - 2 > 0$.'),
 (14, 'Mũ và lôgarit', 1, 'Với $a > 0$, $a^{\frac{1}{2}} \cdot a^{\frac{3}{2}}$ bằng', '$a^2$', '$a^{\frac{3}{4}}$', '$a$', '$a^{\frac{1}{3}}$', 'Nhân hai lũy thừa cùng cơ số thì cộng số mũ: $\frac{1}{2} + \frac{3}{2} = 2$.'),
 (15, 'Mũ và lôgarit', 2, 'Nghiệm của phương trình $\log_3(2x - 1) = 2$ là', '$x = 5$', '$x = 4$', '$x = \frac{7}{2}$', '$x = \frac{9}{2}$', '$2x - 1 = 3^2 = 9$ nên $x = 5$.'),
 (16, 'Mũ và lôgarit', 2, 'Đạo hàm của hàm số $y = \ln(x^2 + 1)$ là', '$\frac{2x}{x^2 + 1}$', '$\frac{1}{x^2 + 1}$', '$\frac{x}{x^2 + 1}$', '$2x(x^2 + 1)$', '$(\ln u)'' = \frac{u''}{u}$ với $u = x^2 + 1$, $u'' = 2x$.'),
 (17, 'Mũ và lôgarit', 2, 'Tập nghiệm của bất phương trình $\left(\frac{1}{2}\right)^x > 8$ là', '$(-\infty; -3)$', '$(-3; +\infty)$', '$(3; +\infty)$', '$(-\infty; 3)$', '$8 = \left(\frac{1}{2}\right)^{-3}$ và cơ số nhỏ hơn $1$ nên $x < -3$.'),
 (18, 'Mũ và lôgarit', 2, 'Đặt $\log_2 3 = a$. Khi đó $\log_2 12$ bằng', '$a + 2$', '$2a$', '$a + 4$', '$4a$', '$\log_2 12 = \log_2 (4 \cdot 3) = 2 + a$.'),
 (19, 'Mũ và lôgarit', 3, 'Tổng các nghiệm của phương trình $4^x - 6 \cdot 2^x + 8 = 0$ là', '$3$', '$6$', '$8$', '$2$', 'Đặt $t = 2^x > 0$: $t^2 - 6t + 8 = 0$ cho $t = 2$ hoặc $t = 4$, nên $x = 1$ hoặc $x = 2$.'),
 (20, 'Mũ và lôgarit', 3, 'Gửi $100$ triệu đồng với lãi suất $6\%$ một năm, lãi nhập gốc hằng năm. Sau ít nhất bao nhiêu năm thì số tiền vượt $150$ triệu đồng?', '$7$ năm', '$6$ năm', '$8$ năm', '$9$ năm', 'Cần $1{,}06^n > 1{,}5$. Ta có $1{,}06^6 \approx 1{,}419$ và $1{,}06^7 \approx 1{,}504$ nên $n = 7$.'),
 (21, 'Nguyên hàm và tích phân', 1, 'Họ nguyên hàm của hàm số $f(x) = \cos x$ là', '$\sin x + C$', '$-\sin x + C$', '$\cos x + C$', '$-\cos x + C$', '$(\sin x)'' = \cos x$.'),
 (22, 'Nguyên hàm và tích phân', 1, 'Giá trị của $\int_1^3 (2x - 1)\,dx$ là', '$6$', '$8$', '$4$', '$12$', '$(x^2 - x)\Big|_1^3 = 6 - 0 = 6$.'),
 (23, 'Nguyên hàm và tích phân', 1, 'Cho $\int_1^4 f(x)\,dx = 7$ và $\int_1^2 f(x)\,dx = 3$. Giá trị của $\int_2^4 f(x)\,dx$ là', '$4$', '$10$', '$-4$', '$21$', '$\int_2^4 f(x)\,dx = \int_1^4 f(x)\,dx - \int_1^2 f(x)\,dx = 7 - 3 = 4$.'),
 (24, 'Nguyên hàm và tích phân', 2, 'Họ nguyên hàm của hàm số $f(x) = e^{2x}$ là', '$\frac{1}{2}e^{2x} + C$', '$2e^{2x} + C$', '$e^{2x} + C$', '$\frac{1}{2}e^{x} + C$', '$\left(\frac{1}{2}e^{2x}\right)'' = e^{2x}$.'),
 (25, 'Nguyên hàm và tích phân', 2, 'Giá trị của $\int_0^{\frac{\pi}{2}} \sin x\,dx$ là', '$1$', '$0$', '$-1$', '$\frac{\pi}{2}$', '$-\cos x \Big|_0^{\pi/2} = 0 + 1 = 1$.'),
 (26, 'Nguyên hàm và tích phân', 2, 'Thể tích khối tròn xoay sinh ra khi quay hình phẳng giới hạn bởi $y = \sqrt{x}$, trục hoành và $x = 4$ quanh trục $Ox$ là', '$8\pi$', '$16\pi$', '$\frac{16\pi}{3}$', '$4\pi$', '$V = \pi\int_0^4 x\,dx = \pi \cdot \frac{16}{2} = 8\pi$.'),
 (27, 'Nguyên hàm và tích phân', 2, 'Diện tích hình phẳng giới hạn bởi đồ thị $y = x^2 - 4$ và trục hoành là', '$\frac{32}{3}$', '$\frac{16}{3}$', '$-\frac{32}{3}$', '$16$', '$S = \int_{-2}^{2} (4 - x^2)\,dx = 16 - \frac{16}{3} = \frac{32}{3}$.'),
 (28, 'Nguyên hàm và tích phân', 2, 'Một vật chuyển động với gia tốc $a(t) = 6t$ (m/s²) và vận tốc ban đầu $2$ m/s. Vận tốc của vật tại $t = 3$ giây là', '$29$ m/s', '$27$ m/s', '$18$ m/s', '$20$ m/s', '$v(3) = 2 + \int_0^3 6t\,dt = 2 + 27 = 29$.'),
 (29, 'Nguyên hàm và tích phân', 3, 'Giá trị của $\int_0^1 xe^x\,dx$ là', '$1$', '$e$', '$e - 1$', '$2e - 1$', 'Tích phân từng phần: $(xe^x - e^x)\Big|_0^1 = 0 - (-1) = 1$.'),
 (30, 'Nguyên hàm và tích phân', 3, 'Cổng vòm hình parabol cao $4$ m, chân rộng $4$ m. Diện tích mặt cổng là', '$\frac{32}{3}$ m²', '$16$ m²', '$8$ m²', '$\frac{16}{3}$ m²', 'Chọn hệ trục để parabol là $y = 4 - x^2$ với $-2 \le x \le 2$. $S = \int_{-2}^{2} (4 - x^2)\,dx = \frac{32}{3}$.'),
 (31, 'Xác suất và thống kê', 1, 'Mốt của mẫu số liệu $5; 7; 7; 8; 9; 7; 5$ là', '$7$', '$5$', '$8$', '$9$', 'Giá trị $7$ xuất hiện $3$ lần, nhiều nhất trong mẫu.'),
 (32, 'Xác suất và thống kê', 1, 'Khoảng biến thiên của mẫu số liệu $12; 15; 9; 20; 17$ là', '$11$', '$20$', '$5$', '$8$', 'Khoảng biến thiên bằng giá trị lớn nhất trừ giá trị nhỏ nhất: $20 - 9 = 11$.'),
 (33, 'Xác suất và thống kê', 1, 'Cho hai biến cố độc lập $A$, $B$ có $P(A) = 0{,}4$ và $P(B) = 0{,}5$. Giá trị của $P(AB)$ là', '$0{,}2$', '$0{,}9$', '$0{,}7$', '$0{,}1$', 'Hai biến cố độc lập nên $P(AB) = P(A) \cdot P(B) = 0{,}2$.'),
 (34, 'Xác suất và thống kê', 2, 'Cho $P(AB) = 0{,}3$ và $P(B) = 0{,}6$. Xác suất có điều kiện $P(A \mid B)$ là', '$0{,}5$', '$0{,}18$', '$0{,}9$', '$0{,}3$', '$P(A \mid B) = \frac{P(AB)}{P(B)} = \frac{0{,}3}{0{,}6} = 0{,}5$.'),
 (35, 'Xác suất và thống kê', 2, 'Phương sai của mẫu số liệu $2; 4; 6$ (chia cho $n$) là', '$\frac{8}{3}$', '$4$', '$\frac{4}{3}$', '$8$', 'Trung bình là $4$. Phương sai là $\frac{(2-4)^2 + (4-4)^2 + (6-4)^2}{3} = \frac{8}{3}$.'),
 (36, 'Xác suất và thống kê', 2, 'Trung vị của mẫu số liệu $3; 8; 5; 10; 7; 6$ là', '$6{,}5$', '$7{,}5$', '$6$', '$7$', 'Sắp xếp: $3; 5; 6; 7; 8; 10$. Trung vị là trung bình cộng hai số ở giữa: $\frac{6 + 7}{2} = 6{,}5$.'),
 (37, 'Xác suất và thống kê', 2, 'Cho $P(A) = 0{,}5$, $P(B) = 0{,}4$ và $P(AB) = 0{,}2$. Giá trị của $P(A \cup B)$ là', '$0{,}7$', '$0{,}9$', '$1{,}1$', '$0{,}3$', '$P(A \cup B) = P(A) + P(B) - P(AB) = 0{,}5 + 0{,}4 - 0{,}2 = 0{,}7$.'),
 (38, 'Xác suất và thống kê', 2, 'Rút ngẫu nhiên một lá từ bộ bài $52$ lá. Biết lá rút được là lá cơ, xác suất để đó là lá át là', '$\frac{1}{13}$', '$\frac{1}{52}$', '$\frac{1}{4}$', '$\frac{4}{13}$', 'Có $13$ lá cơ, trong đó đúng một lá át.'),
 (39, 'Xác suất và thống kê', 3, 'Một bệnh có tỉ lệ mắc $1\%$. Xét nghiệm cho kết quả dương tính với $95\%$ người bệnh và $5\%$ người không bệnh. Một người có kết quả dương tính thì xác suất mắc bệnh khoảng', '$16{,}1\%$', '$95\%$', '$50\%$', '$5{,}9\%$', 'Theo công thức Bayes: $\frac{0{,}01 \cdot 0{,}95}{0{,}01 \cdot 0{,}95 + 0{,}99 \cdot 0{,}05} = \frac{0{,}0095}{0{,}059} \approx 0{,}161$.'),
 (40, 'Xác suất và thống kê', 3, 'Hai máy sản xuất $60\%$ và $40\%$ số sản phẩm, tỉ lệ hỏng lần lượt là $2\%$ và $3\%$. Lấy ngẫu nhiên một sản phẩm, xác suất để nó bị hỏng là', '$2{,}4\%$', '$2{,}5\%$', '$5\%$', '$1{,}2\%$', 'Công thức xác suất toàn phần: $0{,}6 \cdot 0{,}02 + 0{,}4 \cdot 0{,}03 = 0{,}024$.'),
 (41, 'Hình học không gian', 1, 'Khối nón có bán kính đáy $3$ và chiều cao $4$ có thể tích là', '$12\pi$', '$36\pi$', '$15\pi$', '$24\pi$', '$V = \frac{1}{3}\pi r^2 h = \frac{1}{3}\pi \cdot 9 \cdot 4 = 12\pi$.'),
 (42, 'Hình học không gian', 1, 'Diện tích mặt cầu bán kính $2$ là', '$16\pi$', '$8\pi$', '$\frac{32\pi}{3}$', '$4\pi$', '$S = 4\pi R^2 = 4\pi \cdot 4 = 16\pi$.'),
 (43, 'Hình học không gian', 1, 'Thể tích khối trụ có bán kính đáy $2$ và chiều cao $5$ là', '$20\pi$', '$10\pi$', '$\frac{20\pi}{3}$', '$50\pi$', '$V = \pi r^2 h = \pi \cdot 4 \cdot 5 = 20\pi$.'),
 (44, 'Hình học không gian', 2, 'Hình nón có bán kính đáy $6$ và đường sinh $10$ có chiều cao bằng', '$8$', '$4$', '$\sqrt{136}$', '$16$', '$h = \sqrt{l^2 - r^2} = \sqrt{100 - 36} = 8$.'),
 (45, 'Hình học không gian', 2, 'Cho hình lập phương $ABCD.A''B''C''D''$. Góc giữa hai đường thẳng $AB''$ và $CD''$ bằng', '$90^\circ$', '$60^\circ$', '$45^\circ$', '$0^\circ$', '$CD'' \parallel BA''$, mà $AB''$ và $BA''$ là hai đường chéo của hình vuông $ABB''A''$ nên vuông góc.'),
 (46, 'Hình học không gian', 2, 'Hình chóp $S.ABC$ có $SA \perp (ABC)$, $SA = a\sqrt{3}$ và $AB = a$. Góc giữa $SB$ và mặt phẳng $(ABC)$ là', '$60^\circ$', '$30^\circ$', '$45^\circ$', '$90^\circ$', 'Hình chiếu của $SB$ trên $(ABC)$ là $AB$, nên góc cần tìm là $\widehat{SBA}$ với $\tan \widehat{SBA} = \sqrt{3}$.'),
 (47, 'Hình học không gian', 2, 'Khối chóp có thể tích $24$ và diện tích đáy $18$ thì chiều cao là', '$4$', '$\frac{4}{3}$', '$12$', '$6$', '$h = \frac{3V}{S} = \frac{72}{18} = 4$.'),
 (48, 'Hình học không gian', 2, 'Bán kính mặt cầu ngoại tiếp hình lập phương cạnh $2$ là', '$\sqrt{3}$', '$1$', '$2\sqrt{3}$', '$\sqrt{2}$', 'Đường kính bằng đường chéo hình lập phương là $2\sqrt{3}$, nên bán kính là $\sqrt{3}$.'),
 (49, 'Hình học không gian', 3, 'Hình chóp tứ giác đều $S.ABCD$ có cạnh đáy $2a$, góc giữa mặt bên và mặt đáy bằng $45^\circ$. Thể tích khối chóp là', '$\frac{4a^3}{3}$', '$4a^3$', '$\frac{4\sqrt{2}a^3}{3}$', '$\frac{2a^3}{3}$', 'Khoảng cách từ tâm đáy đến cạnh đáy là $a$, nên chiều cao là $a \tan 45^\circ = a$. $V = \frac{1}{3} \cdot 4a^2 \cdot a$.'),
 (50, 'Hình học không gian', 3, 'Cần làm một hộp hình trụ có nắp với thể tích $16\pi$ dm³. Để tốn ít vật liệu nhất, bán kính đáy bằng', '$2$ dm', '$4$ dm', '$1$ dm', '$2\sqrt{2}$ dm', '$h = \frac{16}{r^2}$ nên $S = 2\pi r^2 + \frac{32\pi}{r}$. $S'' = 4\pi r - \frac{32\pi}{r^2} = 0$ khi $r^3 = 8$, tức là $r = 2$.'),
 (51, 'Tọa độ trong không gian', 1, 'Trong không gian $Oxyz$, cho $A(1; 2; 3)$ và $B(3; 2; 1)$. Tọa độ vectơ $\overrightarrow{AB}$ là', '$(2; 0; -2)$', '$(-2; 0; 2)$', '$(4; 4; 4)$', '$(2; 2; 2)$', 'Lấy tọa độ điểm $B$ trừ tọa độ điểm $A$.'),
 (52, 'Tọa độ trong không gian', 1, 'Mặt phẳng $2x - y + 3z - 5 = 0$ có một vectơ pháp tuyến là', '$(2; -1; 3)$', '$(2; 1; 3)$', '$(-1; 3; -5)$', '$(2; -1; -5)$', 'Mặt phẳng $ax + by + cz + d = 0$ có vectơ pháp tuyến $(a; b; c)$.'),
 (53, 'Tọa độ trong không gian', 1, 'Mặt cầu $(x - 1)^2 + y^2 + (z + 3)^2 = 16$ có tâm là', '$I(1; 0; -3)$', '$I(-1; 0; 3)$', '$I(1; 1; -3)$', '$I(1; 0; 3)$', 'Mặt cầu $(x - a)^2 + (y - b)^2 + (z - c)^2 = R^2$ có tâm $(a; b; c)$.'),
 (54, 'Tọa độ trong không gian', 1, 'Đường thẳng $\frac{x - 1}{2} = \frac{y + 1}{3} = \frac{z}{-1}$ đi qua điểm nào?', '$M(1; -1; 0)$', '$N(2; 3; -1)$', '$P(-1; 1; 0)$', '$Q(1; 1; 0)$', 'Thay tọa độ $M$ vào thì cả ba tỉ số đều bằng $0$.'),
 (55, 'Tọa độ trong không gian', 2, 'Khoảng cách từ $M(1; 0; 2)$ đến mặt phẳng $x + 2y + 2z + 1 = 0$ là', '$2$', '$6$', '$\frac{5}{3}$', '$\frac{2}{3}$', '$d = \frac{|1 + 0 + 4 + 1|}{\sqrt{1 + 4 + 4}} = \frac{6}{3} = 2$.'),
 (56, 'Tọa độ trong không gian', 2, 'Mặt phẳng đi qua $A(1; 1; 1)$ và vuông góc với trục $Oz$ có phương trình là', '$z - 1 = 0$', '$x - 1 = 0$', '$x + y - 2 = 0$', '$z + 1 = 0$', 'Mặt phẳng nhận $\vec{k} = (0; 0; 1)$ làm vectơ pháp tuyến: $1 \cdot (z - 1) = 0$.'),
 (57, 'Tọa độ trong không gian', 2, 'Tích có hướng của $\vec{a} = (1; 0; 2)$ và $\vec{b} = (0; 1; 1)$ là', '$(-2; -1; 1)$', '$(2; 1; -1)$', '$(0; 0; 2)$', '$(-2; 1; 1)$', '$[\vec{a}, \vec{b}] = (0 \cdot 1 - 2 \cdot 1;\ 2 \cdot 0 - 1 \cdot 1;\ 1 \cdot 1 - 0 \cdot 0) = (-2; -1; 1)$.'),
 (58, 'Tọa độ trong không gian', 2, 'Phương trình mặt phẳng đi qua ba điểm $A(2; 0; 0)$, $B(0; 3; 0)$, $C(0; 0; 4)$ là', '$\frac{x}{2} + \frac{y}{3} + \frac{z}{4} = 1$', '$\frac{x}{2} + \frac{y}{3} + \frac{z}{4} = 0$', '$2x + 3y + 4z = 1$', '$2x + 3y + 4z = 0$', 'Đây là phương trình mặt phẳng theo đoạn chắn.'),
 (59, 'Tọa độ trong không gian', 3, 'Mặt cầu tâm $I(1; 2; -1)$ tiếp xúc với mặt phẳng $2x - 2y + z - 6 = 0$ có bán kính là', '$3$', '$9$', '$1$', '$\frac{5}{3}$', '$R = d(I, (P)) = \frac{|2 - 4 - 1 - 6|}{\sqrt{4 + 4 + 1}} = \frac{9}{3} = 3$.'),
 (60, 'Tọa độ trong không gian', 3, 'Hình chiếu vuông góc của điểm $M(2; 1; 5)$ trên mặt phẳng $x + y + z - 2 = 0$ là', '$H(0; -1; 3)$', '$H(4; 3; 7)$', '$H(1; 0; 4)$', '$H(0; 1; 1)$', '$H(2 + t; 1 + t; 5 + t)$ thuộc mặt phẳng nên $8 + 3t - 2 = 0$, $t = -2$, suy ra $H(0; -1; 3)$.');

INSERT INTO questions (id, subject_code, level_code, grade, topic_id, topic, difficulty, content, option_a, option_b, option_c, option_d, correct,
                       explanation, source, origin, status, created_by)
SELECT ('20000000-0000-0000-0000-' || lpad((14000 + q.n)::text, 12, '0'))::uuid, 'TOAN', 'LUYEN_THI', t.grade, t.id, t.name, q.difficulty, q.content,
       o.a[1], o.a[2], o.a[3], o.a[4], substr('ABCD', q.n % 4 + 1, 1), q.explanation, 'Câu mẫu do AI soạn, chờ duyệt', 'AI', 'PENDING',
       '00000000-0000-0000-0000-000000000001'
FROM demo_questions q
CROSS JOIN LATERAL (SELECT CASE q.n % 4 WHEN 0 THEN ARRAY[ok, w1, w2, w3] WHEN 1 THEN ARRAY[w1, ok, w2, w3]
                                        WHEN 2 THEN ARRAY[w1, w2, ok, w3] ELSE ARRAY[w1, w2, w3, ok] END AS a) o
JOIN LATERAL (SELECT coalesce(m.id, x.id) AS id, coalesce(m.name, x.name) AS name, coalesce(m.grade, x.grade) AS grade
              FROM topics x LEFT JOIN topics m ON m.id = x.merged_into
              WHERE x.subject_code = 'TOAN' AND x.level_code = 'LUYEN_THI' AND topic_key(x.name) = topic_key(q.topic) LIMIT 1) t ON true
ON CONFLICT (id) DO NOTHING;

DROP TABLE demo_questions;
