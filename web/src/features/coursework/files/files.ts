import type { StoredFile } from "@/types/api";

const size = new Intl.NumberFormat("vi-VN", { maximumFractionDigits: 1 });
export const fmtSize = (bytes: number) => (bytes < 1024 * 1024 ? `${Math.ceil(bytes / 1024)} KB` : bytes < 1024 ** 3 ? `${size.format(bytes / 1024 ** 2)} MB` : `${size.format(bytes / 1024 ** 3)} GB`);

export const MAX_FILE = 10 * 1024 * 1024;
export const ACCEPT = ".pdf,.jpg,.jpeg,.png,.docx,.pptx";

export const canPreview = (f: Pick<StoredFile, "mime">) => f.mime.startsWith("image/") || f.mime === "application/pdf";

/** share: the place in a class the file is opened from; a learner needs it to download. */
export const fileSrc = (id: string, share?: string) => `/bff/v1/coursework/files/${id}${share ? `?share=${share}` : ""}`;
export const downloadSrc = (id: string, share?: string) => `/bff/v1/coursework/files/${id}/download${share ? `?share=${share}` : ""}`;

/** "youtube.com" of a link, so nobody opens one without knowing where it goes. */
export function hostOf(url: string) {
  try { return new URL(url).hostname.replace(/^www\./, ""); } catch { return url; }
}
