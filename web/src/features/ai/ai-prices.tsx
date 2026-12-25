"use client";
import { useState } from "react";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { Empty, ErrorBox, Field, NativeSelect, Skeleton, useAction } from "@/components/common";
import { AI_PROVIDER } from "@/config/labels";
import { useLoad } from "@/hooks/use-load";
import { api, fmtDate } from "@/lib/api";
import type { AiPrice, AiProvider } from "@/types/api";

const PATH = "/v1/ai/admin/prices";
const REAL: AiProvider[] = ["OPENAI", "GEMINI", "CLAUDE"];
const usd = (n: number) => n.toLocaleString("vi-VN", { minimumFractionDigits: 2, maximumFractionDigits: 4 });

/** Tab "Giá": what a model costs, from which day on. The log and the daily limit count with it. */
export function AiPrices() {
  const { data, error, reload } = useLoad<AiPrice[]>(PATH);
  const [provider, setProvider] = useState<AiProvider>("OPENAI");
  const act = useAction();
  return (
    <div className="grid items-start gap-4 text-sm lg:grid-cols-[minmax(0,1.5fr)_minmax(0,1fr)]">
      <div className="grid grid-cols-[minmax(0,1fr)] gap-3">
        <ErrorBox error={error} onRetry={() => void reload()} />
        {!data && !error && <div role="status"><span className="sr-only">Đang tải</span><Skeleton className="h-40 w-full" /></div>}
        {data?.length === 0 && <Empty>Chưa có giá nào, nên nhật ký ghi “Chưa có giá” và chưa đặt được trần chi phí.</Empty>}
        {!!data?.length && (
          <div className="relative overflow-x-auto rounded-xl border bg-card">
            <table className="w-full min-w-[560px] text-left">
              <caption className="sr-only">Giá của các model</caption>
              <thead className="bg-muted text-xs text-muted-foreground">
                <tr>{["Provider", "Model", "USD / 1 triệu token vào", "USD / 1 triệu token ra", "Áp dụng từ"].map((h) => <th key={h} scope="col" className="px-3 py-2.5 font-semibold">{h}</th>)}</tr>
              </thead>
              <tbody>
                {data.map((p) => (
                  <tr key={`${p.provider} ${p.model} ${p.effectiveFrom}`} className="border-t">
                    <td className="px-3 py-2.5 whitespace-nowrap">{AI_PROVIDER[p.provider]}</td>
                    <td className="px-3 py-2.5 font-medium break-all text-heading">{p.model}</td>
                    <td className="px-3 py-2.5 tabular-nums">{usd(p.inputUsdPerMillion)}</td>
                    <td className="px-3 py-2.5 tabular-nums">{usd(p.outputUsdPerMillion)}</td>
                    <td className="px-3 py-2.5 whitespace-nowrap">{fmtDate(p.effectiveFrom)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
        <p className="text-muted-foreground">Mỗi lần gọi tính theo giá có hiệu lực vào ngày gọi. Token suy nghĩ tính như token ra. Đây là số ước tính, hóa đơn của provider mới là số đúng.</p>
      </div>
      <Card>
        <CardHeader className="border-b"><CardTitle>Thêm hoặc sửa giá</CardTitle></CardHeader>
        <CardContent>
          <form className="grid gap-3" onSubmit={(e) => {
            e.preventDefault();
            const form = e.currentTarget;
            const { model, input, output, from } = Object.fromEntries(new FormData(form)) as Record<string, string>;
            void act.run(async () => {
              await api(PATH, { method: "POST", body: { provider, model, inputUsdPerMillion: Number(input), outputUsdPerMillion: Number(output), effectiveFrom: from || null } });
              form.reset();
              await reload();
            });
          }}>
            <Field label="Provider">
              <NativeSelect value={provider} onChange={(e) => setProvider(e.target.value as AiProvider)}>{REAL.map((p) => <option key={p} value={p}>{AI_PROVIDER[p]}</option>)}</NativeSelect>
            </Field>
            <Field label="Model" hint="Đúng tên model trong cấu hình."><Input name="model" required maxLength={100} /></Field>
            <Field label="USD cho 1 triệu token vào"><Input name="input" type="number" required min={0} max={100000} step={0.0001} /></Field>
            <Field label="USD cho 1 triệu token ra"><Input name="output" type="number" required min={0} max={100000} step={0.0001} /></Field>
            <Field label="Áp dụng từ" optional hint="Để trống thì từ hôm nay. Nhập lại cùng model và ngày để sửa giá."><Input name="from" type="date" /></Field>
            <ErrorBox error={act.error} />
            <Button type="submit" className="w-fit" disabled={act.pending}>{act.pending ? "Đang lưu…" : "Lưu giá"}</Button>
          </form>
        </CardContent>
      </Card>
    </div>
  );
}
