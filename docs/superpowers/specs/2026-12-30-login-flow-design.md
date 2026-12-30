# Thiết kế lại luồng đăng nhập, đăng ký, Google và Facebook

Ngày: 2026-12-30 · Nhánh: `feature/login-flow` · Trạng thái: **đã làm 2026-12-30, còn chờ thử bằng tài khoản Google và Facebook thật**

Số dòng trích dẫn tính theo working tree ngày 2026-12-30, gồm cả phần giao diện đăng nhập chưa commit.

## 1. Mục đích

Học sinh (gồm phụ huynh tìm gia sư cho con) là đối tượng mặc định của Lumi. Họ thường gặp màn đăng nhập khi đang xem một gia sư. Luồng mới phải giúp họ đăng nhập hoặc tạo tài khoản rồi quay lại đúng gia sư đó, không phải trả lời câu hỏi mà hệ thống đã biết đáp án.

### Mục tiêu

1. Mỗi thời điểm màn hình chỉ có một việc cần làm.
2. Không hỏi vai trò khi điểm truy cập đã cho biết vai trò.
3. Không tạo tài khoản Google/Facebook khi người dùng chưa bấm xác nhận.
4. Không mất trang đang xem khi chuyển giữa đăng nhập, đăng ký, xác minh email và quên mật khẩu.
5. Popup và trang riêng dùng chung nội dung, thứ tự và hành vi.

### Không được xảy ra

- Tài khoản đang dùng bị đổi vai trò.
- Người dùng vào một tài khoản có vai trò khác với điều họ vừa chọn mà không được báo.
- `next` đưa người dùng sang trang ngoài Lumi hoặc khu vực của vai trò khác.
- Giao diện hiện tên, ảnh hoặc email mà nhà cung cấp không trả về.

### Ngoài phạm vi

- Một tài khoản có hai vai trò; đổi vai trò tài khoản.
- "Ghi nhớ đăng nhập" cho Google/Facebook. Hiện phiên này luôn dài 2 giờ.
- Lưu tên và ảnh Google/Facebook vào hồ sơ.

## 2. Luồng hiện tại vướng ở đâu

| # | Vấn đề | Bằng chứng trong code |
|---|---|---|
| 1 | Chuyển từ Đăng nhập sang Đăng ký thì mất `next`. | `login-form.tsx:86`: link là `/register`, không kèm tham số. |
| 2 | Xác minh email xong không về trang cũ. | `register-form.tsx:47` và `login-form.tsx:64` không truyền `next`; `email-form.tsx:35` luôn về trang chủ của vai trò. Đặt lại mật khẩu cũng vậy (`email-form.tsx:41`). |
| 3 | Popup ở trang tìm gia sư làm mất bộ lọc. | `login-dialog.tsx:23` chỉ truyền `pathname`, trong khi bộ lọc của `/tutors` nằm trong query. |
| 4 | Hết phiên thì mất phần query. | `api.ts:43` chỉ lưu `pathname`, nên `/support/tickets?view=&id=` không mở lại đúng mục. |
| 5 | Vẫn hỏi vai trò dù đã rõ. | `social-login.tsx:108` hiện `RoleChoice` với mọi email mới từ form đăng nhập. |
| 6 | Hai bước hiện cùng lúc. | Trạng thái chờ xác nhận nằm trong `SocialLogin`, còn form email nằm ở `LoginForm`, nên form cũ không thể ẩn. |
| 7 | Đăng ký gia sư bằng tài khoản Google đã có vai trò Học sinh thì vào thẳng `/learner`, không giải thích. | Backend trả vai trò thật và bỏ qua `role` gửi lên (`AuthController.java:178-185`, `208-215`). Backend làm đúng; giao diện thiếu thông báo. |
| 8 | Gia sư bấm vào phần đặt lịch gặp ngõ cụt. | `booking-card.tsx:41-44`: có câu "Đăng nhập bằng tài khoản Học sinh…" nhưng không có nút nào. |
| 9 | Đăng nhập xong phải tìm lại nút "Đặt lịch học". | `booking-card.tsx:44` đưa về trang gia sư nhưng không mở hộp thoại đặt lịch. |
| 10 | Lịch đang chọn dở bị mất khi hết phiên. | Bản nháp chỉ nằm trong bộ nhớ của trang (`request-flow.ts`), còn lỗi 401 tải lại cả trang. |
| 11 | Đăng ký dở dang có thể khóa sai vai trò. | Xem mục 7, cần sửa backend. |

