"use client";
import { memo, useState } from "react";
import { Formula, MATH_TEXT, MathText } from "@/components/math-text";
import { fileSrc } from "@/features/coursework/files/files";
import { rich, type ChartForm, type Inline, type Point, type RichNode } from "@/lib/rich";
import { cn } from "@/lib/utils";
import type { TextFormat } from "@/types/api";

/** Text of a question in its format. Only elements made here come out of it, so a text cannot bring HTML, links or pictures from elsewhere. */
export const RichText = memo(function RichText({ text, format, className }: { text: string; format?: TextFormat; className?: string }) {
  if (format !== "RICH") return <MathText text={text} className={className} />;
  return <span className={cn("grid grid-cols-[minmax(0,1fr)] gap-2", className)}>{rich(text).map((n, i) => <Block key={i} node={n} />)}</span>;
});

function Block({ node: n }: { node: RichNode }) {
  switch (n.kind) {
    case "text": return <span className={MATH_TEXT}><Line parts={n.children} /></span>;
    case "chart": return <Chart form={n.form} points={n.points} />;
    case "list": {
      const items = n.items.map((item, i) => <li key={i} className="wrap-anywhere"><Line parts={item} /></li>);
      return n.start === null ? <ul className="list-disc pl-6">{items}</ul> : <ol start={n.start} className="list-decimal pl-7">{items}</ol>;
    }
    case "table": {
      const row = (cells: Inline[][], Cell: "th" | "td") => cells.map((c, i) => <Cell key={i} scope={Cell === "th" ? "col" : undefined} className="border px-2 py-1 text-left align-top"><Line parts={c} /></Cell>);
      return (
        <span role="region" aria-label="Bảng" tabIndex={0} className="block overflow-x-auto focus-visible:ring-2 focus-visible:ring-ring focus-visible:outline-none">
          <table className="border-collapse bg-white text-foreground">
            {n.head && <thead className="bg-muted"><tr>{row(n.head, "th")}</tr></thead>}
            <tbody>{n.rows.map((cells, i) => <tr key={i}>{row(cells, "td")}</tr>)}</tbody>
          </table>
        </span>
      );
    }
  }
}

function Line({ parts }: { parts: Inline[] }) {
  return parts.map((p, i) => {
    switch (p.kind) {
      case "text": return <span key={i}>{p.text}</span>;
      case "math": return <Formula key={i} source={p.text} />;
      case "image": return <Picture key={p.id + i} id={p.id} alt={p.alt} />;
      case "bold": return <strong key={i}><Line parts={p.children} /></strong>;
      case "italic": return <em key={i}><Line parts={p.children} /></em>;
      case "underline": return <u key={i}><Line parts={p.children} /></u>;
    }
  });
}

function Picture({ id, alt }: { id: string; alt: string }) {
  const [lost, setLost] = useState(false);
  if (lost) return <span className="inline-block rounded border border-dashed px-2 py-1 text-muted-foreground">Không tải được ảnh{alt && `: ${alt}`}</span>;
  // eslint-disable-next-line @next/next/no-img-element -- opens only with the session of the reader
  return <img src={fileSrc(id)} alt={alt || "Ảnh chưa có mô tả"} onError={() => setLost(true)} className="my-1 inline-block max-h-96 max-w-full rounded bg-white align-middle" />;
}

const number = new Intl.NumberFormat("vi-VN", { maximumFractionDigits: 6 });
/** Every value is written beside its mark: in an exam a chart is read exactly, also by who cannot see it. */
function Chart({ form, points }: { form: ChartForm; points: Point[] }) {
  return <span role="group" aria-label={{ bar: "Biểu đồ cột", line: "Biểu đồ đường", pie: "Biểu đồ tròn" }[form]} className="block max-w-xl rounded-lg border bg-white p-3 text-foreground">{form === "bar" ? <Bars points={points} /> : form === "line" ? <Lines points={points} /> : <Pie points={points} />}</span>;
}

function Bars({ points }: { points: Point[] }) {
  const low = Math.min(0, ...points.map((p) => p.value)), span = Math.max(0, ...points.map((p) => p.value)) - low || 1;
  return (
    <span className="grid grid-cols-[minmax(0,auto)_minmax(0,1fr)] items-center gap-x-2 gap-y-1.5">
      {points.map((p, i) => (
        <span key={i} className="contents">
          <span className="max-w-32 wrap-anywhere">{p.label}</span>
          <span className="flex items-center gap-1.5">
            <span aria-hidden className="h-4 shrink-0 rounded-r-sm" style={{ background: "var(--chart-3)", marginLeft: `${((Math.min(0, p.value) - low) / span) * 75}%`, width: `${(Math.abs(p.value) / span) * 75}%` }} />
            <span className="tabular-nums">{number.format(p.value)}</span>
          </span>
        </span>
      ))}
    </span>
  );
}

