"use client";
import { Fragment, useState } from "react";
import { Printer } from "lucide-react";
import { RichText } from "@/components/rich-text";
import { Button } from "@/components/ui/button";
import { ErrorBox, Loading } from "@/components/common";
import { fileSrc } from "@/features/coursework/files/files";
import { LETTERS, said } from "@/features/assessment/questions/answer-code";
import { grouped, numberOf } from "@/features/assessment/questions/groups";
import { OptionList } from "@/features/assessment/questions/question-view";
import { useLoad } from "@/hooks/use-load";
import { keysOf, points, sectionHead, sharedFor, TYPE_REMARK, unequal } from "./outline";
import type { ExamExport, ExportItem } from "@/types/api";

/** /print/exams/[id] and /print/drafts/[id]: the exam on A4. An exam kept on its pages prints these and a sheet for the answers. */
export function PrintView({ of, kind, code }: { of: string; kind: "STUDENT" | "KEY"; code?: string }) {
  const { data: exam, error, reload } = useLoad<ExamExport>(`/v1/assessments/${of}/export?kind=${kind}${code ? `&code=${encodeURIComponent(code)}` : ""}`);
  const [busy, setBusy] = useState(false);
  if (!exam) return <main className="mx-auto max-w-[21cm] p-4">{error ? <ErrorBox error={error} onRetry={() => void reload()} /> : <Loading className="h-64" />}</main>;
  const print = async () => {
    setBusy(true);
    await Promise.all([document.fonts.ready, ...[...document.images].map((i) => i.decode().catch(() => undefined))]); // else a picture may be missing on paper
    setBusy(false);
    window.print();
  };
  return (
    <>
      <style>{`@page { size: A4; margin: 15mm; @top-right { content: "${exam.code ? `Mã đề ${exam.code}` : ""}"; font-size: 9pt } @bottom-center { content: counter(page) "/" counter(pages); font-size: 9pt } }`}</style>
      <div className="sticky top-0 z-10 flex flex-wrap items-center gap-3 border-b bg-white px-4 py-3 text-sm print:hidden">
        <Button disabled={busy} onClick={() => void print()}><Printer aria-hidden /> In hoặc lưu PDF</Button>
        <p className="min-w-0 flex-1 basis-60 text-muted-foreground">{kind === "KEY" ? "Bản có đáp án, chỉ dành cho bạn." : "Bản cho học sinh, không có đáp án."} Muốn có tệp PDF thì chọn “Lưu dưới dạng PDF” ở mục máy in.</p>
      </div>
      <main className="mx-auto grid max-w-[21cm] grid-cols-[minmax(0,1fr)] gap-4 bg-white p-4 text-[11pt] sm:p-8 print:max-w-none print:p-0">
        {exam.pages.length > 0 ? <Kept exam={exam} /> : <Typed exam={exam} />}
        {keysOf(exam).length > 0 && <Keys exam={exam} />}
      </main>
    </>
  );
}

function Head({ exam }: { exam: ExamExport }) {
  return (
    <header className="grid gap-1 text-center">
      <h1 className="text-lg font-bold wrap-anywhere">{exam.title}</h1>
      <p>Thời gian làm bài: {exam.durationMinutes} phút{exam.code && ` · Mã đề ${exam.code}`}</p>
      {!exam.questions.some((q) => q.key) && <p className="mt-3 flex gap-4 text-left"><span className="flex flex-1 gap-2">Họ và tên:<Dots /></span><span className="flex w-1/4 gap-2">Lớp:<Dots /></span></p>}
      {exam.instructions && <p className="mt-2 text-left whitespace-pre-line wrap-anywhere">{exam.instructions}</p>}
    </header>
  );
}
const Dots = () => <span className="flex-1 border-b border-dotted border-foreground" aria-hidden />;

function Typed({ exam }: { exam: ExamExport }) {
  return (
    <>
      <Head exam={exam} />
      {grouped(exam, exam.questions).map(({ section, items, groups }, i) => items.length > 0 && (
        <section key={section.id ?? i} className="grid grid-cols-[minmax(0,1fr)] gap-3">
          {sectionHead(exam, i, items) && <h2 className="font-bold break-after-avoid wrap-anywhere">{sectionHead(exam, i, items)}</h2>}
          {section.instructions && <p className="whitespace-pre-line italic break-after-avoid wrap-anywhere">{section.instructions}</p>}
          {groups.map(({ stimulus, items: together }) => (
            <div key={together[0].position} className="grid grid-cols-[minmax(0,1fr)] gap-3 break-inside-avoid">
              {stimulus && <div className="grid gap-1 break-inside-avoid">{together.length > 1 && <p className="italic">{sharedFor(together)}</p>}<RichText text={stimulus.content} format={stimulus.format} /></div>}
              {together.map((q) => <Question key={q.position} q={q} worth={unequal(items)} />)}
            </div>
          ))}
        </section>
      ))}
    </>
  );
}

