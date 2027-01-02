# Ranh giới nghiệp vụ và bản đồ giao diện

Tài liệu này mô tả ranh giới giữa các service và các trang giao diện đang có.

## Nguồn và cách đối chiếu

| Nguồn trong `Tai lieu/` | Nội dung dùng để thiết kế |
|---|---|
| `Yeu_cau_du_an_gia_su.docx` | Nguồn chính sách chính, mục 15 với P01–P18 (P16 khảo thí, P17 trợ lý AI, P18 chăm sóc khách hàng, bổ sung 28/11/2026). Dùng để đối chiếu điều kiện và các mốc thời gian chi tiết. |
| `Vai_tro_va_quyen_nen_tang_gia_su.docx` | Các bảng “Hồ sơ và kế hoạch học”, “Buổi học và quản trị”, “Khảo thí, trợ lý AI và chăm sóc khách hàng”, “Các quyền cần đối chiếu”: phạm vi Người thuê, Gia sư, Nhân viên CSKH, Admin và quyền theo chủ đơn/vụ việc. |
| `Luong_nghiep_vu_va_trang_thai_du_an_gia_su.docx` | Các mục kế hoạch và thu tiền, gia hạn, đổi lịch, buổi học, đóng/hủy kỳ, thu chi, Hạng/EXP/nhận xét, khiếu nại và bằng chứng, hỗ trợ và phản hồi, chăm sóc 4 tầng, khảo thí, trợ lý AI. |
| `Bang_chung_va_chi_so_van_hanh.docx` | Dữ liệu cần lưu để kiểm chứng, cách phân biệt các chỉ số vận hành, khoản tiền, EXP, nhận xét, tranh chấp, khảo thí, hỗ trợ/chăm sóc và trợ lý AI. |
| `Kien_truc_va_tich_hop_nen_tang_gia_su.docx` | Stack và các tích hợp của dự án, gồm service khảo thí, chăm sóc khách hàng và trợ lý AI (mô hình Google Gemini). |

Các quy tắc đã thống nhất trong tài liệu nghiệp vụ. Cách chia service, tên module và route dưới đây là quyết định của dự án; chúng không thay đổi chính sách P01–P18. Câu ghi Đề xuất hoặc Chờ chốt trong P16–P18 chưa áp dụng. Nếu cách chia phát hiện mâu thuẫn với chính sách, đối chiếu nguồn chính trước khi thêm nghiệp vụ.

## Cấu trúc tổng thể

| Đường dẫn | Vai trò |
|---|---|
| `server/api-gateway/` | Định tuyến API và chính sách truy cập đầu vào. Service vẫn kiểm tra quyền và quyền sở hữu dữ liệu. |
| `server/services/identity-service/` | Tài khoản, xác minh email, đăng nhập, phiên, vai trò (gồm `SUPPORT` cho nhân viên CSKH) và hạn chế tài khoản. Hồ sơ và ảnh của học sinh; tên và ảnh gia sư thuộc `tutor-service`. `booking-service` giữ một bản chụp hồ sơ học sinh trên từng kế hoạch; gia sư chỉ đọc bản chụp đó. |
| `server/services/tutor-service/` | Hồ sơ gia sư và ảnh, bản sửa chờ duyệt, danh mục, xét duyệt, tìm kiếm, nhận xét, EXP và Hạng. |
| `server/services/booking-service/` | Kết nối/trao đổi, lịch trống, kế hoạch, giữ lịch, kỳ học, buổi học và vụ việc. |
| `server/services/payment-service/` | Giá, QR mô phỏng, giao dịch, sổ tiền, hoàn/thu hồi/chi mô phỏng. |
| `server/services/notification-service/` | Thông báo web, email và lịch sử gửi. |
| `server/services/assessment-service/` | Khảo thí mức 2 theo P16 (cổng 8086): ngân hàng câu hỏi, nhập CSV, đề nháp có AI hỗ trợ, bài đầu vào/định kỳ/cuối kỳ, năm dạng câu hỏi, kho đề và câu hỏi riêng của gia sư, thi nhiều lượt với mã đề, chấm tự động, gia sư chấm theo tiêu chí rồi trả bài, xem lại điểm, mốc rời trang lúc thi khi gia sư bật, nhập đề từ Word, PDF và ảnh, xuất đề, thống kê đề, bảng điểm nối qua gia hạn, so sánh, báo cáo, tự luyện, sổ tay lỗi sai và nhắc ôn. Cũng chứa học liệu và bài tập: kho của gia sư, tài liệu của lớp, giáo án, bài tập về nhà. |
| `server/services/care-service/` | Chăm sóc khách hàng theo P18 (cổng 8087): yêu cầu hỗ trợ, tệp đính kèm, FAQ, nhật ký tra cứu. |
| `server/services/ai-service/` | AI theo P17 (cổng 8089): cửa duy nhất gọi mô hình, trợ lý hỏi đáp, sinh nội dung cho khảo thí, phân tích lỗi sai và viết câu tương tự. Admin chọn provider, mặc định Mock. |
| `web/src/app/` | Next.js App Router cho giao diện công khai và các vai trò Người thuê, Gia sư, Nhân viên CSKH, Admin. |
| `mock/` | Giả lập nhà cung cấp thanh toán. |
| `infra/` | Hạ tầng local, cấu hình chạy, database, Kafka, Redis, Mailpit và volume. |
| `docs/` | Kiến trúc, phạm vi nghiệp vụ, hợp đồng tích hợp và hướng dẫn chạy/kiểm tra. |

