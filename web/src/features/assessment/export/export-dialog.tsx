"use client";
import { useEffect, useState } from "react";
import { Download, Printer } from "lucide-react";
import { Button, buttonVariants } from "@/components/ui/button";
import { ErrorBox, Field, NativeSelect } from "@/components/common";
import { Modal } from "@/components/modal";
import { fileSrc } from "@/features/coursework/files/files";
import { useLoad } from "@/hooks/use-load";
import type { Lost, Picture } from "./docx";
import type { ExamExport } from "@/types/api";

type Props = { /** "drafts/<id>" or "exams/<id>". */ of: string; /** Of a draft that may still change. */ revision?: number };

/** Gives an exam out as a Word file or on paper, with or without the answers. */
export function ExportDialog({ open, onClose, ...props }: Props & { open: boolean; onClose: () => void }) {
  return <Modal title="Xuất đề" open={open} onClose={onClose}><Choose {...props} /></Modal>;
}

function Choose({ of, revision }: Props) {
  const [kind, setKind] = useState<"STUDENT" | "KEY">("STUDENT"), [code, setCode] = useState("");
  const query = `kind=${kind}${code && `&code=${code}`}`;
  const { data, error, reload } = useLoad<ExamExport>(`/v1/assessments/${of}/export?${query}${revision === undefined ? "" : `&r=${revision}`}`);
  const [made, setMade] = useState<{ exam: ExamExport; file: Blob; lost: Lost } | null>(null), [failed, setFailed] = useState(false);
  const uncut = data && data.pages.length > 0 ? data.questions.filter((q) => !q.content).length : 0, empty = data?.questions.length === 0;
  useEffect(() => {
    if (!data || uncut > 0 || empty) return;
    let gone = false;
    setFailed(false);
    word(data).then((m) => { if (!gone) setMade({ exam: data, ...m }); }, () => { if (!gone) setFailed(true); });
    return () => { gone = true; };
  }, [data, uncut, empty]);
  const ready = made && made.exam === data && (data.code ?? "") === code && !!data.questions[0]?.key === (kind === "KEY") ? made : null;
  const save = () => {
    const url = URL.createObjectURL(ready!.file), a = document.createElement("a");
    a.href = url;
    a.download = `${[ready!.exam.title, code && `mã đề ${code}`, kind === "KEY" && "đáp án"].filter(Boolean).join(" - ").replace(/[\\/:*?"<>|\n]+/g, " ")}.docx`;
    a.click();
    setTimeout(() => URL.revokeObjectURL(url), 60_000);
  };
  const told = ready && [
    ready.lost.formulas > 0 && `${ready.lost.formulas} công thức Word không dựng được, trong tệp sẽ là chữ LaTeX.`,
    ready.lost.charts > 0 && `${ready.lost.charts} biểu đồ sẽ thành bảng số liệu. Cần hình vẽ thì dùng bản in.`,
    ready.lost.pictures > 0 && `${ready.lost.pictures} ảnh không tải được, trong tệp chỉ có chữ báo thiếu. Đóng hộp này rồi mở lại để thử lần nữa.`,
  ].filter((t) => t !== false);
  return (
    <div className="grid gap-4 text-sm">
      <fieldset className="grid gap-1">
        <legend className="mb-1 font-medium">Bản xuất</legend>
        {([["STUDENT", "Bản cho học sinh", "Chỉ có câu hỏi."], ["KEY", "Bản có đáp án", "Thêm lời giải dưới từng câu và bảng đáp án ở cuối."]] as const).map(([value, name, hint]) => (
          <label key={value} className="flex min-h-9 items-start gap-2 py-1">
            <input type="radio" name="kind" className="mt-0.5 size-4" checked={kind === value} onChange={() => setKind(value)} />
            <span>{name}<span className="block text-muted-foreground">{hint}</span></span>
          </label>
        ))}
      </fieldset>
      {data && data.codes.length > 0 && (
        <Field label="Mã đề">
          <NativeSelect value={code} onChange={(e) => setCode(e.target.value)}>
            <option value="">Thứ tự gốc, không ghi mã</option>
            {data.codes.map((c) => <option key={c} value={c}>{c}</option>)}
          </NativeSelect>
        </Field>
      )}
      <ErrorBox error={error} onRetry={() => void reload()} />
      <div role="status" className="grid gap-1 text-muted-foreground">
        {empty ? <p>Đề chưa có câu nào.</p>
          : uncut > 0 ? <p>Chưa tải Word được vì {uncut} câu chưa khoanh vùng trên trang đề. Bản in vẫn đủ các trang và phiếu trả lời.</p>
            : failed ? <p className="text-destructive">Chưa dựng được tệp Word. Đóng hộp này rồi mở lại để thử lần nữa.</p>
              : told ? told.map((t) => <p key={t}>{t}</p>) : !error && <p>Đang dựng tệp Word…</p>}
      </div>
      <div className="flex flex-wrap gap-2">
        <Button disabled={!ready} onClick={save}><Download aria-hidden /> Tải tệp Word</Button>
        {!empty && <a href={`/print/${of}?${query}`} target="_blank" rel="noreferrer" className={buttonVariants({ variant: "outline" })}><Printer aria-hidden /> Mở bản in hoặc PDF</a>}
      </div>
    </div>
  );
}

/** The library that writes the file is loaded only for those who ask for one. */
async function word(exam: ExamExport) {
  const { build, picturesOf } = await import("./docx");
  const pictures = new Map<string, Picture>();
  await Promise.all(picturesOf(exam).map(async (id) => {
    try {
      const response = await fetch(fileSrc(id));
      if (!response.ok) return;
      const blob = await response.blob(), { width, height } = await createImageBitmap(blob);
      pictures.set(id, { data: new Uint8Array(await blob.arrayBuffer()), type: blob.type, width, height });
    } catch { /* counted as missing in the file */ }
  }));
  const { zip, ...lost } = build(exam, pictures);
  return { file: await zip.generateAsync({ type: "blob", mimeType: "application/vnd.openxmlformats-officedocument.wordprocessingml.document", compression: "DEFLATE" }), lost };
}
