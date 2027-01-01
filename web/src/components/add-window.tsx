"use client";
import { useState } from "react";
import { NativeSelect } from "@/components/common";
import { Button } from "@/components/ui/button";
import { DAY_LABEL } from "@/config/labels";
import { block, DAY_END, DAY_START, SESSION, STEP, toMin, toTime, type Block } from "@/lib/week";

const times = (from: number, to: number) => Array.from({ length: Math.max(0, (to - from) / STEP + 1) }, (_, i) => toTime(from + i * STEP));

/** Adds a range by choosing it, for the keyboard and for thumbs; drawing on a TimeGrid needs a steady pointer. disabledDays, pastUntil: as in TimeGrid. */
export function AddWindow({ onAdd, disabledDays = [], pastUntil }: { onAdd: (b: Block) => void; disabledDays?: number[]; pastUntil?: { dayOfWeek: number; minute: number } }) {
  const [wanted, setWanted] = useState({ day: 1, from: "18:00", to: "20:00" });
  const firstOf = (d: number) => (pastUntil?.dayOfWeek === d ? Math.max(DAY_START, Math.ceil(pastUntil.minute / STEP) * STEP) : DAY_START);
  const days = [1, 2, 3, 4, 5, 6, 7].filter((d) => !disabledDays.includes(d) && firstOf(d) + SESSION <= DAY_END);
  if (days.length === 0) return null;
  const day = days.includes(wanted.day) ? wanted.day : days[0];
  const from = Math.max(toMin(wanted.from), firstOf(day));
  const start = Math.min(from, DAY_END - SESSION);
  const end = Math.max(toMin(wanted.to), start + SESSION);
  return (
    <div role="group" aria-label="Thêm khoảng giờ" className="flex flex-wrap items-end gap-2 text-sm">
      <label className="grid gap-1">Ngày
        <NativeSelect className="w-28" value={day} onChange={(e) => setWanted({ ...wanted, day: Number(e.target.value) })}>{days.map((d) => <option key={d} value={d}>{DAY_LABEL[d]}</option>)}</NativeSelect>
      </label>
      <label className="grid gap-1">Từ
        <NativeSelect className="w-24" value={toTime(start)} onChange={(e) => setWanted({ ...wanted, from: e.target.value })}>{times(firstOf(day), DAY_END - SESSION).map((t) => <option key={t}>{t}</option>)}</NativeSelect>
      </label>
      <label className="grid gap-1">Đến
        <NativeSelect className="w-24" value={toTime(end)} onChange={(e) => setWanted({ ...wanted, to: e.target.value })}>{times(start + SESSION, DAY_END).map((t) => <option key={t}>{t}</option>)}</NativeSelect>
      </label>
      <Button type="button" variant="outline" onClick={() => onAdd(block(day, start, end))}>Thêm khoảng</Button>
    </div>
  );
}
