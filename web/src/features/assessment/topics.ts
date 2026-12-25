"use client";
import { useLoad } from "@/hooks/use-load";
import type { Topic } from "@/types/api";

/** Active topics of a subject and level; nothing is loaded until both are chosen. */
export function useTopics(subjectCode: string, levelCode: string) {
  return useLoad<Topic[]>(subjectCode && levelCode ? `/v1/assessments/topics?${new URLSearchParams({ subject: subjectCode, level: levelCode })}` : null);
}

export const topicLabel = (t: Topic) => (t.grade ? `${t.name} (lớp ${t.grade})` : t.name);
