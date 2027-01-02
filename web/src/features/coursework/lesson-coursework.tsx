"use client";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { CLOSED_PLAN } from "@/config/labels";
import { personOf } from "@/features/booking/courses";
import type { Role } from "@/features/booking/plan/session-state";
import type { PlanPage, Session } from "@/types/api";
import { ClassHomework, EarlierHomework } from "./homework/homework-lists";
import { LearnerLessonCard } from "./lessons/learner-lesson";
import { LessonPlanCard } from "./lessons/session-lesson";
import { ClassMaterials } from "./materials/class-materials";

/** Plan, materials and homework of one lesson. Every part loads on its own, so none of them can hold up the report or the payment. */
export function LessonCoursework({ session: s, plan, role }: { session: Session; plan: PlanPage | null; role: Role }) {
  const closed = !!plan && CLOSED_PLAN.includes(plan.plan.status);
  return (
    <>
      {role === "TUTOR" ? <LessonPlanCard sessionId={s.id} planId={s.planId} /> : <LearnerLessonCard sessionId={s.id} />}
      {plan && (
        <>
          <Card>
            <CardHeader><CardTitle><h2>Tài liệu của buổi</h2></CardTitle></CardHeader>
            <CardContent><ClassMaterials planId={s.planId} sessionId={s.id} role={role} name={plan.partner ? personOf(plan.partner, role) : "Lớp"} closed={closed} /></CardContent>
          </Card>
          <Card>
            <CardHeader><CardTitle><h2>Bài tập của buổi</h2></CardTitle></CardHeader>
            <CardContent className="grid grid-cols-[minmax(0,1fr)] gap-5"><ClassHomework planId={s.planId} sessionId={s.id} role={role} closed={closed} /><EarlierHomework planId={s.planId} sessionId={s.id} role={role} /></CardContent>
          </Card>
        </>
      )}
    </>
  );
}