Tên service mới không kéo theo đổi tên database, DB username hoặc biến môi trường legacy. `identity-service` tiếp tục dùng `account_db`; `booking-service` tiếp tục dùng `learning_db`. Giữ các giá trị username/env legacy theo cấu hình hiện tại khi đổi đường dẫn.

## Chủ sở hữu và module

### Identity service

Module: `accounts`, `authentication`, `demo`.

- Sở hữu sổ địa chỉ học của Người thuê (`saved_addresses`). Kỳ học giữ bản chép riêng nên sửa hay xóa địa chỉ ở đây không đổi kỳ nào.
- Sở hữu danh tính, email, thông tin đăng nhập, vai trò, phiên và trạng thái truy cập tài khoản.
- Một email chỉ một vai trò theo P01. Giao diện `/learner` đại diện tài khoản Người thuê; người học không phải vai trò riêng.
- Vai trò `SUPPORT` (nhân viên CSKH) do admin cấp, không đăng ký công khai (P18). Admin khóa và mở lại tài khoản này; `StaffAccounts` trong `common-core` để mọi service từ chối token cũ của tài khoản đã khóa.
- Không trao quyền xác nhận/nghiệm thu cho người học khác tài khoản đứng tên đơn.
- Nhận kết quả hạn chế tài khoản sau xử lý nghiệp vụ; bằng chứng và căn cứ của vụ việc vẫn thuộc booking.

### Tutor service

Module: `approval`, `catalog`, `experience`, `profiles`, `ranks`, `recommend`, `reviews`, `search`, `travel`.

- Sở hữu hồ sơ gia sư, môn/cấp học, trạng thái duyệt, video minh họa, điều kiện và lịch sử Hạng.
- Sở hữu phạm vi dạy trực tiếp: điểm xuất phát và bán kính. Chỉ service này đo khoảng cách, từ một ô lưới khoảng 220 m; tọa độ của gia sư không ra khỏi service. Booking hỏi qua API internal.
- Sở hữu danh mục dùng cho hồ sơ/tìm kiếm và quan hệ môn/cấp học đã được duyệt của từng gia sư.
- Sở hữu sổ EXP có thưởng, phạt, đảo điểm và mã nguồn sự kiện để chống lặp; theo dõi số lượt gia hạn và distinct tài khoản Người thuê.
- Sở hữu nhận xét gắn kỳ học, phản hồi của gia sư, bản gốc và lịch sử ẩn/khôi phục. Điều kiện được nhận xét đến từ booking.
- Tìm kiếm theo môn, cấp học, Hạng, hình thức, khoảng cách tới nơi học và lịch; không có lọc giá. Người thuê tự chọn cách sắp xếp: phổ biến, mới nhất, kinh nghiệm, Hạng, gần nhất. Vị trí gửi bằng POST để không nằm trong URL và log.
- Gợi ý tối đa 5 gia sư phù hợp nhất khi đã chọn môn và cấp học, kèm lý do. tutor-service chấm điểm; hỏi booking về buổi rảnh và payment về giá theo Hạng. Ngân sách chỉ ảnh hưởng điểm.
- Có thể đọc dữ liệu lịch từ booking hoặc bản chiếu phục vụ tìm kiếm. Chỉ booking được quyết định lịch còn đặt được tại thời điểm chốt.
- Không sở hữu bảng giá hay sổ tiền. Hạng hiện hành là dữ liệu đầu vào để payment xác định giá theo Hạng × hình thức.

### Booking service

Module: `availability`, `cases`, `deadlines`, `holds`, `makeup`, `money`, `plans`, `reports`, `sessions`, `trials`.

- Sở hữu kết nối và trao đổi liên quan, lịch nhận dạy, kế hoạch có phiên bản, xác nhận của hai bên, lịch/buổi được sinh và các ngoại lệ.
- Sở hữu tất cả quyết định giữ/chốt/giải phóng lịch, kể cả giữ mới trong đổi lịch. Các thao tác này dùng chung database và transaction của booking.
- Sở hữu địa điểm học đã thỏa thuận (`study_places`, chỉ thêm, không sửa) và đề nghị đổi địa điểm. Trước khi thanh toán gia sư chỉ thấy phường và khoảng cách; sự kiện, thông báo và danh sách không có địa chỉ.
- Sở hữu điểm danh và nhật ký liên hệ của từng buổi, buổi học thử và ước tính thời gian di chuyển giữa các buổi dạy.
- Sở hữu trạng thái kỳ/buổi, giờ dự kiến/thực tế, báo cáo, lịch sử sửa, nghiệm thu/phản đối, cam kết bù và ngày kết thúc ban đầu/hiện hành.
- Sở hữu sự cố, yêu cầu thay gia sư, vụ việc, hồ sơ bằng chứng, kháng nghị, quyết định nghiệp vụ và phần nghĩa vụ còn mở.
- Sở hữu các hạn tính từ thông báo (`deadline_notices`) và danh sách buổi cần admin xác minh (`session_checks`). Còn dòng mở thì tiền của buổi bị khóa.
- Nhận giá từ payment, lưu snapshot giá và số tiền gốc cùng phiên bản kế hoạch. Nhận kết quả thanh toán để chốt kế hoạch/đổi lịch/gia hạn.
- Xác định thời điểm kỳ hoàn tất nghĩa vụ, được nhận xét và gia hạn đủ điều kiện. Phát sự kiện cho tutor, payment và notification khi triển khai tích hợp.

