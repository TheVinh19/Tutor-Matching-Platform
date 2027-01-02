"use client";
import { MathText } from "@/components/math-text";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { useLoad } from "@/hooks/use-load";
import type { LearnerLesson } from "@/types/api";

/** What the learner sees of a plan; the tutor's preview uses the same. */
export function ShownLesson({ lesson }: { lesson: LearnerLesson }) {
  return (
    <div className="grid grid-cols-[minmax(0,1fr)] gap-4 text-sm">
      {lesson.goals.length > 0 && <section className="grid gap-1"><h3 className="font-medium">Mục tiêu</h3><ul className="list-disc pl-5">{lesson.goals.map((g, i) => <li key={i} className="wrap-anywhere">{g}</li>)}</ul></section>}
      {lesson.activities.map((a, i) => <section key={i} className="grid grid-cols-[minmax(0,1fr)] gap-1"><h3 className="font-medium wrap-anywhere">{a.name}</h3>{a.content && <MathText text={a.content} />}</section>)}
    </div>
  );
}

/** Nothing at all until the tutor publishes a part. */
export function LearnerLessonCard({ sessionId }: { sessionId: string }) {
  const { data } = useLoad<{ publishedAt: string | null; lesson: LearnerLesson | null }>(`/v1/coursework/sessions/${sessionId}/lesson/shown`);
  if (!data?.lesson) return null;
  return <Card><CardHeader><CardTitle><h2>Nội dung buổi học</h2></CardTitle></CardHeader><CardContent><ShownLesson lesson={data.lesson} /></CardContent></Card>;
}