Phần nên giữ: form email đứng trước Google/Facebook, link "Trở thành gia sư" tới `/register?role=TUTOR`, tài khoản demo chia nhóm, nút tạo tài khoản ghi rõ vai trò.

## 3. Các cách làm

| Cách | Nội dung | Được | Mất |
|---|---|---|---|
| **A. Một khối nhiều bước, dùng chung (đề xuất)** | Popup và trang cùng dựng `LoginForm`. Khối này giữ bước hiện tại và chỉ vẽ một bước. | Popup và trang luôn giống nhau. Khách không rời trang đang xem khi đăng nhập. Không thêm route. | Phải chuyển trạng thái Google/Facebook từ `SocialLogin` lên `LoginForm`. |
| B. Popup chỉ để đăng nhập | Đăng ký và xác nhận tài khoản mới luôn mở trang riêng. | Popup ngắn. | Phiên Google/Facebook vừa xác thực phải chuyển sang trang khác, tức là đưa token qua URL hoặc bộ nhớ trình duyệt. Không nên vì lý do bảo mật. |
| C. Bỏ popup | Mọi lối vào đều tới `/login`. | Ít code nhất. | Khách rời trang gia sư chỉ để đăng nhập. Bỏ một phần đã làm và đang dùng tốt. |

Chọn A.

## 4. Quy tắc

### 4.1 Vai trò lấy từ đâu

Chỉ có một tín hiệu: `role=TUTOR` trên URL đăng ký. Mọi trường hợp khác là học sinh. Không cần ghi lại người dùng đến từ trang tìm kiếm, trang gia sư hay trang chủ, vì tất cả cho cùng kết quả.

| Điểm truy cập | Màn đầu tiên | Vai trò nếu tạo mới | Sau khi xong |
|---|---|---|---|
| "Đăng nhập" trên header | Popup đăng nhập | Học sinh | Trang đang xem, gồm cả bộ lọc; từ trang chủ thì về khu của vai trò |
| "Đăng ký" trên header, footer | `/register` | Học sinh | Khu của học sinh, hoặc `next` nếu có |
| "Trở thành gia sư" | `/register?role=TUTOR` | Gia sư | `/tutor/profile` để khai hồ sơ |
| "Đặt lịch học" khi chưa đăng nhập | `/login?next=/tutors/{id}?book=1` | Học sinh | Đúng gia sư, hộp thoại đặt lịch tự mở |
| Vào trang cần đăng nhập, hoặc hết phiên | `/login?next=…` | Học sinh | Đúng trang cũ, gồm query |

Giá trị `next` luôn được mã hóa bằng `encodeURIComponent`; bảng trên viết thô cho dễ đọc.

### 4.2 Trang đến sau khi đăng nhập

Một hàm thuần `landing(role, home, next)` quyết định, dùng ở mọi nơi:

