import type { EvidenceKind, ProfileExtras, ReviewStatus, SubjectLevel } from "@/types/api";

export const subjectKey = (s: SubjectLevel) => `${s.subjectCode}|${s.levelCode}`;

export type SubjectGroup<T extends SubjectLevel> = { key: string; subjectCode: string; levelCodes: string[]; first: T };

/** One group per subject; with review statuses, the levels of a subject that share a status (reviewed and decided together). */
export function groupSubjects<T extends SubjectLevel & { status?: ReviewStatus }>(subjects: T[]): SubjectGroup<T>[] {
  const groups = new Map<string, SubjectGroup<T>>();
  for (const s of subjects) {
    const key = `${s.subjectCode}|${s.status ?? ""}`;
    const group = groups.get(key);
    if (group) group.levelCodes.push(s.levelCode);
    else groups.set(key, { key, subjectCode: s.subjectCode, levelCodes: [s.levelCode], first: s });
  }
  return [...groups.values()];
}

/**
 * Everything an admin reviews, gathered per subject. Evidence shared by several subjects is listed under each of them,
 * but its one decision belongs to the first (decidedUnder). "other" holds what belongs to no declared subject.
 */
export function reviewBySubject({ subjects, evidence, videos }: ProfileExtras) {
  const codes = [...new Set(subjects.map((s) => s.subjectCode))];
  const owned = evidence.map((e) => ({ ...e, decidedUnder: codes.find((c) => e.subjectCodes.includes(c)) }));
  return {
    subjects: codes.map((subjectCode) => ({
      subjectCode,
      groups: groupSubjects(subjects.filter((s) => s.subjectCode === subjectCode)),
      evidence: owned.filter((e) => e.subjectCodes.includes(subjectCode)),
      videos: videos.filter((v) => v.subjectCode === subjectCode),
    })),
    other: {
      evidence: owned.filter((e) => !e.decidedUnder),
      videos: videos.filter((v) => !v.subjectCode || !codes.includes(v.subjectCode)),
    },
  };
}

/** Approved subjects that still lack approved evidence of some kind; the backend refuses rank 2 entry until there are none. */
export function rank2Gaps({ subjects, evidence }: ProfileExtras): { subjectCode: string; missing: EvidenceKind[] }[] {
  const codes = [...new Set(subjects.filter((s) => s.status === "APPROVED").map((s) => s.subjectCode))];
  return codes.map((subjectCode) => ({
    subjectCode,
    missing: (["DEGREE", "EXPERIENCE"] as const).filter((kind) =>
      !evidence.some((e) => e.status === "APPROVED" && e.kind === kind && e.subjectCodes.includes(subjectCode))),
  })).filter((g) => g.missing.length > 0);
}
