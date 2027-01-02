/** Long side of a page that is handed in: handwriting of 5 mm on A4 stays about 37 dots high. */
export const LONGEST = 2200;

/** The size of a page after turning it by quarter turns, no side longer than the limit. */
export function pageSize(width: number, height: number, turns: number) {
  const scale = Math.min(1, LONGEST / Math.max(width, height));
  const [w, h] = [Math.round(width * scale), Math.round(height * scale)];
  return turns % 2 ? { w, h, width: h, height: w } : { w, h, width: w, height: h };
}

/** A photo drawn anew: upright, turned clockwise, no larger than needed, and without where and when it was taken. Anything else stays as it is. */
export async function toUpload(file: File, turns: 0 | 1 | 2 | 3 = 0): Promise<File> {
  if (!file.type.startsWith("image/")) return file;
  let bitmap: ImageBitmap;
  try { bitmap = await createImageBitmap(file, { imageOrientation: "from-image" }); } catch { throw new Error("Không đọc được ảnh này. Hãy chụp lại hoặc chọn ảnh JPG, PNG"); }
  const { w, h, width, height } = pageSize(bitmap.width, bitmap.height, turns);
  const canvas = Object.assign(document.createElement("canvas"), { width, height });
  const pen = canvas.getContext("2d")!;
  pen.fillStyle = "#fff"; // a transparent PNG would turn black
  pen.fillRect(0, 0, width, height);
  pen.translate(width / 2, height / 2);
  pen.rotate((turns * Math.PI) / 2);
  pen.drawImage(bitmap, -w / 2, -h / 2, w, h);
  bitmap.close();
  const blob = await new Promise<Blob | null>((done) => canvas.toBlob(done, "image/jpeg", 0.85));
  if (!blob) throw new Error("Không xử lý được ảnh này. Hãy thử ảnh khác");
  return new File([blob], file.name.replace(/\.[^.]*$/, "") + ".jpg", { type: "image/jpeg" });
}