1. `next` phải cùng origin sau khi phân tích bằng `new URL`. Giá trị có dấu `\` hoặc ký tự điều khiển bị bỏ.
2. `next` là trang công khai `/tutors`, `/tutors/{id}` hoặc `/help`: dùng cho mọi vai trò.
3. `next` thuộc khu của đúng vai trò: dùng.
4. Còn lại: về trang chủ của vai trò.
5. Tài khoản gia sư vừa tạo luôn tới `/tutor/profile`, bỏ qua `next`.

"Vừa tạo" có hai tín hiệu: xác minh email lần đầu (`verify-email`), hoặc đăng nhập Google, Facebook thành công sau khi đã đi qua bước xác nhận tạo tài khoản. Gia sư đã có tài khoản mà đăng nhập từ màn đăng ký không qua bước xác nhận, nên vẫn về đúng `next`. Nơi gọi truyền tín hiệu này vào `landing`. Đường dẫn khai hồ sơ là một hằng số duy nhất, vì Task workspace sẽ đổi nó sang `/tutor/teaching-profile`.

Hàm này chỉ phục vụ điều hướng. Quyền thật vẫn do backend kiểm tra: `POST /api/v1/bookings/plans` đã có `hasRole('LEARNER')` (`PlanController.java:91-92`).

## 5. Sơ đồ luồng

### 5.1 Tổng thể

```text
 Đăng nhập (popup, /login)          Đăng ký (/register, popup)
        |                                   |
        |<---- link qua lại, giữ next ----->|
        |                                   |
  +-----+---------+                 +-------+-------+
  |               |                 |               |
 Mật khẩu   Google/Facebook   Google/Facebook     Email
  |               |                 |               |
  |               +--------+--------+               v
  |                        |                  Nhập mã email
  |                 Đã có tài khoản?          (/verify-email)
  |                  |            |                 |
  |                 Có          Chưa                |
  |                  |            |                 |
  |                  |            v                 |
  |                  |     [Xác nhận tạo TK]        |
  |                  |            |                 |
  |                  |      Google: xong            |
  |                  |      Facebook: nhập mã       |
  |                  v            |                 |
  |          Đăng ký mà vai trò   |                 |
  |          khác tiêu đề?        |                 |
  |            |        |         |                 |
  |          Không      Có        |                 |
  |            |        v         |                 |
  |            |   [Báo vai trò]  |                 |
  v            v        v         v                 v
  +------------+--------+----+----+-----------------+
                             |
                    landing(role, home, next)
```

Tài khoản Facebook đã có trên Lumi nhưng chưa liên kết đi thẳng tới bước nhập mã, không qua bước xác nhận tạo tài khoản.

### 5.2 Đặt lịch học

```text
/tutors/{id}  (ai cũng xem được)
      |
 [Đặt lịch học]
      |
      +-- Học sinh ---------> hộp thoại đặt lịch
      |
      +-- Chưa đăng nhập ---> /login?next=/tutors/{id}?book=1
      |                             |
      |                   đăng nhập / đăng ký / nhập mã
      |                             |
      |                  /tutors/{id}?book=1
      |                       |              |
      |                   Học sinh      Vai trò khác
      |                       |              |
      |              tự mở hộp thoại         |
      |              và xóa book=1           |
      |                                      v
      +-- Gia sư, nội bộ ----> thông báo + [Đổi tài khoản]
```

Xóa `book=1` khỏi URL ngay khi mở hộp thoại, để F5 hoặc nút Quay lại không mở lại hộp thoại ngoài ý muốn.

## 6. Màn hình

Mọi màn dùng cùng khối trong popup (tối đa 460px) và trang riêng (cột phải 480px từ 1024px). Bỏ hai tab phía trên: link cuối form đã làm việc đó, còn tab khiến "đăng ký" trông như lựa chọn ngang hàng với việc đang làm.

### 6.1 Đăng nhập

```text
+------------------------------------------+
|            Đăng nhập vào Lumi            |
|                                          |
|  Tên đăng nhập hoặc email                |
|  [                                    ]  |
|  Mật khẩu                                |
|  [                                 👁 ]  |
|  [ ] Ghi nhớ đăng nhập   Quên mật khẩu?  |
|  [             Đăng nhập              ]  |
|  ---------------- hoặc ----------------  |
|  [ G   nút chuẩn của Google           ]  |
|  [ f   Đăng nhập với Facebook         ]  |
|                                          |
|        Chưa có tài khoản? Đăng ký        |
+------------------------------------------+
  > Tài khoản demo   (thu gọn: Học sinh | Gia sư | Nội bộ)
