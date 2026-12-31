import { MODE_LABEL } from "../../../config/labels.ts";
import { byStart, movedFrom } from "./schedule.ts";
import { UNSETTLED } from "./session-state.ts";
import type { Session, SessionMove, SessionStatus } from "@/types/api";

/** was: the time before the first move. old: startAt no longer stands and there is no new time yet. */
export type Exception = { session: Session; was: string | null; old: boolean; mode: string | null };

const ODD: SessionStatus[] = [...UNSETTLED, "DISPUTED", "TUTOR_ABSENT_REPORTED", "LEARNER_ABSENT_PENDING", "LEARNER_ABSENT", "FAILED_TUTOR", "CANCELLED", "RELEASED", "FORFEITED", "PARTIAL_REFUND"];

/** Sessions that do not go by the weekly schedule, each once however many reasons it has. */
export function exceptionsOf(sessions: readonly Session[], moves: readonly SessionMove[], mode: Session["mode"]): Exception[] {
  const from = movedFrom(sessions, moves);
  return byStart(sessions).filter((s) => from.has(s.id) || s.mode !== mode || ODD.includes(s.status)).map((s) => ({
    session: s, was: from.get(s.id) ?? null, old: UNSETTLED.includes(s.status), mode: s.mode === mode ? null : MODE_LABEL[s.mode],
  }));
}