function Question({ q, worth }: { q: ExportItem; worth: boolean }) {
  const remark = [TYPE_REMARK[q.type], worth && `(${points(q.maxPoints)})`].filter(Boolean).join(" ");
  return (
    <div className="grid grid-cols-[minmax(0,1fr)] gap-1 break-inside-avoid">
      <p><span className="font-bold">Câu {q.position}.</span> {remark && <span className="italic">{remark}</span>}</p>
      <RichText text={q.content} format={q.format} />
      {q.type === "TRUE_FALSE" ? (
        <ol className="grid gap-1">
          {q.options.map((o, i) => <li key={i} className="flex gap-1.5"><span className="font-medium">{LETTERS[i].toLowerCase()})</span><RichText text={o} format={q.format} className="min-w-0 flex-1" /><span className="shrink-0">{q.key ? said(q.key.correct, LETTERS[i]) === undefined ? "" : said(q.key.correct, LETTERS[i]) ? "Đúng" : "Sai" : "☐ Đúng ☐ Sai"}</span></li>)}
        </ol>
      ) : q.options.length > 0 && <div className="@container"><OptionList options={q.options} format={q.format} correct={q.key?.correct} /></div>}
      {!q.key && q.type === "SHORT_ANSWER" && <p className="flex gap-2">Trả lời:<Dots /></p>}
      <Solution q={q} />
    </div>
  );
}

function Solution({ q }: { q: ExportItem }) {
  if (!q.key || (!q.key.explanation.trim() && q.key.rubric.length === 0)) return null;
  return (
    <div className="grid gap-1 border-l-2 pl-3">
      <p className="font-medium">Lời giải</p>
      {q.key.explanation.trim() && <RichText text={q.key.explanation} format={q.format} />}
      {q.key.rubric.length > 0 && <ul className="list-disc pl-5">{q.key.rubric.map((r) => <li key={r.id}>{r.name} ({points(r.points)})</li>)}</ul>}
    </div>
  );
}

function Kept({ exam }: { exam: ExamExport }) {
  const keyed = exam.questions.some((q) => q.key);
  return (
    <>
      {exam.pages.map((id, i) => (
        // eslint-disable-next-line @next/next/no-img-element -- opens only with the session of the reader
        <img key={id} src={fileSrc(id)} alt={`Trang ${i + 1} của đề`} className="w-full break-after-page print:max-h-[260mm] print:object-contain" />
      ))}
      {keyed ? exam.questions.map((q) => (q.key!.explanation.trim() || q.key!.rubric.length > 0) && <div key={q.position} className="break-inside-avoid"><p className="font-bold">Câu {numberOf(q.position, q.paper)}</p><Solution q={q} /></div>) : (
        <section className="grid gap-4">
          <Head exam={exam} />
          <h2 className="text-center font-bold">PHIẾU TRẢ LỜI</h2>
          {grouped(exam, exam.questions).map(({ section, items }, i) => items.length > 0 && (
            <Fragment key={section.id ?? i}>
              <h3 className="font-medium break-after-avoid">{sectionHead(exam, i, items)}</h3>
              <ol className={items.every((q) => q.type === "MULTIPLE_CHOICE") ? "columns-2 gap-8 sm:columns-3" : "grid gap-2"}>
                {items.map((q) => <li key={q.position} className="flex items-center gap-2 py-1 break-inside-avoid"><span className="w-8 shrink-0 font-medium">{numberOf(q.position, q.paper)}.</span><Blank q={q} /></li>)}
              </ol>
            </Fragment>
          ))}
        </section>
      )}
    </>
  );
}

/** Where to answer on paper. */
function Blank({ q }: { q: ExportItem }) {
  if (q.type === "ESSAY") return <span>Làm trên giấy riêng.</span>;
  if (q.type === "SHORT_ANSWER") return <Dots />;
  const letters = [...LETTERS].slice(0, q.options.length);
  if (q.type === "TRUE_FALSE") return <span className="flex flex-wrap gap-x-5 gap-y-1">{letters.map((l) => <span key={l}>{l.toLowerCase()}) ☐ Đúng ☐ Sai</span>)}</span>;
  return <span className="flex flex-wrap gap-2">{letters.map((l) => <span key={l} className="flex size-6 items-center justify-center rounded-full border border-foreground text-xs">{l}</span>)}</span>;
}

function Keys({ exam }: { exam: ExamExport }) {
  return (
    <section className="break-before-page">
      <h2 className="mb-2 text-center font-bold">BẢNG ĐÁP ÁN</h2>
      {keysOf(exam).map(({ head, answers }, i) => (
        <Fragment key={i}>
          {head && <h3 className="mt-3 font-medium break-after-avoid">{head}</h3>}
          <ol className="columns-2 gap-8 sm:columns-3">{answers.map(([no, answer]) => <li key={no} className="flex gap-2 border-b py-1 break-inside-avoid"><span className="w-8 shrink-0 font-medium">{no}.</span><RichText text={answer} className="min-w-0" /></li>)}</ol>
        </Fragment>
      ))}
    </section>
  );
}
