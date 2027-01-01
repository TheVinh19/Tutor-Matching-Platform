# Bảng nghiệm thu giai đoạn 1

Mỗi mục của `task.md` và mỗi tình huống NT, K trong `Tai lieu/Yeu_cau_du_an_gia_su.docx` có một dòng.

Trạng thái: **Đạt**, **Không đạt**, **Chưa chạy**, **Chờ người dùng** (cần tài khoản, khóa hoặc quyết định của chủ dự án), **Đổi phạm vi**. Chỉ ghi Đạt khi có bằng chứng chạy được.

## Tổng hợp

Ngày 01/01/2027, nhánh `feature/phase-1-completion`. Chưa đẩy lên GitHub và chưa triển khai lên máy chủ.

### Kết quả

- 113 trong 123 mục Đạt; chín mục chờ chủ dự án.
- Backend 842 test, đối tác giả lập 16, web 264, không bỏ qua test nào. Postman 62 và 98 kiểm tra đạt.
- Codex review hai lần, 19 điểm. 18 điểm đã sửa, một điểm sửa một phần (xem giới hạn về test phân quyền). Các bản sửa của lần hai chưa được review lại.
- Chưa xong: chạy lại toàn bộ test trình duyệt trên mã cuối (15.07).

### Lỗi và giới hạn còn mở

- Test phân quyền: 414 trong 840 lượt gọi sai vai trò dừng ở lỗi 400 trước khi xét vai trò. Với các endpoint đó mới so annotation với tài liệu API, chưa có lượt gọi trả 403.
- Cảnh báo vụ việc quá 14 ngày tự cập nhật khi mở sẵn trang, nhưng chưa có test riêng trên trình duyệt.
- Tra soát `querydr` của VNPAY Sandbox trả mã 99 cho mọi hóa đơn. Code giữ hóa đơn ở trạng thái chưa rõ và thử lại, không tự kết luận.
- Khách chưa đăng nhập xem trang công khai theo giờ thật, không theo đồng hồ demo. Chỉ ảnh hưởng khi demo.
- Danh sách kế hoạch chưa phân trang kỳ đã đóng. 500 kỳ vẫn trả lời dưới 0,25 giây.
- Chưa có hệ thống giám sát; chưa đo hiệu năng trên VPS.

### Chờ chủ dự án

| Mục | Việc cần làm |
|---|---|
| 01.01 | Build lại stack `giasu` bằng lệnh ở README rồi mở hồ sơ của `learner1` và `tutor1`. Nên tắt stack `lumi-e2e` trước để đủ RAM. Migration mới đã chạy thử đạt trên bản chép dữ liệu thật |
| 01.02 | Google: thêm origin đang dùng vào OAuth client. Dùng một email chưa có ở Lumi: đăng ký, chọn vai trò, đăng xuất, đăng nhập lại. Lặp lại với một email đã đăng ký bằng mật khẩu: phải vào đúng tài khoản cũ |
| 01.03 | Facebook: dùng tài khoản có quyền thử nghiệm của ứng dụng, làm như trên. Lần đầu phải nhập mã gửi tới email, lần sau thì không |
| 08.03 | Đọc và duyệt nội dung câu hỏi ở `/admin/questions`. Câu mới ở trạng thái chờ, chưa dùng để tạo đề được |
| 10.02 | Trả một hóa đơn bằng thẻ thử trên trang VNPAY Sandbox, bấm "Thanh toán" từ web |
| 10.03 | Chuyển khoản thử một lần qua SePay Sandbox |
| 10.04 | Xem tiền chi và tiền hoàn trong hai tài khoản thử của PayPal Sandbox |
| 11.01 | Chọn nhà cung cấp AI, đặt khóa trong `.env` và đặt hạn mức chi ở `/admin/ai-config` |
| 14.06 | Chọn VPS thử nghiệm để đo lại |
| 15.04 | Duyệt [danh sách câu cần sửa trong DOCX](docx-corrections.md) |

### Đổi phạm vi và chuyển sang giai đoạn sau

- Xác minh điện thoại bằng OTP: hoãn.
- Chăm sóc theo 4 tầng (K48): bỏ từ 26/12/2026.
- Buổi bù phải nằm trong kỳ học (K20).
- Video bằng chứng nộp bằng liên kết; chỉ tải trực tiếp PDF, JPG, PNG.
- Email bị trả lại do admin đánh dấu, hệ thống chưa tự đọc hộp thư.
- Giai đoạn 2–3 của `task.md`: giao diện toàn diện, Lumi Classroom.

## Mục công việc


### 01. Nghiệm thu hồ sơ và đăng nhập mạng xã hội — Rất cao

| # | Mục | Trạng thái | Bằng chứng |
|---|---|---|---|
| 01.01 | Dựng lại các service liên quan trên Docker, giữ nguyên dữ liệu và kiểm tra hồ sơ demo theo WS-20 và mục 16.11. | Chờ người dùng | `layout.spec.ts` kiểm hồ sơ demo và hồ sơ tên dài trên stack `lumi-e2e` ở 360, 768, 1024, 1280px; migration chạy đạt trên bản chép dữ liệu thật. Chưa build lại stack `giasu` |
| 01.02 | Thử đăng ký, đăng nhập lần đầu và đăng nhập lại bằng tài khoản Google thật. | Chờ người dùng | Cần đăng nhập bằng tài khoản Google thật. Các nhánh đã có test với nguồn giả lập |
| 01.03 | Thử các luồng tương ứng bằng tài khoản Facebook thật. | Chờ người dùng | Cần tài khoản Facebook có quyền thử nghiệm. Các nhánh đã có test với nguồn giả lập |
| 01.04 | Kiểm tra bước xác nhận liên kết khi email đã thuộc tài khoản Lumi. Đảm bảo không tạo tài khoản trùng. | Đạt | `DemoAccountsPostgresTest` `googleCreatesOrLinksByVerifiedEmailAndReplacesUnverifiedPassword` (Google đã xác minh email nên vào thẳng tài khoản cũ), `facebookRequiresInboxProofThenUsesAppScopedId` (Facebook phải nhập mã gửi tới email). Nguồn đăng nhập được giả lập |
| 01.05 | Kiểm tra lấy ảnh đại diện theo lựa chọn của người dùng khi đăng ký. | Đạt | `DemoAccountsPostgresTest.onlyANewLearnerWhoAgreedGetsThePictureOnce`. Nguồn đăng nhập được giả lập |
| 01.06 | Đổi hoặc xóa ảnh trên Lumi rồi đăng nhập lại. Kiểm tra ảnh cũ không tự quay lại. | Đạt | Ảnh chỉ được chép một lần lúc tạo tài khoản: `DemoAccountsPostgresTest.onlyANewLearnerWhoAgreedGetsThePictureOnce`; xóa ảnh: `LearnerProfilePostgresTest.picturesBelongToTheirOwner` |
| 01.07 | Thử nguồn ảnh chậm, lỗi hoặc ngoài danh sách cho phép. Người dùng vẫn tạo tài khoản và đăng nhập được. | Đạt | `ProviderPicturesTest`: `aSlowSourceHoldsNobodyUp` (nguồn treo: bỏ sau 3 giây, đăng nhập không chờ), `anythingElseIsLeftOutWithoutAnError`, `trustsOnlyThePictureHosts` |
| 01.08 | Tua đồng hồ demo từ 2026 sang 2027. Với năm bắt đầu dạy 2023, nhãn kinh nghiệm phải đổi từ 3 thành 4 năm. | Đạt | `layout.spec.ts` `the years of teaching follow the demo clock into the next year`, năm bắt đầu dạy 2023. Giờ thật đã sang 2027 và đồng hồ không tua lùi, nên test tua từ 2027 sang 2028: nhãn đổi từ 4 thành 5 năm |
| 01.09 | Mở “Lớp học của tôi” với 100 kế hoạch. Đo thời gian tải và xác nhận chỉ gọi một API danh sách, không gọi API tra tên hoặc mã ảnh cho từng dòng. | Đạt | Trình duyệt, 100 kế hoạch: 155 ms tới khi thấy danh sách, 6 request, đúng một lần gọi `/bookings/plans/me`, không tra tên hay ảnh từng dòng. 500 kế hoạch của gia sư: 325 ms |

### 02. Bản đồ, địa điểm học và phạm vi nhận dạy — Rất cao

