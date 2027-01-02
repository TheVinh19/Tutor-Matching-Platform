"use client";
import { useCallback, useState } from "react";
import Link from "next/link";
import type { LucideIcon } from "lucide-react";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Textarea } from "@/components/ui/textarea";
import type { Tone } from "@/config/labels";
import { ApiError, fmtDateTime } from "@/lib/api";
import { cn } from "@/lib/utils";

export function PageTitle({ title, description, children }: { title: React.ReactNode; description?: string; children?: React.ReactNode }) {
  return (
    <div className="mb-6 flex flex-wrap items-end justify-between gap-3 *:max-w-full">
      <div className="min-w-0 wrap-anywhere">
        <h1 className="text-2xl font-bold tracking-tight text-heading">{title}</h1>
        {description && <p className="mt-1 text-sm text-muted-foreground">{description}</p>}
      </div>
      {children}
    </div>
  );
}

/** Row of tabs; the caller renders the panel of the chosen one. */
export function TabBar<T extends string>({ tabs, value, onChange }: { tabs: readonly (readonly [T, string])[]; value: T; onChange: (tab: T) => void }) {
  return (
    <div className="mb-4 flex flex-wrap gap-1.5" role="tablist">
      {tabs.map(([key, label]) => (
        <Button key={key} role="tab" aria-selected={value === key} size="sm" variant={value === key ? "default" : "outline"} onClick={() => onChange(key)}>{label}</Button>
      ))}
    </div>
  );
}

export function StatusBadge({ value }: { value: [string, Tone] }) {
  return <Badge variant={value[1]}>{value[0]}</Badge>;
}

// Static class names: Tailwind cannot see classes built at runtime.
const PASTEL = { 1: "bg-pastel-1", 2: "bg-pastel-2", 3: "bg-pastel-3", 4: "bg-pastel-4" } as const;

/** Pastel number tile; with href the whole tile is a link. */
export function StatCard({ label, value, hint, icon: Icon, tone, href }: {
  label: React.ReactNode; value: React.ReactNode; hint?: string; icon: LucideIcon; tone: 1 | 2 | 3 | 4; href?: string;
}) {
  const body = (
    <>
      <span className="flex size-10 shrink-0 items-center justify-center rounded-lg bg-white text-heading"><Icon className="size-5" aria-hidden /></span>
      <span className="grid min-w-0 flex-1 basis-12 gap-0.5 wrap-anywhere">
        <span className="text-2xl font-bold text-heading tabular-nums">{value}</span>
        <span className="text-sm text-heading">{label}</span>
        {hint && <span className="text-xs text-muted-foreground">{hint}</span>}
      </span>
    </>
  );
  const className = cn("flex flex-wrap items-start gap-3 rounded-xl p-4", PASTEL[tone]);
  return href ? (
    <Link href={href} className={cn(className, "ring-1 ring-transparent transition hover:ring-primary/40 focus-visible:ring-2 focus-visible:ring-ring focus-visible:outline-none")}>
      {body}
    </Link>
  ) : <div className={className}>{body}</div>;
}

/** Shows the backend message; for schedule conflicts also lists the clashing sessions. onRetry adds a "Thử lại" button for failed loads. */
export function ErrorBox({ error, onRetry }: { error: ApiError | Error | null; onRetry?: () => void }) {
  if (!error) return null;
  const details = error instanceof ApiError ? error.details : undefined;
  const conflicts = error instanceof ApiError && error.code === "SCHEDULE_CONFLICT" && Array.isArray(details)
    ? (details as { startAt: string; side: string }[]) : [];
  const fields = error instanceof ApiError && error.code === "VALIDATION_FAILED" && Array.isArray(details)
    ? (details as { field: string; message: string }[]) : [];
  const lines = error instanceof ApiError && error.code === "INVALID_CSV" && Array.isArray(details)
    ? (details as { line: number; message: string }[]) : [];
  return (
    <div role="alert" className="rounded-lg border border-destructive/30 bg-destructive/5 px-3 py-2 text-sm text-destructive">
      {error.message}
      {conflicts.length > 0 && (
        <ul className="mt-1 list-disc pl-5">
          {conflicts.slice(0, 5).map((c, i) => (
            <li key={i}>{fmtDateTime(c.startAt)} — trùng lịch {c.side === "TUTOR" ? "gia sư (cần cách 60 phút)" : "Học sinh"}</li>
          ))}
        </ul>
      )}
      {fields.length > 0 && (
        <ul className="mt-1 list-disc pl-5">{fields.map((f) => <li key={f.field}>{f.field}: {f.message}</li>)}</ul>
      )}
      {lines.length > 0 && (
        <ul className="mt-1 max-h-48 list-disc overflow-y-auto pl-5">{lines.map((l, i) => <li key={i}>Dòng {l.line}: {l.message}</li>)}</ul>
      )}
      {onRetry && <Button size="sm" variant="outline" className="mt-2 flex" onClick={onRetry}>Thử lại</Button>}
    </div>
  );
}

