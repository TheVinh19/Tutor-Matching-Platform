"use client";
import { useState } from "react";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Textarea } from "@/components/ui/textarea";
import { ErrorBox, useAction } from "@/components/common";
import { api, fmtDate } from "@/lib/api";

export function ReviewForm({ planId, closedAt }: { planId: string; closedAt: string | null }) {
  const [content, setContent] = useState("");
  const [sent, setSent] = useState(false);
  const { pending, error, run } = useAction();
  if (sent) return <p className="rounded-lg bg-accent p-3 text-sm">Cảm ơn bạn đã gửi nhận xét.</p>;
  return (
    <Card>
      <CardHeader><CardTitle>Nhận xét gia sư</CardTitle></CardHeader>
      <CardContent>
        <form className="grid gap-3" onSubmit={(e) => {
          e.preventDefault();
          void run(async () => { await api("/v1/tutors/reviews", { method: "POST", body: { planId, content } }); setSent(true); });
        }}>
          <Textarea aria-label="Nội dung nhận xét" required minLength={10} maxLength={2000} value={content} onChange={(e) => setContent(e.target.value)}
            placeholder="Chia sẻ trải nghiệm học (10–2000 ký tự). Không sửa được sau khi gửi." />
          {closedAt && <p className="text-xs text-muted-foreground">Kỳ đóng {fmtDate(closedAt)}; được nhận xét trong 14 ngày.</p>}
          <ErrorBox error={error} />
          <Button type="submit" disabled={pending}>Gửi nhận xét</Button>
        </form>
      </CardContent>
    </Card>
  );
}