| # | Mục | Trạng thái | Bằng chứng |
|---|---|---|---|
| 02.01 | Tích hợp OpenFreeMap theo kế hoạch địa điểm học. Hỗ trợ ghim bằng chuột, cảm ứng, bàn phím và lấy vị trí GPS. | Đạt | Thử trên trình duyệt: chuột, bàn phím, GPS, chặn bản đồ. Chưa thử cảm ứng trên điện thoại thật |
| 02.02 | Cho gia sư ghim điểm xuất phát và đặt bán kính nhận dạy. Không trả tọa độ riêng qua API công khai. | Đạt | `TutorApiPostgresTest` |
| 02.03 | Yêu cầu khai phạm vi khi gửi duyệt hồ sơ dạy trực tiếp. Gia sư linh hoạt chưa khai vị trí vẫn có thể xuất hiện khi tìm lớp online. | Đạt | `TutorApiPostgresTest` |
| 02.04 | Cho người học chọn địa điểm ngay lúc tìm kiếm, tự nhập địa chỉ, ghi chú và điều chỉnh ghim. | Đạt | `search-params.test.ts`, trình duyệt |
| 02.05 | Thêm sổ địa chỉ cá nhân, kiểm tra quyền đọc và sửa, xóa vị trí đang nhớ trên thiết bị khi đăng xuất. | Đạt | Test sổ địa chỉ của identity-service, trình duyệt |
| 02.06 | Thay bộ lọc 6 quận bằng khoảng cách đường chim bay. Áp dụng cho tìm kiếm và gợi ý gia sư, hỗ trợ sắp xếp gần nhất. | Đạt | `TutorApiPostgresTest`, `RecommenderTest` |
| 02.07 | Kiểm tra lại phạm vi khi gửi và nhận yêu cầu, chốt kế hoạch, gia hạn hoặc đổi sang học trực tiếp. Không yêu cầu địa chỉ cho lớp online. | Đạt | `BookingApiPostgresTest`, `request-flow.test.ts` |
| 02.08 | Lưu địa điểm theo phiên bản kế hoạch đã chốt. Xử lý dữ liệu cũ theo trạng thái, giữ nguyên cam kết khi gia sư đổi bán kính. | Đạt | `BookingApiPostgresTest`; migration thử trên bản chép dữ liệu thật |
| 02.09 | Ẩn địa chỉ chi tiết trước khi chốt và giới hạn người được xem sau khi chốt. | Đạt | `BookingApiPostgresTest`, `in-person.spec.ts` |
| 02.10 | Cho hai bên yêu cầu, xác nhận hoặc từ chối đổi địa điểm. Xử lý hết hạn bằng đồng hồ demo, chỉ áp dụng cho buổi chưa học. | Đạt | `BookingApiPostgresTest`, `in-person.spec.ts` |
| 02.11 | Mở vụ việc riêng khi sai địa chỉ, không tìm được nhà hoặc nơi học không an toàn. Không tự phạt vắng mặt từ báo cáo này. | Đạt | `BookingApiPostgresTest`, `in-person.spec.ts` |
| 02.12 | Thử toàn luồng trên máy tính và điện thoại, kể cả khi GPS bị từ chối hoặc bản đồ không tải được. | Đạt | `in-person.spec.ts` trên máy tính; khổ điện thoại thử bằng trình duyệt giả lập, chưa thử máy thật |

### 03. Đảm bảo gửi thông báo và email — Rất cao

| # | Mục | Trạng thái | Bằng chứng |
|---|---|---|---|
| 03.01 | Rà soát thông báo đặt học, chốt lịch, đổi hoặc hủy buổi, gia hạn, nghiệm thu, tranh chấp và kết quả thanh toán. | Đạt | Danh sách loại thông báo và loại được gửi email ở `EmailText`; `NoticeTextTest` quét mọi thông báo các test booking gửi, tìm số điện thoại, địa chỉ nhà và giờ thô; `DeliveryPostgresTest.anEmailRepeatsNothingAPersonTyped` |
| 03.02 | Ghi sự kiện cần gửi qua Outbox trong cùng transaction với thay đổi nghiệp vụ. Kiểm tra trường hợp notification-service ngừng hoạt động. | Đạt | `AtomicityPostgresTest`; `notices.spec.ts` tắt rồi bật notification-service, không mất thông báo |
| 03.03 | Gửi lại khi thất bại, chống xử lý trùng bằng ProcessedEvents và kiểm tra khi dịch vụ hoạt động trở lại. | Đạt | `DeliveryPostgresTest`; `notices.spec.ts` tắt rồi bật máy chủ thư, gửi lại được |
| 03.04 | Lưu trạng thái theo người nhận và kênh gửi, thời điểm thành công, số lần thử và nguyên nhân lỗi. Theo dõi các thông báo còn tồn. | Đạt | `DeliveryPostgresTest`; `notices.spec.ts` mở `/admin/notifications`, thấy lỗi và bấm gửi lại |
| 03.05 | Kiểm tra cả hai bên nhận nhắc lịch trước 60 và 30 phút, kể cả sau khi dời lịch. | Đạt | `BookingApiPostgresTest.remindersAreSentOnce` (mốc 61, 60, 31, 30 phút), `aMovedLessonIsRemindedAgainAtItsNewTime`; `DeliveryPostgresTest` bỏ email nhắc đã trễ quá 30 phút |
| 03.06 | Bổ sung giờ học, địa chỉ hoặc nút vào phòng online và liên hệ hỗ trợ. Chỉ hiển thị thông tin riêng cho đúng người nhận. | Đạt | `notices.spec.ts` `the reminder leads into the room, and the address stays out of notices and mail`: nút vào lớp, liên hệ hỗ trợ, địa chỉ chỉ hiện trong trang buổi học của đúng người. Test này bắt được lỗi địa chỉ bị giấu trong menu, đã sửa |

### 04. Thời hạn nghiệm thu và khiếu nại — Rất cao

| # | Mục | Trạng thái | Bằng chứng |
|---|---|---|---|
| 04.01 | Đối chiếu thiết kế rút gọn trước đây với P04, P11 và P14 để chốt lại điều kiện bắt đầu tính hạn. | Đạt | Đối chiếu trong `docs/superpowers/plans/2027-01-01-phase-1-completion.md` mục 04 và 9 |
| 04.02 | Chỉ bắt đầu hạn nghiệm thu 24 giờ khi đã ghi thông báo web và SMTP chấp nhận email. Lưu thời điểm đủ điều kiện, không yêu cầu người nhận đã đọc. | Đạt | `DeadlinesPostgresTest` `theDayStartsWhenTheNoticeArrives`; `deadlines.spec.ts` |
| 04.03 | Áp dụng điều kiện gửi hợp lệ cho hạn nộp bằng chứng 72 giờ của gia sư. Gửi lại khi lỗi và không tính hạn trong lúc chờ. | Đạt | `DeadlinesPostgresTest` `theTutorHasThreeDaysFromTheDeliveryToAnswerACase`; `CaseFilesPostgresTest` `aFileOfTheTutorIsEvidenceAndHasTheSameDeadline` |
| 04.04 | Rà soát hạn phản đối 24 giờ khi gia sư báo người học vắng. Không tự xác nhận vắng nếu chưa thông báo thành công hoặc thiếu nhật ký. | Đạt | `DeadlinesPostgresTest.absenceNeedsTheContactLogAndTheDeliveredNotice`, `anOldAbsenceWithoutALogIsNotConfirmedAlone`, `anAbsenceWithEverythingIsConfirmedAtTheDeadline` |
| 04.05 | Chặn tự nghiệm thu khi thiếu báo cáo, thời gian bất thường chưa được giải thích hoặc còn vụ việc liên quan. | Đạt | `ReportsPostgresTest` `withoutAReportNothingIsAcceptedAlone…`; `DeadlinesPostgresTest` `aSessionTheTutorNeverStartedIsNotAcceptedAlone` |
| 04.06 | Khi email trả lỗi sau tự nghiệm thu, đánh dấu cần xác minh lại, giữ khoản liên quan chưa chi và ghi rủi ro với khoản đã chi. Giữ lịch sử giao dịch. | Đạt | `DeadlinesPostgresTest.anEmailReturnedAfterTheSystemAcceptedLocksTheMoney`; `PayoutPostgresTest.paidMoneyUnderReviewAgainIsListedAndStays`; `deadlines.spec.ts` |
| 04.07 | Yêu cầu admin xem xét lỗi gửi trước khi xử bất lợi cho gia sư vì không phản hồi. | Đạt | `BookingApiPostgresTest.supportTakesInCasesAndProposesButOnlyAdminDecides`: chưa báo được cho gia sư thì `409 NOTICE_NOT_DELIVERED`, admin xác nhận đã xem mới kết luận được và có dòng nhật ký |
| 04.08 | Dùng đồng hồ demo kiểm tra trước, đúng và sau hạn, gửi lỗi rồi thành công, gửi trùng và email trả lỗi muộn. | Đạt | `DeadlinesPostgresTest` chạy trên đồng hồ demo; `deadlines.spec.ts` tua trước và sau hạn, tắt máy chủ thư, đánh dấu thư bị trả lại |

### 05. Báo cáo buổi học và bù thời lượng — Cao

