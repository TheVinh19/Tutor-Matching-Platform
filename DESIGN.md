# Lumi — Quy chuẩn giao diện

> **Hướng thiết kế đã duyệt ngày 01/01/2027** — xem [mục 8](#8-hướng-thiết-kế-cho-đợt-cập-nhật-toàn-dự-án) trước khi làm mới giao diện. Các mục 1–7 mô tả hệ thống hiện tại. Mục 8 ghi những thay đổi dự kiến, chưa triển khai toàn dự án.

Áp dụng cho toàn bộ `web/`. Màn mới làm theo chuẩn này; màn cũ chuyển dần khi được sửa. Đổi token, component hoặc pattern chung thì cập nhật tài liệu này trong cùng commit.

## 1. Nguyên tắc

1. **Thông tin giúp quyết định đi trước trang trí.** Với phụ huynh, thứ tự là: môn và cấp học, hình thức, khoảng cách khi học trực tiếp, lịch rảnh, tín hiệu tin cậy (đã duyệt, số buổi dạy, nhận xét).
2. **Mỗi vùng có một hành động chính**, nhãn nói rõ kết quả: "Tìm gia sư", "Gửi yêu cầu học", "Lưu thay đổi".
3. **Màu có mục đích.** Cam là màu thương hiệu, dùng cho CTA, link và mục đang chọn. Trạng thái nghiệp vụ dùng màu ngữ nghĩa.
4. **Không có số liệu giả.** Con số lấy từ API. Hình minh hoạ có dữ liệu bịa phải ghi "Ví dụ".

## 2. Token (`web/src/app/globals.css`)

| Vai trò | Giá trị | Dùng cho |
|---|---|---|
| `primary` | `#C2410C` | CTA, link, mục menu đang chọn (chữ trắng trên nền này đạt 5.2:1) |
| `accent` | `#FFF1E6` | Nền mục chọn, chip điều kiện lọc |
| `heading` / `foreground` | `#24292D` | Tiêu đề, chữ quan trọng |
| `muted-foreground` | `#595D69` | Chữ phụ, metadata |
| `border` | `#E8ECF1` | Viền card, đường kẻ |
| `input` | `#8C939E` | Viền ô nhập (đạt 3:1) |
| `page` | `#F5F7F9` | Nền vùng làm việc |
| `cream` | `#FFF8EE` | Nền đầu trang công khai (trang chủ, `/tutors`). Chữ `primary` trên nền này đạt 4.9:1 |
| `navy` | `#1D3B53` | Banner, footer, khối hero |
| `highlight` | `#F7C32E` | Nhãn "Ví dụ", điểm nhấn nhỏ |
| `pastel-1..4` | `#FEF5E4` `#ECEEF1` `#F1EEFB` `#E7F5F6` | Nền thẻ số liệu, ô icon (chỉ đặt icon, không đặt chữ màu cam lên `pastel-2`) |
| `avatar-1..4` | `#FFE3CF` `#FDE9BF` `#E0D9F8` `#CDEBEE` | Nền chữ cái đầu khi chưa có ảnh, chữ `navy` |
| `success` | `#047857` trên `#E7F8F3` | Đạt, xong, đã duyệt |
| `warning` | `#92400E` trên `#FEF5E4` | Đang chờ |
| `info` | `#066AC9` trên `#E6F0FA` | Đang diễn ra |
| `destructive` | `#C42032` | Lỗi, thao tác phá huỷ |
| `chart-1..6` | `#F2A27C` → `#5C1A04` | Biểu đồ có thứ tự thời gian: cũ nhạt, mới đậm. Lấy bằng `chartColor(i, n)` trong `features/assessment/comparing.ts`. Không dùng cho chữ |
| `course-1..6`, `course-1..6-soft` | `#066AC9` `#0F7B55` `#6D4BC4` `#A16207` `#0E7490` `#BE185D` | Màu của một khóa học: vạch đậm và nền nhạt cho chữ `heading`. Gán theo thứ tự chốt khóa (`coursesOf`), khóa thứ bảy lặp lại. Luôn đi kèm tên môn và người học hoặc gia sư. Lấy class qua `COURSE_COLOR` |

Màu trạng thái lấy từ `web/src/config/labels.ts` (`Tone`): chờ là `warning`, đang diễn ra là `info`, xong là `success`, trung tính là `outline`, xấu là `destructive`. Badge luôn có chữ, xuống dòng khi hết chỗ chứ không cắt chữ.

Class Tailwind phải viết tĩnh. Cần đổi theo dữ liệu thì dùng map hằng số (xem `PASTEL` trong `components/common.tsx`).

## 3. Chữ, khoảng cách, hình dạng

- Font **Be Vietnam Pro** (400–800), khai báo một lần trong `app/layout.tsx`.
- Font **Lora** 600 (`font-serif`) chỉ dùng cho tiêu đề lớn của trang công khai: hero, đầu trang `/tutors`, tên gia sư, H2 trang chủ. Khai báo ở `app/(public)/layout.tsx` nên không gian làm việc không tải font này. Phần nhấn trong tiêu đề viết nghiêng, màu `primary`.
- Cỡ chữ: H1 trang `text-2xl font-bold`; H1 hero `font-serif text-4xl sm:text-5xl lg:text-6xl font-semibold`; H2 mục `font-serif text-3xl font-semibold` (trang chủ) hoặc `text-xl font-semibold` (workspace); nội dung `text-sm`; metadata `text-xs`.
- Mỗi trang đúng một `h1`.
- Khoảng cách theo bội số 4px. Giữa các mục lớn của trang chủ `pt-16`; giữa các card `gap-4`.
- Bo góc: control 8px (`rounded-lg`), card 12px (`rounded-xl`), banner và popup 16px (`rounded-2xl`).
- Nút: CTA chính `size="lg"` (40px); nút thường cao 36px; nút nhỏ trong bảng và danh sách `size="sm"`.

## 4. Bố cục

| Khu | Khung | Ghi chú |
|---|---|---|
| Công khai (`(public)`) | `PublicHeader` + `SiteFooter` | Nội dung `max-w-6xl px-4`. Link đăng nhập, đăng ký ở header và footer giữ trang đang xem (`useHere`). "Đăng nhập" mở popup (`LoginDialog`) một cột, dùng cùng khối `LoginForm` với `/login` và `/register`. Tài khoản demo chia nhóm trong mục thu gọn, mặc định mở nhóm Học sinh. |
| Đăng nhập, đăng ký (`(auth)`) | `PublicHeader loginLink` + 2 cột từ 1024px | Mỗi lúc chỉ hiện một bước: biểu mẫu, đang xác thực, xác nhận tạo tài khoản, nhập mã Facebook, hoặc báo tài khoản có vai trò khác. Biểu mẫu mật khẩu đứng trên, Google và Facebook ở dưới. Không có ô chọn vai trò: `/register` là học sinh, `/register?role=TUTOR` là gia sư, tiêu đề và nút ghi rõ vai trò. Link giữa các trang tạo bằng `authLink` để giữ `next`; trang đến sau khi đăng nhập do `landing` quyết định (`features/identity/auth-flow.ts`). |
| Workspace (`(workspace)`) | `WorkspaceShell` | Sidebar 240px từ 1024px; dưới 1024px dùng nút "Mở menu". Menu khai báo trong `components/layout/nav-config.ts`. Nội dung `max-w-6xl`. |
| Xử lý yêu cầu hỗ trợ (`/support/tickets`) | `WorkspaceShell`, dùng hết chiều ngang | Từ 1280px ba cột: danh sách 320px, hội thoại, thông tin 320px. Từ 1024px hai cột, thông tin mở bằng nút "Thông tin". Dưới 1024px từng màn một. Đang mở gì nằm trong URL (`?view=&id=`). |

Breakpoint: dưới 768px một cột, `px-4`; từ 768px `px-6`; từ 1024px hiện sidebar và các bố cục 2 cột. Không trang nào được cuộn ngang ở 360px. Bảng rộng đặt trong khung có cuộn ngang riêng.

## 5. Component dùng chung

| Component | Nơi | Quy tắc |
|---|---|---|
| `PageTitle` | `components/common.tsx` | Tiêu đề trang workspace, hành động chính bên phải. Tên dài không có dấu cách thì xuống dòng, không đẩy rộng trang. |
| `ProfileHeader` | `components/profile-header.tsx` | Đầu trang hồ sơ của chính người dùng: bìa, ảnh đè lên bìa, tên là `h1`, dấu đã duyệt, tiêu đề, `ProfileTag`, bốn ô liên hệ. Ô trống ghi "Chưa cập nhật". Không biết vai trò, trang truyền nội dung vào. Dùng thay `PageTitle`. Trên điện thoại nút chỉ còn icon hoặc nhãn ngắn. |
| `ProfileCover` | `components/profile-cover.tsx` | Dải bìa 4:1, thấp nhất 120px; ảnh tự tải đứng trước bốn mẫu `COVERS`. Dùng chung cho hồ sơ cá nhân và trang công khai của gia sư. |
| `ProfilePanel`, `ProfileSection` | `components/profile-section.tsx` | Một tab của hồ sơ và từng phần trong đó: tên phần, nội dung để đọc, bút chì, nhãn "Có nội dung mới chờ duyệt". `Facts` bỏ dòng trống; phần còn trống hoàn toàn có một `AddPrompt`. `PrivacyNote` ghi ai thấy gì. Tải lại hồ sơ bị lỗi thì hiện `StaleNotice` và khóa các nút sửa bằng `Locked`, vì mỗi lần lưu ghi lại cả nhóm trường. |
| `EditDialog`, `EditField` | `components/edit-dialog.tsx` | Sửa một phần trong hộp thoại. Mở thì focus vào ô đầu; lỗi nằm ngay dưới ô và nhận focus; lỗi máy chủ thì hộp thoại vẫn mở, giữ chữ đã nhập. Dữ liệu gốc đổi trong lúc mở thì ô chưa sửa đổi theo, ô đã sửa giữ nguyên (`useDraft`). `GuardedModal` hỏi lại khi đóng mà còn thay đổi. |
| `useToast` | `components/toast.tsx` | Báo ngắn khi lưu xong, trong vùng `role="status"`. Lỗi không dùng toast. |
| `Avatar` | `components/avatar.tsx` | Ảnh tròn của một người, tải khi cuộn tới. Chưa có ảnh hoặc ảnh lỗi thì hiện chữ cái đầu của tên gọi trên nền `avatar-1..4`, cùng tên luôn cùng màu. Luôn đứng cạnh tên nên trình đọc màn hình bỏ qua. |
| `PhotoPicker` | `components/photo-picker.tsx` | Hộp thoại đổi ảnh: chọn tệp, kéo hoặc dùng phím mũi tên, phóng to 1–3 lần, cắt đúng khung rồi mới gửi. Còn ảnh chưa lưu thì hỏi lại khi đóng. Đại diện 512×512, bìa 1600×400 có hai vạch cho phần luôn hiện trên điện thoại. |
| `CoverChoice` | `components/cover-choice.tsx` | Bốn mẫu ảnh bìa vẽ sẵn, bấm là lưu. Không có mẫu nào được chọn khi đang dùng ảnh tự tải. |
| `UrlTabs` | `components/url-tabs.tsx` | Tab của cả một trang, tab đang mở nằm trong `?tab=`. Tab chỉ dựng khi mở lần đầu rồi giữ nguyên, nên chữ đang gõ không mất. Hàng tab cuộn ngang trong khung của nó. `initial`: tab mở khi URL chưa ghi tab nào. |
| `PlanView` | `features/booking/plan-view.tsx` | Trang của một kỳ học. Kỳ đã chốt có tab `tong-quan`, `lich`, `bai-kiem-tra`, `hoc-phi` (gia sư thấy "Thu nhập"), `cac-ky`, và ô chọn kỳ khi khóa học có từ hai kỳ. `?session=` mở tab lịch ngay tại buổi đó. Yêu cầu chưa chốt không có tab: chỉ có nội dung yêu cầu và việc mỗi bên làm được. |
| `AccountMenu` | `components/layout/account-menu.tsx` | Menu tài khoản ở góc phải, hiện họ tên và ảnh (`useMe`), chưa có tên thì hiện email. Đăng xuất xóa phần chưa gửi được lên máy chủ của tài khoản đó khỏi trình duyệt (`lib/keep.ts`), nên hỏi lại khi còn phần như vậy. Ngoại lệ: bản nháp đặt lịch bị xóa mà không hỏi, vì nó chỉ được giữ trong tab đang mở và chọn lại mất khoảng một phút. Chỉ xóa và rời trang khi máy chủ xác nhận đã đăng xuất (`lib/logout.ts`); chưa được thì ở lại trang và báo lỗi. Phần hỏi lại nằm trong `useSignOut` (`components/layout/sign-out.tsx`), dùng chung với nút "Đổi sang tài khoản khác" ở `BookingCard`. |
| `FilesField`, `FileList` | `features/coursework/files/files-field.tsx` | Tệp của một biểu mẫu: gửi ngay khi chọn, tiến độ và lỗi theo từng tệp, "Thử lại" riêng tệp lỗi. `pages` cho bài viết tay: chụp, xoay, sắp xếp, thay ảnh, ghi chú từng trang. `library` cho gia sư lấy từ kho. Còn tệp đang gửi thì khóa nút gửi của biểu mẫu qua `onBusy`. Tệp đã xóa nội dung chỉ còn tên. |
| `Viewer` | `features/coursework/files/viewer.tsx` | Xem ảnh và PDF trong trang, chuyển tệp, chuyển trang, phóng to. Nút tải chỉ hiện khi được phép tải. |
| `LessonEditor`, `HomeworkEditor` | `features/coursework/lessons/lesson-editor.tsx`, `features/coursework/homework/homework-editor.tsx` | Soạn giáo án và bài tập, dùng chung cho mẫu trong kho và bản của lớp. Trang dùng nó giữ dữ liệu và hỏi lại khi rời đi mà chưa lưu. |
| `AiPanel` | `features/coursework/ai/ai-panel.tsx` | AI soạn nháp cho mẫu trong kho. Từng phần có nút thêm vào bài; không tự ghi đè phần gia sư đã viết. AI giả lập có badge "Mô phỏng"; AI tắt thì nêu lý do và phần soạn tay vẫn chạy. |
| `CourseworkCard` | `features/coursework/overview-cards.tsx` | Phần bài tập ở trang tổng quan của hai bên, tải và báo lỗi riêng. Mẫu số bằng 0 thì ghi "Chưa có", không ghi 0%. |
| `StatCard` | `components/common.tsx` | Thẻ số liệu pastel; có `href` thì cả thẻ là link. |
| `TabBar` | `components/common.tsx` | Hàng tab trong một trang; tab đang chọn là nút đặc. Nơi dùng tự dựng phần nội dung. |
| `Pager` | `components/common.tsx` | Chuyển trang dưới danh sách; một trang thì không hiện. |
| `FolderPath`, `FolderList` | `features/coursework/library/folder-list.tsx` | Đường dẫn và các thư mục con của kho, dùng chung cho học liệu, đề và câu hỏi. Mỗi thư mục ghi số tài liệu, đề, câu; bỏ vào thùng rác luôn hỏi lại vì thư mục chứa cả loại không hiện trên trang. |
| `Shelf` | `features/assessment/library/shelf.tsx` | Danh sách trong kho đề và kho câu hỏi: tìm, lọc, thư mục, dấu sao, thùng rác. Có bộ lọc thì tìm trong cả kho, không thì xem từng thư mục. |
| `AssignDialog` | `features/assessment/composer/assign-dialog.tsx` | Giao một đề cho nhiều lớp, mỗi lớp có giờ mở, hạn và lỗi riêng. Lớp đã nhận bài không gửi lại; đề đổi giữa chừng thì hỏi lớp còn lại nhận bản nào. |
| `Modal` | `components/modal.tsx` | Hộp thoại có tiêu đề, nội dung cuộn bên trong, `wide` cho danh sách dài, `full` để chiếm cả màn hình điện thoại. Nội dung chỉ được dựng khi mở. Đóng thì trả focus về nút đã mở, hoặc về phần tử `focusAfter` chỉ ra. |
| `PlaceDialog` | `features/places/place-dialog.tsx` | Chọn một chỗ: ghim đứng yên ở giữa, kéo bản đồ hoặc dùng phím mũi tên, `+`, `-`; nút tới nhanh ba thành phố và nút vị trí hiện tại. Chỉ nhận ghim khi đã phóng to thấy tên đường; bấm "Phóng to để ghim" thì focus sang bản đồ để chỉnh tiếp bằng phím. `need` quyết định phần phải gõ: chỉ ghim khi tìm kiếm, thêm phường và tỉnh, hoặc thêm số nhà. `saved` hiện trước các địa chỉ đã lưu của học sinh; `name` hỏi thêm tên gọi cho sổ địa chỉ. `radiusKm` thêm vòng tròn và thanh chọn bán kính cho gia sư. Bản đồ lỗi vẫn dùng được vị trí hiện tại. Nhãn bản đồ luôn ép `name:vi` và vùng xem bị giới hạn, vì ngoài vùng đó biển đảo Việt Nam bị ghi tên nước ngoài; đổi nhà cung cấp bản đồ chỉ sửa `STYLE` trong `place-map.tsx` rồi kiểm tra lại điểm này. |
| `PlaceField` | `features/booking/request/place-field.tsx` | Địa điểm học trong luồng đặt lịch và gia hạn. Tự điền nơi của kỳ cũ, nơi đang nhớ trong tab hoặc địa chỉ mặc định, chỉ khi gia sư nhận dạy tới đó. Nơi ngoài phạm vi bị từ chối ngay trong `PlaceDialog`, hộp thoại không đóng. |
| `PlaceText`, `SessionPlace` | `features/booking/plan/session-place.tsx` | Hiện nơi học của kỳ và của từng buổi: địa chỉ đầy đủ kèm nút "Chỉ đường", hoặc chỉ phường và khoảng cách khi người xem chưa được thấy địa chỉ. Danh sách dùng `placeArea` trong `features/places/place.ts`. |
| `StudyPlaceButton` | `features/places/study-place-button.tsx` | Nút chọn hoặc đổi địa điểm học đang nhớ trong tab. `primary` chỉ dùng ở chỗ việc chọn địa điểm là bước kế tiếp duy nhất. |
| `TravelRangeField` | `features/tutors/teaching-fields.tsx` | Phạm vi dạy trực tiếp của gia sư: hiện phường, tỉnh và bán kính, bấm mở `PlaceDialog` có vòng tròn. Luôn nói rõ học sinh không thấy điểm đã ghim. |
| `MathText` | `components/math-text.tsx` | Mọi chỗ hiện nội dung câu hỏi, phương án, lời giải. Vẽ công thức giữa hai dấu `$`, giữ xuống dòng; công thức dài cuộn trong khung của nó, không kéo rộng trang. Không tự dựng HTML từ nội dung. |
| `RichText` | `components/rich-text.tsx` | Chữ có định dạng của câu hỏi, ngữ liệu, lời giải: đậm, nghiêng, gạch chân, danh sách, bảng, ảnh, biểu đồ cột, đường, tròn. `format="PLAIN"` chỉ vẽ công thức. Bảng và công thức dài cuộn trong khung của nó. Biểu đồ luôn ghi số cạnh hình. |
| `RichEditor` | `components/rich-editor.tsx` | Ô soạn chữ có định dạng; `line` là bản một dòng cho phương án, chỉ có nút công thức và ảnh. Dán từ Word giữ đậm, nghiêng, danh sách, bảng. Ảnh bắt buộc có mô tả. |
| `QuestionView` | `features/assessment/questions/question-view.tsx` | Câu hỏi của mọi dạng như học sinh thấy; có `onPick` thì trả lời được. Dùng cho làm bài, tự luyện và xem trước, để ba nơi luôn giống nhau. |
| `Sections` | `features/assessment/questions/sections.tsx` | Danh sách câu theo phần thi và ngữ liệu chung. Khung từ 48rem xếp ngữ liệu cạnh câu, hẹp hơn thì ngữ liệu ở trên và thu gọn được; tính theo bề rộng khung, không theo màn hình. |
| `Outline` | `features/assessment/composer/sections.tsx` | Danh sách câu trong trình soạn: thêm, sửa, chuyển phần và ngữ liệu. Câu chuyển bằng cách kéo tay nắm, phím mũi tên trên tay nắm, hoặc menu của câu; nơi sẽ thả có vạch màu `primary`, vị trí mới được đọc cho trình đọc màn hình. |
| `PaperSplit` | `features/assessment/paper-view.tsx` | Trang đề cạnh phiếu trả lời, dùng khi soạn, làm và xem kết quả đề làm trên trang. Dưới `lg` hai phần thay nhau bằng nút cố định góc trái dưới, mỗi phần giữ nguyên chỗ cuộn. Phóng to bằng nút hoặc hai ngón. Lấy trạng thái từ `usePaper`. |
| `Region` | `features/assessment/importing/page-view.tsx` | Khung chữ nhật vẽ trên một trang bằng chuột, ngón tay hoặc phím mũi tên. Mọi chỗ cắt, che, khoanh đều dùng nó. |
| `QuestionText` | `features/assessment/composer/question-text.tsx` | Một câu hỏi để gia sư và quản trị đọc, mọi dạng; `answers` thêm dấu đáp án đúng và lời giải, chỉ dùng cho gia sư và quản trị. Phương án xếp hai cột theo bề rộng của khung chứa, không theo màn hình. |
| `Compare` | `features/assessment/composer/compare.tsx` | Câu hiện tại cạnh bản AI đề xuất, đặt ngay trong thẻ câu; khung hẹp thì xếp dọc. Phần giữ nguyên chỉ hiện một lần. Chữ bỏ đi có nền đỏ nhạt và gạch ngang, chữ mới có nền xanh dương nhạt và gạch chân, kèm nhãn "Bỏ", "Mới" cho trình đọc màn hình; xanh lá chỉ dành cho đáp án đúng. |
| `AssistantPanel` | `features/assessment/composer/assistant.tsx` | Khu vực AI của trình soạn đề: cột bên phải từ 1024px, `Modal` ở màn hình nhỏ hơn. AI chỉ chạy sau một bước xác nhận nêu rõ việc sẽ làm và số câu. Không dùng được thì `AiClosed` nêu lý do và nhắc phần soạn tay vẫn chạy. Mọi nơi hiện nội dung của AI giả lập phải có badge "Mô phỏng". |
| `Explain` | `features/assessment/explain.tsx` | Nút nhờ AI giải thích ngay dưới một câu đã có đáp án. Lời của AI có badge "Mô phỏng" khi là bản giả lập và luôn nằm trong khung riêng, không lẫn với lời giải của gia sư. |
| `AssistantChat` | `features/ai/assistant-chat.tsx` | Nút nổi góc phải dưới và khung chat không chặn trang phía sau; dưới 640px chiếm cả màn hình. Trang có nút thì `main` chừa `pb-24`. Không hiện trong hội thoại với nhân viên, khi học sinh làm bài và trong trình soạn đề. |
| `ScoreLine`, `TopicBars`, `TopicRadar`, `ExamKey` | `features/assessment/progress-charts.tsx` | Biểu đồ so các bài kiểm tra, không dùng thư viện. Chữ vẽ bằng HTML nên không co theo bề rộng. Luôn có chú giải và bảng số liệu đi kèm; chỉ vẽ chủ đề đủ dữ liệu. Nhận xét "Tiến bộ", "Giảm" lấy từ API, giao diện không tự suy ra. |
| `Conversation`, `Composer` | `features/care/conversation-view.tsx` | Hội thoại hỗ trợ. Tin của người đang xem bên phải nền `accent`, bên kia bên trái nền `muted`, dòng hệ thống ở giữa. Tin đang gửi hiện mờ; tin lỗi có "Gửi lại". Ghi chú nội bộ nền `warning-soft`, viền đứt, nhãn "Chỉ nhân viên thấy"; khi soạn ghi chú thì ô nhập cũng đổi nền và nút là "Lưu ghi chú". |
| `ReplyDraft`, `AiSummary` | `features/care/ai-help.tsx` | AI giúp nhân viên hỗ trợ. Nội dung nằm trong khung riêng có badge "Mô phỏng", kèm nguồn mở ra đọc được; chỉ vào ô nhập khi nhân viên bấm, không thay chữ họ đã gõ. AI tắt hoặc lỗi thì nút ẩn, không hiện thông báo. |
| `Attachment` | `components/attachment.tsx` | Một tệp riêng tư: ảnh hiện ngay, PDF tải về, tệp hết hạn lưu ghi ngày xóa. Dùng cho hội thoại hỗ trợ và bằng chứng vụ việc. |
| `ReasonAction`, `ReasonForm` | `components/common.tsx` | Nút mở ô nhập lý do rồi mới gửi; `ReasonForm` là riêng phần ô nhập, dùng trong `Modal`. `help` đặt một thành phần dưới ô, viết được vào ô, ví dụ "AI tóm tắt". |
| `FaqBrowser` | `features/care/faq-browser.tsx` | Tìm FAQ và lọc theo danh mục, dùng ở `/help` và trang Hỗ trợ. Câu trả lời mở bằng `details`. |
| `StatusBadge` | `components/common.tsx` | Nhận `[nhãn, Tone]` từ `config/labels.ts`. |
| `ErrorBox` | `components/common.tsx` | Lỗi từ backend; truyền `onRetry` khi lỗi tải dữ liệu để có nút "Thử lại". |
| `Skeleton` | `components/common.tsx` | Khung chờ; đi kèm một chữ `role="status"` cho trình đọc màn hình. |
| `Empty` | `components/common.tsx` | Trạng thái rỗng: nêu lý do và việc nên làm tiếp. |
| `Select`, `SelectContent`, `SelectItem` | `components/ui/select.tsx` | Danh sách chọn có kiểu riêng, chọn một hoặc nhiều; nơi dùng tự làm nút mở. Form nhập liệu thường vẫn dùng `NativeSelect`. |
| `SearchBar` | `features/tutors/search-bar.tsx` | Thanh viên thuốc trắng ba trường Môn học, Cấp học, Hình thức, dùng cho trang chủ và `/tutors`. Trường không viền, ngăn bằng đường kẻ; dưới 1024px là khối bo góc 16px. Chỉ vẽ, nơi dùng giữ lựa chọn. |
| `SearchForm` | `features/tutors/search-form.tsx` | `SearchBar`, chip môn phổ biến và bộ lọc nâng cao. Chip và bộ lọc chỉ áp dụng khi bấm "Tìm gia sư" hoặc "Áp dụng". Chọn "Trực tiếp" thì hiện thêm dòng "Địa điểm học" (`StudyPlaceButton`); chọn xong địa điểm là áp dụng luôn cả thanh. |
| `SortControl` | `features/tutors/sort-control.tsx` | Nút dropdown cùng hàng với số kết quả, giống nhau ở mọi kích thước màn hình. Chỉ hiện cách xếp đang chọn; đổi là áp dụng ngay và về trang đầu. Không đưa vào cách xếp chưa có chức năng; "Gần nhất" chỉ hiện khi học trực tiếp và đã có địa điểm. |
| `TutorCard` / `TutorCardSkeleton` | `features/tutors/tutor-card.tsx` | Chỉ dùng trường API trả về. Học phí dự kiến và các thứ còn lịch theo hình thức đang tìm; dịch vụ không trả lời thì bỏ dòng đó, không ghi 0đ hay "kín lịch" (`card-facts.ts`). Không có sao, vì học sinh viết nhận xét chứ không chấm điểm. Có `match` thì thay môn dạy và giới thiệu bằng lý do (dấu tích, `success`) và lưu ý (tam giác, `warning`). `part` để từ trang hồ sơ quay lại đúng danh sách, đúng thẻ (`list-return.ts`). |
| `BottomBar` | `features/booking/request/booking-card.tsx` | Dưới 1024px: học phí và "Đặt lịch học" ở đáy màn hình khi nút trong thẻ không nằm trong màn hình. Thuộc tính `data-bottom-bar` làm trang chừa chỗ (`globals.css`). |
| `VnpayReturn` | `features/payments/vnpay-return.tsx` | Khi từ VNPAY quay về: gửi kết quả có chữ ký cho payment, rồi hiện hộp "Thanh toán thành công" một lần nếu Lumi đã ghi nhận tiền. VNPAY không có trang kết quả riêng. Thất bại thì trang nêu lý do như cũ, không mở hộp. |
| `Unverified` | `features/payments/unverified.tsx` | VNPAY đã trừ tiền nhưng đang xác minh (mã 07): nhãn "Đang xác minh", không có nút trả tiền, có mã hóa đơn và link hỗ trợ. Mọi chỗ trả tiền phải kiểm tra `isUnverified` trước. |
| `Recommendations` | `features/tutors/recommendations.tsx` | Khối "Phù hợp nhất với bạn" trên danh sách, chỉ ở trang đầu và khi đã chọn môn, cấp học. Tải và báo lỗi riêng. Không hiện điểm số. |
| `BookingCard`, `RequestDialog` | `features/booking/request/` | Đặt lịch học: thẻ tóm tắt ở trang gia sư mở một hộp thoại bốn bước. Gia hạn kỳ học (`RenewButton`) dùng chính hộp thoại này với ba bước, bỏ bước môn học vì giữ môn, cấp và hình thức của kỳ cũ; chữ khác nhau giữa hai luồng nằm trong hai bảng `NEW` và `RENEW`. Học phí luôn ghi "dự kiến"; khi chưa tải được thì hiện chỗ chờ hoặc nút "Thử lại", không hiện 0đ và không chặn đặt lịch. Đầu và chân hộp thoại đứng yên, phần giữa cuộn; dưới 768px chiếm cả màn hình; bước chọn lịch rộng 1080px, các bước khác `max-w-2xl`. Nút "Tiếp tục" không bị khóa: bấm khi còn thiếu thì nêu lý do ngay trên nút. Đóng hộp thoại vẫn giữ bản nháp; hết phiên hoặc tải lại trang cũng vậy, vì bản nháp nằm trong `sessionStorage` theo tài khoản, gia sư và thao tác tới khi gửi xong. Khách bấm "Đặt lịch học" thì đăng nhập rồi quay lại với `?book=1`, hộp thoại tự mở. Môn, cấp và hình thức đã lọc lúc tìm ra gia sư được chọn sẵn khi chỉ khớp một lựa chọn. Tài khoản không phải học sinh thấy lý do và nút đổi tài khoản. Mọi quy tắc nằm trong `request-flow.ts`, component chỉ vẽ. |
| `LearnerOverview`, `TutorOverview` | `features/workspace/` | Trang chủ của hai vai trò: buổi tiếp theo hoặc lịch dạy hôm nay, tối đa 5 việc cần xử lý, tối đa 3 khóa học. Điện thoại đưa việc cần xử lý lên đầu. Khối thu nhập tải và báo lỗi riêng. Việc cần xử lý dùng chung `useLive` và `TodoList` của trang Thông báo nên hai nơi luôn khớp nhau. |
| `CourseCard` | `features/booking/course-card.tsx` | Một khóa học ở kỳ hiện tại, vạch màu khóa học bên trái. Các kỳ gia hạn chung một thẻ; gia hạn đang chờ, kỳ sắp tới và kỳ cũ còn nợ việc là các dòng phụ. Thẻ của gia sư lấy tên người học làm tiêu đề. Quy tắc gộp kỳ, nhóm và tên nằm trong `courses.ts`. Nhãn theo vai trò lấy từ `planLabel`; màn admin và CSKH vẫn dùng `PLAN_STATUS`. |
| `TimetableView` | `features/booking/timetable/` | Thời khóa biểu của hai vai trò: `?xem=tuan`, `ngay`, `danh-sach`, và `?ngay=`. Chưa ghi trong URL thì từ 1024px xem tuần, nhỏ hơn xem ngày. Màu ô là màu khóa học; trạng thái luôn có chữ hoặc kiểu viền, không chỉ dựa vào màu (bảng `LOOK` trong `layout.ts`). Cả ba kiểu xem đều có buổi giữ chỗ và tải lại khi quay về tab (`useOnReturn`). Buổi giữ chỗ viền nét đứt, buổi mà giờ cũ không còn hiệu lực gạch ngang giờ. Bấm buổi mở `SessionPanel`, dùng lại `SessionInfo` và `SessionActions`. Vị trí ô, xếp cột khi trùng giờ và bộ lọc là hàm thuần có test. |
| `ScheduleSummary` | `features/booking/plan/schedule-summary.tsx` | Lịch của một kỳ trong vài dòng: các ca hằng tuần, tổng số buổi, thời gian, và mọi buổi đi khác lịch. Dùng ở chi tiết kế hoạch và trang thanh toán; `list` thêm nút "Xem chi tiết N buổi học". Ca hằng tuần chỉ gồm ca học sinh đã chọn hoặc có từ hai buổi thật; buổi còn lại ghi "Ngoài giờ cố định". Giờ cũ gạch ngang, chỉ hiện khi API trả về giờ cũ chính xác. |
| `WeeklySessions` | `features/booking/plan/weekly-sessions.tsx` | Các buổi theo tuần Thứ 2 đến Chủ nhật, mở được nhiều tuần cùng lúc. Lần đầu mở tuần này (hoặc tuần của buổi gần nhất) và các tuần có việc cần làm; tải lại dữ liệu không đóng tuần đang mở. `focus` mở tuần, cuộn tới và làm nổi một buổi. Link tới một buổi là `/{learner,tutor}/sessions/{id}`. Buổi đã dời chỉ hiện một lần, ở giờ mới, có badge "Đã đổi lịch"; giờ cũ là dòng phụ và nằm trong chi tiết buổi. Đề nghị đổi giờ chưa có hiệu lực ghi bằng chữ, không dùng badge này. |
| `SessionActions` | `features/booking/plan/session-actions.tsx` | Thao tác với một buổi: việc cần làm ngay là nút, phần còn lại trong menu "•••", hủy buổi màu `destructive`. Việc cần nhập hoặc có hậu quả thì mở `Modal`. Điều kiện của từng thao tác nằm trong `session-state.ts`, component chỉ vẽ. "Vào lớp học" và "Bắt đầu buổi học" chỉ có từ 15 phút trước giờ học đến trước giờ kết thúc dự kiến, không nằm trong menu; trước đó `NextSessionCard` ghi giờ mở. Buổi quá giờ mà chưa bắt đầu có nút "Liên hệ hỗ trợ" cho cả hai bên, kèm `plan` và `session` trên link. |
| `LessonPage` | `features/booking/plan/lesson-page.tsx` | Trang một buổi học cho cả hai vai trò. Thẻ đầu nói buổi đang ở đâu và việc cần làm, do `phaseOf` (`session-phase.ts`) quyết định. Đọc lại mỗi 30 giây từ 60 phút trước giờ tới khi nghiệm thu và khi quay về tab; đổi giờ hoặc đổi link thì hiện dải báo tới khi người xem bấm "Đã xem". Mọi lối vào ghi "Mở buổi học" và tạo bằng `sessionPath`. |
| `TravelNote`, `useTravel` | `features/booking/plan/travel.tsx` | Cảnh báo di chuyển cho gia sư, đặt ngay trên nút đồng ý hoặc gửi. Chỉ cảnh báo, không khóa nút; luôn ghi là ước tính. Kiểm tra lỗi thì hiện một dòng chữ mờ. |
| `TrialOffer`, `TrialView`, `TrialList` | `features/trials/` | Học thử: nút trên hồ sơ gia sư (viền, dưới nút đặt lịch), trang một buổi, tab ở Yêu cầu, thẻ ở tổng quan và dải trên thời khóa biểu. Nhãn trạng thái ở `TRIAL_STATUS`. |
| `NextSessionCard`, `PendingActions`, `PlanProgress` | `features/booking/plan/plan-overview.tsx` | Buổi tiếp theo, việc cần xử lý kèm hạn, tiến độ. Chỉ buổi đã xác nhận được tính là đã học, không tính theo giờ đã trôi qua. `PlanProgress` nhận số đã tính (`progressOf`, `progressFrom`), nên dùng chung cho một kỳ và cả khóa học ở tab Các kỳ. Việc của người đang xem đứng riêng với việc đang chờ người khác. |
| `Expand` | `features/booking/plan/schedule-summary.tsx` | Nút mở phần chi tiết đang gập; nội dung chỉ được dựng khi mở. |
| `DatePicker` | `components/date-picker.tsx` | Chọn ngày dạng dd/MM/yyyy với lịch tháng tiếng Việt, tuần bắt đầu từ Thứ 2, không phụ thuộc ngôn ngữ trình duyệt. Giá trị là `YYYY-MM-DD`. "Hôm nay" (viền `primary`) là ngày nghiệp vụ nên theo đồng hồ demo; ngày chọn có nền `primary`; ngày trước `min` mờ, gạch ngang và không bấm được. Bàn phím: mũi tên, Home/End, PageUp/PageDown, Enter, Esc. Dùng cho đặt lịch và gia hạn; các form khác vẫn dùng ô ngày của trình duyệt. |
| `Options` | `features/booking/request/options.tsx` | Chọn một trong vài phương án, dạng thẻ (có dòng mô tả) hoặc ô nhỏ. Là radio thật; mục đang chọn có viền, nền `accent` và dấu tích. |
| `TimeGrid` | `components/time-grid.tsx` | Lịch tuần. `roomy` cho chỗ rộng từ 690px: tên thứ đầy đủ và đứng yên khi cuộn, chỉ vẽ các giờ có khoảng trống, giờ bận gạch chéo, buổi đã chọn có dấu tích. Dưới 768px không ép bảy cột, dùng danh sách ca theo ngày. Vẽ khoảng (`draw`) cần chuột hoặc chạm nên luôn đi kèm `AddWindow`. |
| `AddWindow` | `components/add-window.tsx` | Thêm một khoảng giờ bằng ba danh sách chọn Ngày, Từ, Đến: cho bàn phím và màn hình nhỏ. |
| `ConfirmModal` | `components/confirm-modal.tsx` | Hỏi lại trước thao tác ảnh hưởng người khác mà không hoàn lại dễ dàng: đổi phí, đổi Hạng, phạt EXP. Nội dung nêu cũ thành mới, ai bị ảnh hưởng, điều gì không đổi. Lỗi hiện ngay trong hộp, không đóng được khi đang lưu. |
| `Loading` | `components/common.tsx` | Một khung chờ kèm chữ cho trình đọc màn hình, khi nội dung chỉ là một khối. |

## 6. Trạng thái của mỗi màn có dữ liệu

| Trạng thái | Cách hiển thị |
|---|---|
| Đang tải | `Skeleton` cùng hình dạng nội dung thật. Khi đổi trang, giữ dữ liệu cũ và làm mờ. |
| Lỗi | `ErrorBox` có "Thử lại". Ở trang chủ dùng dòng thông báo nhẹ kèm "Thử lại", không dùng hộp đỏ. |
| Rỗng | `Empty` kèm hành động, ví dụ "Xóa bộ lọc". |
| Đang gửi | Nút đổi nhãn ("Đang đăng nhập…") và bị khoá để không gửi trùng. |

Danh sách có bộ lọc phải hiện các điều kiện đang áp dụng ngay cạnh hoặc ngay dưới số kết quả; trên `/tutors` mỗi điều kiện là nút bỏ được ngay, sau đó focus về số kết quả. Trên `/tutors`, bộ lọc, cách sắp xếp và số trang nằm trong URL. Ngoại lệ là địa điểm học: chỉ giữ trong tab đang mở (`useStudyPlace`), gửi bằng POST, xóa khi đăng xuất. Chọn học trực tiếp mà chưa có địa điểm thì mời chọn, chưa liệt kê ai.

Khoảng cách luôn ghi "Cách khoảng 3 km (đường thẳng)" bằng `fmtKm`, số do máy chủ làm tròn.

Chip chọn được: chưa chọn nền `muted`, đã chọn nền `accent` chữ `primary`, không viền. Chip chỉ để đọc luôn dùng nền `muted`.

### Bộ lọc

- Bộ lọc, tab và mục đang mở của trang làm việc nằm trong URL qua `useUrlState`: tải lại và nút Back giữ nguyên, giá trị lạ về mặc định, giá trị mặc định không ghi vào URL. Mở một mục dùng `push` để Back đóng mục đó.
- Chữ gõ trong ô tìm kiếm có thể là tên người: không đưa vào URL, giữ bằng `useKeptText` trong tab, theo tài khoản, xóa khi đăng xuất.
- Trang danh sách và chi tiết cạnh nhau: dưới 1024px, mở một mục thì ẩn danh sách và có nút "← Danh sách".

### Danh sách dài

- Mặc định hiện bản tóm tắt; danh sách đầy đủ gập lại sau một nút ghi rõ số lượng. Trường hợp đặc biệt và việc cần xử lý không bị giấu khi gập.
- Tiền gộp theo đơn giá (`features/payments/breakdown.ts`). Tổng luôn lấy từ API; các dòng gộp cộng không khớp tổng thì hiện từng buổi.
- Thông báo gộp theo đúng một đối tượng (buổi, yêu cầu hỗ trợ, vụ việc, bài kiểm tra, vòng đời kế hoạch), xem `features/notifications/notices.ts`. Thông báo tiền không gộp. Chưa đọc có chấm, chữ đậm và nền `accent` nhạt. Nút hành động trên thông báo dựa trên trạng thái hiện tại, không dựa trên nội dung thông báo; việc không còn hiệu lực chỉ còn link xem.
- Thông báo nhắc lịch có thêm nút "Vào lớp học" khi phòng đang mở và link "Liên hệ hỗ trợ" kèm buổi học. Địa chỉ học chỉ hiện ở trang buổi học.
- Số chưa đọc ở chuông và trang Thông báo dùng chung `UnreadProvider`: hỏi lại mỗi 30 giây khi tab đang hiện, dừng khi tab ẩn. Số đổi mà không do thao tác trên trang thì danh sách tự ghép thông báo mới, giữ vị trí cuộn, nhóm đang mở và bộ lọc; có từ một trang tin mới trở lên hoặc tải lỗi thì hiện nút "Tải thông báo mới" thay vì tự thay danh sách.
- Nhãn và nút phụ thuộc giờ dùng `useNow`: cập nhật đúng mỗi nửa phút của giờ nghiệp vụ, khi đồng hồ demo đổi và khi quay lại tab.

### Hạn và hệ quả

- Hạn trả lời phiếu hỗ trợ có ba mức, luôn kèm chữ: "quá hạn" (`destructive`), "sắp quá hạn" khi còn dưới 1 giờ (`warning`), còn lại `muted`. Mốc 1 giờ chỉ là cách hiển thị.
- Kết luận vụ việc hiện dòng "Khi lưu:" nói buổi học và tiền thay đổi thế nào (`outcomeEffect`), ngay trên nút lưu.

## 7. Tiếp cận

- Chuyển động dừng lại khi hệ điều hành đặt giảm chuyển động (quy tắc chung trong `globals.css`), không cần viết thêm cho từng chỗ.
- Vùng bấm tối thiểu 36px; icon thao tác có `aria-label`. Dưới 768px hoặc trên màn cảm ứng `Button` tự cao và rộng ít nhất 36px ở mọi cỡ; link chữ hoặc `summary` đứng riêng một dòng thêm `max-md:tap` (nới vùng bấm, không đổi hình).
- Khung cuộn ngang không có gì để focus bên trong (bảng số liệu, lưới chỉ xem) phải có `tabIndex={0}`, `role="region"` và `aria-label` để cuộn được bằng bàn phím.
- Chữ thường đạt tương phản 4.5:1, viền control 3:1. Đổi màu nào thì đo lại.
- Hình trang trí có `aria-hidden`. Popup và menu dùng Base UI (focus trap, Esc, trả focus về nút mở).
- Chỉ hỗ trợ light theme.

## 8. Hướng thiết kế cho đợt cập nhật toàn dự án

[Bản mẫu tương tác](docs/superpowers/specs/lumi-ui/Lumi.html) dùng dữ liệu minh họa và tải chữ từ Google Fonts. Mở tệp bằng trình duyệt để thử các nút. Khi ngoại tuyến, dùng bốn ảnh dưới đây để đối chiếu. Bản mẫu chỉ minh họa giao diện, các thao tác lưu và tạo đề đều mô phỏng.

### Những gì cần giữ

- Giữ nguyên hero trang chủ và đầu trang tìm gia sư. Hai phần này là mẫu về tỷ lệ chữ, khoảng trắng, nền kem, ảnh đời thường và nét vẽ giáo dục mảnh. Giữ nút tìm kiếm màu cam ở đây.
- Dùng Be Vietnam Pro cho nội dung, điều hướng, nhãn và nút. Mở rộng Lora 600 sang tiêu đề chính trong không gian làm việc. Chỉ nhấn nghiêng màu cam đất khi có cụm từ đáng nhấn. Nền nội dung trắng, chữ đen than. Nền kem và hình minh họa chỉ điểm nhẹ ở đầu trang phù hợp.
- Dùng khoảng trắng và đường kẻ mảnh để nhóm thông tin. Hạn chế khung lồng nhau, nhãn màu và icon lặp lại. Giữ thông tin quan trọng, trạng thái nghiệp vụ và thao tác hiện có cho từng vai trò.

### Mẫu theo màn hình

| Mẫu đã duyệt | Chi tiết cần đối chiếu |
|---|---|
| [Hồ sơ gia sư](docs/superpowers/specs/lumi-ui/profile.png) | Giữ bìa xanh ô ly và hình học, ảnh đại diện gối lên bìa, tên Lora. Nhóm thao tác bên phải, thống kê dạng chữ và thông tin liên hệ tách bằng đường kẻ. Chỉ hiện dữ liệu riêng tư đúng quyền. |
| [Yêu cầu đã gửi](docs/superpowers/specs/lumi-ui/requests.png) | Đầu trang kem có máy bay giấy, tab gạch dưới, lịch theo cặp nhãn và giá trị. Cảnh báo ngày đã qua có hướng xử lý. |
| [Tự luyện](docs/superpowers/specs/lumi-ui/practice.png) | Hai lựa chọn cách làm, nhóm trường thẳng hàng, giải thích ngay cạnh nút khi chưa thể bắt đầu. |

### Nút trong không gian làm việc

Theo [bảng trạng thái đã duyệt](docs/superpowers/specs/lumi-ui/buttons.png), tham khảo ảnh thứ ba của [UI State Expander](https://www.figma.com/community/skill/60839/ui-state-expander). Nút thường bo tròn hai đầu, chữ đậm vừa, nền xám nhạt, bóng nhẹ. Bản mẫu dùng chiều cao 44px và đệm ngang 23px. Giữ phân cấp hành động và dấu hiệu cảnh báo cho thao tác nguy hiểm.

| Trạng thái | Phản hồi |
|---|---|
| Mặc định | Nền `#F2F3F5`, chữ đen than |
| Di chuột | Nền sáng hơn, bóng rõ hơn một chút |
| Nhấn giữ | Nền `#E1E7EF`, bóng chìm, thu nhẹ còn 98% |
| Focus bàn phím | Viền xanh 2px cách nút 2px |
| Vô hiệu hóa | Nền và chữ nhạt, nêu lý do nếu chưa rõ |
| Đang xử lý | Vòng xoay và nhãn tiến trình, chặn gửi lặp, giữ chiều rộng |
| Thành công | Nền xanh bạc hà, chữ xanh đậm và dấu tích khi cần xác nhận |

Khi triển khai, chỉ báo thành công sau phản hồi thật. Nếu lỗi, giữ dữ liệu, giải thích cách khắc phục và cho thử lại khi phù hợp. Kiểm tra bàn phím, trình đọc màn hình, giảm chuyển động, tương phản, nhãn dài và bố cục điện thoại. Cập nhật các mục 1–7 khi thay đổi token, phạm vi tải font và component dùng chung.
