"use client";
import { Empty, ErrorBox, Loading } from "@/components/common";
import { RichText } from "@/components/rich-text";
import { DIFFICULTY_LABEL, QUESTION_TYPE } from "@/config/labels";
import { useLoad } from "@/hooks/use-load";
import { fmtScore } from "@/lib/api";
import { ENOUGH, others, rate, rateText, spent } from "./stats";
import type { ExamStats as Stats, StatCount, StatQuestion } from "@/types/api";

/** Numbers about one exam, or about a draft over every class it was given to. path: of that exam or draft. */
export function ExamStats({ path }: { path: string }) {
  const { data, error, reload } = useLoad<Stats>(`${path}/stats`);
  if (error) return <ErrorBox error={error} onRetry={() => void reload()} />;
  if (!data) return <Loading className="h-64" />;
  const { exam: e, questions } = data;
  if (!e.attempts) return <Empty>Chưa có lượt thi nào được nộp.</Empty>;
  const hardest = data.hardest.flatMap((id) => questions.find((q) => q.id === id) ?? []);
  return (
    <div className="grid grid-cols-[minmax(0,1fr)] gap-6 text-sm">
      <dl className="grid grid-cols-2 gap-3 sm:grid-cols-4">
        <Fact name="Đã nộp" value={`${e.attempts}/${e.exams}`} of="bài đã giao" />
        <Fact name="Điểm trung bình" value={e.scored ? fmtScore(e.averageScore) : "Chưa có"} of={`của ${e.scored} bài có điểm`} />
        <Fact name="Trả lời đúng" value={e.count.answers ? `${rate(e.count.right, e.count.answers)}%` : "Chưa có"} of={`${e.count.right}/${e.count.answers} câu đã chấm`} />
        <Fact name="Đã khắc phục" value={e.missed === null || e.fixed === null ? "Chưa có" : `${rate(e.fixed, e.missed)}%`} of={e.missed === null ? "cần từ 3 học sinh cùng sai một câu" : `${e.fixed}/${e.missed} lần học sinh sai một câu`} />
      </dl>
      <ul className="grid list-disc gap-1 pl-5 text-muted-foreground">
        <li>Tỷ lệ đúng tính theo lượt thi đầu tiên của mỗi bài. Câu chờ chấm chưa được tính{e.count.waiting > 0 && `, hiện có ${e.count.waiting} câu`}.</li>
        <li>Điểm trung bình lấy điểm chính thức của mỗi bài, thang 10.</li>
        <li>{e.timed ? `Thời gian là ước tính, lấy mức ở giữa của ${e.timed} lượt.` : "Chưa có lượt nào ghi được thời gian làm."}{e.untimed > 0 && ` Bỏ ${e.untimed} lượt vì mất kết nối trước khi hết giờ.`}</li>
        <li>Đã khắc phục: học sinh từng sai câu đó, nay đã nắm vững trong sổ tay câu sai. Chỉ hiện từ 3 học sinh.</li>
      </ul>

      {hardest.length > 0 && (
        <Part title="Câu thường sai">
          <ol className="grid gap-2">{hardest.map((q) => <Line key={q.id} name={<Name q={q} />} count={q.count} />)}</ol>
        </Part>
      )}
      {data.sections.length > 1 && <Part title="Theo phần"><ul className="grid gap-2">{data.sections.map((s, i) => <Line key={i} name={s.name} count={s.count} />)}</ul></Part>}
      <Part title="Theo chủ đề"><ul className="grid gap-2">{data.topics.map((t) => <Line key={t.name} name={t.name} count={t.count} />)}</ul></Part>
      <Part title="Theo độ khó bạn đặt">
        <ul className="grid gap-2">
          {data.difficulty.filter((d) => d.questions > 0).map((d) => (
            <Line key={d.difficulty} name={`${DIFFICULTY_LABEL[d.difficulty]} · ${d.questions} câu`} count={d.count} few={d.count.answers < ENOUGH} />
          ))}
        </ul>
      </Part>
      <Part title="Từng câu">
        <ol className="grid gap-2">
          {questions.map((q) => (
            <Line key={q.id} name={<Name q={q} />} count={q.count}>
              <span>{q.seconds === null ? "Chưa có thời gian" : `Khoảng ${spent(q.seconds)} (${q.timed} lượt)`}</span>
              {q.missed !== null && q.fixed !== null && <span>Đã khắc phục {q.fixed}/{q.missed} học sinh</span>}
            </Line>
          ))}
        </ol>
      </Part>
    </div>
  );
}

function Fact({ name, value, of }: { name: string; value: string; of: string }) {
  return (
    <div className="grid content-start gap-0.5 rounded-lg border p-3">
      <dt className="text-muted-foreground">{name}</dt>
      <dd className="grid gap-0.5"><span className="text-xl font-semibold text-heading tabular-nums">{value}</span><span className="text-xs text-muted-foreground">{of}</span></dd>
    </div>
  );
}

function Part({ title, children }: { title: string; children: React.ReactNode }) {
  return <section className="grid grid-cols-[minmax(0,1fr)] gap-2"><h3 className="font-semibold text-heading">{title}</h3>{children}</section>;
}

function Name({ q }: { q: StatQuestion }) {
  return (
    <span className="grid grid-cols-[minmax(0,1fr)] gap-0.5">
      <span className="text-xs text-muted-foreground">Câu {q.position}{q.version && ` · Bản ${q.version}`} · {q.section} · {q.topic} · {DIFFICULTY_LABEL[q.difficulty]} · {QUESTION_TYPE[q.type]}</span>
      {q.content && <span className="line-clamp-2"><RichText text={q.content} format={q.format} /></span>}
    </span>
  );
}

/** One bar for how many were right; the words beside it say all there is, so nobody has to read the bar. few: too few answers for a rate. */
function Line({ name, count, few, children }: { name: React.ReactNode; count: StatCount; few?: boolean; children?: React.ReactNode }) {
  const right = few ? null : rate(count.right, count.answers), rest = others(count);
  return (
    <li className="grid grid-cols-[minmax(0,1fr)] gap-1.5 rounded-lg border p-3">
      <div className="wrap-anywhere">{name}</div>
      <div aria-hidden className="h-2 overflow-hidden rounded-full bg-muted">{right !== null && <div className="h-full rounded-r-sm" style={{ width: `${right}%`, background: "var(--chart-3)" }} />}</div>
      <div className="flex flex-wrap gap-x-3 gap-y-0.5 text-xs text-muted-foreground tabular-nums">
        <span className="font-medium text-foreground">{few && count.answers > 0 ? `Mới có ${count.answers} câu trả lời, cần từ ${ENOUGH}` : `Đúng: ${rateText(count.right, count.answers)}`}</span>
        {rest && <span>{rest}</span>}
        {children}
      </div>
    </li>
  );
}