| # | Mục | Trạng thái | Bằng chứng |
|---|---|---|---|
| 05.01 | Xác nhận lại phạm vi từng được giản lược trong thiết kế buổi học trước khi triển khai. | Đạt | `docs/acceptance/docx-corrections.md` và bảng "Kết quả buổi dẫn tới đâu" ở `docs/architecture/flows.md` |
| 05.02 | Cho gia sư báo cáo nội dung, giờ bắt đầu và kết thúc thực tế, lý do kết thúc sớm và thỏa thuận về thời lượng. | Đạt | `ReportsPostgresTest`; `reports.spec.ts` |
| 05.03 | Tách giờ dự kiến, giờ thực tế và thời điểm máy chủ ghi nhận. Lưu từng phiên bản báo cáo, người sửa và lý do sửa. | Đạt | `ReportsPostgresTest` `timesThatContradictAreExplainedOrRefusedAndEveryVersionStays` |
| 05.04 | Xử lý thời gian mâu thuẫn trước khi tự nghiệm thu. Không tự phạt hoặc hoàn tiền chỉ vì buổi học ngắn hơn 120 phút. | Đạt | `ReportsPostgresTest` `timesThatContradict…`, `aBrokenPromiseIsOnlyJudgedWhenTheLearnerAsks` |
| 05.05 | Lưu cam kết bù số phút còn thiếu, liên kết buổi gốc với buổi bù và ghi nhận xác nhận của hai bên. | Đạt | `ReportsPostgresTest` `minutesMadeUpInALaterLessonCostAndEarnNothingExtra`; `reports.spec.ts` |
| 05.06 | Kiểm tra trường hợp buổi đầu học 90 phút, buổi sau học 150 phút và xác nhận bù 30 phút. Không tạo học phí, ca riêng hoặc EXP riêng cho phần bù. | Đạt | `ReportsPostgresTest` `minutesMadeUpInALaterLessonCostAndEarnNothingExtra`; `reports.spec.ts` |
| 05.07 | Nếu buổi sau chỉ học 120 phút, giữ cam kết chưa hoàn thành và cho phép yêu cầu kiểm tra. Không vừa hoàn tiền vừa tính đã bù. | Đạt | `ReportsPostgresTest.aBrokenPromiseIsOnlyJudgedWhenTheLearnerAsks`, `makingUpAndRefundingExcludeEachOther` (cùng 30 phút, hai thao tác song song); `SettlementPostgresTest.missingMinutesGiveBackOnlyTheirPart` |

### 06. Khiếu nại, bằng chứng và gia sư mất liên lạc — Cao

| # | Mục | Trạng thái | Bằng chứng |
|---|---|---|---|
| 06.01 | Đối chiếu phạm vi nộp bằng chứng bằng liên kết hiện tại với yêu cầu lưu tệp. Bổ sung tải trực tiếp ảnh, video và tài liệu khi chốt phạm vi. | Đạt | Tải trực tiếp PDF, JPG, PNG theo P14; video nộp bằng liên kết (quyết định C1). `cases.spec.ts` |
| 06.02 | Kiểm tra loại tệp, dung lượng và quyền tải lên, xem, tải xuống theo vai trò và vụ việc. | Đạt | `CaseFilesPostgresTest` `filesAreCheckedAndCountedByTheServer`, `aFileIsReadOnlyByTheTwoPartiesAndStaff…`; `cases.spec.ts` |
| 06.03 | Lưu tệp riêng tư và lịch sử bổ sung bằng chứng. Giữ tệp ít nhất 90 ngày sau khi cả kỳ học và vụ việc đã đóng. | Đạt | `CaseFilesPostgresTest` `filesStayNinetyDaysAfterThePeriodAndItsCasesAreOver` |
| 06.04 | Theo dõi tối thiểu hai lần liên hệ gia sư trong 24 giờ từ báo cáo, kèm kênh, thời điểm và kết quả từng lần. | Đạt | `CaseFilesPostgresTest` `callsToAMissingTutorAreCountedApartFromTheEvidenceDeadline`; `cases.spec.ts` |
| 06.05 | Cảnh báo CSKH khi chưa liên hệ đủ. Hiển thị nhật ký và căn cứ cho admin trước khi quyết định. | Đạt | `cases.spec.ts`: CSKH thấy cảnh báo 0/2 lần, admin thấy nhật ký trước khi quyết định |
| 06.06 | Tách mốc xác minh liên lạc 24 giờ khỏi hạn bằng chứng 72 giờ. Không tự kết luận vi phạm khi hết 24 giờ. | Đạt | `CaseFilesPostgresTest` `callsToAMissingTutorAreCountedApartFromTheEvidenceDeadline` |
| 06.07 | Kiểm tra tạm chặn đơn mới, quyết định hủy theo từng đơn và buổi, kể cả kỳ gia hạn đã thanh toán. Không giữ tiền các đơn không liên quan. | Đạt | `CaseFilesPostgresTest` `aBlockedTutorTakesNoNewPeriods…`; `MakeupPostgresTest.cancellingListedSessionsReachesAPaidRenewalAndNothingElse`; `cases.spec.ts` |

### 07. Chống gian lận EXP và Hạng — Cao

| # | Mục | Trạng thái | Bằng chứng |
|---|---|---|---|
| 07.01 | Rà lại phạm vi P13 từng hoãn trong thiết kế EXP và Hạng. | Đạt | Mục "Cập nhật 2027-01-01" trong `docs/superpowers/specs/2026-11-25-exp-rank-reviews-design.md`; kháng nghị Hạng vẫn ngoài phạm vi |
| 07.02 | Đánh dấu đơn kiểm thử bằng `is_test`. Loại các đơn này khỏi EXP, số người thuê, số lần gia hạn và chỉ số uy tín công khai. | Đạt | `MakeupPostgresTest` `testAndCheatingPeriodsCountNowhere`; `TutorApiPostgresTest` `anAdminRaisesAFlagByHandAndTestPeriodsLoseTheirReview`; `exp.spec.ts` |
| 07.03 | Phát hiện dấu hiệu nhiều tài khoản dùng chung thông tin liên hệ hoặc thanh toán và các chuỗi gia hạn bất thường. | Đạt | `TutorApiPostgresTest` `aSharedPhoneHoldsExp…`, `aConfirmedSignAsks…`, `threeRenewalsIn90Days…`; `LearnerProfilePostgresTest.sharedPhonesNameTheAccountsOnly`; `PayoutPostgresTest.sharedAccountsNameThePeopleOnly` |
| 07.04 | Gắn cờ kèm căn cứ để admin xác minh. Không tự kết luận gian lận chỉ dựa vào địa chỉ IP. | Đạt | `TutorApiPostgresTest` `aSharedPhoneHoldsExpUntilAnAdminDecides`; `exp.spec.ts`. Không dùng địa chỉ IP |
| 07.05 | Tạm dừng xét EXP và Hạng liên quan trong lúc xác minh, không ảnh hưởng đến tiền của đơn khác. | Đạt | `TutorApiPostgresTest` `aSharedPhoneHoldsExp…` (EXP đứng yên), `threeRenewalsIn90Days…` (chưa lên Hạng); `exp.spec.ts` kiểm kỳ học giữ nguyên trạng thái |
| 07.06 | Cho phép gỡ cờ hoặc đảo điểm sau kết luận. Kiểm tra sổ EXP không cộng hoặc trừ lặp khi đồng bộ lại. | Đạt | `TutorApiPostgresTest` `aSharedPhoneHoldsExpUntilAnAdminDecides`: đồng bộ hai lần sau mỗi kết luận, điểm không đổi |

### 08. Dữ liệu ngân hàng câu hỏi — Trung bình

| # | Mục | Trạng thái | Bằng chứng |
|---|---|---|---|
| 08.01 | Thống kê số câu đã duyệt theo môn, cấp học, chủ đề và độ khó. Đối chiếu với dữ liệu mẫu hiện có. | Đạt | `infra/demo/check-questions.mjs --topics` thống kê theo môn, cấp, chủ đề, độ khó, trạng thái |
| 08.02 | Bổ sung các môn và cấp học còn thiếu, hướng tới 60–100 câu mỗi nhóm môn và cấp học. | Đạt | Đủ 27 nhóm môn và cấp học, mỗi nhóm từ 60 câu, tổng 1.641 câu (`infra/demo/check-questions.mjs`). Chỉ Toán THCS đã duyệt; 26 nhóm còn lại ở trạng thái `PENDING`, chưa vào đề cho tới khi admin duyệt |
| 08.03 | Kiểm tra phân bố độ khó, câu trùng, đáp án đúng và chất lượng lời giải. | Chờ người dùng | `infra/demo/check-questions.mjs`: phân bố độ khó, câu trùng, phương án trùng, lời giải trống đều không lỗi; câu tính toán được kiểm lại bằng phép tính riêng. Chất lượng nội dung và lời giải cần người duyệt đọc |
| 08.04 | Sinh nhiều đề liên tiếp để đo mức trùng câu, kiểm tra xáo đáp án và cách xử lý khi thiếu câu phù hợp. | Đạt | `DemoSeedPostgresTest`: 20 đề 20 câu từ nhóm 64 câu, hai đề trùng trung bình 31%, cao nhất 10/20 câu; phương án được xáo; thiếu câu thì báo `NOT_ENOUGH_QUESTIONS` kèm số câu còn lại và không thêm câu nào |

### 09. Nghiệm thu toàn bộ luồng đặt học — Rất cao

