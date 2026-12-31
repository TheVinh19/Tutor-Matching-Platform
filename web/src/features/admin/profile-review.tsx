"use client";
import { useEffect, useRef, useState } from "react";
import Link from "next/link";
import { useSearchParams } from "next/navigation";
import { Badge } from "@/components/ui/badge";
import { Button, buttonVariants } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Empty, ErrorBox, NativeSelect, PageTitle, Skeleton, StatusBadge } from "@/components/common";
import { PROFILE_STATUS } from "@/config/labels";
import { useLoad } from "@/hooks/use-load";
import { fmtDate } from "@/lib/api";
import { cn } from "@/lib/utils";
import { useCatalog } from "@/features/tutors/catalog";
import { groupSubjects } from "@/features/tutors/subject-groups";
import type { Page, ProfileExtras, ProfileQueueRow } from "@/types/api";

type Names = ReturnType<typeof useCatalog>;
/** TODO = everything waiting for a decision. NEW_ITEMS = approved tutors who sent an edit of the profile, a new subject, evidence or video. */
const VIEWS = {
  TODO: "Cần xử lý", PENDING: "Hồ sơ chờ duyệt", NEW_ITEMS: "Đã duyệt, có mục mới", APPROVED: "Đã duyệt (tất cả)", REJECTED: "Bị từ chối", DRAFT: "Nháp",
} as const;
type View = keyof typeof VIEWS;
/** Where the admin was in the list when they opened a profile. */
const SCROLL_KEY = "admin-queue-scroll";
const COLUMNS = "md:grid-cols-[minmax(0,3fr)_minmax(0,5fr)_6.5rem_8rem_auto]";

/** /admin: the queue. Filters live in the URL, so coming back from a profile finds the same list. */
export function ProfileReview() {
  const params = useSearchParams();
  const wanted = params.get("loc") ?? "";
  const view: View = wanted in VIEWS ? (wanted as View) : "TODO";
  const q = params.get("ten") ?? "";
  // Uncontrolled: the URL updates a moment after each key, which would break Vietnamese typing in a controlled input.
  const search = useRef<HTMLInputElement>(null);
  useEffect(() => {
    if (search.current && search.current !== document.activeElement) search.current.value = q;
  }, [q]);
  const page = Math.max(1, Math.trunc(Number(params.get("trang"))) || 1);
  const setFilters = (nextView: View, name: string, nextPage = 1) => {
    const next = new URLSearchParams();
    if (nextView !== "TODO") next.set("loc", nextView);
    if (name) next.set("ten", name);
    if (nextPage > 1) next.set("trang", String(nextPage));
    window.history.replaceState(null, "", next.size ? `?${next}` : window.location.pathname);
  };
  return (
    <>
      <PageTitle title="Duyệt hồ sơ gia sư" description="Mở từng hồ sơ để đối chiếu năng lực theo môn rồi quyết định." />
      <div className="mb-4 flex flex-wrap gap-3">
        <label className="grid w-full gap-1.5 text-sm font-medium sm:w-56">
          Trạng thái
          <NativeSelect className="bg-white font-normal" value={view} onChange={(e) => setFilters(e.target.value as View, q)}>
            {(Object.keys(VIEWS) as View[]).map((v) => <option key={v} value={v}>{VIEWS[v]}</option>)}
          </NativeSelect>
        </label>
        <label className="grid w-full gap-1.5 text-sm font-medium sm:w-64">
          Tên gia sư
          <Input ref={search} type="search" className="bg-white font-normal" defaultValue={q} onChange={(e) => setFilters(view, e.target.value)} />
        </label>
      </div>
      {/* Remounted per view, so rows of another status never show while loading. */}
      <Queue key={view} view={view} q={q} page={page} back={params.toString()} onPage={(p) => { setFilters(view, q, p); window.scrollTo(0, 0); }} />
    </>
  );
}

