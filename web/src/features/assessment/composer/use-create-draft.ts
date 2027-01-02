"use client";
import { useRouter } from "next/navigation";
import { useAction } from "@/components/common";
import { api } from "@/lib/api";
import type { DraftView, ExamKind } from "@/types/api";

/** Creates a draft and opens it. */
export function useCreateDraft() {
  const router = useRouter();
  const act = useAction();
  return {
    ...act,
    create: (body: { planId?: string; subjectCode?: string; levelCode?: string; title?: string; kind?: ExamKind; fromDraftId?: string; fromExamId?: string }) =>
      act.run(async () => {
        const { draft } = await api<DraftView>("/v1/assessments/drafts", { method: "POST", body });
        router.push(`/tutor/exams/drafts/${draft.id}`);
      }),
  };
}
