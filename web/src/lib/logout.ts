import { forget } from "./keep.ts";

/** Rejects when the server has not confirmed: the person is still signed in then. */
export async function signOut() {
  const response = await fetch("/auth/logout", { method: "POST" }).catch(() => null);
  if (!response?.ok) throw new Error("Chưa đăng xuất được, bạn vẫn đang đăng nhập. Kiểm tra kết nối rồi thử lại");
}

/** Signs out, removes the unsaved work of this account from the browser and goes to another page. Keeps everything when signing out fails. */
export async function logout(accountId: string, to = "/") {
  await signOut();
  window.addEventListener("pagehide", () => forget(accountId)); // last of all: until then the page may still store something
  window.location.href = to;
}
