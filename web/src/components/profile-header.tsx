import { UserRound } from "lucide-react";
import { Card, CardContent } from "@/components/ui/card";
import { initials } from "@/lib/utils";

/** Top of a person's own profile page: who it is, then badges. The name is the page's h1; title stands in while there is no name. */
export function ProfileHeader({ name, title, description, children }: { name?: string | null; title: string; description: string; children?: React.ReactNode }) {
  return (
    <Card>
      <CardContent className="flex flex-wrap items-center gap-4">
        <span className="flex size-16 shrink-0 items-center justify-center rounded-full bg-accent text-2xl font-bold text-primary" aria-hidden>{name ? initials(name) : <UserRound className="size-8" />}</span>
        <div className="grid min-w-0 flex-1 basis-48 gap-1">
          <h1 className="text-2xl font-bold tracking-tight wrap-anywhere text-heading">{name || title}</h1>
          <p className="text-sm text-muted-foreground">{description}</p>
          {children && <div className="mt-1 flex flex-wrap gap-1.5">{children}</div>}
        </div>
      </CardContent>
    </Card>
  );
}
