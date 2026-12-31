import { Avatar } from "@/components/avatar";
import { Card, CardContent } from "@/components/ui/card";
import { cn } from "@/lib/utils";
import type { CoverPreset } from "@/types/api";

/** The ready-made covers. Static class names: Tailwind cannot see classes built at runtime. */
export const COVERS: Record<CoverPreset, [label: string, className: string]> = {
  "cover-1": ["Cam", "bg-linear-to-r from-accent to-pastel-1"],
  "cover-2": ["Xanh ngọc", "bg-linear-to-r from-pastel-4 to-info-soft"],
  "cover-3": ["Tím", "bg-linear-to-r from-pastel-3 to-pastel-2"],
  "cover-4": ["Xanh đậm", "bg-linear-to-r from-navy to-info"],
};

/** What a tutor who chose none has, on their own page and on the public one. */
export const TUTOR_COVER: CoverPreset = "cover-4";

/**
 * Top of a person's own profile page: who it is, then badges. The name is the page's h1; title stands in while there is no name.
 * cover: shows the band above, an uploaded picture before a ready-made one. avatarAction, coverAction, action: the buttons to change them.
 */
export function ProfileHeader({ name, title, description, avatar, cover, avatarAction, coverAction, action, children }: {
  name?: string | null; title: string; description: string; avatar?: string | null; cover?: { src: string | null; preset: CoverPreset | null };
  avatarAction?: React.ReactNode; coverAction?: React.ReactNode; action?: React.ReactNode; children?: React.ReactNode;
}) {
  return (
    <Card className={cn(cover && "pt-0")}>
      {cover && (
        <div className={cn("relative h-28 bg-cover bg-center md:h-44", !cover.src && COVERS[cover.preset ?? "cover-1"][1])}
          style={cover.src ? { backgroundImage: `url("${cover.src}")` } : undefined}>
          <div className="absolute right-3 bottom-3">{coverAction}</div>
        </div>
      )}
      <CardContent className="flex flex-wrap items-center gap-4">
        <div className="relative">
          <Avatar name={name} src={avatar} className={cn("size-16 text-2xl", cover && "size-20 md:size-24 md:text-3xl")} />
          {avatarAction}
        </div>
        <div className="grid min-w-0 flex-1 basis-48 gap-1">
          <h1 className="text-2xl font-bold tracking-tight wrap-anywhere text-heading">{name || title}</h1>
          <p className="text-sm text-muted-foreground">{description}</p>
          {children && <div className="mt-1 flex flex-wrap gap-1.5">{children}</div>}
        </div>
        {action}
      </CardContent>
    </Card>
  );
}
