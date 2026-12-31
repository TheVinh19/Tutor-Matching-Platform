import Link from "next/link";
import { Lock, Pencil, Plus } from "lucide-react";
import { ErrorBox } from "@/components/common";
import { Button } from "@/components/ui/button";
import { Card } from "@/components/ui/card";

/** Every part is saved together with the ones around it, so nothing can be edited from content that may be old: its buttons stop working. */
export const Locked = ({ when, children }: { when: boolean; children: React.ReactNode }) => <fieldset disabled={when} className="contents">{children}</fieldset>;
const OLD = new Error("Chưa tải lại được hồ sơ nên thông tin bên dưới có thể đã cũ. Những gì đã báo lưu vẫn còn. Hãy tải lại để sửa tiếp.");
export const StaleNotice = ({ onRetry }: { onRetry: () => void }) => <ErrorBox error={OLD} onRetry={onRetry} />;

/** Holds the ProfileSections of one tab, with a line between them. */
export function ProfilePanel({ children }: { children: React.ReactNode }) {
  return <Card className="gap-0 divide-y py-0">{children}</Card>;
}

/** One part of a profile to read: its name, what it says, and the pencil when it can be changed. waiting: a newer version is being reviewed. */
export function ProfileSection({ title, waiting, onEdit, children }: { title: string; waiting?: boolean; onEdit?: () => void; children: React.ReactNode }) {
  return (
    <section className="grid grid-cols-[minmax(0,1fr)_2.25rem] items-start gap-x-7 gap-y-2 px-4 py-5 md:grid-cols-[12.5rem_minmax(0,1fr)_2.25rem] md:px-8 md:py-6">
      <h2 className="self-center text-base font-bold text-heading md:self-start">
        {title}
        {waiting && <span className="block text-xs font-medium text-warning">Có nội dung mới chờ duyệt</span>}
      </h2>
      <div className="col-span-2 row-start-2 grid min-w-0 content-start gap-4 md:col-span-1 md:col-start-2 md:row-start-1">{children}</div>
      {onEdit && (
        <Button variant="ghost" size="icon-lg" aria-label={`Sửa ${title.toLowerCase()}`} className="col-start-2 row-start-1 rounded-full text-muted-foreground hover:bg-accent hover:text-primary md:col-start-3 md:-mt-1.5" onClick={onEdit}>
          <Pencil aria-hidden />
        </Button>
      )}
    </section>
  );
}

/** Labels with their values, without those that have none; nothing at all when none has. */
export function Facts({ rows }: { rows: [label: string, value: React.ReactNode][] }) {
  const filled = rows.filter(([, value]) => value);
  if (filled.length === 0) return null;
  return (
    <dl className="grid gap-x-7 gap-y-4 md:grid-cols-2">
      {filled.map(([label, value]) => (
        <div key={label} className="min-w-0">
          <dt className="text-xs text-muted-foreground">{label}</dt>
          <dd className="font-medium wrap-anywhere whitespace-pre-line">{value}</dd>
        </div>
      ))}
    </dl>
  );
}

/** Stands where a part is still empty and leads to filling it in. */
export function AddPrompt({ onClick, children }: { onClick: () => void; children: React.ReactNode }) {
  return <button type="button" onClick={onClick} className="disabled:opacity-50 flex min-h-9 w-fit md:-my-1.5 items-center gap-1.5 rounded-lg text-left text-sm font-medium text-primary outline-none hover:underline focus-visible:ring-3 focus-visible:ring-ring/50"><Plus className="size-4 shrink-0" aria-hidden />{children}</button>;
}

export const Prose = ({ children }: { children: string }) => <p className="max-w-[70ch] wrap-anywhere whitespace-pre-line">{children}</p>;

export const Chips = ({ items }: { items: string[] }) => <ul className="flex flex-wrap gap-2">{items.map((i) => <li key={i} className="rounded-lg bg-muted px-3 py-1.5 font-medium text-heading">{i}</li>)}</ul>;

export const MoreLink = ({ href, children }: { href: string; children: React.ReactNode }) => <Link href={href} className="max-md:tap w-fit font-medium text-primary hover:underline">{children}</Link>;

/** Who sees what, at the end of a panel. */
export function PrivacyNote({ children }: { children: React.ReactNode }) {
  return <p className="flex gap-2.5 px-4 py-4 text-[13px] text-muted-foreground md:px-8"><Lock className="mt-0.5 size-4 shrink-0" aria-hidden /><span>{children}</span></p>;
}