```

Khi đến từ nút đặt lịch, dưới tiêu đề có thêm dòng: "Đăng nhập bằng tài khoản học sinh để đặt lịch. Bạn sẽ quay lại đúng gia sư đang xem."

### 6.2 Đăng ký học sinh: `/register`

```text
+------------------------------------------+
|          Tạo tài khoản học sinh          |
|  Dành cho học sinh và phụ huynh tìm      |
|  gia sư cho con.                         |
|                                          |
|  Email                 [              ]  |
|  Tên đăng nhập         [              ]  |
|  Mật khẩu              [              ]  |
|  Nhập lại mật khẩu     [              ]  |
|  [       Tạo tài khoản học sinh       ]  |
|  ---------------- hoặc ----------------  |
|  [ G   nút chuẩn của Google           ]  |
|  [ f   Đăng ký với Facebook           ]  |
|                                          |
|        Đã có tài khoản? Đăng nhập        |
|  Bạn muốn trở thành gia sư? Đăng ký gia sư |
+------------------------------------------+
```

### 6.3 Đăng ký gia sư: `/register?role=TUTOR`

```text
+------------------------------------------+
|           Tạo tài khoản gia sư           |
|  1. Tạo tài khoản                        |
|  2. Khai hồ sơ: môn, cấp học, khu vực    |
|  3. Lumi duyệt hồ sơ rồi bạn nhận lớp    |
|                                          |
|  (cùng các ô nhập như đăng ký học sinh)  |
|  [        Tạo tài khoản gia sư        ]  |
|  ---------------- hoặc ----------------  |
|  [ G   nút chuẩn của Google           ]  |
|  [ f   Đăng ký với Facebook           ]  |
|                                          |
|        Đã có tài khoản? Đăng nhập        |
|  Bạn tìm gia sư? Đăng ký tài khoản học sinh |
+------------------------------------------+
```

Cột trái từ 1024px đổi sang nội dung cho người dạy: tự khai lịch nhận dạy, nhận yêu cầu học, theo dõi học sinh bằng bài kiểm tra. Không nêu số liệu thu nhập hoặc số học sinh.

Hai màn đăng ký dùng chung một component, khác nhau ở một bảng chữ theo vai trò.

### 6.4 Đang xác thực

```text
+------------------------------------------+
|            Đăng nhập vào Lumi            |
|                                          |
|        Đang xác thực với Google…         |
+------------------------------------------+
```

Thay cả form, để không bấm được "Đăng nhập" khi yêu cầu Google đang chạy.

### 6.5 Xác nhận tạo tài khoản

```text
+------------------------------------------+
|  ← Quay lại                              |
|         Chào mừng bạn đến với Lumi       |
|                                          |
|                 [Avatar]                 |
|               Nguyễn Văn A               |
|             example@gmail.com            |
|                                          |
|  Bạn sẽ tạo tài khoản học sinh để tìm    |
|  gia sư và đặt lịch học.                 |
|  Loại tài khoản không đổi được sau khi   |
|  tạo.                                    |
|                                          |
|  [      Tạo tài khoản và tiếp tục     ]  |
|          Sử dụng tài khoản khác          |
|                                          |
|     Bạn là gia sư? Tạo tài khoản gia sư  |
+------------------------------------------+
```

- Luồng gia sư ghi: "Bạn sẽ tạo tài khoản gia sư. Sau đó bạn khai hồ sơ và chờ Lumi duyệt để nhận lớp."
- Thiếu ảnh thì hiện chữ cái đầu. Thiếu tên thì bỏ dòng tên. Không điền thay.
- Google: tên, ảnh, email đọc từ ID token. Facebook: web gọi `FB.api("/me", {fields: "name,picture,email"})` bằng phiên vừa cấp; quyền `public_profile,email` đang xin đã đủ. Dữ liệu này chỉ để hiển thị, không gửi lên backend; backend vẫn tự kiểm tra token và lấy email. Lệnh lỗi thì hiện bước xác nhận không kèm tên và ảnh.
- **Lần gọi đầu không gửi `role`**, vì backend hiểu có `role` là được phép tạo tài khoản. Nhận `ROLE_REQUIRED` mới hiện bước này, và chỉ gửi `role` khi người dùng bấm "Tạo tài khoản và tiếp tục". Đóng hoặc quay lại trước đó không tạo bản ghi nào.
- Dòng "Bạn là gia sư?" đổi vai trò ngay tại chỗ, không phải xác thực lại. Dòng này không hiện khi đến từ nút đặt lịch.

### 6.6 Nhập mã Facebook

```text
+------------------------------------------+
|  ← Quay lại                              |
|          Xác nhận email của bạn          |
|  Nhập mã 6 số vừa gửi đến                |
|  example@gmail.com                       |
|                                          |
|  [ _ _ _ _ _ _ ]                         |
|  [       Xác nhận và đăng nhập        ]  |
|  [        Gửi lại mã sau 52s          ]  |
+------------------------------------------+
```

### 6.7 Tài khoản đã có vai trò khác

Chỉ hiện ở màn đăng ký, khi vai trò thật khác tiêu đề. Ở màn đăng nhập, người dùng không chọn vai trò nên vào thẳng.

```text
+------------------------------------------+
|       Bạn đã có tài khoản học sinh       |
|  example@gmail.com đang là tài khoản     |
|  học sinh trên Lumi. Để dạy học, hãy     |
|  đăng ký bằng một email khác.            |
|                                          |
|  [   Tiếp tục với tài khoản học sinh  ]  |
|          Sử dụng tài khoản khác          |
+------------------------------------------+
```

Lúc này phiên đăng nhập đã được tạo. "Sử dụng tài khoản khác" gọi `/auth/logout` rồi về bước đầu. Đóng popup ở bước này tương đương "Tiếp tục".

### 6.8 Thẻ đặt lịch với tài khoản không phải học sinh

```text
+------------------------------------------+
|  Học với Trần Thị B                      |
|  Học phí dự kiến, thời lượng, hình thức  |
|                                          |
|  ! Bạn đang dùng tài khoản gia sư. Chỉ   |
|    tài khoản học sinh đặt được lịch học. |
|  [       Đổi sang tài khoản khác      ]  |
|  [           Xem lịch trống           ]  |
+------------------------------------------+
```

Nút đổi tài khoản đăng xuất rồi mở `/login?next=/tutors/{id}?book=1`. Còn thay đổi chưa gửi lên máy chủ thì hỏi lại, đúng quy tắc của `AccountMenu`. Phần hỏi lại được tách ra dùng chung, không chép.

### 6.9 Mobile và tiếp cận

- Ở 360px: một cột, không cuộn ngang; nút Google rộng theo khung (Google giới hạn tối đa 400px).
- Popup cao tối đa 90vh và cuộn bên trong. Ở bước 6.5, 6.6, 6.7, bấm ra ngoài không đóng popup; nút X và Esc vẫn đóng được.
- Đổi bước thì chuyển focus tới tiêu đề mới. Trạng thái chờ có `role="status"`.
- Mỗi trang đúng một `h1`; trong popup là `h2`.

## 7. Đề xuất sửa backend: đăng ký chưa kích hoạt

Đây là chỗ duy nhất giao diện không tự xử lý được.

**Tình huống.** Một người đăng ký bằng email, chọn Gia sư, nhưng không nhập mã. Sau đó họ, hoặc chủ thật của email, bấm Google ở luồng học sinh. Backend tìm thấy bản ghi chưa xác minh nên không trả `ROLE_REQUIRED`. Google xác minh email và đăng nhập ngay với vai trò Gia sư (`AuthController.java:207-221`); Facebook làm vậy sau khi mã đúng (`177-200`). Người dùng không thấy bước xác nhận và nhận một vai trò không chọn, không đổi được. Facebook gặp lỗi này cả khi người dùng tự bỏ dở bước nhập mã rồi quay lại với vai trò khác.

**Đề xuất.** Với tài khoản **chưa từng xác minh email**, Google và Facebook xử lý như email mới:

- Thiếu `role` thì trả 409 `ROLE_REQUIRED`.
- Có `role` thì đặt vai trò đó khi email đã được chứng minh: với Google là ngay lúc đó, với Facebook là sau khi mã đúng.

Việc này không trái với quy tắc "không đổi vai trò tài khoản đã tồn tại". Tài khoản có email chưa xác minh không đăng nhập được bằng cách nào mà không xác minh trước, nên chưa ai dùng nó. Tài khoản đã xác minh giữ nguyên vai trò.

**Hai đường khác cũng kích hoạt tài khoản:** `verify-email` và `password/reset` (`AuthController.java:119-155`). Cả hai giữ vai trò đang ghi trong bản ghi. Không đổi hành vi này: người đăng ký bằng email đã tự chọn vai trò, và chặn đặt lại mật khẩu sẽ làm họ kẹt nếu quên mật khẩu trước khi xác minh. Giới hạn đã biết: người bỏ dở Facebook với vai trò này, xác nhận lại với vai trò khác nhưng không nhập mã, rồi đặt lại mật khẩu bằng email thì nhận vai trò của lần đầu. Hành vi này có test để không đổi ngoài ý muốn.

Không cần migration. Không đổi hình dạng request hoặc response.

## 8. Phản biện định hướng ban đầu

1. **Chữ trên nút Google không tự đặt được.** Google chỉ cho chọn trong bốn mẫu (`signin_with`, `signup_with`, `continue_with`, `signin`) và tự dịch theo `locale`. Đề xuất dùng `signin_with` ở đăng nhập và `signup_with` ở đăng ký, chấp nhận câu chữ của Google. Tự vẽ nút sẽ phải đổi cách xác thực. Nút Facebook là của Lumi nên ghi đúng như yêu cầu.
2. **Facebook tạo mới cần hai bước, không gộp được.** Backend chỉ được tạo tài khoản sau khi người dùng xác nhận, và chỉ gửi mã sau khi có tài khoản. Bỏ mã thì người giữ một Facebook có email chưa xác minh sẽ chiếm được tài khoản Lumi của email đó.
3. **Cần một lối thoát cho gia sư ở bước xác nhận.** Gia sư mới thường bấm "Đăng nhập" rồi chọn Google. Nếu màn xác nhận chỉ có học sinh, họ sẽ tạo nhầm một tài khoản không đổi được vai trò. Một dòng link giải quyết việc này mà không đưa hai ô chọn trở lại.
4. **Báo vai trò khi đăng ký trùng.** Định hướng ghi "đã có tài khoản thì đăng nhập, không hỏi lại". Đề xuất giữ đúng như vậy ở màn đăng nhập, nhưng ở màn đăng ký thì báo một lần khi vai trò khác tiêu đề. Nếu không, người bấm "Trở thành gia sư" sẽ rơi vào trang học sinh mà không hiểu vì sao.
5. **Chưa cho khách chọn lịch trước khi đăng nhập.** Cách đó thu hút hơn, nhưng lịch trống sau khi đăng nhập còn trừ lịch riêng của học sinh, nên ca đã chọn có thể biến mất. Đề xuất đăng nhập trước, rồi tự mở hộp thoại.

## 9. Trường hợp ngoại lệ

| Trường hợp | Xử lý |
|---|---|
| Đóng cửa sổ Google | Google không báo lại; form giữ nguyên, bấm lại được. |
| Hủy hoặc không cấp quyền Facebook | Không có `authResponse`: ở lại form, báo "Bạn đã hủy đăng nhập Facebook hoặc chưa cấp quyền." |
| Facebook không có email | 400 `FACEBOOK_EMAIL_REQUIRED`: về form, kèm nút "Cấp quyền email", gọi lại `FB.login` với `auth_type: "rerequest"`. |
| Phiên Google/Facebook hết hạn khi đang ở bước xác nhận | 401: về form, báo "Phiên xác thực đã hết hạn. Hãy chọn lại tài khoản." Token Google có hạn một giờ. |
| "Sử dụng tài khoản khác" với Google | Về form. Bấm lại nút, Google hiện màn chọn tài khoản, có mục dùng tài khoản khác. |
| "Sử dụng tài khoản khác" với Facebook | Về form. Tài liệu Facebook không nói rõ `FB.login` có hiện lại màn chọn khi trình duyệt đang đăng nhập Facebook. Phải thử thật trước khi chốt. Phương án dự phòng: hướng dẫn đăng xuất Facebook rồi thử lại. Không tự gọi `FB.logout()` vì lệnh này có thể đăng xuất người dùng khỏi chính Facebook. |
| Mã Facebook sai | Ở lại bước nhập mã, giữ email, báo lỗi. |
| Gửi lại mã khi chưa đủ 60 giây | Nút khóa và đếm ngược như hiện nay. Mã trước vẫn dùng được. |
| Quay lại từ bước nhập mã rồi chọn vai trò khác | Vai trò lấy theo lần xác nhận cuối, nhờ thay đổi ở mục 7. |
| Tài khoản bị hạn chế, tài khoản nội bộ dùng Facebook | Về form và hiện thông báo của backend, như hiện nay. |
| Tắt cấu hình Google hoặc Facebook | Nút khóa kèm dòng "chưa được cấu hình", như hiện nay. |
| Không tải được script Google/Facebook | Báo tải lại trang; form email vẫn dùng được. |
| Email đăng ký đã có tài khoản | Lỗi `EMAIL_TAKEN` kèm link "Đăng nhập", giữ `next`. |
| Đăng nhập đúng mật khẩu nhưng chưa xác minh | Sang `/verify-email`, giữ `next`. Mã cũ có thể đã hết hạn, nên câu hướng dẫn nhắc bấm "Gửi lại mã". |
| Đã đăng nhập ở tab khác rồi mở `/login?next=…` | `proxy.ts` dùng cùng hàm `landing` thay vì luôn về trang chủ. |
| Hết phiên khi đang đặt lịch | Bản nháp lưu trong `sessionStorage` theo tài khoản, gia sư và loại thao tác (đặt mới, hoặc gia hạn kèm id kỳ), và bị xóa khi gửi thành công. Đăng nhập lại cùng tài khoản thì khôi phục; tài khoản khác không thấy. Ca không còn trống bị bỏ kèm thông báo sẵn có. |
| Trình duyệt chặn `sessionStorage` | Đặt lịch vẫn chạy, chỉ không khôi phục được bản nháp. |
| `next` độc hại: `//evil.com`, `/\evil.com`, `https://…` | Bị bỏ, về trang chủ của vai trò. |