Tên `booking-service` bao gồm toàn bộ vòng đời đặt học và thực hiện kỳ học, không chỉ thao tác đặt lịch đầu tiên.

### Payment service

Package: `charges` (hóa đơn, giao dịch thu, webhook), `fees`, `partner`, `ledger`, `refunds`, `settlement`, `payouts`, `recoveries`, `reconciliation`, `finance`.

- Sở hữu bảng giá Hạng × hình thức, cách tính tiền và phần trăm phí do admin cấu hình (mặc định 15%, chốt trên từng hóa đơn); lưu phiên bản giá để đối chiếu.
- Sở hữu yêu cầu thanh toán, số tiền kỳ vọng cố định, mã giao dịch, hạn giao dịch và kết quả đối soát tiền nhận thực tế.
- Sở hữu sổ tiền thu/hoàn/thu hồi/chi. Tách thu nhập thực dạy và bồi hoàn Người thuê nghỉ; không coi toàn bộ thu trước là thu nhập.
- Dựa vào quyết định nghiệp vụ có căn cứ từ booking để ghi nhận khoản hưởng, khoản giữ tranh chấp hoặc hoàn. Không tự kết luận lỗi buổi học.
- Thanh toán và chi trả trong phạm vi dự án là mô phỏng; kết quả hoàn sau chi trả vẫn cần lưu phần xử lý thủ công theo chính sách.

### Notification service

Module: `consumers`, `delivery`, `email`, `inbox`.

- Sở hữu hộp thông báo web, nội dung gửi, địa chỉ nhận, các lần gửi và kết quả gửi.
- Lưu từng lần gửi theo thông báo và kênh (`deliveries`), tự thử lại email lỗi, cho admin xem và gửi lại. Không lưu địa chỉ email, hỏi identity lúc gửi.
- Phát kết quả gửi vào `notification.events` để booking bắt đầu các hạn nghiệm thu, phản đối vắng và bằng chứng (hợp đồng ở `docs/api/README.md`, mục "Hạn tính từ thông báo").
- Không quyết định tự nghiệm thu, lỗi gia sư, điều kiện nhận tiền hay đóng vụ việc.

### Assessment service

Khảo thí là service con phục vụ dạy và học, làm đến mức 2 theo P16.

- Sở hữu danh mục chủ đề (admin quản lý) và ngân hàng câu hỏi theo môn/cấp/chủ đề/độ khó, nguồn, người soạn/duyệt và phiên bản; câu gia sư đề xuất (kể cả câu AI soạn) chỉ vào ngân hàng sau khi admin duyệt.
- Sở hữu đề nháp của gia sư, việc nền giao cho AI và đề xuất của AI. AI chỉ thêm câu vào đề còn trống hoặc đề xuất thay đổi; gia sư chấp nhận thì đề mới đổi. Ai-service lỗi hoặc tắt thì soạn tay, giao bài và chấm bài vẫn chạy.
- Sở hữu bài kiểm tra đầu kỳ, định kỳ, cuối kỳ do gia sư giao, lượt làm, điểm theo chủ đề và bảng điểm theo kỳ; nối lịch sử điểm khi gia hạn.
- Câu hỏi có năm dạng, chữ có định dạng, bảng, biểu đồ và ảnh; đề chia thành phần thi và có ngữ liệu dùng chung. Bài tự luận do gia sư của bài chấm. Còn bài viết chưa chấm thì bài chưa có điểm và chưa được tính ở bảng điểm, so sánh, tín hiệu chăm sóc. AI không đọc bài viết.
- Sở hữu đề nhập từ tệp và đề làm trên trang đề. Gia sư đọc tệp gốc ngay cạnh câu đã tách; học sinh không bao giờ nhận tệp gốc. Với đề làm trên trang, học sinh nhận ảnh vẽ lại trong trình duyệt của gia sư sau khi che đáp án, và chỉ giao được khi gia sư đã xem đúng bản đó.
- Sở hữu báo cáo học tập: số liệu do assessment tính, AI viết nháp, gia sư sửa rồi công bố. Học sinh chỉ đọc bản đã công bố; CSKH không đọc báo cáo.
- Sổ tay lỗi sai không có bảng riêng cho câu: mỗi lần mở đều tính lại từ bài thi, tự luyện và bài tập mà học sinh đang được xem đáp án. Chỉ ghi chú và lần tự đánh giá được lưu, và chỉ học sinh đó đọc được.
- Sở hữu phiên tự luyện của học sinh và câu bị báo sai. Chỉ học sinh đó đọc được phiên; gia sư, CSKH và admin không thấy, admin chỉ nhận nội dung câu bị báo.
- Đọc kỳ học và người tham gia từ booking qua API nội bộ để kiểm tra quyền giao bài/xem kết quả; không ghi database của booking.
- Đề xuất (chưa áp dụng): điểm không ảnh hưởng nghiệm thu, tiền, EXP hay Hạng.

