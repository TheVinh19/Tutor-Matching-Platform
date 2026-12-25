# ai

- `ai-config.tsx`: trang `/admin/ai-config`. Tab Chung: provider, model, phạm vi áp dụng, hạn mức, trần chi phí, thử prompt với cấu hình đang điền, tài khoản thử. Các tab còn lại: `ai-features.tsx` (công tắc và hạn mức từng chức năng), `ai-provider-rules.tsx` (điều kiện provider), `ai-prices.tsx` (giá).
- `ai-logs.tsx`: trang `/admin/ai-logs` (nhật ký, lượt dùng và chi phí theo ngày). `cost.ts` định dạng chi phí: thiếu giá thì ghi "Chưa có giá", không ghi 0.
- `ai-consent.tsx`: hộp thoại điều khoản AI, thẻ đồng ý và rút lại trong trang Hồ sơ, `useAiStatus()`. Chỉ hiện khi admin mở provider thật cho mọi người.

Chưa có màn chat cho học sinh và gia sư. Xem [bản đồ toàn dự án](../../../../docs/architecture/domain-map.md).
