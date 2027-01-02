"use client";
import { useState } from "react";
import { Button } from "@/components/ui/button";
import { RichText } from "@/components/rich-text";
import { MARK_RULE, QUESTION_TYPE } from "@/config/labels";
import { fmtScore } from "@/lib/api";
import { cn } from "@/lib/utils";
import { divided, grouped, sectionName } from "./groups";
import type { ExamLayout, ExamPart, Stimulus } from "@/types/api";

/** The questions of an exam, section by section, those that share a text beside it. render draws one as an li. */
export function Sections<T extends { position: number; sectionId: string | null; stimulusId: string | null }>({ layout, items, render }: { layout: ExamLayout; items: T[]; render: (item: T) => React.ReactNode }) {
  const named = divided(layout);
  return (
    <div className="@container grid grid-cols-[minmax(0,1fr)] gap-6">
      {grouped(layout, items).map(({ section, items: here, groups }, i) => here.length > 0 && (
        <section key={section.id ?? i} aria-label={named ? sectionName(section, i) : undefined} className="grid grid-cols-[minmax(0,1fr)] gap-3">
          {named && (
            <div className="grid gap-1">
              <h2 className="text-lg font-semibold wrap-anywhere text-heading">{sectionName(section, i)}</h2>
              {section.instructions && <p className="text-sm whitespace-pre-line wrap-anywhere text-muted-foreground">{section.instructions}</p>}
            </div>
          )}
          {groups.map(({ stimulus, items: some }) => {
            const list = <ol className="grid grid-cols-[minmax(0,1fr)] content-start gap-3">{some.map(render)}</ol>;
            if (!stimulus) return <div key={some[0].position}>{list}</div>;
            return (
              <div key={some[0].position} className="grid grid-cols-[minmax(0,1fr)] gap-3 @3xl:grid-cols-2">
                <SharedText stimulus={stimulus} from={some[0].position} to={some.at(-1)!.position} />
                {list}
              </div>
            );
          })}
        </section>
      ))}
    </div>
  );
}

/** Stays in view beside its questions on a wide screen; on a narrow one it opens and closes above them. */
function SharedText({ stimulus, from, to }: { stimulus: Stimulus; from: number; to: number }) {
  const [open, setOpen] = useState(false);
  return (
    <div className="self-start rounded-lg border bg-white p-3 text-sm @3xl:sticky @3xl:top-44 @3xl:max-h-[calc(100dvh-12rem)] @3xl:overflow-y-auto">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <span className="font-medium">Ngữ liệu cho câu {from === to ? from : `${from}–${to}`}</span>
        <Button size="sm" variant="outline" className="@3xl:hidden" aria-expanded={open} onClick={() => setOpen(!open)}>{open ? "Thu gọn" : "Đọc ngữ liệu"}</Button>
      </div>
      <RichText text={stimulus.content} format={stimulus.format} className={cn("mt-2 leading-relaxed", !open && "@max-3xl:hidden")} />
    </div>
  );
}

/** How many questions of which kind, what they are worth and how they are marked. */
export function PartsTable({ parts }: { parts: ExamPart[] }) {
  const total = parts.reduce((sum, p) => sum + p.points, 0);
  const named = parts.length > 1 || !!parts[0]?.title;
  return (
    <div className="grid gap-2">
      <ul className="grid gap-px overflow-hidden rounded-lg border bg-border">
        {parts.map((p, i) => (
          <li key={i} className="grid gap-1 bg-white px-3 py-2">
            {named && <span className="flex justify-between gap-3 font-medium"><span className="wrap-anywhere">{sectionName(p, i)}</span><span className="shrink-0 tabular-nums">{fmtScore(p.points)} điểm</span></span>}
            {p.groups.map((g, n) => (
              <span key={n} className="flex justify-between gap-3">
                <span>{g.count} câu {QUESTION_TYPE[g.type].toLowerCase()}<span className="text-muted-foreground">{g.type === "ESSAY" ? ", gia sư chấm" : g.rule ? `, ${MARK_RULE[g.rule]}` : ""}</span></span>
                <span className="shrink-0 text-muted-foreground tabular-nums">{fmtScore(g.points)} điểm</span>
              </span>
            ))}
          </li>
        ))}
      </ul>
      {total > 0 && Math.abs(total - 10) > 0.005 && <p className="text-xs text-muted-foreground">Tổng {fmtScore(total)} điểm, kết quả quy về thang 10.</p>}
    </div>
  );
}