Học liệu và bài tập nằm trong cùng service, tách package: `files`, `library`, `classes`, `materials`, `lessons`, `homework`, `retention`.

- Sở hữu tệp riêng tư (lưu trong PostgreSQL), hạn mức, kho học liệu, tài liệu đã chia sẻ, giáo án từng buổi, bài tập, bài nộp và kết quả chấm. Bài tập tách khỏi khảo thí và không vào bảng điểm.
- Giữ bản chiếu kỳ và buổi (`class_plans`, `class_sessions`). Sự kiện `ClassChanged` chỉ báo có thay đổi; service luôn đọc lại từ booking rồi mới tính lại giờ mở tài liệu và hạn nộp. Booking vẫn là nơi quyết định lớp, kỳ và buổi.
- Chia sẻ tài liệu là cấp quyền theo lớp, kỳ hoặc buổi trên một phiên bản tệp. Thay tệp trong kho không đổi bản lớp đang dùng.
- Bài đã giao là bản sao độc lập có phiên bản. Học sinh không nhận lời giải, ghi chú riêng hay điểm nháp trong dữ liệu trả về.
- CSKH và admin không đọc được nội dung; admin chỉ đặt hạn mức. Gia sư mới không thấy dữ liệu của gia sư cũ.
- Xóa nội dung tệp của lớp 12 tháng sau khi kỳ cuối đóng, khi bật `COURSEWORK_RETENTION_ENABLED`. Chữ, điểm và tên tệp được giữ.

### Care service

Chăm sóc khách hàng theo P18, dùng vai trò `SUPPORT`.

- Sở hữu yêu cầu hỗ trợ (hội thoại, trạng thái, người phụ trách), tệp đính kèm, ghi chú nội bộ, đánh giá, FAQ và nhật ký tra cứu của CSKH.
- Xóa nội dung tệp 90 ngày sau khi yêu cầu, kỳ học đã gắn và mọi vụ việc của kỳ đó kết thúc (P14); hỏi booking ngay trước khi xóa.
- Chỉ hỗ trợ người tìm đến. Chăm sóc chủ động 4 tầng đã bỏ từ `V6`; các bảng `care_*` cũ giữ lại để đọc, không ghi nữa.
- Dữ liệu nghiệp vụ của người gửi đọc qua API nội bộ của identity, tutor, booking, payment, theo đúng nhóm vấn đề của yêu cầu; mỗi lần xem ghi nhật ký. Care không lưu bản sao, trừ tên người gửi và trạng thái vụ việc.
- Mở vụ việc từ yêu cầu cần người gửi đồng ý. Kết luận và kháng nghị về care bằng sự kiện `CaseDecided`, `CaseAppealed`.
- CSKH tiếp nhận vụ việc, liên hệ gia sư mất liên lạc và đề xuất vi phạm người thuê; vụ việc và quyết định vẫn thuộc booking, admin kết luận.

### AI service

Trợ lý AI mức 2 theo P17; mô tả trong `server/services/ai-service/README.md`.

- Không gọi ngược sang assessment hay booking: bên cần nội dung gửi đủ dữ liệu trong yêu cầu.
- Hỏi đáp dựa trên FAQ (từ care) và quy định đã duyệt, có dẫn nguồn; chưa có dữ liệu thì cho tạo yêu cầu hỗ trợ ở care, ngoài phạm vi thì từ chối và không tạo yêu cầu.
- Sinh nội dung cho assessment qua API nội bộ: đề, sửa câu, báo cáo, tự luyện, học liệu (lý thuyết, giáo án, bài tập, tóm tắt, viết lại). Kết quả đúng cấu trúc JSON và được kiểm tra; con người duyệt trước khi dùng cho bài chính thức.
- So khớp câu hỏi với bộ quy định có sẵn và FAQ, dưới ngưỡng thì không đoán; tìm thấy thì mô hình diễn đạt lại, mô hình lỗi thì trả nguyên văn. Giới hạn lượt/người/ngày theo từng chức năng và chung cho tài khoản; che số điện thoại/email/CCCD trước khi gửi mô hình và trước khi lưu.
- Giúp nhân viên CSKH đang phụ trách một yêu cầu: soạn trả lời, tóm tắt, gợi ý phân loại, nháp FAQ. Chỉ là đề xuất, nhân viên tự gửi và tự lưu; ai-service không ghi gì vào care. Luôn chạy Mock.
- Admin đổi provider, model, hạn mức, bật/tắt, giá và trần chi phí, hướng dẫn nội dung có phiên bản ở `/admin/ai-config`; xem nhật ký, chi phí, lỗi, tài khoản bị từ chối nhiều và khóa AI từng tài khoản ở `/admin/ai-logs`. Quy tắc an toàn nằm trong code, admin không sửa được. Mặc định provider Mock, không gọi mạng.
- Provider thật chỉ phục vụ tài khoản thử cho tới khi admin xác nhận điều khoản và mở cho mọi người; khi đó từng người phải đồng ý điều khoản AI. Ai-service giữ sự đồng ý này.
- Không tra dữ liệu riêng, không thao tác thay người dùng, không gửi liên hệ/thanh toán/bằng chứng sang nhà cung cấp mô hình. Provider do admin chọn, chỉ gọi từ backend.
- Không gợi ý hay xếp hạng gia sư; việc đó thuộc tutor-service. LMS/đăng ký khóa học, SSO và cổng tuyển dụng vẫn ngoài phạm vi.

