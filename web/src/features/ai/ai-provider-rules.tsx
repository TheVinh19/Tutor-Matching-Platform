"use client";
import { useState } from "react";
import { CheckCircle2, CircleDashed, ExternalLink } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { Textarea } from "@/components/ui/textarea";
import { ErrorBox, Field, NativeSelect, Skeleton, useAction } from "@/components/common";
import { AI_MINORS_RULE, AI_PROVIDER } from "@/config/labels";
import { useLoad } from "@/hooks/use-load";
import { api, fmtDateTime } from "@/lib/api";
import type { AiMinorsRule, AiProviderRule } from "@/types/api";

/** Tab "Điều kiện provider": what the terms of each real provider ask for, as an admin read them. */
export function AiProviderRules() {
  const { data, error, reload } = useLoad<AiProviderRule[]>("/v1/ai/admin/provider-rules");
  return (
    <div className="grid gap-4">
      <p className="text-sm text-muted-foreground">Chỉ mở provider cho mọi tài khoản được khi đã xác nhận ở đây. Điều khoản thay đổi thì đọc lại và cập nhật. Nội dung này không thay cho tư vấn pháp lý.</p>
      <ErrorBox error={error} onRetry={() => void reload()} />
      {!data && !error && <div role="status"><span className="sr-only">Đang tải</span><Skeleton className="h-80 w-full" /></div>}
      <div className="grid items-start gap-4 lg:grid-cols-2 xl:grid-cols-3">
        {data?.filter((r) => r.provider !== "MOCK").map((r) => <RuleForm key={r.provider} loaded={r} />)}
      </div>
    </div>
  );
}

function RuleForm({ loaded }: { loaded: AiProviderRule }) {
  const [rule, setRule] = useState(loaded);
  const [form, setForm] = useState({ minorsRule: loaded.minorsRule, termsUrl: loaded.termsUrl ?? "", reviewedOn: loaded.reviewedOn ?? "", note: loaded.note ?? "" });
  const [confirmed, setConfirmed] = useState(!!loaded.confirmedAt);
  const [done, setDone] = useState(false);
  const act = useAction();
  const set = (change: Partial<typeof form>) => { setDone(false); setForm((f) => ({ ...f, ...change })); };
  const title = AI_PROVIDER[rule.provider];

  return (
    <Card>
      <CardHeader className="border-b">
        <CardTitle>{title}</CardTitle>
        <p className="flex items-center gap-1.5 text-sm">
          {rule.confirmedAt
            ? <><CheckCircle2 className="size-4 text-success" aria-hidden />Đã xác nhận lúc {fmtDateTime(rule.confirmedAt)}</>
            : <><CircleDashed className="size-4 text-warning" aria-hidden />Chưa xác nhận</>}
        </p>
      </CardHeader>
      <CardContent>
        <form className="grid gap-3 text-sm" aria-label={`Điều kiện của ${title}`} onSubmit={(e) => {
          e.preventDefault();
          void act.run(async () => {
            setRule(await api<AiProviderRule>(`/v1/ai/admin/provider-rules/${rule.provider}`, {
              method: "PUT", body: { ...form, termsUrl: form.termsUrl.trim() || null, reviewedOn: form.reviewedOn || null, note: form.note.trim() || null, confirmed },
            }));
            setDone(true);
          });
        }}>
          <Field label="Với người dưới 18 tuổi">
            <NativeSelect value={form.minorsRule} onChange={(e) => set({ minorsRule: e.target.value as AiMinorsRule })}>
              {Object.entries(AI_MINORS_RULE).map(([key, label]) => <option key={key} value={key}>{label}</option>)}
            </NativeSelect>
          </Field>
          <Field label="Link điều khoản" optional>
            <Input type="url" maxLength={500} pattern="https?://.*" value={form.termsUrl} onChange={(e) => set({ termsUrl: e.target.value })} />
          </Field>
          {rule.termsUrl && <a href={rule.termsUrl} target="_blank" rel="noreferrer" className="flex w-fit items-center gap-1 font-medium text-primary hover:underline">Mở điều khoản<ExternalLink className="size-3.5" aria-hidden /></a>}
          <Field label="Ngày đọc" optional><Input type="date" value={form.reviewedOn} onChange={(e) => set({ reviewedOn: e.target.value })} /></Field>
          <Field label="Ghi chú" optional><Textarea rows={4} maxLength={1000} value={form.note} onChange={(e) => set({ note: e.target.value })} /></Field>
          <label className="flex cursor-pointer items-start gap-2.5">
            <input type="checkbox" className="mt-0.5 size-4 shrink-0 accent-primary" checked={confirmed} onChange={(e) => { setDone(false); setConfirmed(e.target.checked); }} />
            Tôi đã đọc điều khoản và xác nhận Lumi đáp ứng.
          </label>
          <ErrorBox error={act.error} />
          {done && <p role="status" className="flex items-center gap-1.5 font-medium text-success"><CheckCircle2 className="size-4" aria-hidden />Đã lưu.</p>}
          <Button type="submit" className="w-fit" disabled={act.pending}>{act.pending ? "Đang lưu…" : "Lưu điều kiện"}</Button>
        </form>
      </CardContent>
    </Card>
  );
}
