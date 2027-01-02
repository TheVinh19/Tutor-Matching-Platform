"use client";
import { useEffect, useId, useLayoutEffect, useRef, useState } from "react";
import { Bold, ChartColumn, ImagePlus, Italic, List, ListOrdered, Sigma, Table, Underline } from "lucide-react";
import { ErrorBox, NativeSelect, useAction } from "@/components/common";
import { Modal } from "@/components/modal";
import { RichText } from "@/components/rich-text";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { Textarea } from "@/components/ui/textarea";
import { toUpload } from "@/features/coursework/homework/photo";
import { sendFile } from "@/features/coursework/files/uploader";
import { cleanPaste } from "@/lib/paste";
import { chartPoints, enrich, insert, isFormatted, toggleList, toggleMark, type ChartForm, type Selected } from "@/lib/rich";
import { cn } from "@/lib/utils";
import type { TextFormat } from "@/types/api";

type Tool = "formula" | "table" | "chart" | "image";

/**
 * A field for text in the format of a question. It stays plain until the first bold word, list, table, chart or picture: then onChange gets the
 * text made rich and rich = true, and whoever holds the question makes its other texts rich too. line: one line, with only formulas and pictures.
 */
export function RichEditor({ value, format, onChange, line, label, className, ...field }: {
  value: string; format: TextFormat; onChange: (text: string, rich: boolean) => void; line?: boolean; /** Names the field, if no <Label> does. */ label?: string; className?: string;
  id?: string; autoFocus?: boolean; maxLength: number; "aria-describedby"?: string;
}) {
  const ref = useRef<HTMLTextAreaElement & HTMLInputElement>(null);
  const select = useRef<[number, number] | null>(null);
  const [tool, setTool] = useState<Tool | null>(null);
  const [picture, setPicture] = useState<File | null>(null);
  const [note, setNote] = useState<string | null>(null);

  useLayoutEffect(() => {
    if (!select.current || !ref.current) return;
    const [start, end] = select.current;
    select.current = null;
    ref.current.focus();
    ref.current.setSelectionRange(start, end);
  }, [value]);

  const now = (): Selected => ({ text: value, start: ref.current?.selectionStart ?? value.length, end: ref.current?.selectionEnd ?? value.length });
  const change = (edit: (s: Selected) => Selected, plain = false) => {
    const next = edit(plain ? now() : enrich(now(), format));
    if (next.text.length > field.maxLength) return setNote(`Không thêm được: ô này chứa tối đa ${field.maxLength} ký tự.`);
    setNote(null);
    select.current = [next.start, next.end];
    onChange(next.text, !plain || format === "RICH");
  };
  const paste = (e: React.ClipboardEvent) => {
    const image = [...e.clipboardData.files].find((f) => f.type.startsWith("image/")), html = e.clipboardData.getData("text/html");
    const text = html ? cleanPaste(html) : "";
    if (image && !text.trim()) { // Word adds a picture of the words it copies
      e.preventDefault();
      setPicture(image);
      return setTool("image");
    }
    if (!html || line || !isFormatted(text)) return; // the browser pastes the words
    e.preventDefault();
    change((s) => insert(s, text, /^(\||- |\d+\. )/.test(text)));
    if (/<img\b/i.test(html)) setNote("Ảnh trong đoạn vừa dán không đi kèm. Chép riêng từng ảnh rồi dán vào đây.");
  };
  const keys = (e: React.KeyboardEvent) => {
    const mark = (e.ctrlKey || e.metaKey) && !e.altKey && !e.shiftKey ? ({ b: "**", i: "*", u: "__" } as const)[e.key.toLowerCase()] : undefined;
    if (!mark) return;
    e.preventDefault();
    change((s) => toggleMark(s, mark));
  };
  const button = (name: string, Icon: typeof Bold, act: () => void) => (
    <Button key={name} type="button" variant="ghost" size="icon-lg" aria-label={label ? `${name}: ${label}` : name} title={name} onMouseDown={(e) => e.preventDefault()} onClick={act}><Icon aria-hidden /></Button>
  );
  const shared = { ref, value, "aria-label": label, onPaste: paste, onKeyDown: keys, onChange: (e: React.ChangeEvent<HTMLInputElement | HTMLTextAreaElement>) => onChange(e.target.value, format === "RICH"), ...field };
  const small = [button("Chèn công thức", Sigma, () => setTool("formula")), button("Chèn ảnh", ImagePlus, () => setTool("image"))];
  const close = () => { setTool(null); setPicture(null); };
  const put = (piece: string, block?: boolean, plain?: boolean) => { close(); change((s) => insert(s, piece, block), plain); };

  return (
    <div className={cn("grid min-w-0 gap-1", className)}>
      {line ? <div className="flex items-center gap-0.5"><Input {...shared} className="min-w-0 flex-1" />{small}</div> : (
        <>
          <div role="group" aria-label="Định dạng" className="flex flex-wrap gap-0.5 rounded-lg border bg-muted/50 p-0.5">
            {button("Đậm", Bold, () => change((s) => toggleMark(s, "**")))}
            {button("Nghiêng", Italic, () => change((s) => toggleMark(s, "*")))}
            {button("Gạch chân", Underline, () => change((s) => toggleMark(s, "__")))}
            {button("Danh sách chấm", List, () => change((s) => toggleList(s, false)))}
            {button("Danh sách số", ListOrdered, () => change((s) => toggleList(s, true)))}
            {button("Chèn bảng", Table, () => setTool("table"))}
            {button("Chèn biểu đồ", ChartColumn, () => setTool("chart"))}
            {small}
          </div>
          <Textarea {...shared} />
        </>
      )}
      {note && <p role="alert" className="text-xs text-warning">{note}</p>}
      <Modal title={TITLE[tool ?? "formula"]} open={tool !== null} onClose={close} focusAfter={() => ref.current}>
        {tool === "formula" ? <FormulaForm onPut={(piece) => put(piece, false, true)} />
          : tool === "table" ? <TableForm onPut={(piece) => put(piece, true)} />
            : tool === "chart" ? <ChartData onPut={(piece) => put(piece, true)} />
              : <ImageForm file={picture} onPut={(piece) => put(piece)} />}
      </Modal>
    </div>
  );
}