/** Grey placeholder block while data loads; pair it with a role="status" text for screen readers. */
export function Skeleton({ className }: { className?: string }) {
  return <span aria-hidden className={cn("block animate-pulse rounded-md bg-border", className)} />;
}

/** One grey block in place of what is being loaded; className gives it about the same height. */
export function Loading({ className }: { className?: string }) {
  return <div role="status"><span className="sr-only">Đang tải…</span><Skeleton className={cn("h-32 w-full rounded-xl", className)} /></div>;
}

/** Under a list in pages; nothing for a single page. */
export function Pager({ page, size, total, onPage }: { page: number; size: number; total: number; onPage: (page: number) => void }) {
  if (total <= size && page === 0) return null;
  return (
    <div className="flex flex-wrap items-center justify-center gap-3 text-sm">
      <Button size="sm" variant="outline" disabled={page === 0} onClick={() => onPage(page - 1)}>Trang trước</Button>
      <span className="text-muted-foreground tabular-nums">{page + 1}/{Math.max(1, Math.ceil(total / size))}</span>
      <Button size="sm" variant="outline" disabled={(page + 1) * size >= total} onClick={() => onPage(page + 1)}>Trang sau</Button>
    </div>
  );
}

export function Empty({ children }: { children: React.ReactNode }) {
  return <p className="rounded-lg border border-dashed px-4 py-8 text-center text-sm text-muted-foreground">{children}</p>;
}

export const selectClass =
  "h-9 w-full max-w-full rounded-lg border border-input bg-transparent px-2.5 text-sm outline-none focus-visible:border-ring focus-visible:ring-3 focus-visible:ring-ring/50";

export function NativeSelect({ className, ...props }: React.ComponentProps<"select">) {
  return <select className={cn(selectClass, className)} {...props} />;
}

/** Visible label above one control. Fields are required unless marked optional. */
export function Field({ label, optional, hint, children }: { label: string; optional?: boolean; hint?: string; children: React.ReactNode }) {
  return (
    <div className="grid gap-1.5">
      <label className="grid gap-1.5">
        <span className="text-sm font-medium">
          {label} {optional ? <span className="font-normal text-muted-foreground">(tùy chọn)</span> : <span aria-hidden className="text-destructive">*</span>}
        </span>
        {children}
      </label>
      {hint && <p className="text-xs text-muted-foreground">{hint}</p>}
    </div>
  );
}

/** Runs an async action and keeps its error/pending state. */
export function useAction() {
  const [pending, setPending] = useState(false);
  const [error, setError] = useState<Error | null>(null);
  const run = useCallback(async (fn: () => Promise<unknown>) => {
    setPending(true);
    setError(null);
    try {
      await fn();
      return true;
    } catch (e) {
      setError(e as Error);
      return false;
    } finally {
      setPending(false);
    }
  }, []);
  return { pending, error, run };
}

type ReasonProps = {
  placeholder: string; variant?: "default" | "outline" | "destructive"; maxLength?: number;
  help?: (write: (change: (now: string) => string) => void) => React.ReactNode; onSubmit: (reason: string) => Promise<unknown>;
};

/** Asks for a reason, then calls onSubmit(reason). help: something under the box that can write in it. submit, cancel: labels of the buttons. */
export function ReasonForm({ placeholder, variant = "outline", maxLength = 1000, help, onSubmit, onClose, submit = "Gửi", cancel = "Hủy" }: ReasonProps & {
  onClose: () => void; submit?: string; cancel?: string;
}) {
  const [reason, setReason] = useState("");
  const { pending, error, run } = useAction();
  return (
    <div className="flex w-full flex-col gap-2">
      <Textarea aria-label={placeholder} placeholder={placeholder} value={reason} onChange={(e) => setReason(e.target.value)} maxLength={maxLength} />
      {help?.(setReason)}
      <ErrorBox error={error} />
      <div className="flex flex-wrap gap-2">
        <Button size="sm" variant={variant} disabled={pending || !reason.trim()}
          onClick={async () => { if (await run(() => onSubmit(reason.trim()))) onClose(); }}>
          {pending ? "Đang gửi…" : submit}
        </Button>
        <Button size="sm" variant="ghost" onClick={onClose}>{cancel}</Button>
      </div>
    </div>
  );
}

/** Button that first asks for a reason (reject, cancel report, dispute). */
export function ReasonAction({ label, variant = "outline", ...form }: ReasonProps & { label: string }) {
  const [open, setOpen] = useState(false);
  return open ? <ReasonForm variant={variant} {...form} onClose={() => setOpen(false)} />
    : <Button size="sm" variant={variant} onClick={() => setOpen(true)}>{label}</Button>;
}
