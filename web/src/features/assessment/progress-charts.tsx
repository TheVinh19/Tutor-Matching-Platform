"use client";
import { EXAM_KIND } from "@/config/labels";
import { chartColor } from "@/features/assessment/comparing";
import { fmtDate, fmtScore } from "@/lib/api";
import type { ExamComparison, TopicLine } from "@/types/api";

type Exams = ExamComparison["exams"];

/** "2. Giữa kỳ": the number makes two exams of one kind different. */
export const examName = (exams: Exams, i: number) => `${i + 1}. ${EXAM_KIND[exams[i].exam.kind]}`;
export const topicName = (t: TopicLine) => (t.grade ? `${t.topic} (lớp ${t.grade})` : t.topic);

/** Which color is which exam. */
export function ExamKey({ exams, only }: { exams: Exams; only?: number[] }) {
  return (
    <ul className="flex flex-wrap gap-x-4 gap-y-1 text-xs text-muted-foreground">
      {(only ?? exams.map((_, i) => i)).map((i) => (
        <li key={i} className="flex items-center gap-1.5">
          <span aria-hidden className="size-2.5 rounded-sm" style={{ background: chartColor(i, exams.length) }} />
          {examName(exams, i)} · {fmtDate(exams[i].attempt.submittedAt)}
        </li>
      ))}
    </ul>
  );
}

/** Whole-exam percentages in the order the exams were submitted. Drawn with boxes, so that the text keeps its size at every width. */
export function ScoreLine({ exams }: { exams: Exams }) {
  const x = (i: number) => ((i + 0.5) / exams.length) * 100;
  return (
    <figure role="img" aria-label="Biểu đồ đường: phần trăm điểm từng bài, số liệu ở bảng bên dưới" className="grid gap-2 pt-4">
      <div className="relative ml-9 h-44">
        {[0, 25, 50, 75, 100].map((v) => (
          <div key={v} className="absolute inset-x-0 border-t" style={{ bottom: `${v}%` }}>
            <span className="absolute -left-9 w-7 -translate-y-1/2 text-right text-[11px] text-muted-foreground tabular-nums">{v}%</span>
          </div>
        ))}
        <svg aria-hidden viewBox="0 0 100 100" preserveAspectRatio="none" className="absolute inset-0 size-full overflow-visible">
          <polyline points={exams.map((e, i) => `${x(i)},${100 - e.percent}`).join(" ")} fill="none" stroke="var(--chart-3)" strokeWidth={2}
            strokeLinejoin="round" strokeLinecap="round" vectorEffect="non-scaling-stroke" />
        </svg>
        {exams.map((e, i) => (
          <div key={e.exam.id} title={`${examName(exams, i)} · ${e.exam.title}: ${fmtScore(e.percent)}%`}
            className="absolute grid size-6 -translate-x-1/2 translate-y-1/2 place-items-center" style={{ left: `${x(i)}%`, bottom: `${e.percent}%` }}>
            <span className="size-2.5 rounded-full ring-2 ring-white" style={{ background: "var(--chart-3)" }} />
            {(i === 0 || i === exams.length - 1) && <span className="absolute bottom-full text-xs font-medium tabular-nums">{fmtScore(e.percent)}%</span>}
          </div>
        ))}
      </div>
      <div className="ml-9 grid auto-cols-fr grid-flow-col text-center text-[11px] text-muted-foreground">
        {exams.map((e, i) => <span key={e.exam.id}>{examName(exams, i)}<span className="block">{fmtDate(e.attempt.submittedAt).slice(0, 5)}</span></span>)}
      </div>
    </figure>
  );
}

/** One group of bars per topic, one bar per exam. */
export function TopicBars({ exams, topics }: { exams: Exams; topics: TopicLine[] }) {
  return (
    <figure role="img" aria-label="Biểu đồ cột: phần trăm đúng theo chủ đề, số liệu ở bảng bên dưới" className="grid gap-3">
      <ExamKey exams={exams} />
      {topics.map((t) => (
        <div key={topicName(t)} className="grid gap-1 text-sm">
          {topicName(t)}
          <div className="grid gap-0.5 border-l">
            {t.cells.map((c, i) => c && (
              <div key={exams[i].exam.id} title={`${examName(exams, i)}: ${c.correct === null ? `${fmtScore(c.percent)}% điểm của ${c.total} câu` : `${c.correct}/${c.total} câu đúng`}`} className="flex h-3.5 items-center gap-1.5">
                <span className="h-3 rounded-r-sm" style={{ width: `${c.percent * 0.85}%`, background: chartColor(i, exams.length) }} />
                <span className="text-[11px] text-muted-foreground tabular-nums">{fmtScore(c.percent)}%</span>
              </div>
            ))}
          </div>
        </div>
      ))}
    </figure>
  );
}

const C = 120, R = 92; // center and radius inside a 240 × 240 picture

/** The first exam against the last. The spokes carry numbers and the list next to it the names: topic names are too long for the rim. */
export function TopicRadar({ exams, topics }: { exams: Exams; topics: TopicLine[] }) {
  const at = (i: number, r: number) => {
    const angle = (i / topics.length) * 2 * Math.PI - Math.PI / 2;
    return [C + r * Math.cos(angle), C + r * Math.sin(angle)].map((v) => v.toFixed(1));
  };
  const ring = (r: (i: number) => number) => topics.map((_, i) => at(i, r(i)).join()).join(" ");
  const last = exams.length - 1;
  return (
    <figure role="img" aria-label="Biểu đồ radar: bài đầu và bài cuối theo chủ đề, số liệu ở bảng bên dưới" className="grid gap-3">
      <ExamKey exams={exams} only={[0, last]} />
      <div className="grid items-center gap-4 sm:grid-cols-[15rem_minmax(0,1fr)]">
        <svg viewBox="0 0 240 240" className="w-60 justify-self-center">
          {[25, 50, 75, 100].map((v) => <polygon key={v} points={ring(() => (R * v) / 100)} fill="none" className="stroke-border" />)}
          {topics.map((t, i) => {
            const [x, y] = at(i, R), [tx, ty] = at(i, R + 14);
            return (
              <g key={topicName(t)}>
                <line x1={C} y1={C} x2={x} y2={y} className="stroke-border" />
                <text x={tx} y={ty} textAnchor="middle" dominantBaseline="central" className="fill-foreground text-xs">{i + 1}</text>
              </g>
            );
          })}
          {[0, last].map((e) => (
            <g key={e} style={{ color: chartColor(e, exams.length) }}>
              <polygon points={ring((i) => (R * topics[i].cells[e]!.percent) / 100)} fill="currentColor" fillOpacity={0.1} stroke="currentColor" strokeWidth={2} strokeLinejoin="round" />
              {topics.map((t, i) => {
                const [x, y] = at(i, (R * t.cells[e]!.percent) / 100);
                return (
                  <circle key={topicName(t)} cx={x} cy={y} r={4} fill="currentColor" stroke="white" strokeWidth={1.5}>
                    <title>{`${topicName(t)}, ${examName(exams, e)}: ${fmtScore(t.cells[e]!.percent)}%`}</title>
                  </circle>
                );
              })}
            </g>
          ))}
        </svg>
        <ol className="grid gap-1 text-sm">
          {topics.map((t, i) => <li key={topicName(t)} className="flex gap-2"><span className="w-5 text-right text-muted-foreground tabular-nums">{i + 1}</span>{topicName(t)}</li>)}
        </ol>
      </div>
    </figure>
  );
}