## Trao đổi xuyên service

Bảng này mô tả điều kiện và chủ sở hữu. Tên sự kiện ở [diagrams.md](diagrams.md), API ở [README API](../api/README.md).

| Tình huống | Trách nhiệm phối hợp |
|---|---|
| Gửi/chốt kế hoạch | Tutor cung cấp Hạng/hồ sơ hợp lệ; payment cung cấp giá; booking lưu snapshot, phiên bản và giữ lịch. Payment xác nhận tiền; booking chốt lịch. |
| Đổi lịch có thu bù | Booking giữ cả lịch cũ và mới trong lúc payment xử lý. Thành công mới chuyển lịch nguyên tử; thất bại/hết hạn bỏ giữ mới. Tiền muộn được payment xử lý hoàn/đảo theo P03/P08. |
| Nghiệm thu và khoản hưởng | Booking quyết định trạng thái buổi cùng căn cứ; payment ghi loại khoản và điều kiện chi tương ứng; tutor ghi EXP nếu đủ điều kiện. |
| Gia hạn | Booking chỉ xác nhận đủ điều kiện thưởng khi kỳ cũ hoàn tất nghĩa vụ và kỳ mới trả đủ. Tutor ghi +50 EXP và một lượt gia hạn cùng mã nguồn; không thưởng lặp khi hai điều kiện đến ở hai thời điểm. |
| Nhận xét | Booking cung cấp kỳ và thời điểm đủ điều kiện; tutor kiểm tra chủ đơn, hạn 14 ngày và tính duy nhất trước khi lưu. |
| Vụ việc và hạn chế tài khoản | Booking lưu hồ sơ/quyết định; payment giữ hoặc xử lý tiền liên quan; tutor cập nhật EXP/Hạng nếu quyết định yêu cầu; identity áp dụng hạn chế truy cập. |
| Thông báo có timer | Service nghiệp vụ yêu cầu thông báo; notification lưu kết quả gửi; service nghiệp vụ sở hữu timer, điều kiện hết hạn và hành động tiếp theo. |
| Vụ việc qua CSKH | Booking giữ vụ việc, bằng chứng và quyết định; CSKH (vai trò `SUPPORT`) tiếp nhận, liên hệ, ghi nhật ký và đề xuất; chỉ admin kết luận, xử lý kháng nghị và ghi vi phạm. Yêu cầu ở care được chuyển thành vụ việc ở booking sau khi người gửi đồng ý. |
| Khảo thí theo kỳ | Booking cung cấp kỳ đã chốt và người tham gia; assessment lưu bài, lượt làm, điểm; ai soạn nội dung khi được yêu cầu và không lưu đề hay điểm; CSKH không đọc điểm, bài làm hay báo cáo. |
| Trợ lý AI | AI đọc FAQ từ care và quy định đã duyệt; không đọc dữ liệu riêng của người dùng; câu không trả lời được thì người dùng chuyển thành yêu cầu ở care và vào danh sách bổ sung FAQ. |

Mỗi service là chủ database riêng, không có transaction chung. Các luồng lịch, tiền và EXP dùng outbox, chống xử lý lặp và đối soát. Kafka không thay thế transaction bảo vệ lịch; Redis không phải nguồn quyết định lịch hoặc tiền.

## Route map frontend

Đây là các route trong `web/src/app/`. Route group của Next.js không xuất hiện trong URL. Bảo vệ route giao diện chỉ phục vụ trải nghiệm; backend vẫn phải kiểm tra vai trò và quyền đối với đơn/buổi/vụ việc cụ thể.

