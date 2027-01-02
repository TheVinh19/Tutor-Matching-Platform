import type { PDFDocumentProxy, PDFPageProxy } from "pdfjs-dist";
import { pdfjs } from "@/features/coursework/files/pdf";
import { fileSrc } from "@/features/coursework/files/files";
import { garbled, picturesIn, type Word } from "./pdf-blocks";
import type { Page } from "./pages";

type Kind = { pdf: PDFDocumentProxy } | { picture: Blob };
type At = Pick<Page, "fileId" | "index" | "turns" | "crop">;
type Place = [number, number, number, number];
/** width, height: of the page as the tutor sees it, in the units of the places. */
export type Layer = { words: Word[]; figures: Place[]; width: number; height: number };

const MATH_FONT = /math|symbol|mt-?extra|cmsy|cmmi|cmex|euclid/i;
const WHOLE: Place = [0, 0, 1, 1];

/** The files an exam is read from, opened once. Every page comes out turned and cropped as the tutor wants it. */
export class Originals {
  private readonly opened = new Map<string, Promise<Kind>>();
  private readonly local = new Map<string, File>();
  private gone = false;

  /** A file of this device, which is not sent anywhere. Returns the id it has here. */
  add(file: File): string {
    const id = `local-${crypto.randomUUID()}`;
    this.local.set(id, file);
    return id;
  }

  private open(id: string): Promise<Kind> {
    let file = this.opened.get(id);
    if (!file) {
      file = this.load(id);
      this.opened.set(id, file);
      file.catch(() => this.opened.delete(id)); // asked for again, it is tried again
    }
    return file;
  }

  private async load(id: string): Promise<Kind> {
    const data = this.local.get(id) ?? (await sent(id));
    if (data.type !== "application/pdf") return { picture: data };
    try {
      const pdf = await (await pdfjs()).getDocument({ data: await data.arrayBuffer() }).promise;
      if (this.gone) void pdf.loadingTask.destroy();
      return { pdf };
    } catch {
      throw new Error("Tệp PDF bị hỏng hoặc có mật khẩu");
    }
  }

  close() {
    this.gone = true;
    this.opened.forEach((file) => void file.then((f) => { if ("pdf" in f) void f.pdf.loadingTask.destroy(); }, () => {}));
    this.opened.clear();
  }

  async pages(id: string): Promise<number> {
    const file = await this.open(id);
    return "pdf" in file ? file.pdf.numPages : 1;
  }

  /** The page drawn anew, its longer side `longest` dots; a picture never larger than it is. */
  async draw(at: At, longest: number): Promise<HTMLCanvasElement> {
    const file = await this.open(at.fileId), [x, y, w, h] = at.crop ?? WHOLE;
    const canvas = document.createElement("canvas");
    const pen = canvas.getContext("2d")!;
    const size = (width: number, height: number) => {
      canvas.width = Math.max(1, Math.round(width));
      canvas.height = Math.max(1, Math.round(height));
      pen.fillStyle = "#fff";
      pen.fillRect(0, 0, canvas.width, canvas.height);
    };
    if ("pdf" in file) {
      const page = await file.pdf.getPage(at.index + 1);
      const full = view(page, at, 1), scale = longest / Math.max(full.width * w, full.height * h);
      size(full.width * w * scale, full.height * h * scale);
      await page.render({ canvas, viewport: view(page, at, scale, -x * full.width * scale, -y * full.height * scale) }).promise;
      return canvas;
    }
    let bitmap: ImageBitmap;
    try { bitmap = await createImageBitmap(file.picture, { imageOrientation: "from-image" }); } catch { throw new Error("Không đọc được ảnh này. Hãy chụp lại hoặc chọn ảnh JPG, PNG"); }
    const [width, height] = at.turns % 2 ? [bitmap.height, bitmap.width] : [bitmap.width, bitmap.height];
    const scale = Math.min(1, longest / Math.max(width * w, height * h));
    size(width * w * scale, height * h * scale);
    pen.scale(scale, scale);
    pen.translate(width / 2 - x * width, height / 2 - y * height);
    pen.rotate((at.turns * Math.PI) / 2);
    pen.drawImage(bitmap, -bitmap.width / 2, -bitmap.height / 2);
    bitmap.close();
    return canvas;
  }