| # | Mục | Trạng thái | Bằng chứng |
|---|---|---|---|
| 09.01 | Cho hai học sinh cùng yêu cầu một khung giờ. Kiểm tra yêu cầu chưa giữ chỗ và gia sư không thể chốt hai lịch trùng. | Đạt | `BookingApiPostgresTest`: `requestsForTheSameFreeTimeAreAllAcceptedButOnlyOneProposal` (yêu cầu không giữ chỗ), `concurrentProposalsForTheSameSlotOnlyOneWins` |
| 09.02 | Thử một học sinh đặt nhiều gia sư trùng giờ và hai bên thao tác đồng thời. | Đạt | `BookingApiPostgresTest`: `oneLearnerAndTwoTutorsAtTheSameTimeOnlyOneWins` chạy lặp, `learnerOnlyNeedsNoOverlap` |
| 09.03 | Kiểm tra khoảng nghỉ giữa hai buổi ở mốc 59 và 60 phút, kể cả khi buổi trước kết thúc muộn. | Đạt | `BookingApiPostgresTest`: `theGapIsSixtyMinutesAndALateEndMovesNothing` (59 phút bị từ chối, 60 phút được; kết thúc muộn 50 phút không dời buổi sau) |
| 09.04 | Kiểm tra hạn phản hồi, hạn giữ chỗ, hạn thanh toán và thời điểm giải phóng lịch khi hết hạn. | Đạt | `MakeupPostgresTest` `theTwelveHoursBeforeTheFirstLessonEndTheAnswerAndTheHold` (yêu cầu đang chờ không có hạn riêng, mốc là 12 giờ trước buổi đầu); `BookingApiPostgresTest`: `expiredHoldIsReleasedAndSlotReusable`, `paidInTimeButReportedLateStillConfirms`, `requestAfterAHoldRanOutIsAllowed`, `aLateAnswerStillMakesAPeriodOfFourWeeks` |
| 09.05 | Sửa hoặc đóng lịch rảnh khi đã có kế hoạch. Đảm bảo không làm mất lịch đã chốt. | Đạt | `BookingApiPostgresTest`: `availabilityEditKeepsBookedSessions` |
| 09.06 | Thử hai bên đồng thời đổi lịch, từ chối, hết hạn hoặc thanh toán chênh lệch thất bại. Kiểm tra lịch cũ và lịch mới. | Đạt | `MakeupPostgresTest`: `acceptDeclineAndTakingBackASlotChangeAtOnce`, `topUpDeadlineAndCancellationAtOnce` (chạy lặp), `dearerModeIsPaidBeforeTheSessionsMoveAndCheaperOneIsRefunded`; `BookingApiPostgresTest`: `slotChangeConflictChangesNothingAndRequestsExpire` |
| 09.07 | Thử gia hạn khi kỳ trước còn nghĩa vụ, vụ việc hoặc buổi chưa học bù. | Đạt | `MakeupPostgresTest`: `periodWaitsForTheMakeupAndCanBeRenewed`, `anEndedPeriodWithAnOpenDisputeCannotBeRenewed`; `BookingApiPostgresTest`: `renewalIsRefusedWhenItsPeriodClashes` |
| 09.08 | Kiểm tra hủy sớm, hủy muộn, vắng mặt, đóng phạt, chọn lịch bù và quá hạn chọn lịch. | Đạt | `MakeupPostgresTest`: `earlyCancelIsMadeUpWithinThePeriodAndTheThirdOneLocks`, `lateCancelNeedsThePenaltyBeforeAMakeup`, `unpaidPenaltyLosesTheSessionAtTheDeadline…`, `absenceLeadsToTheChoiceAndAProposedStrike`, `pickDeadlineIsSettledByWhoseFaultItWas` |
| 09.09 | Kiểm tra khi xác nhận thanh toán, hết hạn giữ lịch và thay đổi lịch xảy ra đồng thời. Đối chiếu trạng thái lịch và tiền. | Đạt | `BookingApiPostgresTest`: `paymentHoldEndAndAnotherProposalAtOnce` chạy lặp 12 lần, trạng thái buổi luôn khớp sự kiện tiền gửi đi |

### 10. Nghiệm thu thanh toán và tài chính — Rất cao

| # | Mục | Trạng thái | Bằng chứng |
|---|---|---|---|
| 10.01 | Chỉ dùng đối tác mô phỏng hoặc sandbox. Kiểm tra thanh toán thành công, thất bại và hủy qua đối tác nội bộ. | Đạt | `PaymentPostgresTest`: `paidInTimeIsHeldPerSessionAndReportedToBooking`, `declinedCardFailsWithItsReasonAndCreditsNothing`; test của `mock/payment-provider` |
| 10.02 | Kiểm tra VNPAY Sandbox, gồm trả kết quả, xác nhận giao dịch và tra soát khi kết quả chưa rõ. | Chờ người dùng | 2027-01-01: khóa trong `.env` còn dùng được, trang thanh toán sandbox mở đúng. Tra soát `querydr` của sandbox trả mã 99 cho mọi hóa đơn, code báo tạm thời không tra được (`VnpayPostgresTest`). Còn một lần thanh toán thật trên trang của họ |
| 10.03 | Kiểm tra nhận tiền và đối chiếu giao dịch qua SePay Sandbox. | Chờ người dùng | 2027-01-01: token đọc được danh sách giao dịch SePay Sandbox. `SepayPostgresTest` đạt. Còn một lần chuyển khoản thử trên trang của họ |
| 10.04 | Kiểm tra chi trả và hoàn tiền qua PayPal Sandbox theo cấu hình dự án. | Chờ người dùng | 2027-01-01: đăng nhập API PayPal Sandbox được, có quyền payouts. `PaypalClientTest`, `PayoutPostgresTest` `paypalAccountIsPaidInDollars` đạt. Còn xem tiền về ở tài khoản sandbox |
| 10.05 | Thử tiền đến sau khi hết hạn, sai số tiền và webhook trùng. Đảm bảo không khôi phục lịch đã mất hoặc ghi nhận tiền hai lần. | Đạt | `PaymentPostgresTest`: `latePaymentIsRefundedOnce`, `wrongAmountIsRefundedAndNeverAddedUp`, `twoTransactionsAtTheSameMomentPayOnce`; `BookingApiPostgresTest` `expiredHoldIsReleasedAndSlotReusable` |
| 10.06 | Kiểm tra hoàn toàn phần, hoàn một phần và thanh toán tiền phạt. | Đạt | `SettlementPostgresTest`: `oneSessionGoesBackAndTheOtherStays`, `missingMinutesGiveBackOnlyTheirPart`, `penaltyIsHalfThePriceAndPaidOnItsOwnInvoice` |
| 10.07 | Kiểm tra thu bù hoặc hoàn chênh lệch khi đổi hình thức học, kể cả khi thu bù hết hạn. | Đạt | `SettlementPostgresTest`: `topUpIsPaidAtTheFeeOfThePeriodAndAPriceDropSendsBackOnlyTheDifference`; `MakeupPostgresTest` `dearerModeIsPaidBefore…` (thu bù hết hạn) |
| 10.08 | Tua đồng hồ demo qua ngày 8 và ngày 10. Kiểm tra mốc đủ 72 giờ, khoản chuyển kỳ sau và buổi học cuối tháng. | Đạt | `PayoutPostgresTest`: `closesOnThe8thAndPaysOnThe10th`, `seventyTwoHoursAndTheLastDayOfTheMonthToTheSecond`; `infra/demo/one-month.mjs --all` chạy hai lần từ dữ liệu sạch, cùng số tiền |
| 10.09 | Thử chi trả thất bại hoặc chưa rõ kết quả. Tra soát trước khi gửi lại để tránh chi trùng. | Đạt | `PayoutPostgresTest`: `refusedOrderIsPaidAgainByAnAdminOnce`, `lostAnswerIsLookedUpAndALostOrderSentAgainWithTheSameId` |
| 10.10 | Kiểm tra thu hồi và điều chỉnh sau thay đổi kết luận khiếu nại, cả trước và sau khi đã chi. | Đạt | `PayoutPostgresTest`: `refundDecidedDuringAPayoutWaitsForItsAnswer`, `tutorWinsAfterGivingTheMoneyBack`; `SettlementPostgresTest` `everyDecisionCountsWhatTheTutorIsOwedAnew` |
| 10.11 | Đối chiếu từng giao dịch với doanh thu, lợi nhuận, thu nhập gia sư và báo cáo Excel. | Đạt | `infra/demo/one-month.mjs --all`: từng dòng thu, hoàn, chi trong file Excel khớp trang giao dịch, tổng thu bằng hoàn + chi + phí; `ReconciliationPostgresTest`; `Books.check` sau mỗi test chi trả |

### 11. Nghiệm thu AI và khảo thí — Cao