| Phạm vi | URL | Nội dung chính |
|---|---|---|
| Công khai | `/`, `/tutors`, `/tutors/[tutorId]` | Giới thiệu, tìm kiếm và hồ sơ/video/nhận xét đã được phép công khai. |
| Tài khoản | `/login`, `/register`, `/verify-email`, `/forgot-password`, `/reset-password` | Đăng ký và khôi phục mật khẩu qua mã email. Đăng nhập bằng username/email, hoặc Google và Facebook khi có cấu hình. `next` giữ trang đang xem qua mọi bước; vai trò tài khoản mới lấy từ `/register?role=TUTOR`, còn lại là người thuê. |
| Người thuê | `/learner`, `/learner/profile` (`?tab=`) | Việc cần làm, buổi sắp tới; hồ sơ cá nhân, nhu cầu học, tài khoản nhận hoàn tiền. |
| Người thuê | `/learner/courses`, `/learner/requests` | Khóa học đã chốt, mỗi khóa một thẻ gồm mọi kỳ gia hạn; yêu cầu đang chờ và lịch sử yêu cầu không thành. |
| Người thuê | `/learner/plans/[id]` (`?tab=`), `/progress`, `/payment`, `/penalties/[penaltyId]`, `/slot-changes/[changeId]` | Chi tiết một kỳ hoặc một yêu cầu: tổng quan, lịch, bài kiểm tra, học phí, các kỳ, nhận xét, gia hạn; tiến bộ; trả học phí, tiền bồi hoàn và tiền chênh khi đổi lịch. |
| Người thuê | `/learner/schedule` (`?xem=`, `?ngay=`, `?buoi=`) | Thời khóa biểu theo tuần, ngày hoặc danh sách; `buoi` mở sẵn một buổi. |
| Người thuê | `/learner/sessions/[id]` | Trang một buổi học: chuẩn bị, điểm danh, vào lớp, báo cáo, xác nhận hoặc phản đối. Thông báo và email dẫn tới đây. |
| Người thuê | `/learner/trials/[id]` | Một buổi học thử. Danh sách ở `/learner/requests?tab=hoc-thu`. |
| Người thuê | `/learner/exams`, `/learner/exams/[id]`, `/learner/practice`, `/learner/practice/[id]`, `/learner/mistakes`, `/learner/mistakes/[key]` | Làm bài được giao, kết quả, tự luyện, sổ tay lỗi sai. |
| Người thuê | `/learner/cases/[id]`, `/learner/support`, `/learner/support/[id]`, `/learner/notifications` | Vụ việc, bằng chứng, kháng nghị; yêu cầu hỗ trợ; thông báo. |
| Gia sư | `/tutor`, `/tutor/profile` (`?tab=`), `/tutor/profile/edit` | Tổng quan; hồ sơ cá nhân, tài khoản nhận tiền. Hồ sơ đã duyệt thì bản sửa chờ admin duyệt. |
| Gia sư | `/tutor/teaching-profile` (`?muc=thong-tin\|mon-day\|minh-chung\|kiem-tra`) | Hồ sơ giảng dạy: môn và cấp học, phạm vi dạy, minh chứng và video cần xét duyệt. |
| Gia sư | `/tutor/availability`, `/tutor/schedule` | Khai lịch rảnh, bật nhận học thử; thời khóa biểu kèm cảnh báo di chuyển. |
| Gia sư | `/tutor/sessions/[id]` | Trang một buổi dạy: link học, điểm danh, bắt đầu, báo cáo, nhật ký liên hệ, báo vắng, báo cáo muộn. |
| Gia sư | `/tutor/trials/[id]` | Một buổi học thử: nhận, từ chối, link, phản hồi riêng. |
| Gia sư | `/tutor/courses`, `/tutor/requests`, `/tutor/plans/[id]` (`?tab=`), `/progress` | Lớp học đã chốt, yêu cầu cần trả lời; gửi kế hoạch hoặc từ chối, theo dõi từng kỳ. |
| Gia sư | `/tutor/exams`, `/tutor/exams/drafts/[id]`, `/tutor/exams/[id]` | Đề nháp, bài đã giao, chờ chấm; trình soạn đề; kết quả và chấm bài viết. |
| Gia sư | `/tutor/income`, `/tutor/rank`, `/tutor/reviews`, `/tutor/notifications` | Hai loại khoản hưởng và các đợt chi, EXP và Hạng, phản hồi nhận xét, thông báo. |
| Gia sư | `/tutor/cases/[id]`, `/tutor/support`, `/tutor/support/[id]` | Giải trình, bằng chứng, kháng nghị; yêu cầu hỗ trợ. |
| CSKH | `/support`, `/support/tickets` (`?id=`), `/support/cases`, `/support/faqs`, `/support/reports` | Tổng quan, yêu cầu hỗ trợ kèm tra cứu, tiếp nhận vụ việc (đề xuất, không kết luận), kho kiến thức, số liệu của mình. |
| Admin | `/admin`, `/admin/profiles/[id]` | Hàng đợi duyệt hồ sơ, bản sửa, môn, minh chứng và video. |
| Admin | `/admin/cases` (`?tab=`, `?case=`), `/admin/ranks`, `/admin/reviews` | Kết luận vụ việc, kháng nghị, mốc cần kiểm tra; EXP, Hạng, dấu hiệu gian lận; nhận xét vi phạm. |
| Admin | `/admin/finance`, `/admin/finance/charges/[id]`, `/admin/payments`, `/admin/payouts`, `/admin/fee` | Tổng hợp giao dịch và đối soát, giao dịch chờ xử lý, chi trả và thu hồi mô phỏng, phí hệ thống. |
| Admin | `/admin/questions`, `/admin/ai-config`, `/admin/ai-logs` | Ngân hàng câu hỏi; provider, hạn mức, prompt, tài khoản được dùng AI; nhật ký và chi phí. |
| Admin | `/admin/support`, `/admin/notifications`, `/admin/demo` | Yêu cầu được chuyển lên, nhân viên, FAQ, nhật ký tra cứu; email gửi lỗi; đồng hồ demo. |
| Công khai | `/help` | FAQ và địa chỉ hỗ trợ cho người không đăng nhập được. |
| Người thuê, gia sư | Khung chat trợ lý AI | Hỏi đáp quy định và FAQ. |

