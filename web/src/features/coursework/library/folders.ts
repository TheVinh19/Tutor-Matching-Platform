import type { LibraryFolder } from "@/types/api";

/** From the top down to this folder. */
export function pathOf(folders: readonly LibraryFolder[], id: string | null): LibraryFolder[] {
  const path: LibraryFolder[] = [];
  for (let at = folders.find((f) => f.id === id); at && !path.includes(at); at = folders.find((f) => f.id === at!.parentId)) path.unshift(at);
  return path;
}

/** What lies in the folder itself, in words. */
export const insideOf = (f: Pick<LibraryFolder, "items" | "exams" | "questions">) =>
  [[f.items, "tài liệu"], [f.exams, "đề"], [f.questions, "câu hỏi"]].filter(([n]) => Number(n) > 0).map(([n, what]) => `${n} ${what}`).join(", ");

/** Every folder with its depth, children under their parent. without: a folder that is left out with all that is in it. */
export function folderTree(folders: readonly LibraryFolder[], without?: string): { folder: LibraryFolder; depth: number }[] {
  const under = (parent: string | null, depth: number): { folder: LibraryFolder; depth: number }[] =>
    folders.filter((f) => f.parentId === parent && f.id !== without).flatMap((folder) => [{ folder, depth }, ...under(folder.id, depth + 1)]);
  return under(null, 0);
}
