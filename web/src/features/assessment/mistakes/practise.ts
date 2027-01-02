"use client";
import { useRouter } from "next/navigation";
import { useAction } from "@/components/common";
import { api } from "@/lib/api";
import { practiceNews } from "./news";
import type { MistakePractice } from "@/types/api";

export const MAX_PRACTICE = 20;

/** Starts a session with these questions. Nothing to say: goes there at once; else told is called with the news and where to go. */
export function usePractise(told: (news: string, href: string) => void) {
  const router = useRouter();
  const act = useAction();
  const start = (keys: string[]) => act.run(async () => {
    const made = await api<MistakePractice>("/v1/assessments/mistakes/practice", { method: "POST", body: { keys } });
    const href = `/learner/practice/${made.sessionId}`, news = practiceNews(made);
    if (news) told(news, href);
    else router.push(href);
  });
  return { start, pending: act.pending, error: act.error };
}
