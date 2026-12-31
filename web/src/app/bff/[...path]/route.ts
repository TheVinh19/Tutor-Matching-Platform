import { cookies } from "next/headers";
import { decodeSession, GATEWAY_URL, SESSION_COOKIE } from "@/lib/session";

/**
 * Backend-for-frontend: browser calls /bff/v1/..., this adds the Bearer token from the httpOnly cookie
 * and forwards to the gateway /api/v1/... . The cookie is SameSite=Lax, so other sites cannot POST with it.
 */
async function forward(request: Request, { params }: { params: Promise<{ path: string[] }> }) {
  const { path } = await params;
  const url = new URL(request.url);
  const target = `${GATEWAY_URL}/api/${path.map(encodeURIComponent).join("/")}${url.search}`;
  const store = await cookies();
  const token = store.get(SESSION_COOKIE)?.value;
  // Another tab signed in as someone else: this page shows, and would save, what belongs to the account before.
  const page = request.headers.get("x-page-account");
  const session = decodeSession(token);
  if (page && session && session.accountId !== page) {
    return Response.json({ code: "ACCOUNT_CHANGED", message: "Trình duyệt này vừa đăng nhập tài khoản khác. Trang sẽ được tải lại" }, { status: 409 });
  }
  const headers: Record<string, string> = { Accept: "application/json" };
  if (token) headers.Authorization = `Bearer ${token}`;
  const hasBody = !["GET", "HEAD"].includes(request.method);
  if (hasBody) headers["Content-Type"] = request.headers.get("content-type") ?? "application/json";
  try {
    const upstream = await fetch(target, {
      method: request.method,
      headers,
      // Bytes, not text: an uploaded file is binary.
      body: hasBody ? await request.arrayBuffer() : undefined,
      cache: "no-store",
    });
    // The services no longer take this token, such as that of a disabled staff account. Kept, /login would send its owner straight back here.
    if (token && upstream.status === 401) store.delete(SESSION_COOKIE);
    // Bytes, not text: the Excel export is binary. Content-Disposition keeps its file name.
    const out = new Headers({ "Content-Type": upstream.headers.get("content-type") ?? "application/json" });
    for (const name of ["Content-Disposition", "Cache-Control", "X-Content-Type-Options"]) {
      const value = upstream.headers.get(name);
      if (value) out.set(name, value);
    }
    return new Response(upstream.status === 204 ? null : await upstream.arrayBuffer(), { status: upstream.status, headers: out });
  } catch {
    return Response.json({ code: "GATEWAY_UNAVAILABLE", message: "Không kết nối được máy chủ" }, { status: 503 });
  }
}

export { forward as GET, forward as POST, forward as PUT, forward as PATCH, forward as DELETE };