Các thao tác xác nhận, checkout, đổi lịch, báo cáo, phản đối, gia hạn, viết nhận xét, nộp bằng chứng và kháng nghị có thể nằm trong trang chi tiết tương ứng. Không bắt buộc tạo page riêng cho từng nút thao tác. Không có vai trò hoặc khu vực giao diện thứ tư cho người học khác tài khoản Người thuê.

## Mock và tích hợp local

- `mock/payment-provider/`: mô phỏng trả tiền thành công, thất bại, hết hạn, tiền đến muộn, sai số tiền, báo lặp, hoàn và chi. Xem [hợp đồng mock](../mock-contract.md).
- Mailpit: nhận email local từ notification; không cần thêm một email mock riêng.
- Meet: gia sư lưu/cập nhật liên kết ở kế hoạch hoặc buổi học. Không cần mock Meet hoặc tích hợp API Meet trong phạm vi hiện tại.
- Không cần LMS/đăng ký khóa học, SSO hoặc cổng tuyển dụng. Khảo thí, trợ lý AI và chăm sóc khách hàng làm theo P16–P18 ở mức 2.

## Bằng chứng, dữ liệu riêng và truy vết

Booking sở hữu metadata bằng chứng: mã đơn/buổi/vụ, bên nộp, thời điểm máy chủ, các lần nộp, hạn nộp, quyền truy cập, liên kết file, quyết định và kháng nghị. File có thể đi qua storage adapter với volume local ở môi trường phát triển; chưa cần một service lưu bằng chứng độc lập. Không đặt bằng chứng riêng trong thư mục public của frontend. Phương án object storage triển khai thật được quyết định riêng.

Lưu phiên bản kế hoạch, xác nhận của tài khoản đứng đơn, tiền gốc, mã đơn/giao dịch duy nhất, hạn giữ, ngày kết thúc ban đầu/hiện hành và lịch sử thay đổi. Giờ thực tế cần thời điểm máy chủ và lịch sử sửa; cam kết bù cần số phút thiếu, buổi nguồn, buổi nhận, trao đổi/chấp thuận và số phút bù đã xác nhận. Không tự suy ra đã bù chỉ vì không phản đối.

Vụ đang mở phải giữ chứng cứ và lịch sử xử lý. Không xóa hoặc ép đóng để đạt mốc rà soát. Thời hạn lưu chi tiết, trường hợp vụ việc kéo dài và chính sách truy cập đối chiếu P14 trong tài liệu yêu cầu chính. Nhật ký từng service cần liên kết được bằng mã đơn/buổi/vụ/giao dịch và mã sự kiện, không đẩy toàn bộ dữ liệu riêng vào thông báo hoặc log dùng chung.

## Các ràng buộc cần giữ khi triển khai