const TITLE: Record<Tool, string> = { formula: "Chèn công thức", table: "Chèn bảng", chart: "Chèn biểu đồ", image: "Chèn ảnh" };

const SAMPLES: [string, string][] = [
  ["Phân số", "\\frac{a}{b}"], ["Căn", "\\sqrt{x}"], ["Căn bậc n", "\\sqrt[n]{x}"], ["Số mũ", "x^{2}"], ["Chỉ số dưới", "x_{1}"], ["Góc", "\\widehat{ABC}"], ["Véctơ", "\\overrightarrow{AB}"],
  ["Tích phân", "\\int_{a}^{b} f(x)\\,dx"], ["Giới hạn", "\\lim_{x \\to 0} f(x)"], ["Hệ phương trình", "\\begin{cases} x + y = 1 \\\\ x - y = 3 \\end{cases}"], ["Ma trận", "\\begin{pmatrix} a & b \\\\ c & d \\end{pmatrix}"],
];
function FormulaForm({ onPut }: { onPut: (piece: string) => void }) {
  const id = useId(), ref = useRef<HTMLTextAreaElement>(null);
  const [text, setText] = useState("");
  const clean = text.trim().replace(/\s*\n\s*/g, " ");
  return (
    <div className="grid grid-cols-[minmax(0,1fr)] gap-3 text-sm">
      <div role="group" aria-label="Mẫu công thức" className="flex flex-wrap gap-1.5">
        {SAMPLES.map(([name, sample]) => <Button key={name} type="button" size="sm" variant="outline" aria-label={name} title={name} className="h-auto min-h-9 py-1" onClick={() => {
          const at = ref.current?.selectionStart ?? text.length;
          setText(text.slice(0, at) + sample + text.slice(ref.current?.selectionEnd ?? at));
          ref.current?.focus();
        }}><RichText text={`$${sample}$`} /></Button>)}
      </div>
      <div className="grid gap-1.5">
        <Label htmlFor={id}>Công thức (LaTeX)</Label>
        <Textarea id={id} ref={ref} maxLength={2000} className="font-mono" value={text} onChange={(e) => setText(e.target.value.replace(/\$/g, ""))} />
      </div>
      <div className="min-h-12 rounded-lg bg-muted px-3 py-2"><span className="text-xs text-muted-foreground">Xem trước</span>{clean && <RichText text={`$${clean}$`} />}</div>
      <Button type="button" className="w-fit" disabled={!clean} onClick={() => onPut(`$${clean}$`)}>Chèn công thức</Button>
    </div>
  );
}

function TableForm({ onPut }: { onPut: (piece: string) => void }) {
  const id = useId();
  const [rows, setRows] = useState(3), [columns, setColumns] = useState(3);
  const pick = (name: string, value: number, set: (n: number) => void, most: number) => (
    <div className="grid gap-1.5">
      <Label htmlFor={`${id}-${name}`}>{name}</Label>
      <NativeSelect id={`${id}-${name}`} value={value} onChange={(e) => set(Number(e.target.value))}>{Array.from({ length: most }, (_, i) => <option key={i} value={i + 1}>{i + 1}</option>)}</NativeSelect>
    </div>
  );
  return (
    <div className="grid gap-3 text-sm">
      <div className="grid grid-cols-2 gap-3">{pick("Số hàng", rows, setRows, 12)}{pick("Số cột", columns, setColumns, 10)}</div>
      <p className="text-muted-foreground">Hàng đầu là tiêu đề. Gõ chữ vào giữa hai dấu | của mỗi ô.</p>
      <Button type="button" className="w-fit" onClick={() => onPut([`|${Array.from({ length: columns }, (_, i) => ` Cột ${i + 1} |`).join("")}`, `|${"---|".repeat(columns)}`, ...Array<string>(rows - 1).fill(`|${"  |".repeat(columns)}`)].join("\n"))}>Chèn bảng</Button>
    </div>
  );
}

