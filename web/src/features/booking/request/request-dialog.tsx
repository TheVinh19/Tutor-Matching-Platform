"use client";
import { useEffect, useRef } from "react";
import Link from "next/link";
import { Dialog } from "@base-ui/react/dialog";
import { Check, CircleCheck, X } from "lucide-react";
import { Avatar } from "@/components/avatar";
import { Button, buttonVariants } from "@/components/ui/button";
import { MODE_LABEL } from "@/config/labels";
import { fmtDate, mediaSrc } from "@/lib/api";
import { cn } from "@/lib/utils";
import type { PublicTutor } from "@/types/api";
import type { Tuition } from "./fee";
import { byDay, problem, slotText, type RequestFlow, type RequestState, type Step } from "./request-flow";
import { StepPlan } from "./step-plan";
import { StepReview, useTutorSees } from "./step-review";
import { SlotProgress, StepSlots } from "./step-slots";
import { StepSubject, type Names } from "./step-subject";

/** [name in the stepper, title of the step] */
const NEW = {
  steps: { 1: ["Môn học", "Bạn muốn học gì?"], 2: ["Kế hoạch học", "Lên kế hoạch học tập"], 3: ["Chọn lịch", "Chọn lịch học"], 4: ["Xác nhận", "Kiểm tra và gửi yêu cầu"] },
  about: "Đặt lịch học với", nav: "Các bước đặt lịch", send: "Gửi yêu cầu học", sent: "Đã gửi yêu cầu học", view: "Xem yêu cầu của tôi",
};
const RENEW: typeof NEW = {
  steps: { ...NEW.steps, 2: ["Kế hoạch gia hạn", "Kế hoạch gia hạn"], 3: ["Chọn lịch học", "Chọn lịch học"], 4: ["Xác nhận gia hạn", "Xác nhận gia hạn"] },
  about: "Gia hạn kỳ học với", nav: "Các bước gia hạn", send: "Gửi yêu cầu gia hạn", sent: "Đã gửi yêu cầu gia hạn", view: "Xem yêu cầu gia hạn",
};

type Props = { tutor: PublicTutor; names: Names; tuition: Tuition; state: RequestState; flow: RequestFlow };

/** Four steps in one dialog, three for a renewal; the whole screen below 768px, wider for the calendar. The draft lives in the flow, so closing loses nothing. */
export function RequestDialog({ opener, ...props }: Props & { opener: React.RefObject<HTMLButtonElement | null> }) {
  const { state, flow } = props;
  return (
    <Dialog.Root open={state.open} onOpenChange={(open) => { if (!open) flow.close(); }}>
      <Dialog.Portal>
        <Dialog.Backdrop className="fixed inset-0 z-40 bg-navy/60 transition-opacity duration-200 data-ending-style:opacity-0 data-starting-style:opacity-0" />
        {/* Named, because the step title takes the focus before Base UI notes where it was. */}
        <Dialog.Popup finalFocus={opener} className={cn(
          "fixed inset-0 z-50 flex flex-col overflow-hidden bg-white outline-none transition-[opacity,scale,max-width] duration-200 data-ending-style:opacity-0 data-starting-style:opacity-0 motion-reduce:transition-none",
          "md:inset-auto md:top-1/2 md:left-1/2 md:max-h-[calc(100dvh-2rem)] md:w-[calc(100%-2rem)] md:-translate-x-1/2 md:-translate-y-1/2 md:rounded-2xl md:shadow-[0_12px_40px_rgb(29_59_83/0.25)] md:data-ending-style:scale-95 md:data-starting-style:scale-95",
          state.step === 3 && !state.sent ? "md:max-w-[1080px]" : "md:max-w-2xl")}>
          <Content {...props} />
        </Dialog.Popup>
      </Dialog.Portal>
    </Dialog.Root>
  );
}