  /** The text a PDF page carries itself; null when it has none that can be used, and its picture has to be read. */
  async text(at: At): Promise<Layer | null> {
    const file = await this.open(at.fileId);
    if (!("pdf" in file)) return null;
    const page = await file.pdf.getPage(at.index + 1), [x, y, w, h] = at.crop ?? WHOLE;
    const full = view(page, at, 1), width = full.width * w, height = full.height * h;
    const shown = view(page, at, 1, -x * full.width, -y * full.height);
    const [{ items }, ops, { OPS }] = await Promise.all([page.getTextContent(), page.getOperatorList(), pdfjs()]);
    const inside = ([l, t, wide, high]: Place) => l + wide / 2 >= 0 && l + wide / 2 <= width && t + high / 2 >= 0 && t + high / 2 <= height;
    const words = items.flatMap((item): Word[] => {
      if (!("str" in item) || !item.str.trim()) return [];
      const [a, b, c, d, e, f] = item.transform as number[], along = Math.hypot(a, b) || 1, up = Math.hypot(c, d) || 1;
      const end = [(a / along) * item.width, (b / along) * item.width], top = [(c / up) * item.height, (d / up) * item.height];
      const corners = [[e, f], [e + end[0], f + end[1]], [e + top[0], f + top[1]], [e + end[0] + top[0], f + end[1] + top[1]]].map(([px, py]) => shown.convertToViewportPoint(px, py) as number[]);
      const xs = corners.map((p) => p[0]), ys = corners.map((p) => p[1]), box: Place = [Math.min(...xs), Math.min(...ys), Math.max(...xs) - Math.min(...xs), Math.max(...ys) - Math.min(...ys)];
      return inside(box) ? [{ text: item.str, box, strange: MATH_FONT.test(fontOf(page, item.fontName)) || /[\ue000-\uf8ff\ufffd]/.test(item.str) }] : [];
    });
    const all = words.map((word) => word.text).join("");
    if (all.replace(/\s/g, "").length < 20 || garbled(all)) return null;
    // A picture behind the whole page is the page as it was scanned; the smallest ones are lines and dots.
    const figures = picturesIn(ops as { fnArray: number[]; argsArray: unknown[] }, OPS, shown.transform as number[]).filter((p) => inside(p) && p[2] * p[3] < width * height * 0.6 && p[2] > width * 0.03 && p[3] > height * 0.015);
    return { words, figures, width, height };
  }
}

async function sent(id: string): Promise<Blob> {
  const response = await fetch(fileSrc(id));
  if (!response.ok) throw new Error(((await response.json().catch(() => null)) as { message?: string } | null)?.message ?? "Không mở được tệp");
  return response.blob();
}

const view = (page: PDFPageProxy, { turns }: At, scale: number, offsetX = 0, offsetY = 0) => page.getViewport({ scale, rotation: (page.rotate + turns * 90) % 360, offsetX, offsetY });

/** The name the font has in the file; known once the page was prepared for drawing. */
function fontOf(page: PDFPageProxy, name: string): string {
  try { return (page.commonObjs.has(name) ? (page.commonObjs.get(name) as { name?: string } | null)?.name : "") ?? ""; } catch { return ""; }
}

/** What a canvas shows, as a file to send. */
export async function pictureFile(canvas: HTMLCanvasElement, name: string): Promise<File> {
  const blob = await new Promise<Blob | null>((done) => canvas.toBlob(done, "image/jpeg", 0.88));
  if (!blob) throw new Error("Không xử lý được ảnh này. Hãy thử lại");
  return new File([blob], name, { type: "image/jpeg" });
}