1. **Chủ thể có quyền:** chỉ tài khoản đứng tên đơn xác nhận kế hoạch và xác nhận/phản đối hoàn thành. Gia sư gửi kế hoạch là xác nhận phía gia sư; admin không xác nhận thay Người thuê. Nguồn: bảng quyền hồ sơ/kế hoạch và buổi học; P01/P04.
2. **Giữ kế hoạch và tiền:** giữ kế hoạch 24 giờ, chặn trước buổi đầu 12 giờ, giao dịch 10 phút. QR có số tiền cố định; đối chiếu tiền nhận thực tế và hạn, không tin ảnh hoặc số tiền khách tự nhập. Nguồn: luồng “Kế hoạch và thu tiền”; P02/P03.
3. **Một chủ lịch:** giữ/chốt/giải phóng phải do booking thực hiện bằng ràng buộc và transaction trong cùng database. Lịch mới tạm giữ không cho người khác đặt; đổi lịch có thu bù vẫn giữ lịch cũ. Thành công chuyển nguyên tử và mới cập nhật ngày kết thúc; thất bại/hết hạn bỏ giữ mới. Nguồn: luồng “Đổi lịch”; P03/P08/P12.
4. **Gia hạn không chen ca:** trao đổi sớm hoặc kỳ gia hạn chưa quyết định chưa tạo quyền ưu tiên hay giữ lịch. Kỳ mới chỉ chốt sau xác nhận và trả đủ. Nguồn: luồng “Gia hạn”; P09/P10.
5. **Thời gian buổi học:** ca dự kiến 2 giờ và cách nhau 1 giờ. Giờ thực tế linh hoạt khi không phản đối; ngắn giờ không tự kết luận lỗi hoặc hoàn/phạt. Chỉ xử lỗi khi Người thuê yêu cầu và có xác minh/kết luận. Nguồn: luồng “Buổi học”, “Thay gia sư, giờ học thực tế và cam kết bù”; P04/P08.
6. **Nghiệm thu:** Người thuê có 24 giờ từ thông báo để xác nhận/phản đối. Không tự nghiệm thu khi có vụ mở; vắng không báo vẫn là sự cố riêng. Gia sư không được sửa lùi thời gian để lấy EXP. Nguồn: bảng quyền buổi học và luồng “Buổi học”; P04/P09.
7. **Tiền thực dạy khác bồi hoàn:** tách khoản thực dạy và khoản bồi hoàn Người thuê nghỉ; mỗi loại gia sư hưởng 85%, nền tảng 15% sau làm tròn phần gia sư. Bồi hoàn không được đổi thành thực dạy hoặc thưởng EXP buổi. Tách chờ/đủ điều kiện/đã chi và khoản tranh chấp. Nguồn: luồng “Người thuê nghỉ”, “Thu chi tháng”, bảng chỉ số; P05/P11.
8. **Đối soát/chi:** lịch chốt ngày 8, chi ngày 10 và giữ đủ điều kiện 3 ngày theo P11. Không dùng tổng tiền thu trước làm thu nhập; lưu phải thu/đã thu, phải hoàn/đã hoàn, cần thu hồi/đã thu hồi riêng. Nguồn: luồng “Thu chi tháng” và bảng chỉ số.
9. **EXP/Hạng:** +10 chỉ cho buổi nghiệm thu hợp lệ bắt đầu đúng phút dự kiến; +30 cho kỳ đủ nghĩa vụ; +50 và một lượt cho gia hạn đủ điều kiện. Lệch phút bắt đầu chỉ mất thưởng buổi, không tự giảm tiền hoặc tỷ lệ. EXP tối thiểu 0, có thưởng/phạt/đảo và chống lặp. Mất điều kiện duy trì Hạng vẫn phải xét lại dù còn đủ EXP; admin quyết định trong 2 ngày làm việc và lưu căn cứ/ngày hiệu lực. Nguồn: luồng “Hạng, EXP và nhận xét”, bảng quyền và bảng chỉ số; P09/P10/P13.
10. **Hai tỷ lệ khác nhau:** tỷ lệ vận hành là thực dạy nghiệm thu trên tổng buổi đến hạn trong kỳ, gồm hủy từng chốt trong mẫu số. Tỷ lệ xét Hạng dựa lịch sử có kết quả, loại trừ lỗi Người thuê/ngoại lệ không lỗi; vụ ảnh hưởng chưa xử lý thì chưa duyệt. Mẫu số 0 hiển thị chưa có dữ liệu; riêng xét Hạng chưa đạt. Nguồn: bảng “Chỉ số vận hành”; P10.
11. **Người thuê distinct:** đếm tài khoản đứng tên có kỳ hoàn tất nghĩa vụ, không gọi là số học sinh; nhiều người học dùng cùng tài khoản vẫn là một Người thuê. Nhiều gia hạn cùng Người thuê vẫn có thể tạo nhiều lượt hợp lệ. Nguồn: luồng “Gia hạn” và bảng chỉ số; P09/P10.
12. **Nhận xét:** chỉ kỳ `HOAN_TAT_NGHIA_VU` hoặc `KET_THUC_CO_HOAN_MOT_PHAN` mở quyền trong 14 ngày. Nhận xét chữ tự nguyện, không sao, không sửa và không đồng nghĩa thưởng EXP. Admin chỉ ẩn/khôi phục toàn nhận xét vi phạm, giữ bản gốc/lý do/người/thời điểm xử lý. Nguồn: bảng quyền và bảng bằng chứng; P07/P12.
13. **Vụ việc và kháng nghị:** gia sư có 3 ngày/72 giờ nộp bằng chứng sau thông báo. Không nộp thì admin mặc định theo Người thuê trong phạm vi vụ; có bằng chứng phải đối chiếu hai phía. Giữ mở vụ/kỳ liên quan nếu nghĩa vụ hoặc kháng nghị còn tồn; không có hạn tổng buộc kết thúc, mốc rà soát 14 ngày không ép đóng. Nguồn: luồng “Đóng hoặc hủy kỳ”, “Khiếu nại và bằng chứng”, bảng bằng chứng; P07/P12/P14.
14. **Mất liên lạc:** CSKH liên hệ tối thiểu hai lần trong 24 giờ và ghi lại; phạm vi các đơn/buổi có rủi ro do admin xác định và liệt kê kèm căn cứ theo P11. Không tự hủy toàn bộ dữ liệu của gia sư vì một vụ. Nguồn: luồng “Gia sư không thực hiện” và bảng quyền; P06/P11/P18.
15. **CSKH đề xuất, admin kết luận:** CSKH tiếp nhận yêu cầu/vụ việc, liên hệ và đề xuất; chỉ admin kết luận vụ việc, xử lý kháng nghị, ghi vi phạm và quyết định tiền/Hạng/hồ sơ. CSKH chỉ xem dữ liệu của người đang có phiếu, vụ việc hoặc việc chăm sóc, mọi lần xem liên hệ có nhật ký. Nguồn: P18.
16. **Trợ lý AI:** trả lời từ FAQ/quy định đã duyệt, có dẫn nguồn; không chắc thì mời gặp nhân viên, người dùng bấm gửi mới tạo yêu cầu; không tra dữ liệu riêng, không thao tác thay người dùng; không gửi liên hệ/thanh toán/bằng chứng sang nhà cung cấp; câu AI sinh nháp phải được duyệt trước khi vào bài kiểm tra. Nguồn: P16/P17.
17. **Khảo thí:** gia sư chỉ giao bài và xem kết quả trong kỳ của mình; người thuê xem đơn mình đứng tên; không chép đề có bản quyền. Nguồn: P16.
