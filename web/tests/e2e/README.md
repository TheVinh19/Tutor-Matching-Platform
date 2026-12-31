# Kiểm thử E2E

Chạy bằng Playwright trên stack riêng `lumi-e2e`, có dữ liệu, cổng và hộp thư Mailpit riêng. Không chạy trên stack `giasu`: test tạo tài khoản, chuyển tiền mô phỏng và tua đồng hồ demo.

```powershell
docker compose --env-file infra/e2e.env -f infra/compose.yaml -f infra/compose.e2e.yaml --profile app up -d --build
npm --prefix web run e2e
```

- Mỗi test tự tạo gia sư, học sinh mới bằng `newTutor`, `newUser` trong `helpers.ts`, nên chạy lại nhiều lần được.
- Mặc định dùng Microsoft Edge có sẵn trên Windows; đổi bằng biến `E2E_BROWSER`, ví dụ `chrome`.
- Ảnh chụp lúc lỗi nằm ở `web/.next/e2e`.