| # | Mục | Trạng thái | Bằng chứng |
|---|---|---|---|
| 11.01 | Kiểm thử riêng chế độ mô phỏng và nhà cung cấp AI thật đã cấu hình, dùng dữ liệu thử không chứa thông tin riêng tư. | Chờ người dùng | Chế độ mô phỏng: 213 test của ai-service đạt. Nhà cung cấp thật cần bạn chọn khóa và mức chi |
| 11.02 | Đo độ chính xác của chatbot bằng bộ câu hỏi mẫu, đối chiếu nội dung và nguồn FAQ hoặc quy định. | Đạt | `RetrieverEvalTest` 62 câu: có nguồn 39/39, thiếu dữ liệu 8/9, ngoài phạm vi 14/14. Câu sai: "Hai anh em học chung một tài khoản được không?" bị trả lời bằng `POL-PAY`. Đo với bộ tìm nguồn và AI mô phỏng, chưa đo với AI thật |
| 11.03 | Thử câu ngoài phạm vi, thiếu dữ liệu và câu trả lời không chắc chắn. Kiểm tra đề nghị chuyển CSKH và bước người dùng xác nhận. | Đạt | `AiApiPostgresTest` `answersWithSourceOrSaysItHasNoDataAndEscalatesOnce`, `aQuestionAboutSomethingElseIsRefusedAndCannotBecomeATicket` |
| 11.04 | Kiểm tra câu hỏi, đáp án và lời giải AI sinh sai. Đảm bảo bản nháp chưa duyệt không xuất hiện trong đề chính thức. | Đạt | `QuestionCheckTest`; `GeneratePostgresTest.practiceQuestionsAreSolvedAgainAndOnlyTheOnesThatAgreeAreKept`; `AiTaskPostgresTest.anEmptyDraftGetsTheQuestionsAtOnceAndTheyMustBeRead`; `AssignPostgresTest.refusesAWrongPeriodAnOldRevisionAndAnUnfinishedDraft` |
| 11.05 | Kiểm tra lọc dữ liệu cá nhân, thanh toán và bằng chứng trước khi gửi cho nhà cung cấp. | Đạt | `PiiMaskerTest`; `AiApiPostgresTest` `personalDataIsHiddenFromTheModelAndTheLog`; `SupportPostgresTest.personalDetailsAreHiddenFromEveryProviderAndTheLog` |
| 11.06 | Kiểm tra giới hạn lượt, trần chi phí, tắt AI, mất kết nối và phản hồi quá hạn. | Đạt | `AiLimitsPostgresTest`; `AiCostPostgresTest.theLimitOfADayStopsTheRealProviderOnly`; `AiApiPostgresTest` `turnedOffAiLeavesTheSourcesToAnswer`; `RoutingAiClientTest.aSlowProviderIsNotWaitedForLongerThanTheCallAllows`; `AiTaskPostgresTest.anAnswerAfterFiveMinutesIsDropped…` |
| 11.07 | Thử mất mạng, tải lại trang, hết giờ và nộp đồng thời khi thi. Đối chiếu câu trả lời, điểm số và số lần nộp. | Đạt | `exams.spec.ts` trên trình duyệt: mất mạng, tải lại, hai tab cùng nộp, hết giờ; `AttemptPostgresTest.submittingByHandAndByTheJobAtTheSameTimeGradesOnce` |
| 11.08 | Kiểm tra so sánh đầu kỳ và cuối kỳ theo chủ đề, lịch sử điểm qua nhiều lần gia hạn và quyền truy cập kết quả. | Đạt | `ComparePostgresTest`; `AssessmentApiPostgresTest.gradebookFollowsTheRenewalChain…` (3 kỳ nối tiếp); người ngoài bị từ chối trong `exams.spec.ts` |

### 12. Nghiệm thu chăm sóc khách hàng — Cao

| # | Mục | Trạng thái | Bằng chứng |
|---|---|---|---|
| 12.01 | Kiểm tra vòng đời phiếu từ tạo mới, tiếp nhận, chờ phản hồi đến giải quyết, mở lại và đóng tự động theo thiết kế CSKH. | Đạt | `CareApiPostgresTest` `oneConversationFromFirstMessageToRating`, `silenceResolvesAndThenClosesARequest`; `support.spec.ts` |
| 12.02 | Kiểm tra hội thoại trực tuyến và khi một bên ngoại tuyến, lịch sử tin nhắn và thông báo chưa đọc. | Đạt | `support.spec.ts`: hai trình duyệt cùng lúc, gửi khi mất mạng không mất và không trùng, số chưa đọc về 0 sau khi mở |
| 12.03 | Kiểm tra phân công, tiếp nhận, chuyển nhân viên và quyền xem sau khi chuyển. | Đạt | `CareApiPostgresTest` `queueGoesByPriorityThenTimeAndOnlyOneTakesARequest`, `takenOverOnlyFromSomebodyGoneForTenMinutes`, `staffReadTheirOwnFiguresAndTheAdminEverybodys` |
| 12.04 | Chuyển phiếu thành vụ việc, kiểm tra liên kết hai chiều và đồng bộ trạng thái khi có kết luận hoặc kháng nghị. | Đạt | `CareApiPostgresTest.caseOpensOnlyWithTheTextTheAuthorAgreedTo`, `support.spec.ts` |
| 12.05 | Kiểm tra CSKH ghi liên hệ và đề xuất kết luận, admin phê duyệt. Đảm bảo CSKH không tự quyết định tiền, vi phạm hoặc Hạng. | Đạt | `BookingApiPostgresTest` `supportTakesInCasesAndProposesButOnlyAdminDecides`, `supportProposesStrikesThatCountOnlyAfterAdminApproval` |
| 12.06 | Kiểm tra tải lên, quyền truy cập và thời hạn lưu tệp đính kèm. | Đạt | `CareApiPostgresTest` `filesArePrivateCheckedAndLimited`, `filesLoseTheirContentNinetyDaysAfterEverythingIsOver` |
| 12.07 | Kiểm tra tạo, duyệt, cập nhật FAQ và nguồn trả lời của trợ lý AI. | Đạt | `CareApiPostgresTest` `faqFeedsTheAssistantAndGapsComeBack`; `AiApiPostgresTest` `answersWithSource…` dẫn đúng FAQ |
| 12.08 | Đối chiếu báo cáo nhóm vấn đề, thời gian phản hồi, tình trạng quá hạn và đánh giá sau hỗ trợ. | Đạt | `CareApiPostgresTest` `reportsCountWhatHappened`, `staffReadTheirOwnFigures…` (số tính tay từ dữ liệu gốc) |

### 13. Kiểm thử E2E toàn hệ thống — Rất cao

| # | Mục | Trạng thái | Bằng chứng |
|---|---|---|---|
| 13.01 | Thiết lập kiểm thử trình duyệt tự động trong web/tests/e2e với dữ liệu thử tách biệt và có thể chạy lại. | Đạt | `npm --prefix web run e2e`, stack `lumi-e2e` |
| 13.02 | Người thuê thực hiện đăng ký, tìm gia sư, đặt lịch, thanh toán, tham gia học, nghiệm thu, làm bài và đánh giá. | Đạt | `journey.spec.ts` (đăng ký tới đánh giá), `exams.spec.ts` (làm bài), `in-person.spec.ts`. Bước trả tiền đi qua đối tác giả lập bằng API, vì nút trên web mở VNPAY Sandbox thật |
| 13.03 | Gia sư thực hiện gửi duyệt hồ sơ, mở lịch, nhận yêu cầu, dạy, giao bài, xử lý thay đổi và xem thu nhập. | Đạt | `journey.spec.ts` (gửi duyệt, nhận yêu cầu, dạy, thu nhập), `exams.spec.ts`, `in-person.spec.ts` và `reports.spec.ts` (xử lý thay đổi). Lịch nhận dạy và đề thi được tạo qua API trong test |
| 13.04 | CSKH thực hiện tiếp nhận phiếu, liên hệ, chuyển vụ việc và đề xuất cách xử lý. | Đạt | `support.spec.ts` (tiếp nhận, trả lời, chuyển vụ việc, đề xuất), `cases.spec.ts` (hai lần liên hệ gia sư) |
| 13.05 | Admin thực hiện duyệt hồ sơ, xử lý khiếu nại, quản lý Hạng, đối soát và chi trả mô phỏng. | Đạt | `journey.spec.ts` (duyệt hồ sơ, đối soát, chi trả), `cases.spec.ts`, `exp.spec.ts` (EXP, Hạng); `one-month.mjs --all` khớp 1.360.000đ và 240.000đ |
| 13.06 | Chạy cùng một luồng trên nhiều tài khoản. Đối chiếu trạng thái, quyền thao tác, thông báo và số tiền ở từng vai trò. | Đạt | `journey.spec.ts` so trạng thái, thông báo và số tiền ở bốn vai trò; `permissions.spec.ts` gọi 389 endpoint bằng sai vai trò và sai chủ |
| 13.07 | Lập bảng đối chiếu các tình huống NT và K01–K49 trong yêu cầu gốc. Ghi rõ kết quả, bằng chứng và mục đã thay đổi phạm vi. | Đạt | Hai bảng NT và K bên dưới, mỗi dòng có test |
| 13.08 | Ghi nhận lỗi, bổ sung test hồi quy, kiểm tra lại sau khi sửa và chạy lại các luồng chính sau mỗi lần nâng cấp lớn. | Đạt | Mỗi lỗi sửa kèm test; 22 test trình duyệt chạy lại đạt sau lần sửa cuối của nhóm 13 |

### 14. Tối ưu hiệu năng và rà soát bảo mật — Cao

