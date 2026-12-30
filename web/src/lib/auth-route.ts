import { NextResponse } from "next/server";
import { GATEWAY_URL, HOME_BY_ROLE, SESSION_COOKIE, type Role } from "@/lib/session";

type SessionPath = "login" | "google" | "facebook" | "verify-email";

export async function forwardAuth(request: Request, identityPath: SessionPath | "register") {
  if (request.headers.get("content-type")?.split(";")[0].trim().toLowerCase() !== "application/json") {
    return NextResponse.json({ code: "JSON_REQUIRED", message: "Yêu cầu dữ liệu JSON" }, { status: 415 });
  }
  try {
    return await fetch(`${GATEWAY_URL}/api/v1/identity/auth/${identityPath}`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: await request.text(),
      cache: "no-store",
    });
  } catch {
    return NextResponse.json({ code: "GATEWAY_UNAVAILABLE", message: "Không kết nối được máy chủ" }, { status: 503 });
  }
}

/** Keep the JWT in an httpOnly cookie and expose only the role and landing page. */
export async function exchangeForSession(request: Request, identityPath: SessionPath) {
  const upstream = await forwardAuth(request, identityPath);
  const data = await upstream.json().catch(() => ({}));
  if (!upstream.ok) return NextResponse.json(data, { status: upstream.status });

  const role = data.role as Role;
  if (!Object.hasOwn(HOME_BY_ROLE, role) || typeof data.accessToken !== "string" || !data.accessToken
      || !Number.isSafeInteger(data.expiresIn) || data.expiresIn <= 0) {
    return NextResponse.json({ code: "INVALID_SESSION", message: "Máy chủ chưa cấp được phiên đăng nhập" }, { status: 502 });
  }
  const home = identityPath === "verify-email" && role === "TUTOR" ? "/tutor/profile" : HOME_BY_ROLE[role];
  const response = NextResponse.json({ role, home });
  response.cookies.set(SESSION_COOKIE, data.accessToken, {
    httpOnly: true,
    sameSite: "lax",
    secure: process.env.NODE_ENV === "production",
    path: "/",
    maxAge: data.expiresIn,
  });
  return response;
}
