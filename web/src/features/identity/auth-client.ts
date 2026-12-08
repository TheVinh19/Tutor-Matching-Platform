import { ApiError } from "@/lib/api";

export async function postAuth<T>(path: string, body: object): Promise<T> {
  const response = await fetch(path, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify(body),
  });
  const data = await response.json().catch(() => null);
  if (!response.ok) {
    throw new ApiError(response.status, data?.code ?? `HTTP_${response.status}`,
      data?.message ?? "Không thực hiện được yêu cầu. Vui lòng thử lại.", data?.details);
  }
  return data as T;
}

export function emailPage(path: "/verify-email" | "/reset-password", email: string) {
  return `${path}?${new URLSearchParams({ email })}`;
}
