"use client";
import { useState } from "react";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { ErrorBox, NativeSelect, useAction } from "@/components/common";
import { paired, tally } from "./pairing";
import type { ExamImport } from "@/types/api";

/** The table of keys at the end of the file, and which question each of them is for. places: the refs of the questions, in the order of the draft. */
export function KeyTable({ table, places, onPair }: {
  table: NonNullable<ExamImport["keyTable"]>; places: { ref: string; position: number }[]; onPair: (pairing: { offset?: number; map?: Record<number, string> }) => Promise<unknown>;
}) {
  const [offset, setOffset] = useState("1");
  const { run, error, pending } = useAction();
  const { without, unused } = tally(table.keys, places.length);
  return (
    <div className="grid grid-cols-[minmax(0,1fr)] gap-4 text-sm">
      <p>{without === 0 && unused === 0 ? "Mỗi câu có một đáp án." : `${without} câu chưa có đáp án từ bảng, ${unused} đáp án chưa gắn với câu nào.`} Đáp án bạn đã tự chọn không bị thay.</p>
      <form className="flex flex-wrap items-end gap-2" onSubmit={(e) => { e.preventDefault(); void run(() => onPair({ offset: Number(offset) })); }}>
        <label className="grid gap-1">Số trong bảng lớn hơn số câu
          <Input type="number" required min={-200} max={200} step={1} className="w-28" value={offset} onChange={(e) => setOffset(e.target.value)} />
        </label>
        <Button type="submit" variant="outline" disabled={pending}>Ghép lại cả bảng</Button>
      </form>
      <table className="w-full">
        <thead><tr className="border-b text-left text-muted-foreground"><th className="py-1.5 font-medium">Trong bảng</th><th className="font-medium">Đáp án</th><th className="font-medium">Của câu</th></tr></thead>
        <tbody>
          {table.keys.map((k, i) => (
            <tr key={i} className="border-b last:border-0">
              <td className="py-1.5 tabular-nums">{new Set(table.keys.map((x) => x.part)).size > 1 && `Phần ${k.part + 1}, `}số {k.no}</td>
              <td className="wrap-anywhere">{k.value ?? "(lời giải)"}</td>
              <td>
                <NativeSelect className="w-auto" aria-label={`Câu nhận đáp án số ${k.no}`} disabled={pending} value={k.question ?? ""} onChange={(e) => { const ref = e.target.value || null; void run(() => onPair({ map: paired(table.keys, i, ref) })); }}>
                  <option value="">Không câu nào</option>
                  {places.map((p) => <option key={p.ref} value={p.ref}>Câu {p.position}</option>)}
                </NativeSelect>
              </td>
            </tr>
          ))}
        </tbody>
      </table>
      <ErrorBox error={error} />
    </div>
  );
}