| # | Mục | Trạng thái | Bằng chứng |
|---|---|---|---|
| 14.01 | Đo thời gian phản hồi API, số truy vấn và dung lượng phản hồi với tập dữ liệu nhỏ và lớn. | Đạt | `docs/acceptance/performance.md`: p50/p95, số truy vấn, dung lượng với dữ liệu nhỏ và lớn |
| 14.02 | Phân trang và lọc hồ sơ ở backend thay vì tải toàn bộ danh sách cho màn hình duyệt hồ sơ. | Đạt | `GET /tutors/admin/profiles?view=&name=&page=`; `TutorApiPostgresTest.adminQueueIsPagedAndFoundByName`; 1.650 KB → 5,6 KB |
| 14.03 | Rà soát truy vấn kế hoạch và buổi học trong PlanCards, hạn chế tải lịch sử không cần thiết. | Đạt | `PlanCards` đếm buổi trong SQL, chỉ đọc 7 ngày cuối mỗi kỳ và buổi sắp tới; chưa phân trang kỳ đã đóng, lý do trong `docs/acceptance/performance.md` |
| 14.04 | Tối ưu ExpSyncJob để ưu tiên dữ liệu thay đổi thay vì gọi booking lần lượt cho toàn bộ gia sư mỗi 10 phút. | Đạt | `ExpSyncJob.syncChanged`, `TutorApiPostgresTest.syncAsksOnlyForTutorsWithChanges`; đồng bộ đủ mỗi ngày |
| 14.05 | Kiểm tra truy vấn chậm, truy vấn lặp và index. So sánh kết quả trước và sau tối ưu. | Đạt | Xét Hạng 1.357 ms → 83 ms; không cần thêm index, số đo trong `docs/acceptance/performance.md` |
| 14.06 | Kiểm thử tải đồng thời trên môi trường thử nghiệm, theo dõi CPU và RAM của toàn bộ stack và đo lại trên VPS thử nghiệm. | Chờ người dùng | Đã thử tải 10, 50, 100 người trên máy phát triển (`docs/acceptance/performance.md`). Chưa đo trên VPS |
| 14.07 | Đối chiếu quyền của LEARNER, TUTOR, SUPPORT và ADMIN. Kiểm tra JWT, vai trò và quyền sở hữu dữ liệu tại từng service. | Đạt | `permissions.spec.ts`: 389 endpoint, 840 lượt gọi sai vai trò không lượt nào lọt; 239 endpoint so thêm với vai trò ghi trong `docs/api/README.md`. Giới hạn: 414 lượt dừng ở 400 vì dữ liệu sai trước khi xét vai trò, nên với các endpoint đó bằng chứng là annotation khớp tài liệu, không phải lượt gọi 403. `/internal/**` bị chặn ở gateway; 157 đường dẫn dữ liệu của người khác đều đóng. `SecurityConfigTest` ở từng service kiểm tra JWT |
| 14.08 | Kiểm tra đăng nhập, đăng xuất, phiên hết hạn và quyền truy cập sau khi tài khoản bị hạn chế. | Đạt | `sessions.spec.ts`: đăng xuất, token hỏng, khóa CSKH; `SecurityConfigTest.forgedOrExpiredTokenIsRejected`; `BookingApiPostgresTest.thirdStrikeIn90DaysBlocksNewPlans` |
| 14.09 | Kiểm tra quyền xem ảnh, địa chỉ, thông tin liên hệ, tài liệu, bằng chứng và thông tin nhận tiền. | Đạt | `LearnerProfilePostgresTest.picturesBelongToTheirOwner`; `BookingApiPostgresTest.addressIsForTheTutorOnlyOncePaid`; `filesArePrivateCheckedAndLimited` (care-service); `CaseFilesPostgresTest.aFileIsReadOnlyByTheTwoPartiesAndStaffAndEveryReadIsRecorded`; `PaymentPostgresTest.refundAccountIsTheLearnersOwnAndMasked`; `DemoAccountsPostgresTest.phoneIsSetByOwnerAndContactIsServiceOnly` |
| 14.10 | Kiểm tra che dữ liệu cá nhân trong log, không ghi mật khẩu, token hoặc khóa bí mật. | Đạt | Chạy các luồng E2E rồi quét log mọi container: không có mật khẩu, token, email, số điện thoại hay địa chỉ. Đã sửa hai chỗ: database in nguyên dòng bị từ chối, gateway in mật khẩu sinh tự động. Quét lịch sử git không thấy khóa |
| 14.11 | Rà soát cấu hình bí mật và phân tách môi trường demo với môi trường triển khai, gồm đồng hồ demo và công cụ đặt lại dữ liệu. | Đạt | `AuthApiTest.theDemoClockAndResetDoNotExistOutsideTheDemo`; `.env` bị git bỏ qua; `JWT_SECRET` ngắn hơn 32 byte thì service không khởi động |
| 14.12 | Kiểm tra sao lưu và phục hồi trên môi trường tách biệt, đối chiếu dữ liệu sau khi khôi phục. | Đạt | 2027-01-01: sao lưu stack E2E rồi phục hồi vào container riêng, 148 bảng và 4.134 dòng trùng từng bảng theo md5, tổng tiền khớp. Sao lưu 2,9 giây, phục hồi 5,3 giây |

### 15. Đồng bộ tài liệu và nghiệm thu cuối — Cao

| # | Mục | Trạng thái | Bằng chứng |
|---|---|---|---|
| 15.01 | Cập nhật README theo phiên bản Java, Node.js, danh sách service, cấu hình Docker và lệnh chạy thực tế. | Đạt | `README.md` viết lại theo `server/pom.xml`, `web/package.json`, `infra/compose.yaml` |
| 15.02 | Đồng bộ tài liệu API và các bộ Postman với tham số, quyền, trạng thái và mã lỗi hiện hành. | Đạt | 389 endpoint đối chiếu với `docs/api/README.md` bằng script; `muc3` 62 và `khao-thi-ai` 98 kiểm tra Postman đều đạt trên `lumi-e2e` |
| 15.03 | Cập nhật sơ đồ kiến trúc, ranh giới service, luồng nghiệp vụ và sơ đồ dữ liệu. | Đạt | `docs/architecture`, `docs/repository-layout.md` viết lại theo code; `docs/database/erd.md` đối chiếu với schema thật của tám database, thêm 35 bảng và các cột còn thiếu |
| 15.04 | Đối chiếu trạng thái nghiệp vụ và quyết định thay đổi phạm vi với P01–P18. Liệt kê nội dung cần sửa trong DOCX, giữ nguyên bản gốc khi chưa có yêu cầu. | Đạt | `docs/acceptance/docx-corrections.md`. DOCX giữ nguyên, chờ chủ dự án duyệt |
| 15.05 | Đồng bộ dữ liệu demo cho các vai trò và tình huống nghiệm thu, không xóa dữ liệu đang dùng. | Đạt | Seed hiện có đủ vai trò; `docs/demo-guide.md` chỉ cách dựng tình huống có hạn giờ. Không xóa, không sửa dữ liệu đang dùng |
| 15.06 | Hoàn thiện hướng dẫn chạy, kiểm thử, sử dụng đồng hồ demo và mô phỏng thanh toán. | Đạt | `docs/demo-guide.md`, `README.md`, `web/tests/e2e/README.md`, `docs/mock-contract.md` |
| 15.07 | Chạy lại Maven verify cho backend và đối tác giả lập với Docker, kiểm tra số test bị bỏ qua. Chạy test, typecheck, build web và các luồng E2E. | Chưa chạy | Đạt trên mã cuối: `mvn verify` backend 842 test, đối tác giả lập 16, web 264, typecheck sạch, 0 test bị bỏ qua; CI GitHub của `6b717ee` đạt cả build web. Còn thiếu: chạy lại 23 test trình duyệt sau các sửa đổi của lần review thứ hai; lượt toàn bộ gần nhất đạt 22/22 trên mã trước đó |
| 15.08 | Tổng hợp kết quả nghiệm thu, lỗi còn mở, tích hợp chưa xác minh và các mục đã thống nhất chuyển sang giai đoạn sau. | Đạt | Mục Tổng hợp ở đầu tệp này |

## Tình huống nghiệp vụ NT

