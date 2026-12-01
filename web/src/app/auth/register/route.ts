import { forwardAuth } from "@/lib/auth-route";

export async function POST(request: Request) {
  const upstream = await forwardAuth(request, "register");
  const data = await upstream.json().catch(() => ({}));
  return Response.json(upstream.ok ? { email: data.email } : data, { status: upstream.status });
}
