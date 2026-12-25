# Kịch bản demo khảo thí và AI

Chạy trên stack local có profile `demo` ([README](../README.md)), web `http://localhost:8088`. AI mặc định là Mock: không cần khóa, không gọi mạng, chữ sinh ra có `[Mock]` và nhãn "Mô phỏng". Mật khẩu chung là `DEMO_PASSWORD` trong `.env`.

| Tài khoản | Dùng để |
|---|---|
| `tutor1@demo.giasu.vn` | gia sư Toán của kỳ học demo |
| `learner1@demo.giasu.vn` | học sinh của kỳ học demo (Toán THPT) |
| `learner2@demo.giasu.vn` | học sinh khác, thử quyền truy cập |
| `admin@demo.giasu.vn`, `support@demo.giasu.vn` | quản trị AI; CSKH |

Mở gia sư và học sinh ở hai cửa sổ trình duyệt khác nhau (một cửa sổ ẩn danh).

## 1. Gia sư soạn đề (5 phút)

1. `tutor1` mở `/tutor/exams`, tab đề nháp, tạo đề cho kỳ học demo.
2. Nhờ AI tạo 4–8 câu Toán, chọn một chủ đề. Trong lúc chờ vẫn sửa đề được.
3. Đề trống nên câu mới vào thẳng đề, mỗi câu còn dấu chưa đọc. Bấm giao: hệ thống báo các câu chưa đọc. Đọc và đánh dấu từng câu.
4. Khóa câu 1, chọn câu 2 và 3, nhờ AI đổi phương án sai. Mở bản so sánh, nhận một câu, bỏ một câu. Câu 1 và các câu ngoài phạm vi không đổi.
5. Sửa tay một câu rồi hoàn tác; lưu phiên bản và quay lại bản trước.
6. Giao bài. Vì có chữ `[Mock]`, hệ thống hỏi xác nhận.

Nên có ít nhất 4 câu cùng một chủ đề ở mỗi bài, nếu không phần so sánh ghi "Chưa đủ dữ liệu".

## 2. Học sinh làm bài (3 phút)

1. `learner1` nhận thông báo, mở `/learner/exams`, bắt đầu làm.
2. Trả lời vài câu rồi tải lại trang: đáp án và giờ còn lại giữ nguyên.
3. Mở bài ở cửa sổ thứ hai và đổi cùng một câu: máy có bản cũ được hỏi giữ bản nào.
4. Nộp bài: thấy điểm, đáp án và lời giải. Nhờ AI giải thích một câu sai.

## 3. So sánh, báo cáo, đề tiếp theo (4 phút)

1. `tutor1` tạo đề mới từ bài đã giao, giao lần hai; `learner1` làm tốt hơn và nộp.
2. `tutor1` mở tiến bộ của kỳ học: biểu đồ và xu hướng theo chủ đề do máy tính, không phải AI.
3. Tạo báo cáo, để AI viết nháp. Chép phần dùng được sang nhận xét của mình, sửa rồi công bố. `learner1` chỉ thấy phần được chia sẻ.
4. Tạo đề theo điểm yếu: cấu hình được điền sẵn kèm số liệu đã dùng, gia sư sửa trước khi tạo câu.

## 4. Tự luyện và chatbot (3 phút)

1. `learner1` mở `/learner/practice`, chọn Toán THCS (ngân hàng demo có sẵn 64 câu lớp 9), làm chế độ Luyện tập, hỏi thêm về một câu, luyện lại câu sai.
2. Bấm "Hỏi Lumi": hỏi về đổi lịch thì có câu trả lời kèm nguồn; hỏi một bài thơ thì bị từ chối và không tạo phiếu hỗ trợ.

## 5. Bài viết môn Văn (tùy chọn)

Dữ liệu demo chưa có kỳ Văn đã chốt. Trước buổi demo, đặt một kỳ với gia sư dạy Văn và thanh toán bằng đối tác giả lập. Gia sư thêm bài viết vào đề (ví dụ 6 điểm) cùng các câu trắc nghiệm. Học sinh nộp xong thì bài ở trạng thái chờ chấm; gia sư mở danh sách "Chờ chấm", cho điểm và nhận xét; học sinh nhận thông báo có điểm.

## 6. Quản trị AI (2 phút)

1. `admin` mở `/admin/ai-config`: tắt chức năng tạo đề. `tutor1` nhờ AI thì thấy lý do, soạn tay và giao bài vẫn được. Bật lại.
2. Hạ hạn mức tạo đề còn 1: lần nhờ tiếp theo báo hết lượt kèm giờ có lượt mới. Trả lại hạn mức cũ.
3. `/admin/ai-logs`: nhật ký đã che thông tin cá nhân, chi phí, tỷ lệ gia sư nhận đề xuất.

## 7. AI thật (làm tay, cần khóa API)