## 10. File và API dự kiến thay đổi

### Web

| File | Thay đổi |
|---|---|
| `features/identity/auth-flow.ts` (mới) | Hàm thuần: kiểm tra `next`, `landing`, dựng link giữ `next`, đọc tên/ảnh/email từ token Google để hiển thị. |
| `features/identity/auth-flow.test.ts` (mới) | Test các hàm trên, gồm `next` độc hại và tên tiếng Việt có dấu. |
| `features/identity/login-form.tsx` | Giữ bước hiện tại, bỏ tab, thêm link qua lại. |
| `features/identity/social-login.tsx` | Chỉ còn hai nút và việc gọi nhà cung cấp; ba bước 6.5–6.7 tách thành component. Chữ nút theo ngữ cảnh. |
| `features/identity/register-form.tsx` | Bỏ `RoleChoice`; bảng chữ theo vai trò. |
| `features/identity/email-form.tsx`, ba trang `verify-email`, `forgot-password`, `reset-password` | Nhận và chuyển tiếp `next`. |
| `app/(auth)/register/page.tsx`, `login/page.tsx` | Chỉnh prop. |
| `components/layout/auth-showcase.tsx` | Nội dung cho gia sư. |
| `components/layout/login-dialog.tsx` | Truyền cả query; không đóng khi bấm ra ngoài ở các bước giữa. |
| `features/booking/request/booking-card.tsx`, `request-flow.ts` (và test) | Nút cho khách, thông báo sai vai trò, tự mở với `book=1`, lưu và khôi phục bản nháp. |
| `features/tutors/tutor-detail.tsx`, `app/(public)/tutors/[id]/page.tsx` | Truyền `accountId` xuống thẻ đặt lịch. |
| `components/layout/account-menu.tsx`, `lib/logout.ts` (và test) | Tách phần hỏi lại; cho phép chọn trang đến sau khi đăng xuất. |
| `lib/api.ts` (và test), `proxy.ts` | Giữ query; dùng `landing`. |