function Queue({ view, q, page, back, onPage }: { view: View; q: string; page: number; back: string; onPage: (page: number) => void }) {
  const [name, setName] = useState(q.trim());
  // Not a request for every key.
  useEffect(() => {
    const timer = setTimeout(() => setName(q.trim()), 300);
    return () => clearTimeout(timer);
  }, [q]);
  const { data, error, loading, reload } = useLoad<Page<ProfileQueueRow>>(`/v1/tutors/admin/profiles?${new URLSearchParams({ view, name, page: String(page - 1) })}`);
  const names = useCatalog();
  const loaded = data !== null && !names.loading;

  useEffect(() => {
    const y = sessionStorage.getItem(SCROLL_KEY);
    if (!loaded || y === null) return;
    sessionStorage.removeItem(SCROLL_KEY);
    window.scrollTo(0, Number(y));
  }, [loaded]);

  if (error) return <ErrorBox error={error} onRetry={() => void reload()} />;
  if (!loaded) return <div role="status" className="grid gap-2"><span className="sr-only">Đang tải hàng đợi…</span>{[1, 2, 3].map((i) => <Skeleton key={i} className="h-16" />)}</div>;
  const { items: rows, total } = data;
  const pages = Math.max(1, Math.ceil(total / data.size));
  if (total === 0) return <Empty>{name ? "Không có gia sư nào khớp tên này." : view === "TODO" ? "Đã xử lý hết. Không có hồ sơ nào chờ duyệt." : "Không có hồ sơ nào ở trạng thái này."}</Empty>;
  return (
    <>
      <p role="status" className="mb-2 text-sm text-muted-foreground">{total} hồ sơ</p>
      <div className={cn("overflow-hidden rounded-xl bg-white text-sm ring-1 ring-foreground/10", loading && "opacity-60")}>
        <div aria-hidden className={`hidden gap-4 border-b bg-muted px-4 py-2 text-xs font-semibold text-muted-foreground md:grid ${COLUMNS}`}>
          <span>Gia sư</span><span>Môn và cấp</span><span>Ngày gửi hồ sơ</span><span>Trạng thái</span><span className="w-20" />
        </div>
        <ul className="divide-y">
          {rows.map((p) => {
            return (
              <li key={p.accountId} className={`grid items-center gap-x-4 gap-y-1.5 px-4 py-3 ${COLUMNS}`}>
                <span className="font-semibold text-heading">{p.fullName}</span>
                <div className="grid min-w-0 gap-0.5">
                  <span>{groupSubjects(p.subjects).map((g) => `${names.subject(g.subjectCode)} · ${names.levels(g.levelCodes)}`).join("; ") || "Chưa có môn"}</span>
                  {p.newItems && <NewItems id={p.accountId} names={names} />}
                </div>
                <span className="text-muted-foreground"><span className="md:hidden">Gửi hồ sơ </span>{fmtDate(p.submittedAt)}</span>
                <span className="flex flex-wrap gap-1"><StatusBadge value={PROFILE_STATUS[p.status]} />{p.newItems && <Badge variant="warning">Có mục mới</Badge>}</span>
                <Link href={`/admin/profiles/${p.accountId}${back && `?${back}`}`} aria-label={`Mở hồ sơ ${p.fullName}`} className={buttonVariants({ size: "sm", variant: "outline", className: "w-fit border-primary/40 text-primary" })}
                  onClick={() => sessionStorage.setItem(SCROLL_KEY, String(window.scrollY))}>Mở hồ sơ</Link>
              </li>
            );
          })}
        </ul>
      </div>
      {(pages > 1 || page > 1) && (
        <nav aria-label="Phân trang" className="mt-3 flex items-center justify-center gap-3 text-sm">
          <Button size="sm" variant="outline" disabled={page <= 1} onClick={() => onPage(Math.min(page - 1, pages))}>Trang trước</Button>
          <span className="tabular-nums">Trang {page}/{pages}</span>
          <Button size="sm" variant="outline" disabled={page >= pages} onClick={() => onPage(page + 1)}>Trang sau</Button>
        </nav>
      )}
    </>
  );
}

/** What an approved tutor just sent; the profile itself only lists approved subjects. */
function NewItems({ id, names }: { id: string; names: Names }) {
  const { data } = useLoad<ProfileExtras>(`/v1/tutors/admin/profiles/${id}/extras`);
  if (!data) return null;
  const waiting = (items: { status: string }[]) => items.filter((i) => i.status === "PENDING").length;
  const parts = [
    data.pendingRevision && "bản sửa hồ sơ",
    ...groupSubjects(data.subjects).filter((g) => g.first.status === "PENDING").map((g) => `môn ${names.subject(g.subjectCode)} · ${names.levels(g.levelCodes)}`),
    waiting(data.evidence) > 0 && `${waiting(data.evidence)} minh chứng`,
    waiting(data.videos) > 0 && `${waiting(data.videos)} video`,
  ].filter(Boolean);
  return <span className="text-warning">Mới gửi: {parts.join(", ")}</span>;
}