| Mã | Tình huống | Trạng thái | Bằng chứng |
|---|---|---|---|
| NT01 | A nhận 15:00–20:00; B chốt 18:00–20:00 thứ Ba/Tư | Đạt | `BookingApiPostgresTest.anotherLearnersEveningsLeaveTheRestOfTheWindow` |
| NT02 | A sửa hoặc đóng khoảng nhận dạy trống | Đạt | `BookingApiPostgresTest.availabilityEditKeepsBookedSessions`, `availabilityRules` |
| NT03 | Kỳ 4 tuần, bắt đầu bất kỳ ngày nào; hai ca mỗi tuần | Đạt | `BookingApiPostgresTest.aPeriodStartsOnAnyDayAndHasEveryWeekendLesson`; kỳ dưới 28 ngày bị chặn ở `calendarFlowTutorPicksFromLearnerSlots` (trước 2027-01-01 API vẫn nhận 1–3 tuần, đã sửa) |
| NT04 | Gia sư có check-in nhưng người thuê phản ánh không được học | Đạt | `BookingApiPostgresTest.casesDecideAppealAndClosePeriod`; `MakeupPostgresTest.ticketHoldsAutoAcceptanceUntilTheDecision` |
| NT05 | B hoàn tất gia hạn trước khi có tạm giữ khác cho cùng các ngày | Đạt | `BookingApiPostgresTest.whoeverPaysFirstHasTheNextPeriod` (gia hạn trả trước) |
| NT06 | B mới ngỏ ý học tiếp, A gửi hợp lệ và C thanh toán trước | Đạt | `BookingApiPostgresTest.whoeverPaysFirstHasTheNextPeriod` (người khác trả trước) |
| NT07 | B hết kỳ tháng 6, C đã chốt tháng 7 đến tháng 9 | Đạt | `BookingApiPostgresTest.whoeverPaysFirstHasTheNextPeriod`: lịch kỳ cũ giữ nguyên từng buổi |
| NT08 | Khoảng nghỉ 59 phút hoặc ca dự kiến kết thúc sau 22:00 | Đạt | `BookingApiPostgresTest.theGapIsSixtyMinutesAndALateEndMovesNothing`, `requestOutsideTheTeachingDayIsRefused`, `aPeriodStartsOnAnyDayAndHasEveryWeekendLesson` (ca 20:00–22:00) |
| NT09 | A đề xuất ca trống khác cho phần gia hạn | Đạt | `BookingApiPostgresTest.renewalIsRefusedWhenItsPeriodClashes`, `slotChangeConflictChangesNothingAndRequestsExpire`. Gia sư không tự sửa ca: từ chối để người thuê chọn ca khác, hoặc đề nghị đổi khung giờ |
| NT10 | A gửi hai kế hoạch trùng chuỗi ngày cho B và C đồng thời | Đạt | `BookingApiPostgresTest.concurrentProposalsForTheSameSlotOnlyOneWins`, `requestsForTheSameFreeTimeAreAllAcceptedButOnlyOneProposal` |
| NT11 | B từ chối hoặc im lặng trước yêu cầu đổi lịch | Đạt | `BookingApiPostgresTest.cancelReportedSessionIsRescheduled`, `slotChangeConflictChangesNothingAndRequestsExpire` |
| NT12 | Đổi một buổi sang buổi ngoại lệ ngoài mẫu nhận dạy | Đạt | `BookingApiPostgresTest.cancelReportedSessionIsRescheduled`: buổi bù ngoài lịch nhận dạy, các tuần khác không đổi |
| NT13 | Hai bên đồng ý đổi ca có thu bù, người khác đồng thời đặt ca mới | Đạt | `MakeupPostgresTest.dearerModeIsPaidBeforeTheSessionsMoveAndCheaperOneIsRefunded`: ca đang chờ thu bù không ai khác giữ được |
| NT14 | A hoặc B báo hủy khẩn; bên kia không đồng ý | Đạt | `MakeupPostgresTest.lateCancelNeedsThePenaltyBeforeAMakeup`, `adminCancelsAllListedSessionsOfATutorOrNone` |
| NT15 | Một bên tố cáo bên kia tự đổi hoặc bỏ buổi | Đạt | `BookingApiPostgresTest.casesDecideAppealAndClosePeriod`, `supportTakesInCasesAndProposesButOnlyAdminDecides` |
| NT16 | Người thuê đăng ký nhiều hơn 4 tuần | Đạt | `BookingApiPostgresTest.aPeriodStartsOnAnyDayAndHasEveryWeekendLesson` (12 tuần); `PaymentPostgresTest.aLongPeriodIsPaidInFullAndKeptPerLesson` |
| NT17 | Gia sư gửi rồi sửa lịch hoặc giá kế hoạch | Đạt | `BookingApiPostgresTest.officialRankIsTheTutorsWhenAccepting`; `PaymentPostgresTest.refusedScheduleSendsEveryHeldSessionBack`. Kế hoạch đã gửi không sửa được, phải gửi lại từ đầu |
| NT18 | Hủy khẩn và hoàn sau khi tiền đã chuyển | Đạt | `SettlementPostgresTest.missingMinutesOfAPaidSessionAreOwedByTheTutor`; `PayoutPostgresTest.refundDecidedDuringAPayoutWaitsForItsAnswer` |
| NT19 | Khai lịch thứ Bảy/Chủ nhật | Đạt | `BookingApiPostgresTest.aPeriodStartsOnAnyDayAndHasEveryWeekendLesson` |
| NT20 | A bấm Gửi kế hoạch; người thuê xác nhận và trả đủ | Đạt | `BookingApiPostgresTest.requestProposeConfirmCompleteAndPlanCloses`; `journey.spec.ts` |
| NT21 | Kế hoạch chờ học viên hết hạn hoặc bị từ chối | Đạt | `BookingApiPostgresTest.expiredHoldIsReleasedAndSlotReusable`; `PaymentPostgresTest.latePaymentIsRefundedOnce` |
| NT22 | Thanh toán thiếu, lặp hoặc về sau khi tạm giữ hết hạn | Đạt | `PaymentPostgresTest.wrongAmountIsRefundedAndNeverAddedUp`, `secondTransactionIsRefundedEvenAfterTheScheduleIsConfirmed`, `latePaymentIsRefundedOnce`; `BookingApiPostgresTest.paymentHoldEndAndAnotherProposalAtOnce` |
| NT23 | Kỳ dài hơn có 23 ca giá 200 000 đồng | Đạt | `PaymentPostgresTest.aLongPeriodIsPaidInFullAndKeptPerLesson`: 23 ca, đúng 4.600.000đ |
| NT24 | Tháng có 6 ca, tháng tiếp theo có 9 ca đủ điều kiện | Đạt | `PayoutPostgresTest.penaltyIsPaidInTheMonthAfterItWasPaid`, `closesOnThe8thAndPaysOnThe10th`; kịch bản một tháng `one-month.mjs` |
| NT25 | Buổi chuyển qua tháng sau hoặc chờ nghiệm thu khi chốt tháng | Đạt | `PayoutPostgresTest.seventyTwoHoursAndTheLastDayOfTheMonthToTheSecond` |
| NT26 | Cấu hình thu chi trước vận hành | Đạt | `PayoutPostgresTest.closesOnThe8thAndPaysOnThe10th`, `seventyTwoHoursAndTheLastDayOfTheMonthToTheSecond`; `PaymentPostgresTest.rankPricesAreForServicesOnly` |

## Tình huống kiểm thử K