function Lines({ points }: { points: Point[] }) {
  const values = points.map((p) => p.value), low = Math.min(0, ...values), span = Math.max(0, ...values) - low || 1;
  const x = (i: number) => ((i + 0.5) / points.length) * 100, y = (v: number) => ((v - low) / span) * 100;
  return (
    <span role="region" aria-label="Các điểm của biểu đồ" tabIndex={0} className="block overflow-x-auto focus-visible:ring-2 focus-visible:ring-ring focus-visible:outline-none">
      <span className="block pt-6" style={{ minWidth: `${points.length * 3}rem` }}>
        <span className="relative block h-40 border-b">
          <svg aria-hidden viewBox="0 0 100 100" preserveAspectRatio="none" className="absolute inset-0 size-full overflow-visible">
            <polyline points={points.map((p, i) => `${x(i)},${100 - y(p.value)}`).join(" ")} fill="none" stroke="var(--chart-3)" strokeWidth={2} strokeLinejoin="round" vectorEffect="non-scaling-stroke" />
          </svg>
          {points.map((p, i) => <span key={i} aria-hidden className="absolute size-2.5 -translate-x-1/2 translate-y-1/2 rounded-full ring-2 ring-white" style={{ left: `${x(i)}%`, bottom: `${y(p.value)}%`, background: "var(--chart-3)" }} />)}
          {points.map((p, i) => <span key={i} aria-hidden className="absolute -translate-x-1/2 pb-2 text-xs font-medium tabular-nums" style={{ left: `${x(i)}%`, bottom: `${y(p.value)}%` }}>{number.format(p.value)}</span>)}
        </span>
        <span className="grid auto-cols-fr grid-flow-col pt-1 text-center text-xs">
          {points.map((p, i) => <span key={i} className="px-0.5 wrap-anywhere">{p.label}<span className="sr-only">: {number.format(p.value)}</span></span>)}
        </span>
      </span>
    </span>
  );
}

/** Slices carry numbers, so nobody has to tell colors apart. */
function Pie({ points }: { points: Point[] }) {
  const sum = points.reduce((all, p) => all + Math.max(0, p.value), 0) || 1;
  const at = (share: number, r: number) => `${(50 + r * Math.sin(2 * Math.PI * share)).toFixed(3)} ${(50 - r * Math.cos(2 * Math.PI * share)).toFixed(3)}`;
  const slices = points.map((p, i) => {
    const from = points.slice(0, i).reduce((all, q) => all + Math.max(0, q.value), 0) / sum, share = Math.max(0, p.value) / sum;
    return { from, share, color: `color-mix(in oklab, var(--chart-5) ${points.length > 1 ? Math.round((i / (points.length - 1)) * 100) : 0}%, var(--chart-1))` };
  });
  return (
    <span className="flex flex-wrap items-center gap-4">
      <svg aria-hidden viewBox="0 0 100 100" className="size-40 shrink-0">
        {slices.map(({ from, share, color }, i) => share >= 0.9999 ? <circle key={i} cx="50" cy="50" r="38" fill={color} />
          : share > 0 && <path key={i} d={`M50 50L${at(from, 38)}A38 38 0 ${share > 0.5 ? 1 : 0} 1 ${at(from + share, 38)}Z`} fill={color} stroke="white" strokeWidth="1" />)}
        {slices.map(({ from, share }, i) => { const [cx, cy] = at(from + share / 2, 44).split(" "); return share > 0 && <text key={i} x={cx} y={cy} textAnchor="middle" dominantBaseline="central" fontSize="7" fill="currentColor">{i + 1}</text>; })}
      </svg>
      <span className="grid gap-1">
        {points.map((p, i) => <span key={i} className="flex items-baseline gap-1.5"><span aria-hidden className="size-2.5 shrink-0 rounded-sm" style={{ background: slices[i].color }} /><span className="wrap-anywhere">{i + 1}. {p.label}: <span className="font-medium tabular-nums">{number.format(p.value)}</span></span></span>)}
      </span>
    </span>
  );
}
