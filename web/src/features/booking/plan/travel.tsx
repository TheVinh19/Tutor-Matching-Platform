"use client";
import { useEffect, useState } from "react";
import { Route } from "lucide-react";
import { api, fmtClock } from "@/lib/api";
import { dayText } from "@/lib/week";
import type { TravelLeg } from "@/types/api";

const SHOWN = 3;

/** For the tutor, before they agree to a time or a place. An estimate that only warns. legs: null while it is asked, "failed" when it could not be. */
export function TravelNote({ legs }: { legs: TravelLeg[] | null | "failed" }) {
  if (legs === "failed") return <p className="text-sm text-muted-foreground">Chưa ước tính được thời gian di chuyển. Hãy tự xem lại các buổi liền kề.</p>;
  if (!legs?.length) return null;
  const tight = legs.filter((l) => l.verdict === "TIGHT");
  const unknown = legs.length - tight.length;
  return (
    <div role="status" className="grid gap-1.5 rounded-lg bg-warning-soft p-3 text-sm text-warning">
      <p className="flex items-center gap-2 font-medium"><Route className="size-4 shrink-0" aria-hidden /> {tight.length ? "Có thể không kịp di chuyển" : "Chưa ước tính được thời gian di chuyển"}</p>
      {tight.length > 0 && (
        <ul className="list-disc pl-5">
          {tight.slice(0, SHOWN).map((l) => <li key={l.startAt + l.otherStart}>{dayText(l.startAt)}: buổi {fmtClock(l.startAt)} và buổi {fmtClock(l.otherStart)} cách nhau {l.gapMinutes} phút, đi khoảng {l.needMinutes} phút.</li>)}
          {tight.length > SHOWN && <li>Và {tight.length - SHOWN} lần khác.</li>}
        </ul>
      )}
      {unknown > 0 && <p>{unknown} lần có buổi khác trong ngày mà không ước tính được, vì một buổi học online hoặc thiếu địa điểm.</p>}
      <p>Chỉ là ước tính theo đường thẳng, chưa tính tắc đường. Bạn vẫn tự quyết định.</p>
    </div>
  );
}

/** Asks anew when the path or the body (JSON) changes. path null: nothing to ask. */
export function useTravel(path: string | null, body?: string) {
  const [legs, setLegs] = useState<TravelLeg[] | null | "failed">(null);
  useEffect(() => {
    setLegs(null);
    if (!path) return;
    let gone = false;
    api<TravelLeg[]>(path, body === undefined ? undefined : { method: "POST", body: JSON.parse(body) as unknown })
      .then((found) => { if (!gone) setLegs(found); }, () => { if (!gone) setLegs("failed"); });
    return () => { gone = true; };
  }, [path, body]);
  return legs;
}
