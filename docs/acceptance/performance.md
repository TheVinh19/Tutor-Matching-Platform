# Đo hiệu năng

Đo ngày 01/01/2027 trên stack Docker riêng (`lumi-e2e`), máy phát triển 16 luồng CPU, Docker được cấp 7,7 GB RAM. Mỗi API gọi 25 lần, bỏ 5 lần đầu. Đây là số đo trên máy phát triển, không phải trên VPS.

- **Dữ liệu nhỏ:** bộ dữ liệu demo.
- **Dữ liệu lớn:** thêm `infra/demo/load-data.sql`: 2.000 gia sư, 20.500 kỳ học, 164.000 buổi. Tài khoản gia sư đo có 500 kỳ, tài khoản học viên đo có 100 kỳ.

## Thời gian phản hồi và dung lượng

Ô thời gian là p50/p95, tính bằng ms.

| Danh sách | Dữ liệu nhỏ | Lớn, trước sửa | Lớn, sau sửa | Dung lượng trước → sau | Số truy vấn sau sửa |
|---|---|---|---|---|---|
| Kế hoạch của học viên (100 kỳ) | 11/13 | 18/26 | 22/45 | 120,8 → 120,8 KB | 12 |
| Kế hoạch của gia sư (500 kỳ) | 11/11 | 59/86 | 72/212 | 605,5 → 605,5 KB | 23 |
| Lịch tuần của gia sư | – | 5/6 | 9/11 | 1,6 KB | 2 |
| Tìm gia sư | 9/10 | 20/29 | 20/21 | 8,8 KB | 8 |
| Duyệt hồ sơ: chờ duyệt | 5/6 | 15/21 | 7/9 | 286,4 → 5,2 KB | 15 |
| Duyệt hồ sơ: đã duyệt | 7/8 | 43/60 | 10/11 | 1.649,8 → 5,6 KB | như trên |
| Duyệt hồ sơ: có mục mới | 8/10 | 40/59 | 11/13 | 1,8 → 0,8 KB | như trên |
| Xét Hạng | 47/59 | 1.357/1.548 | 83/94 | 514,5 → 560,7 KB | 7 (trước: khoảng 4 truy vấn cho mỗi gia sư) |
| Giao dịch | 8/9 | 7/8 | 8/9 | 0,1 KB | 8 |
| Yêu cầu hỗ trợ | 9/9 | 7/8 | 7/7 | 3,4 KB | 14 |
| Thông báo | 5/6 | 5/6 | 7/8 | 0,3 KB | 2 |

Số truy vấn gồm cả truy vấn của tác vụ nền chạy cùng lúc, nên là mức trên.

## Đã sửa gì

- **Duyệt hồ sơ:** lọc trạng thái, tìm tên và phân trang ở backend, mỗi trang 20 hồ sơ.
- **Xét Hạng:** lấy EXP, số liệu và dấu hiệu gian lận của mọi gia sư bằng vài truy vấn gộp thay vì hỏi từng người. Sổ EXP được cộng một lần theo nhóm.
- **Danh sách kế hoạch:** đếm buổi ngay trong SQL, chỉ đọc buổi trong 7 ngày cuối của mỗi kỳ và buổi sắp tới.
- **Đồng bộ EXP:** mỗi 10 phút chỉ hỏi booking các gia sư có thay đổi. Mọi gia sư được đồng bộ lại mỗi ngày một lần và sau khi khởi động.

## Kết quả không như mong đợi

- Danh sách kế hoạch **không nhanh hơn** trên bộ dữ liệu này. Các kỳ của tài khoản đo chỉ dài 2 ngày nên mọi buổi đều nằm trong 7 ngày cuối. Với 500 kỳ, mỗi kỳ 32 buổi trải đều, truy vấn chỉ trả các buổi cuối thay vì 16.000 buổi; thời gian trong database gần bằng nhau (khoảng 22 ms so với 19 ms), phần giảm là số dòng phải chuyển và đọc.
- Chưa phân trang kỳ đã đóng. Lịch, bài kiểm tra và yêu cầu hỗ trợ đều dùng chung danh sách này. 500 kỳ vẫn dưới 0,25 giây.
- Các API không đổi code cũng dao động vài ms giữa hai lần đo, do máy bận.

## Index

Khi thử tải, truy vấn chạy nhiều nhất là tìm gia sư. Truy vấn đếm của nó mất khoảng 3,4 ms và gần như mọi gia sư trong bộ dữ liệu đều khớp, nên thêm index không giúp. Không thêm index nào.

## Tải đồng thời

Trộn 10 API đọc của khách, học viên, gia sư, CSKH và admin, chạy 30 giây, không nghỉ giữa các lần gọi.

| Người dùng | Yêu cầu/giây | p50 | p95 | p99 | Lỗi |
|---|---|---|---|---|---|
| 10 | 451 | 15 ms | 57 ms | 80 ms | 0 |
| 50 | 743 | 37 ms | 215 ms | 319 ms | 0 |
| 100 | 741 | 58 ms | 479 ms | 707 ms | 0 |

Số đo này lấy trước khi truy vấn danh sách kế hoạch dùng giờ dạng tham số. Đo lại 50 người sau đó cho 477 và 788 yêu cầu/giây ở hai lần chạy.

Khi nghỉ, cả stack dùng khoảng 5,1 GB RAM. Ở 100 người dùng, PostgreSQL dùng gần 6 nhân CPU, booking gần 3 nhân và 1,1 GB RAM. PostgreSQL là chỗ nghẽn đầu tiên.

**Chưa đo:** VPS thử nghiệm và tải ghi dữ liệu (đặt lịch, thanh toán) với nhiều người cùng lúc. Tranh chấp khi hai người đặt cùng giờ có test riêng, không phải test tải.
