import type { Credential, SubjectLevel } from "@/types/api";

export const subjectKey = (s: SubjectLevel) => `${s.subjectCode}|${s.levelCode}`;

export type SubjectGroup = { subjectCode: string; levelCodes: string[]; credentials: Credential[] };

/** One block per subject; levels are merged only when exactly the same credentials back them. */
export function groupSubjects(subjects: SubjectLevel[], credentials: Credential[]): SubjectGroup[] {
  const groups = new Map<string, SubjectGroup>();
  for (const s of subjects) {
    const own = credentials.filter((c) => c.subjects.some((x) => subjectKey(x) === subjectKey(s)));
    const id = `${s.subjectCode}:${own.map((c) => credentials.indexOf(c)).join()}`;
    const group = groups.get(id);
    if (group) group.levelCodes.push(s.levelCode);
    else groups.set(id, { subjectCode: s.subjectCode, levelCodes: [s.levelCode], credentials: own });
  }
  return [...groups.values()];
}