### Backend (nếu duyệt mục 7)

| File | Thay đổi |
|---|---|
| `identity/authentication/AuthController.java` | Nhánh tài khoản chưa xác minh của Google và Facebook. |
| `identity/accounts/Account.java` | Một phương thức đặt vai trò, từ chối khi email đã xác minh. |
| `DemoAccountsPostgresTest.java` | Test: danh sách ở mục 11. |

### API và tài liệu

- Không thêm endpoint. `/auth/google` và `/auth/facebook` của web đã trả `role`, đủ để phát hiện khác vai trò.
- `docs/api/README.md`: bổ sung điều kiện trả `ROLE_REQUIRED` (nếu duyệt mục 7).
- `DESIGN.md` mục 4, `docs/architecture/domain-map.md`, `docs/architecture/flows.md`: cập nhật theo luồng mới.

### Phần đang sửa dở

Chín file chưa commit trên nhánh trùng với phạm vi này. Giữ: link `/register?role=TUTOR` ở header, footer và trang chủ; tài khoản demo chia nhóm; nút ghi rõ vai trò. Thay: hai tab và `RoleChoice`. Để không mất gì, commit nguyên trạng phần này trước, rồi sửa tiếp trên đó. `web/next-env.d.ts` là file tự sinh, không đưa vào commit.

