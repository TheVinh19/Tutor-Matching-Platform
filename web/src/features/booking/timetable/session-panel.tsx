"use client";
import Link from "next/link";
import { Avatar } from "@/components/avatar";
import { Modal } from "@/components/modal";
import { avatarSrc } from "@/features/booking/course-card";
import { SessionActions, SessionInfo, sessionPath } from "@/features/booking/plan/session-actions";
import type { Role } from "@/features/booking/plan/session-state";
import { TravelNote } from "@/features/booking/plan/travel";
import type { PlanCard, Session, SessionMove, SlotChange, TravelLeg } from "@/types/api";
import type { About } from "./session-block";

/** One session of the calendar: who, when, and what can be done, by the same rules as everywhere else. */
export function SessionPanel({ session: s, plan, about, role, now, moves, changes, legs, onChange, onClose }: {
  session: Session | null; plan?: PlanCard; about: About | null; role: Role; now: number; moves: SessionMove[]; changes: SlotChange[]; legs: TravelLeg[]; onChange: () => void; onClose: () => void;
}) {
  const base = role === "TUTOR" ? "/tutor" : "/learner";
  return (
    <Modal title={about?.subject ?? "Buổi học"} open={s !== null} onClose={onClose}>
      {s && (
        <div className="grid grid-cols-[minmax(0,1fr)] gap-4">
          <p className="flex items-center gap-3 font-medium">
            <Avatar name={plan?.partner.learner?.studentName ?? plan?.partner.name} src={plan && avatarSrc(plan)} />
            <span className="wrap-anywhere">{about?.person}</span>
          </p>
          <SessionInfo session={s} role={role} now={now} moves={moves} changes={changes} />
          <TravelNote legs={legs.filter((l) => l.sessionId === s.id)} />
          <SessionActions session={s} role={role} now={now} moves={moves} changes={changes} onChange={onChange} />
          <div className="flex flex-wrap gap-x-5 gap-y-1">
          {s.status !== "HELD" && <Link href={sessionPath(s.id, role)} className="max-md:tap w-fit text-sm font-medium text-primary hover:underline">Mở buổi học</Link>}
          <Link href={s.status === "HELD" ? `${base}/plans/${s.planId}` : `${base}/plans/${s.planId}?session=${s.id}`} className="max-md:tap w-fit text-sm font-medium text-primary hover:underline">
            {s.status === "HELD" ? "Xem kế hoạch đang chờ" : role === "TUTOR" ? "Xem trong lớp học" : "Xem trong khóa học"}
          </Link>
          </div>
        </div>
      )}
    </Modal>
  );
}
