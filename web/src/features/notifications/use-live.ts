"use client";
import { useLoad } from "@/hooks/use-load";
import { useNow } from "@/hooks/use-now";
import { personOf } from "@/features/booking/courses";
import { useMyPlans } from "@/features/booking/use-my-plans";
import type { Role } from "@/features/booking/plan/session-state";
import { useCatalog } from "@/features/tutors/catalog";
import type { ExamView, GradingQueue, LearnerHomeworkRow, MyTicket, PlaceChange, Plan, Session, SlotChange } from "@/types/api";
import { liveTodos, type Live } from "./todos";

/** How things stand now, and what waits for this person because of it. A notice only tells how they stood when it was sent. */
export function useLive(role: Role) {
  const plans = useMyPlans(role);
  const sessions = useLoad<Session[]>("/v1/bookings/sessions/me?from=2000-01-01&to=2100-01-01");
  const changes = useLoad<SlotChange[]>("/v1/bookings/slot-changes/me");
  const places = useLoad<PlaceChange[]>("/v1/bookings/place-changes/me");
  const tickets = useLoad<MyTicket[]>("/v1/care/tickets/me");
  const exams = useLoad<ExamView[]>(role === "TUTOR" ? "/v1/assessments/exams/to-grade" : "/v1/assessments/exams/me");
  const homework = useLoad<LearnerHomeworkRow[]>(role === "LEARNER" ? "/v1/coursework/homework" : null);
  const toGrade = useLoad<GradingQueue>(role === "TUTOR" ? "/v1/coursework/grading" : null);
  const { subjectLevel } = useCatalog();
  const now = useNow();
  const live: Live | null = plans.data && sessions.data && changes.data
    ? { plans: plans.data, sessions: sessions.data, changes: changes.data, moves: places.data ?? [], tickets: tickets.data ?? [], exams: exams.data ?? [], homework: homework.data ?? [], toGrade: toGrade.data?.items ?? [] } : null;
  /** "Toán THCS với Trần Thị Bình", for a tutor "Toán THCS của Phạm Hà · lớp 7". */
  const name = (p: Plan) => {
    const partner = plans.data?.find((x) => x.id === p.id)?.partner;
    return partner?.name ? `${subjectLevel(p)} ${role === "TUTOR" ? "của" : "với"} ${personOf(partner, role)}` : subjectLevel(p);
  };
  const all = [plans, sessions, changes, places, tickets, exams, homework, toGrade];
  return {
    plans, sessions, changes, live, now, name,
    todos: live && liveTodos(live, role, now, name),
    error: all.find((x) => x.error)?.error ?? null,
    reload: () => { for (const x of all) void x.reload(); },
  };
}
