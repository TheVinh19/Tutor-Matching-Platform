import { pdfjs } from "../files/pdf";

const MAX_PAGES = 60;

/** The text of a PDF, read in the browser; empty when its pages are pictures. Stops once there is more than `max`. */
export async function pdfText(data: ArrayBuffer, max: number): Promise<string> {
  const pdf = await pdfjs();
  const task = pdf.getDocument({ data });
  try {
    const doc = await task.promise;
    let text = "";
    for (let no = 1; no <= Math.min(doc.numPages, MAX_PAGES) && text.length <= max; no++) {
      const { items } = await (await doc.getPage(no)).getTextContent();
      text += items.map((i) => ("str" in i ? i.str + (i.hasEOL ? "\n" : "") : "")).join("") + "\n\n";
    }
    return text.trim();
  } catch {
    throw new Error("Tệp PDF bị hỏng hoặc có mật khẩu");
  } finally {
    void task.destroy();
  }
}