Chưa được chạy tự động. Đặt khóa của provider trong `.env`, khởi động lại `ai-service`, rồi ở `/admin/ai-config` chọn provider và model, giữ phạm vi **tài khoản thử**, thêm `tutor1` và `learner1` vào danh sách. Chạy lại phần 1 đến 4 với khoảng 30 câu, ghi lại số câu sai kiến thức. Không mở cho mọi người khi điều khoản của provider về người dưới 18 tuổi chưa được xác nhận (QĐ-01). Xong thì chuyển về Mock.

## Đối chiếu 18 tình huống bắt buộc

Test backend nằm ở `server/services/<service>/src/test`, chạy bằng `mvn -B -f server/pom.xml verify` với Docker bật.

| Mã | Tình huống | Test |
|---|---|---|
| TH-01 | 30 câu, chỉ sửa 10 | `EditTaskPostgresTest.tenOfThirtyAreReplacedAndTheOthersStayToTheLastByte` |
| TH-02 | Câu đang khóa | `EditTaskPostgresTest.lockedQuestionsAreOutOfReach` |
| TH-03 | Chỉ thay đáp án nhiễu | `EditTaskPostgresTest.newWrongOptionsKeepTheQuestionAndTheRightOptionToTheLetter`, `EditPostgresTest.newWrongOptionsNeverTouchTheRightOne` |
| TH-04 | Sửa tay trong lúc AI chạy | `EditTaskPostgresTest.aQuestionEditedWhileAiWorkedKeepsTheHandEdit` |
| TH-05 | AI thiếu câu, sai định dạng | `AiTaskPostgresTest.missingQuestionsAreNamedAndCanBeAskedForAgain`, `GeneratePostgresTest.nothingUsableGivesTheUseBackAndSaysWhy` |
| TH-06 | Câu trùng, đáp án không hợp lệ | `QuestionCheckTest.dropsQuestionsThatCannotBeUsed`, `GeneratePostgresTest.asksOnceMoreInSmallerBatchesForWhatCameBackBrokenOrCutOff` |
| TH-07 | Từ chối một phần | `EditTaskPostgresTest.onlyWhatWasAcceptedChangesAndSeveralAtOnceMustBeRead` |
| TH-08 | Quay lại phiên bản cũ | `DraftApiPostgresTest.restoringAVersionBringsBackTextAndIds` |
| TH-09 | AI lỗi giữa chừng | `GeneratePostgresTest.aSlowBatchDoesNotLoseTheOnesThatAreDone`, `AiTaskPostgresTest.aFailureLeavesTheDraftAloneAndSaysWhy` |
| TH-10 | Hết hạn mức khi soạn | `AiLimitsPostgresTest.theAnswerOverTheLimitSaysWhenNewUsesCome`; Postman phần 6 |
| TH-11 | Tải lại, mất mạng, đổi máy | `AttemptPostgresTest.answersAreKeptOnTheServerAndTwoDevicesDoNotOverwriteEachOther`; web `attempt-sync.test.ts` |
| TH-12 | Cố xem đáp án sớm | `AttemptPostgresTest.theLearnerSeesNoAnswerBeforeTheTutorOpensThem`, `PracticePostgresTest.privateQuestionsAndTheOnesOfAClosedExamAreLeftOut`, `whatAiWritesIsLeftOutTooWhenItIsInAClosedExam` |
| TH-13 | Nộp nhiều lần, hết giờ khi mất mạng | `AttemptPostgresTest.submittingByHandAndByTheJobAtTheSameTimeGradesOnce`, `theJobClosesAnAttemptNobodyCameBackTo` |
| TH-14 | Sửa đề sau khi giao | `AssignPostgresTest.theExamIsACopyThatLaterEditsDoNotChange` |
| TH-15 | So hai đề khác phạm vi | `ComparisonTest.examsWithOtherTopicsAreComparedOnTheSharedOnesOnly` |
| TH-16 | Chưa đủ dữ liệu | `ComparisonTest.aTopicNeedsFourQuestionsInEveryExam`, `ReportPostgresTest.withTooFewQuestionsAiIsNotAsked` |
| TH-17 | Yêu cầu ngoài phạm vi | `AiApiPostgresTest.aQuestionAboutSomethingElseIsRefusedAndCannotBecomeATicket`, `PlanPostgresTest.aRequestThatIsNotAboutAnExamIsRefusedAndCostsNothing` |
| TH-18 | Dữ liệu của người khác | `DraftApiPostgresTest.anotherTutorCannotTellThatTheDraftExists`, `AiTaskPostgresTest.anotherTutorSeesNothing`, `ReportPostgresTest.oneExamOfSomebodyElseRefusesTheWholeRequest`; Postman các ca 404 |

API từ đầu đến cuối: `docs/api/postman/khao-thi-ai.postman_collection.json` ([cách chạy](api/README.md#postman)).