function Content({ tutor, names, tuition, state, flow }: Props) {
  const text = flow.renew ? RENEW : NEW;
  const { step, draft, sent, sending } = state;
  const heading = useRef<HTMLHeadingElement>(null);
  const body = useRef<HTMLDivElement>(null);
  const done = sent !== null;
  const sees = useTutorSees(step === 4 && !done);
  // A new step starts at its top, and a screen reader hears its title.
  useEffect(() => {
    body.current?.scrollTo(0, 0);
    heading.current?.focus({ preventScroll: true });
  }, [step, done]);
  const complaint = state.error ?? (state.warned ? problem(step, state, flow.earliest()) : null);

  return (
    <>
      <header className="grid shrink-0 gap-3 border-b px-4 py-3 md:px-6 md:py-4">
        <div className="flex items-center gap-3">
          <Avatar name={tutor.fullName} src={mediaSrc(tutor.avatarUrl)} />
          <Dialog.Title className="min-w-0 flex-1">
            <span className="block text-xs text-muted-foreground">{text.about}</span>
            <span className="block truncate font-semibold text-heading">{tutor.fullName}</span>
          </Dialog.Title>
          <Dialog.Close aria-label="Đóng"
            className="flex size-10 shrink-0 items-center justify-center rounded-full text-heading hover:bg-muted focus-visible:ring-2 focus-visible:ring-ring focus-visible:outline-none">
            <X className="size-5" aria-hidden />
          </Dialog.Close>
        </div>
        {!done && <Stepper text={text} state={state} flow={flow} />}
      </header>
      {!done && step === 3 && <SlotProgress state={state} flow={flow} />}

      <div ref={body} className="min-h-0 flex-1 scroll-pt-10 overflow-y-auto overscroll-contain px-4 py-5 md:px-6">
        {sent ? (
          <div className="grid justify-items-center gap-4 py-4 text-center">
            <CircleCheck className="size-14 text-success" aria-hidden />
            <h2 ref={heading} tabIndex={-1} className="text-xl font-semibold text-heading outline-none">{text.sent}</h2>
            <p className="max-w-md text-sm">
              {tutor.fullName} sẽ nhận hoặc từ chối các buổi bạn chọn. Khi gia sư nhận, Lumi báo cho bạn và giữ lịch tối đa 24 giờ để bạn thanh toán.
            </p>
            <div className="w-full max-w-md rounded-xl bg-muted p-4 text-left text-sm">
              <p className="font-semibold text-heading">
                {sent.draft.subject && `${names.subject(sent.draft.subject.subjectCode)} · ${names.level(sent.draft.subject.levelCode)}`}{sent.draft.mode && `, ${MODE_LABEL[sent.draft.mode]}`}
              </p>
              <p className="mt-1">{sent.draft.perWeek} buổi mỗi tuần trong {sent.draft.weeks} tuần, từ {fmtDate(sent.draft.startDate)}</p>
              <ul className="mt-1 tabular-nums">{byDay(sent.draft.picked).map((b) => <li key={b.dayOfWeek}>{slotText(b)}</li>)}</ul>
            </div>
          </div>
        ) : (
          <div key={step} className="animate-in duration-200 fade-in slide-in-from-right-2 motion-reduce:animate-none">
            {/* The calendar needs the height, and the count above it already says what to do. */}
            <h2 ref={heading} tabIndex={-1} className={step === 3 ? "sr-only" : "mb-4 text-xl font-semibold text-heading outline-none"}>{text.steps[step][1]}</h2>
            {step === 1 && <StepSubject tutor={tutor} names={names} tuition={tuition} draft={draft} warned={state.warned} choose={flow.choose} />}
            {step === 2 && <StepPlan tutor={tutor} names={names} tuition={tuition} state={state} flow={flow} />}
            {step === 3 && <StepSlots state={state} flow={flow} />}
            {step === 4 && <StepReview tutor={tutor} names={names} tuition={tuition} draft={draft} sending={sending} flow={flow} sees={sees} />}
          </div>
        )}
      </div>

      <footer className="grid shrink-0 gap-2 border-t px-4 pt-3 pb-[max(env(safe-area-inset-bottom),0.75rem)] md:px-6">
        <p role="alert" className="text-sm font-medium text-destructive empty:hidden">{!done && complaint}</p>
        {sent ? (
          <div className="flex gap-3 *:flex-1 md:justify-end md:*:flex-none">
            <Dialog.Close className={cn(buttonVariants({ variant: "outline", size: "lg" }))}>Đóng</Dialog.Close>
            <Link href={`/learner/plans/${sent.planId}`} className={buttonVariants({ size: "lg" })}>{text.view}</Link>
          </div>
        ) : (
          <div className="flex justify-between gap-3 max-md:*:flex-1">
            {step > flow.first && <Button variant="outline" size="lg" disabled={sending} onClick={() => flow.go((step - 1) as Step)}>Quay lại</Button>}
            {step < 4 ? <Button size="lg" className="md:ml-auto" onClick={flow.next}>Tiếp tục</Button>
              : <Button size="lg" className="md:ml-auto" disabled={sending || !sees.ready} onClick={() => void flow.submit()}>{sending ? "Đang gửi…" : text.send}</Button>}
          </div>
        )}
      </footer>
    </>
  );
}

function Stepper({ text, state, flow }: { text: typeof NEW; state: RequestState; flow: RequestFlow }) {
  const steps = ([1, 2, 3, 4] as const).filter((n) => n >= flow.first);
  return (
    <nav aria-label={text.nav}>
      <ol className="flex items-center gap-2">
        {steps.map((n, i) => {
          const [label] = text.steps[n];
          const current = n === state.step;
          const done = !current && n < 4 && n <= state.reached && problem(n, state, flow.earliest()) === null;
          return (
            <li key={label} className={cn("flex items-center gap-2", n < 4 && "flex-1")}>
              <button type="button" disabled={n > state.reached || state.sending} aria-current={current ? "step" : undefined} onClick={() => flow.go(n)}
                aria-label={`Bước ${i + 1}: ${label}${done ? ", đã xong" : ""}`}
                className="flex min-h-9 items-center gap-2 rounded-lg text-sm outline-none focus-visible:ring-3 focus-visible:ring-ring/50 disabled:cursor-default">
                <span className={cn("grid size-7 shrink-0 place-items-center rounded-full border text-xs font-semibold",
                  current ? "border-primary bg-primary text-primary-foreground" : done ? "border-primary bg-accent text-primary" : "border-input text-muted-foreground")}>
                  {done ? <Check className="size-4" aria-hidden /> : i + 1}
                </span>
                <span className={cn("whitespace-nowrap", current ? "font-semibold text-heading" : "text-muted-foreground max-md:hidden")}>{label}</span>
              </button>
              {n < 4 && <span className={cn("h-px min-w-2 flex-1", done ? "bg-primary" : "bg-border")} aria-hidden />}
            </li>
          );
        })}
      </ol>
    </nav>
  );
}
