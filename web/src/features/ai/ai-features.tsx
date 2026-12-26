"use client";
import { useState } from "react";
import { CheckCircle2 } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { ErrorBox, Skeleton, useAction } from "@/components/common";
import { ROLE_LABEL } from "@/components/layout/nav-config";
import { AI_FEATURE } from "@/config/labels";
import { useLoad } from "@/hooks/use-load";
import { api } from "@/lib/api";
import type { AiFeatureRule } from "@/types/api";

const PATH = "/v1/ai/admin/features";
const same = (a: AiFeatureRule) => (b: AiFeatureRule) => a.feature === b.feature && a.role === b.role;

/** Tab "Chức năng và hạn mức": a switch and the limits of each feature, for each role. */
export function AiFeatures() {
  const { data, error, reload } = useLoad<AiFeatureRule[]>(PATH);
  const [changed, setChanged] = useState<AiFeatureRule[]>([]);
  const [done, setDone] = useState(false);
  const act = useAction();
  const rows = data?.map((r) => changed.find(same(r)) ?? r);
  const set = (row: AiFeatureRule, change: Partial<AiFeatureRule>) => {
    setDone(false);
    setChanged((list) => [...list.filter((r) => !same(row)(r)), { ...row, ...change }]);
  };
  const number = (row: AiFeatureRule, key: "dailyLimit" | "maxItems" | "maxOutputTokens", label: string, min: number, max: number) => (
    <Input type="number" required min={min} max={max} className="w-28" value={row[key] || ""} aria-label={`${label}: ${AI_FEATURE[row.feature]}, ${ROLE_LABEL[row.role]}`}
      onChange={(e) => set(row, { [key]: Number(e.target.value) })} />
  );

  if (error) return <ErrorBox error={error} onRetry={() => void reload()} />;
  if (!rows) return <div role="status"><span className="sr-only">Đang tải</span><Skeleton className="h-80 w-full" /></div>;
  return (
    <form className="grid grid-cols-[minmax(0,1fr)] gap-4 text-sm" onSubmit={(e) => {
      e.preventDefault();
      void act.run(async () => { await api(PATH, { method: "PUT", body: changed }); await reload(); setChanged([]); setDone(true); });
    }}>
      <p className="text-muted-foreground">Tắt một chức năng thì chỉ chức năng đó dừng. Lượt mỗi ngày tính riêng từng chức năng và vẫn nằm trong hạn mức chung của tài khoản. Các chức năng CSKH luôn chạy bản mô phỏng, dù chọn nhà cung cấp nào.</p>
      <div className="relative overflow-x-auto rounded-xl border bg-card">
        <table className="w-full min-w-[720px] text-left">
          <caption className="sr-only">Công tắc và hạn mức của từng chức năng AI</caption>
          <thead className="bg-muted text-xs text-muted-foreground">
            <tr>{["Chức năng", "Vai trò", "Bật", "Lượt mỗi ngày", "Số câu mỗi lần", "Token mỗi câu trả lời"].map((h) => <th key={h} scope="col" className="px-3 py-2.5 font-semibold whitespace-nowrap">{h}</th>)}</tr>
          </thead>
          <tbody>
            {rows.map((r) => (
              <tr key={`${r.feature}-${r.role}`} className="border-t">
                <th scope="row" className="px-3 py-2 font-medium whitespace-nowrap text-heading">{AI_FEATURE[r.feature]}</th>
                <td className="px-3 py-2 whitespace-nowrap">{ROLE_LABEL[r.role]}</td>
                <td className="px-3 py-2">
                  <label className="flex size-9 cursor-pointer items-center justify-center">
                    <input type="checkbox" className="size-4 accent-primary" checked={r.enabled} aria-label={`Bật ${AI_FEATURE[r.feature]} cho ${ROLE_LABEL[r.role]}`}
                      onChange={(e) => set(r, { enabled: e.target.checked })} />
                  </label>
                </td>
                <td className="px-3 py-2">{number(r, "dailyLimit", "Lượt mỗi ngày", 1, 10000)}</td>
                <td className="px-3 py-2">{r.maxItems === null ? <span className="text-muted-foreground">Không áp dụng</span> : number(r, "maxItems", "Số câu mỗi lần", 1, 50)}</td>
                <td className="px-3 py-2">{r.maxOutputTokens === null ? <span className="text-muted-foreground">Theo mức chung</span> : number(r, "maxOutputTokens", "Token mỗi câu trả lời", 256, 65536)}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
      <ErrorBox error={act.error} />
      {done && changed.length === 0 && <p role="status" className="flex items-center gap-1.5 font-medium text-success"><CheckCircle2 className="size-4" aria-hidden />Đã lưu.</p>}
      <div className="flex flex-wrap gap-2">
        <Button type="submit" disabled={act.pending || changed.length === 0}>{act.pending ? "Đang lưu…" : "Lưu hạn mức"}</Button>
        <Button type="button" variant="outline" disabled={act.pending || changed.length === 0} onClick={() => setChanged([])}>Hoàn tác</Button>
      </div>
    </form>
  );
}
