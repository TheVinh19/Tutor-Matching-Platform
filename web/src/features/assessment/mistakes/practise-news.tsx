import Link from "next/link";
import { buttonVariants } from "@/components/ui/button";

export type News = { text: string; href: string };

export function PractiseNews({ news }: { news: News | null }) {
  return <div role="status">{news && (
    <p className="flex flex-wrap items-center justify-between gap-2 rounded-lg bg-warning-soft px-3 py-2 text-sm">
      <span className="min-w-0 flex-1 basis-60">{news.text}</span><Link href={news.href} className={buttonVariants({ size: "sm" })}>Mở phiên luyện</Link>
    </p>
  )}</div>;
}
