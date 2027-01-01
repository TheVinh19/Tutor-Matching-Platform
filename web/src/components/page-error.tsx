"use client";
import { Button } from "@/components/ui/button";

/** In place of a page that could not be drawn; the header and the menu stay. */
export function PageError({ retry }: { retry: () => void }) {
  return (
    <div role="alert" className="mx-auto grid max-w-md justify-items-center gap-3 px-4 py-16 text-center">
      <h1 className="text-2xl font-bold tracking-tight text-heading">Trang này gặp lỗi</h1>
      <p className="text-sm text-muted-foreground">Những gì bạn đã gửi vẫn được giữ. Hãy thử lại; nếu vẫn lỗi, chọn mục khác trên menu hoặc gửi yêu cầu hỗ trợ.</p>
      <Button onClick={() => retry()}>Thử lại</Button>
    </div>
  );
}
