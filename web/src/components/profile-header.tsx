import type { LucideIcon } from "lucide-react";
import { BadgeCheck, Camera, ImageIcon } from "lucide-react";
import { Avatar } from "@/components/avatar";
import { ProfileCover } from "@/components/profile-cover";
import { Button } from "@/components/ui/button";
import { Card } from "@/components/ui/card";
import type { CoverPreset } from "@/types/api";

export type HeaderFact = { icon: LucideIcon; label: string; value: string | null };

/**
 * Top of a person's own profile page. It knows nothing about roles: the page says what stands where.
 * name: also for the first letter while there is no picture; title stands in the h1 while there is no name. verified: what the tick means.
 * tags: li elements. facts: up to four; one without a value says so. children: a line of its own under the tags.
 */
export function ProfileHeader({ name, title, verified, headline, tags, facts, avatar, cover, avatarAction, coverAction, action, children }: {
  name: string | null; title: React.ReactNode; verified?: string; headline?: React.ReactNode; tags: React.ReactNode; facts: HeaderFact[];
  avatar: string | null; cover: { src: string | null; preset: CoverPreset };
  avatarAction?: React.ReactNode; coverAction?: React.ReactNode; action?: React.ReactNode; children?: React.ReactNode;
}) {
  return (
    <Card className="gap-0 py-0">
      <ProfileCover {...cover}>{coverAction}</ProfileCover>
      <div className="px-4 pb-5 md:px-8 md:pb-7">
        <div className="flex flex-wrap items-start justify-between gap-x-4">
          <div className="relative -mt-13 shrink-0 md:-mt-19">
            <Avatar name={name} src={avatar} className="size-26 border-4 border-white text-4xl md:size-38 md:border-5 md:text-[54px]" />
            {avatarAction && <div className="absolute -right-1 -bottom-0.5 md:right-1.5 md:bottom-1.5">{avatarAction}</div>}
          </div>
          {action && <div className="flex flex-wrap justify-end gap-2 pt-3 md:pt-5">{action}</div>}
        </div>
        <h1 className="mt-2.5 text-2xl font-extrabold tracking-tight wrap-anywhere text-heading md:mt-3.5 md:text-3xl">
          {name ?? title}
          {name && verified && <span title={verified} className="ml-2 inline-block align-[-0.1em]"><BadgeCheck className="size-6 text-info" aria-hidden /><span className="sr-only">{verified}</span></span>}
        </h1>
        {headline && <div className="mt-1 max-w-[65ch] text-base wrap-anywhere text-heading/85">{headline}</div>}
        <ul className="mt-3.5 flex flex-wrap gap-2">{tags}</ul>
        {children}
        <dl className="mt-5 grid gap-x-7 gap-y-3.5 border-t pt-5 md:mt-6 md:grid-cols-2 md:gap-y-5 md:pt-6 lg:flex lg:flex-wrap lg:justify-between">
          {facts.map(({ icon: Icon, label, value }) => (
            <div key={label} className="flex min-w-0 items-center gap-3">
              <span aria-hidden className="flex size-10 shrink-0 items-center justify-center rounded-full bg-accent text-primary"><Icon className="size-4.5" /></span>
              <div className="min-w-0">
                <dt className="text-xs text-muted-foreground">{label}</dt>
                <dd className={value ? "font-semibold wrap-anywhere" : "text-muted-foreground"}>{value ?? "Chưa cập nhật"}</dd>
              </div>
            </div>
          ))}
        </dl>
      </div>
    </Card>
  );
}

const TAG = { plain: "bg-muted text-heading", role: "bg-accent text-primary", success: "bg-success-soft text-success", warning: "bg-warning-soft text-warning" } as const;

export function ProfileTag({ tone = "plain", children }: { tone?: keyof typeof TAG; children: React.ReactNode }) {
  return <li className={`rounded-2xl px-3 py-1 text-[13px] font-medium wrap-anywhere ${TAG[tone]}`}>{children}</li>;
}

/** The round camera on the picture. */
export function CameraButton({ onClick }: { onClick: () => void }) {
  return <Button size="icon-lg" aria-label="Đổi ảnh đại diện" className="size-10 rounded-full border-3 border-white" onClick={onClick}><Camera aria-hidden /></Button>;
}

/** On the cover; only its icon on a phone. */
export function CoverButton({ onClick }: { onClick: () => void }) {
  return <Button variant="outline" className="bg-white max-md:size-9 max-md:px-0" onClick={onClick}><ImageIcon aria-hidden /><span className="max-md:sr-only">Đổi ảnh bìa</span></Button>;
}