| Mã | Tình huống | Trạng thái | Bằng chứng |
|---|---|---|---|
| K01 | 7 buổi nghiệm thu bắt đầu đúng giờ +1 buổi người thuê nghỉ đã xác minh | Đạt | `MakeupPostgresTest.aLessonTheLearnerMissedDoesNotCountAgainstTheTutor`; `PayoutPostgresTest.penaltyIsPaidInTheMonthAfterItWasPaid` cho phần tiền |
| K02 | Tiền về sau hạn nhưng ca còn trống | Đạt | `PaymentPostgresTest.latePaymentIsRefundedOnce` |
| K03 | Người đặt là phụ huynh, người học là con | Đạt | Chỉ có tài khoản người thuê (LEARNER); con khai trong hồ sơ học, không có tài khoản xác nhận. `LearnerProfilePostgresTest`; `permissions.spec.ts` |
| K04 | Đầu vào Hạng 2, 1.200 EXP bị phạt 30 | Đạt | `TutorApiPostgresTest.expSyncIsIdempotentAndAdminDecidesRank`, `lostRankConditionIsReportedToBooking` |
| K05 | Qua ngày kết thúc cam kết còn khiếu nại | Đạt | `BookingApiPostgresTest.casesDecideAppealAndClosePeriod`: kỳ giữ ở HET_KY_CON_NGHIA_VU, không bị ép đóng; vụ chưa kết luận có mốc rà soát 14 ngày sau ngày kết thúc kỳ, màn vụ việc của admin và CSKH nhắc khi đã qua mốc |
| K06 | Đơn người thuê nghỉ và đã nhận bồi hoàn | Đạt | `PayoutPostgresTest.penaltyIsPaidInTheMonthAfterItWasPaid`; `MakeupPostgresTest.wrongObjectionGivesTheChoiceBackAndRightOneRefundsThePenalty` (0 buổi thực dạy, không EXP) |
| K07 | Lọc Hạng 2 và nhiều môn | Đạt | `TutorApiPostgresTest.submitApproveThenSearchableOnceAcrossManySubjects`, `searchFiltersByModeLevelAndRank` |
| K08 | Nhận xét kỳ hủy do lỗi gia sư | Đạt | `TutorApiPostgresTest.reviewRules`; `MakeupPostgresTest.aRenewalGivenBackInFullNoLongerCounts` |
| K09 | Giao dịch đang chờ rồi nhận webhook trùng | Đạt | `PaymentPostgresTest.perSessionAmountAndOneOpenRequest`, `twoTransactionsAtTheSameMomentPayOnce`, `declinedCardFailsWithItsReasonAndCreditsNothing` |
| K10 | Buổi ngày cuối tháng nghiệm thu ngày 1 kế tiếp | Đạt | `PayoutPostgresTest.seventyTwoHoursAndTheLastDayOfTheMonthToTheSecond` |
| K11 | Thay gia sư, chỉ còn hai tuần | Đạt | `BookingApiPostgresTest.calendarFlowTutorPicksFromLearnerSlots` (đơn mới dưới 28 ngày bị chặn), `tutorCancellationEndsPeriodWithPartialRefund` |
| K12 | Buổi thực tế 90 phút và cam kết bù 30 phút vào buổi sau | Đạt | `ReportsPostgresTest` `aBrokenPromiseIsOnlyJudgedWhenTheLearnerAsks` |
| K13 | Qua 14 ngày cuối kỳ còn kháng nghị | Đạt | `BookingApiPostgresTest.casesDecideAppealAndClosePeriod`: kỳ không đóng khi còn kháng nghị; `CaseFilesPostgresTest.filesStayNinetyDaysAfterThePeriodAndItsCasesAreOver` |
| K14 | Nhận xét vi phạm | Đạt | `TutorApiPostgresTest.tutorRepliesOnceAndAdminHidesAndRestores` |
| K15 | Email trả lỗi sau nghiệm thu tự động | Đạt | `DeadlinesPostgresTest.anEmailReturnedAfterTheSystemAcceptedLocksTheMoney`; `PayoutPostgresTest.paidMoneyUnderReviewAgainIsListedAndStays` |
| K16 | Cùng buổi muộn và thiếu giờ, có khiếu nại/kết luận vi phạm; sau đó phá kỳ | Đạt | `TutorApiPostgresTest.expSyncIsIdempotentAndAdminDecidesRank` (một mức phạt cho mỗi buổi) |
| K17 | Kỳ gia hạn trả đủ, gia sư bị xác minh mất liên lạc | Đạt | `MakeupPostgresTest.cancellingListedSessionsReachesAPaidRenewalAndNothingElse`; `cases.spec.ts` |
| K18 | Nhận xét quá 14 ngày sau đóng kỳ, hoặc phát sinh khiếu nại sau đó | Đạt | `TutorApiPostgresTest.reviewRules`; `BookingApiPostgresTest.casesDecideAppealAndClosePeriod` |
| K19 | Hai email có cùng dấu vết thanh toán | Đạt | `TutorApiPostgresTest` `aConfirmedSignAsksAgainOnlyAboutNewPeriods` (chung tài khoản nhận tiền); `PayoutPostgresTest.sharedAccountsNameThePeopleOnly` |
| K20 | Dời buổi cuối hợp lệ từ 28/01 sang 18/02 | Đổi phạm vi | `MakeupPostgresTest.lastDaysOfThePeriodStillGiveSevenDaysToPickAndSevenToStudy`: buổi bù phải nằm trong kỳ, buổi cuối kỳ được thêm 7 ngày chọn và 7 ngày học, nên không dời được ba tuần |
| K21 | 7 buổi bình thường +1 buổi ngắn được người thuê chấp nhận/không phản đối | Đạt | `ReportsPostgresTest` `aBrokenPromise…`: buổi ngắn không bị phản đối, kỳ vẫn đóng `HOAN_TAT_NGHIA_VU` |
| K22 | Hạng 3 có 4.000 EXP, phạt −100 còn 3.900, có vi phạm xác minh trong 90 ngày | Đạt | `RankRulesTest.rank3MustBeReviewedEvenWithEnoughExp`; `BookingApiPostgresTest.tutorUnderRankReviewTakesNoNewPlans` |
| K23 | Một người thuê gia hạn hai kỳ liên tiếp, mỗi lượt đủ điều kiện thưởng | Đạt | `BookingApiPostgresTest.renewalIsLinkedOnceAndQualifiesAfterFullCompletion` |
| K24 | Đổi online sang trực tiếp sau thanh toán | Đạt | `MakeupPostgresTest.dearerModeIsPaidBeforeTheSessionsMoveAndCheaperOneIsRefunded`; `SettlementPostgresTest.topUpIsPaidAtTheFeeOfThePeriodAndAPriceDropSendsBackOnlyTheDifference` |
| K25 | Buổi dự kiến dời vượt 6 tháng, vụ việc kéo dài sau đó | Đạt | `MakeupPostgresTest.lastDaysOfThePeriodStillGiveSevenDaysToPickAndSevenToStudy`: kỳ tối đa 26 tuần, buổi bù có hạn chót kể cả khi có vụ việc |
| K26 | Gia sư đặc cách Hạng 2 chưa có mẫu dạy trên hệ thống | Đạt | `RankRulesTest.rank2KeepAndPromote` |
| K27 | Gia hạn bị hủy/hoàn sau đã cộng +50 | Đạt | `MakeupPostgresTest` `aRenewalGivenBackInFullNoLongerCounts`; `TutorApiPostgresTest` `aSharedPhoneHoldsExp…` cho phần đảo điểm |
| K28 | Buổi trước 90 phút, hứa bù 30 phút buổi sau nhưng buổi sau chỉ 120 phút; người thuê chưa phản đối | Đạt | `ReportsPostgresTest` `aBrokenPromiseIsOnlyJudgedWhenTheLearnerAsks` |
| K29 | Người thuê yêu cầu bù đúng cam kết, gia sư nộp bằng chứng trong 3 ngày | Đạt | `ReportsPostgresTest` `aBrokenPromise…`; `DeadlinesPostgresTest` `theTutorHasThreeDaysFromTheDeliveryToAnswerACase` |
| K30 | Gia sư bắt đầu thực tế khác phút dự kiến, không khiếu nại, có log/báo cáo hợp lệ | Đạt | `ReportsPostgresTest.aLateStartCostsOnlyThePointsForBeingOnTime` |
| K31 | Hết 72 giờ từ thông báo hợp lệ không có bằng chứng gia sư, sau đó gia sư kháng nghị | Đạt | `DeadlinesPostgresTest.theTutorHasThreeDaysFromTheDeliveryToAnswerACase`; `BookingApiPostgresTest.casesDecideAppealAndClosePeriod` |
| K32 | Sau sửa ngày nghỉ/ngoại lệ, kế hoạch còn 0 buổi hoặc tổng tiền 0 | Đạt | `PaymentPostgresTest.aPlanWithoutLessonsCannotBePaid`; `PlanController.propose` trả `NO_SESSIONS` trước khi giữ lịch. Đơn giá lấy từ bảng giá theo Hạng nên không có đơn giá 0 |
| K33 | QR hiển thị tiền cố định, bản ghi nhận tiền hoặc số tiền từ trình duyệt bị sửa | Đạt | `PaymentPostgresTest.wrongAmountIsRefundedAndNeverAddedUp`, `webhookNeedsTheSignature`, `refusedScheduleSendsEveryHeldSessionBack` |
| K34 | Đổi ca có thu bù, hai bên đồng ý và lịch mới giữ thành công | Đạt | `MakeupPostgresTest.dearerModeIsPaidBeforeTheSessionsMoveAndCheaperOneIsRefunded` |
| K35 | Thu bù thất bại/hết hạn rồi tiền mới đến | Đạt | `MakeupPostgresTest.topUpDeadlineAndCancellationAtOnce` |
| K36 | Khoảng nghỉ dự kiến 59 phút/60 phút, buổi thực tế kết thúc muộn | Đạt | `BookingApiPostgresTest.theGapIsSixtyMinutesAndALateEndMovesNothing`, `remindersAreSentOnce` |
| K37 | Qua mốc cuối kỳ +14 ngày còn vụ đang kháng nghị | Đạt | `BookingApiPostgresTest.casesDecideAppealAndClosePeriod`; `CaseFilesPostgresTest.filesStayNinetyDaysAfterThePeriodAndItsCasesAreOver` |
| K38 | Buổi sau 150 phút có xác nhận bù30 từ buổi90 trước | Đạt | `ReportsPostgresTest` `minutesMadeUpInALaterLessonCostAndEarnNothingExtra`; `reports.spec.ts` |
| K39 | Gia sư giao bài đầu kỳ cho học sinh của kỳ đã chốt | Đạt | `ExamApiPostgresTest` `tutorAssignsLearnerTakesOnceAndResultsArePerTopic`; `exams.spec.ts` |
| K40 | Học sinh nộp bài cuối kỳ | Đạt | `examsAreLinedUpFromTheFirstToTheLastSubmitted`, `aTopicNeedsFourQuestionsInEveryExam` (assessment-service); `exams.spec.ts` |
| K41 | Kỳ gia hạn bắt đầu | Đạt | `gradebookFollowsTheRenewalChainAndSignalsFeedCare` (assessment-service) |
| K42 | Câu hỏi do AI sinh nháp chưa được duyệt | Đạt | `importValidatesAllRowsAndAdminReviewsQuestions`, `aSuggestedQuestionWaitsForAnAdminBeforeOthersCanUseIt` (assessment-service) |
| K43 | Người dùng hỏi trợ lý một quy định có trong FAQ | Đạt | `answersWithSourceOrSaysItHasNoDataAndEscalatesOnce` (ai-service); bộ câu hỏi chatbot: có nguồn 39/39 |
| K44 | Trợ lý không chắc câu trả lời | Đạt | `answersWithSourceOrSaysItHasNoDataAndEscalatesOnce` (ai-service), `faqFeedsTheAssistantAndGapsComeBack` (care-service) |
| K45 | Học sinh hỏi trợ lý buổi học tới lúc mấy giờ | Đạt | Bộ câu hỏi chatbot: 14/14 câu ngoài phạm vi bị từ chối đúng; `aQuestionAboutSomethingElseIsRefusedAndCannotBecomeATicket` (ai-service) |
| K46 | Phiếu hỗ trợ thực chất là khiếu nại buổi học | Đạt | `caseOpensOnlyWithTheTextTheAuthorAgreedTo` (care-service); hạn 72 giờ: `DeadlinesPostgresTest.theTutorHasThreeDaysFromTheDeliveryToAnswerACase`; `support.spec.ts` |
| K47 | CSKH đã liên hệ hai bên và đề xuất kết luận | Đạt | `BookingApiPostgresTest.supportTakesInCasesAndProposesButOnlyAdminDecides`; `cases.spec.ts` |
| K48 | Người thuê có 2 lần hủy trong 30 ngày và phiếu quá 48 giờ chưa giải quyết | Đổi phạm vi | Chăm sóc theo tầng đã bỏ ngày 2026-12-26 (`V6__retire_care_tiers`); cảnh báo vi phạm do `BookingApiPostgresTest.supportProposesStrikesThatCountOnlyAfterAdminApproval` |
| K49 | Gia sư mất liên lạc sau báo cáo sự cố | Đạt | `CaseFilesPostgresTest.callsToAMissingTutorAreCountedApartFromTheEvidenceDeadline`, `aBlockedTutorTakesNoNewPeriodsButKeepsTheRunningOnes`; `cases.spec.ts` |