## 11. Kiểm tra khi làm xong

1. `npm --prefix web run typecheck`, `test`, `build`; test của `identity-service` nếu sửa backend.
2. Test backend trong `DemoAccountsPostgresTest` (cần Docker, vì phải đếm bản ghi thật), đếm số tài khoản trước và sau từng bước:
   - thiếu `role` với email mới hoặc chưa xác minh: `ROLE_REQUIRED`, không tạo bản ghi;
   - tài khoản đã xác minh: giữ vai trò dù gửi `role` khác;
   - Facebook sai mã: chưa đổi vai trò; đúng mã: nhận vai trò của lần xác nhận cuối;
   - Google xác minh trong lúc Facebook đang chờ mã: mã Facebook cũ không còn dùng được;
   - đặt lại mật khẩu và xác minh email trên tài khoản chưa xác minh: giữ vai trò đã ghi.
3. Trên trình duyệt ở 360px và 1280px, cả popup và trang riêng: đăng nhập, đăng ký hai vai trò, xác minh email qua Mailpit, quên mật khẩu, mỗi luồng có và không có `next`.
4. Đặt lịch: khách, học sinh, gia sư, hết phiên giữa chừng.
5. Google và Facebook thật: tài khoản mới, đã có, sai vai trò, hủy, dùng tài khoản khác. Cần tài khoản thử của chủ dự án.

## 12. Quyết định đã duyệt (2026-12-30)

| # | Câu hỏi | Quyết định |
|---|---|---|
| 1 | Sửa backend cho đăng ký chưa kích hoạt (mục 7)? | Có. Nếu không, vẫn còn đường vào sai vai trò mà không qua xác nhận. |
| 2 | Khách đăng nhập trước rồi mới chọn lịch, hay chọn lịch trước? | Đăng nhập trước. |
| 3 | Giữ dòng "Bạn là gia sư?" ở bước xác nhận? | Giữ. |
| 4 | Commit nguyên trạng phần đang sửa dở trước khi làm? | Có. |
