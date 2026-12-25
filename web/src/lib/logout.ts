import { forget } from "./keep.ts";

/**
 * Signs out, removes the unsaved work of this account from the browser and goes to the front page. Rejects when the server has not confirmed:
 * the person is still signed in then and keeps everything.
 */
export async function logout(accountId: string) {
  const response = await fetch("/auth/logout", { method: "POST" }).catch(() => null);
  if (!response?.ok) throw new Error("Chưa đăng xuất được, bạn vẫn đang đăng nhập. Kiểm tra kết nối rồi thử lại");
  window.addEventListener("pagehide", () => forget(accountId)); // last of all: until then the page may still store something
  window.location.href = "/";
}
