"use client";
import { useRouter } from "next/navigation";
import { useEffect } from "react";
import { ErrorBox } from "@/components/common";
import { useLoad } from "@/hooks/use-load";
import type { Session } from "@/types/api";

/** The address of one session: goes on to it inside its period. Notices about a session name only the session. */
export function SessionLink({ id, base }: { id: string; base: "/learner" | "/tutor" }) {
  const { data, error, reload } = useLoad<Session>(`/v1/bookings/sessions/${id}`);
  const router = useRouter();
  useEffect(() => { if (data) router.replace(`${base}/plans/${data.planId}?session=${id}`); }, [data, base, id, router]);
  return error ? <ErrorBox error={error} onRetry={reload} /> : <p role="status" className="text-muted-foreground">Đang mở buổi học…</p>;
}
