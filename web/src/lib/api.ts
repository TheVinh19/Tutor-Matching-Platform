/** Error body from the backend: {code,message,details,requestId}. */
export class ApiError extends Error {
  status: number;
  code: string;
  details?: unknown;
  constructor(status: number, code: string, message: string, details?: unknown) {
    super(message);
    this.status = status;
    this.code = code;
    this.details = details;
  }
}

function parsed(text: string): unknown {
  try { return JSON.parse(text); } catch { return null; }
}

let pageAccount: string | null = null;
/** Whose page this is. Another tab may sign in as someone else: /bff then refuses what this page still sends, instead of saving it for them. */
export const setPageAccount = (accountId: string) => { pageAccount = accountId; };
const whose = (): Record<string, string> => (pageAccount ? { "X-Page-Account": pageAccount } : {});

/** Calls the gateway through the /bff proxy. path starts with /v1/... A body of URLSearchParams goes as a form, for a search with a place that must stay out of the URL. */
export async function api<T = unknown>(path: string, init?: { method?: string; body?: unknown; signal?: AbortSignal }): Promise<T> {
  return answer<T>(await fetch(`/bff${path}`, {
    method: init?.method ?? "GET",
    signal: init?.signal,
    headers: { ...whose(), ...(init?.body !== undefined && !(init.body instanceof URLSearchParams) && { "Content-Type": "application/json" }) },
    body: init?.body === undefined || init.body instanceof URLSearchParams ? init?.body : JSON.stringify(init.body),
  }));
}

/** Where the browser loads a picture the API named, such as a tutor's avatarUrl. */
export const mediaSrc = (url?: string | null) => (url ? `/bff${url}` : null);

/** Like api(), for a form with a file: the browser writes the Content-Type, with the boundary. */
export async function upload<T = unknown>(path: string, form: FormData, method: "POST" | "PUT" = "POST"): Promise<T> {
  return answer<T>(await fetch(`/bff${path}`, { method, body: form, headers: whose() }));
}

/** upload(), telling how much has been sent: fetch cannot. 100 means sent, the server still has to look at it. */
export function uploadWithProgress<T = unknown>(path: string, form: FormData, onProgress: (percent: number) => void, signal?: AbortSignal): Promise<T> {
  return new Promise<Response>((resolve, reject) => {
    const request = new XMLHttpRequest();
    request.open("POST", `/bff${path}`);
    for (const [name, value] of Object.entries(whose())) request.setRequestHeader(name, value);
    request.upload.onprogress = (e) => { if (e.lengthComputable) onProgress(Math.round((e.loaded / e.total) * 100)); };
    request.onload = () => resolve(new Response(request.status === 204 ? null : request.responseText, { status: request.status }));
    request.onerror = () => reject(new TypeError("Mất kết nối khi gửi tệp"));
    request.onabort = () => reject(new DOMException("Đã hủy", "AbortError"));
    signal?.addEventListener("abort", () => request.abort(), { once: true });
    request.send(form);
  }).then((r) => answer<T>(r));
}

async function answer<T>(response: Response): Promise<T> {
  if (response.status === 204) return undefined as T;
  // Breaking off on the way is a lost connection, not an empty answer. An error is known by its status even so.
  const text = await response.text().catch((e) => {
    if (response.ok) throw e;
    return "";
  });
  const data = parsed(text) as { code?: string; message?: string; details?: unknown } | null;
  if (!response.ok) {
    if (response.status === 401 && typeof window !== "undefined" && !window.location.pathname.startsWith("/login")) {
      window.location.href = `/login?next=${encodeURIComponent(window.location.pathname + window.location.search)}`;
    }
    if (data?.code === "ACCOUNT_CHANGED" && typeof window !== "undefined") window.location.reload();
    throw new ApiError(response.status, data?.code ?? `HTTP_${response.status}`, data?.message ?? "Có lỗi xảy ra", data?.details);
  }
  return data as T;
}

/** e, with what was saved before it said first. */
export const partlySaved = (said: string, e: unknown) => (e instanceof ApiError ? new ApiError(e.status, e.code, said + e.message, e.details) : new Error(`${said}mất kết nối tới Lumi.`));

const dateTime = new Intl.DateTimeFormat("vi-VN", {
  timeZone: "Asia/Ho_Chi_Minh", weekday: "short", day: "2-digit", month: "2-digit", hour: "2-digit", minute: "2-digit",
});
const dateOnly = new Intl.DateTimeFormat("vi-VN", { timeZone: "Asia/Ho_Chi_Minh", day: "2-digit", month: "2-digit", year: "numeric" });

export const fmtDateTime = (iso?: string | null) => (iso ? dateTime.format(new Date(iso)) : "—");
export const fmtDate = (iso?: string | null) => (iso ? dateOnly.format(new Date(iso)) : "—");
export const fmtTime = (t: string) => t.slice(0, 5);
const clock = new Intl.DateTimeFormat("vi-VN", { timeZone: "Asia/Ho_Chi_Minh", hour: "2-digit", minute: "2-digit" });
/** "10:00" from an ISO instant, in Vietnam time. */
export const fmtClock = (iso: string) => clock.format(new Date(iso));
const money = new Intl.NumberFormat("vi-VN");
/** A score out of 10 or a percentage: "8,33" */
export const fmtScore = (n?: number | null) => (n === null || n === undefined ? "—" : money.format(n));
/** "1.200.000đ" */
export const fmtMoney = (n?: number | null) => (n === null || n === undefined ? "—" : `${money.format(n)}đ`);
/** " (27,20 USD)" after an amount paid through PayPal, else nothing. */
export const fmtUsd = (n: number | null) => (n === null ? "" : ` (${n.toLocaleString("vi-VN", { minimumFractionDigits: 2 })} USD)`);
/** "12/2026" from a month's first day ("2026-12-01"). */
export const fmtMonth = (date: string) => `${date.slice(5, 7)}/${date.slice(0, 4)}`;