function ChartData({ onPut }: { onPut: (piece: string) => void }) {
  const id = useId();
  const [form, setForm] = useState<ChartForm>("bar"), [text, setText] = useState("Lớp 6 | 12\nLớp 7 | 15\nLớp 8 | 9");
  const points = chartPoints(text), fine = points && (form !== "pie" || (points.every((p) => p.value >= 0) && points.some((p) => p.value > 0)));
  const piece = `\`\`\`chart ${form}\n${text.split("\n").filter((l) => l.trim()).join("\n")}\n\`\`\``;
  return (
    <div className="grid grid-cols-[minmax(0,1fr)] gap-3 text-sm">
      <div className="grid gap-1.5">
        <Label htmlFor={`${id}-form`}>Loại biểu đồ</Label>
        <NativeSelect id={`${id}-form`} value={form} onChange={(e) => setForm(e.target.value as ChartForm)}><option value="bar">Cột</option><option value="line">Đường</option><option value="pie">Tròn</option></NativeSelect>
      </div>
      <div className="grid gap-1.5">
        <Label htmlFor={`${id}-data`}>Số liệu, mỗi dòng: nhãn | số</Label>
        <Textarea id={`${id}-data`} maxLength={2000} value={text} aria-invalid={!fine} onChange={(e) => setText(e.target.value)} />
      </div>
      {fine ? <RichText text={piece} format="RICH" /> : <p role="status" className="text-destructive">{points ? "Biểu đồ tròn cần các số không âm." : "Có dòng chưa đúng dạng nhãn | số."}</p>}
      <Button type="button" className="w-fit" disabled={!fine} onClick={() => onPut(piece)}>Chèn biểu đồ</Button>
    </div>
  );
}

function ImageForm({ file: pasted, onPut }: { file: File | null; onPut: (piece: string) => void }) {
  const id = useId();
  const [file, setFile] = useState(pasted), [alt, setAlt] = useState("");
  const [shown, setShown] = useState<string | null>(null);
  const act = useAction(), sending = useRef<AbortController | null>(null), client = useRef("");
  useEffect(() => {
    if (!file) return;
    client.current = crypto.randomUUID(); // one id for every try to send this picture
    const url = URL.createObjectURL(file);
    setShown(url);
    return () => URL.revokeObjectURL(url);
  }, [file]);
  useEffect(() => () => sending.current?.abort(), []);
  const send = () => act.run(async () => {
    sending.current = new AbortController();
    const { signal } = sending.current;
    const stored = await sendFile(client.current, await toUpload(file!), () => {}, signal);
    if (!signal.aborted) onPut(`![${alt.replace(/[\\[\]]/g, " ").replace(/\s+/g, " ").trim()}](file:${stored.id})`);
  });
  return (
    <div className="grid grid-cols-[minmax(0,1fr)] gap-3 text-sm">
      <div className="grid gap-1.5">
        <Label htmlFor={`${id}-file`}>Tệp ảnh</Label>
        <Input id={`${id}-file`} type="file" accept="image/png,image/jpeg,image/webp" onChange={(e) => setFile(e.target.files?.[0] ?? null)} />
      </div>
      {/* eslint-disable-next-line @next/next/no-img-element -- a file of this computer */}
      {file && shown && <img src={shown} alt="Ảnh vừa chọn" className="max-h-60 max-w-full justify-self-start rounded border" />}
      <div className="grid gap-1.5">
        <Label htmlFor={`${id}-alt`}>Mô tả ảnh</Label>
        <Input id={`${id}-alt`} maxLength={300} placeholder="Ví dụ: Tam giác ABC vuông tại A" aria-describedby={`${id}-why`} value={alt} onChange={(e) => setAlt(e.target.value)} />
        <p id={`${id}-why`} className="text-xs text-muted-foreground">Học sinh dùng trình đọc màn hình nghe mô tả này. Đừng ghi đáp án vào đây.</p>
      </div>
      <ErrorBox error={act.error} />
      <Button type="button" className="w-fit" disabled={!file || act.pending} onClick={() => void send()}>{act.pending ? "Đang tải ảnh lên…" : "Chèn ảnh"}</Button>
    </div>
  );
}
