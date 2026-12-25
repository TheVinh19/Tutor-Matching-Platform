"use client";
import { useEffect, useRef, useState } from "react";
import { useSearchParams } from "next/navigation";
import { Tabs } from "@base-ui/react/tabs";
import { ChevronLeft, ChevronRight } from "lucide-react";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardAction, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { Textarea } from "@/components/ui/textarea";
import { ErrorBox, Field, NativeSelect, Skeleton, StatusBadge, useAction } from "@/components/common";
import { ProfileHeader } from "@/components/profile-header";
import { MODE_LABEL, PROFILE_STATUS, RANK_LABEL, REVIEW_STATUS } from "@/config/labels";
import { useLoad } from "@/hooks/use-load";
import { api } from "@/lib/api";
import { AiConsentCard } from "@/features/ai/ai-consent";
import { AccountInfo } from "@/features/identity/account-info";
import { PayoutAccount } from "@/features/payments/payout-account";
import { useCatalog } from "@/features/tutors/catalog";
import { EvidenceSection, SubjectResults, VideoSection } from "@/features/tutors/profile-extras";
import { firstStep, isLocked, STEPS, stepNotes, type StepId, type StepNote } from "@/features/tutors/profile-steps";
import { groupSubjects, subjectKey as key } from "@/features/tutors/subject-groups";
import { cn } from "@/lib/utils";
import type { Income, Me, Mode, ProfileExtras, SubjectLevel, TutorProfile } from "@/types/api";

const NO_EXTRAS: ProfileExtras = { videos: [], subjects: [], evidence: [] };
const TONE: Record<StepNote["tone"], string> = { fix: "text-destructive", todo: "text-warning", optional: "text-muted-foreground", done: "text-success" };

const toForm = (p: TutorProfile | null) => ({
  fullName: p?.fullName ?? "", bio: p?.bio ?? "", experience: p?.experience ?? "", teachingMode: p?.teachingMode ?? ("ONLINE" as Mode),
  subjects: p?.subjects ?? [], areaCodes: p?.areaCodes ?? [],
});
type Form = ReturnType<typeof toForm>;
const subjectSet = (subjects: SubjectLevel[]) => subjects.map(key).sort().join();
/** Same string = nothing to save. The server trims texts and reorders the lists. */
const snapshot = (f: Form) => JSON.stringify([f.fullName.trim(), f.bio.trim(), f.experience.trim(), f.teachingMode, subjectSet(f.subjects), [...f.areaCodes].sort()]);

const TABS = [{ id: "day-hoc", title: "Hồ sơ dạy học" }, { id: "lien-he", title: "Liên hệ" }, { id: "nhan-tien", title: "Nhận tiền" }] as const;
type TabId = (typeof TABS)[number]["id"];

/** /tutor/profile. The tab is in the URL (?tab=...). A tab loads when first opened, then stays mounted, so nothing typed is lost. */
export function ProfileEditor() {
  const profile = useLoad<TutorProfile>("/v1/tutors/me/profile");
  const extras = useLoad<ProfileExtras>("/v1/tutors/me/extras");
  // 404 just means "no profile yet": start with an empty form.
  const failure = [profile.error, extras.error].find((e) => e && e.code !== "PROFILE_NOT_FOUND") ?? null;
  const reload = async () => { await Promise.all([profile.reload(), extras.reload()]); };
  const ready = [profile, extras].every((x) => x.data || x.error?.code === "PROFILE_NOT_FOUND");

  const params = useSearchParams();
  const wanted = params.get("tab");
  const tab: TabId = TABS.find((t) => t.id === wanted)?.id ?? "day-hoc";
  const [opened, setOpened] = useState<TabId[]>([tab]);
  if (!opened.includes(tab)) setOpened([...opened, tab]);
  // Keeps ?muc, so coming back shows the same section.
  const openTab = (id: TabId) => {
    const next = new URLSearchParams(params);
    next.set("tab", id);
    window.history.pushState(null, "", `?${next}`);
  };

  return (
    <Tabs.Root value={tab} onValueChange={(id) => openTab(id as TabId)} className="grid gap-4">
      <ProfileHeader name={profile.data?.fullName} title="Hồ sơ gia sư" description={profile.data?.status === "APPROVED" ? "Hồ sơ gia sư" : "Admin duyệt hồ sơ trước khi bạn xuất hiện trong tìm kiếm và nhận học viên."}>
        {profile.data && (
          <>
            <StatusBadge value={PROFILE_STATUS[profile.data.status]} />
            {profile.data.status === "APPROVED" && <Badge variant="outline">{RANK_LABEL[profile.data.rank]}</Badge>}
          </>
        )}
      </ProfileHeader>
      <Tabs.List className="flex gap-1 overflow-x-auto border-b">
        {TABS.map((t) => (
          <Tabs.Tab key={t.id} value={t.id}
            className="-mb-px h-10 shrink-0 border-b-2 border-transparent px-3 text-sm font-medium text-muted-foreground outline-none hover:text-heading focus-visible:ring-2 focus-visible:ring-ring focus-visible:ring-inset data-active:border-primary data-active:text-primary">
            {t.title}
          </Tabs.Tab>
        ))}
      </Tabs.List>
      <Tabs.Panel value="day-hoc" keepMounted className="outline-none">
        {failure && <div className="mb-4"><ErrorBox error={failure} onRetry={() => void reload()} /></div>}
        {ready ? <ProfileSections profile={profile.data} extras={extras.data ?? NO_EXTRAS} reload={reload} /> : !failure && <Loading />}
      </Tabs.Panel>
      <Tabs.Panel value="lien-he" keepMounted className="outline-none">{opened.includes("lien-he") && <ContactTab />}</Tabs.Panel>
      <Tabs.Panel value="nhan-tien" keepMounted className="outline-none">{opened.includes("nhan-tien") && <PayoutTab />}</Tabs.Panel>
    </Tabs.Root>
  );
}

function Loading() {
  return <div role="status"><span className="sr-only">Đang tải…</span><Skeleton className="h-60" /></div>;
}

function ContactTab() {
  const { data, error, reload } = useLoad<Me>("/v1/identity/me");
  return <div className="grid gap-4"><ErrorBox error={error} onRetry={() => void reload()} />{data ? <><AccountInfo me={data} reload={reload} /><AiConsentCard role="TUTOR" /></> : !error && <Loading />}</div>;
}

function PayoutTab() {
  const { data, error, reload } = useLoad<Income>("/v1/payments/tutor/income");
  return (
    <div className="grid gap-4">
      <ErrorBox error={error} onRetry={() => void reload()} />
      {data ? <PayoutAccount account={data.account} paypal={data.paypal} onSaved={reload} /> : !error && <Loading />}
    </div>
  );
}

/**
 * Four sections, one shown at a time (?muc=...). All stay mounted, so nothing typed is lost when switching.
 * Profile fields are saved together; evidence and videos are sent one by one and need the saved subjects.
 * Once submitted or approved it is no longer a form in steps: every section shows at once, read-only except what may still be added.
 */
function ProfileSections({ profile, extras, reload }: { profile: TutorProfile | null; extras: ProfileExtras; reload: () => Promise<void> }) {
  const names = useCatalog();
  const { catalog } = names;
  const [form, setForm] = useState(() => toForm(profile));
  const [nameMissing, setNameMissing] = useState(false);
  const [openForms, setOpenForms] = useState<string[]>([]);
  const save = useAction();
  const submit = useAction();
  const heading = useRef<HTMLHeadingElement>(null);

  const locked = isLocked(profile?.status);
  const busy = save.pending || submit.pending;
  const dirty = !locked && snapshot(form) !== snapshot(toForm(profile));
  const unsavedSubjects = !locked && subjectSet(form.subjects) !== subjectSet(profile?.subjects ?? []);
  const notes = stepNotes(form, extras, profile?.status);
  const hasRequired = form.fullName.trim() !== "" && form.subjects.length > 0;
  const dropped = locked ? [] : extras.videos.filter((v) => v.subjectCode && v.levelCode
    && !form.subjects.some((s) => s.subjectCode === v.subjectCode && s.levelCode === v.levelCode));
  const forms = { open: openForms, toggle: (k: string) => setOpenForms((o) => (o.includes(k) ? o.filter((x) => x !== k) : [...o, k])) };

  const [start] = useState(() => firstStep(notes));
  const wanted = useSearchParams().get("muc");
  const step: StepId = STEPS.find((s) => s.id === wanted)?.id ?? start;
  const index = STEPS.findIndex((s) => s.id === step);
  const prev = STEPS[index - 1];
  const next = STEPS[index + 1];
  const shows = (id: StepId) => (locked ? id !== "kiem-tra" : id === step);
  const go = (id: StepId) => { if (id !== step) window.history.pushState(null, "", `?muc=${id}`); };
  const showTop = () => {
    window.scrollTo(0, 0);
    heading.current?.focus({ preventScroll: true });
  };
  const shown = useRef(step);
  useEffect(() => {
    if (shown.current === step) return;
    shown.current = step;
    showTop();
  }, [step]);

  const set = (patch: Partial<Form>) => setForm({ ...form, ...patch });
  const toggleSubject = (s: SubjectLevel) => set({ subjects: form.subjects.some((x) => key(x) === key(s)) ? form.subjects.filter((x) => key(x) !== key(s)) : [...form.subjects, s] });
  const toggleArea = (code: string) => set({ areaCodes: form.areaCodes.includes(code) ? form.areaCodes.filter((c) => c !== code) : [...form.areaCodes, code] });
  const putForm = async () => setForm(toForm(await api<TutorProfile>("/v1/tutors/me/profile", { method: "PUT", body: form })));
  /** Saves every profile field, then opens the given section. */
  const saveDraft = async (then?: StepId) => {
    if (!form.fullName.trim()) {
      setNameMissing(true);
      go("thong-tin");
      return;
    }
    if (await save.run(async () => { await putForm(); await reload(); }) && then) go(then);
  };
  // Saves what is on screen first, so changes not yet saved as draft are included.
  const submitProfile = async () => {
    const sent = await submit.run(async () => {
      await putForm();
      try {
        await api("/v1/tutors/me/profile/submit", { method: "POST" });
      } finally {
        await reload();
      }
    });
    if (sent) showTop();
  };
  const saveButton = <Button type="button" variant="outline" disabled={busy} onClick={() => saveDraft()}>{save.pending ? "Đang lưu…" : "Lưu nháp hồ sơ"}</Button>;

  return (
    <div className={cn("grid items-start gap-4", !locked && "lg:grid-cols-[13rem_minmax(0,1fr)] lg:gap-6")}>
      {!locked && <nav aria-label="Các mục hồ sơ" className="sticky top-20 hidden lg:block">
        <ol className="grid gap-1">
          {STEPS.map((s, i) => (
            <li key={s.id}>
              <button type="button" aria-current={s.id === step ? "step" : undefined} onClick={() => go(s.id)}
                className={cn("flex w-full items-start gap-3 rounded-lg px-3 py-2.5 text-left text-sm outline-none focus-visible:ring-2 focus-visible:ring-ring", s.id === step ? "bg-accent" : "hover:bg-white")}>
                <span aria-hidden className={cn("flex size-6 shrink-0 items-center justify-center rounded-full text-xs font-semibold", s.id === step ? "bg-primary text-primary-foreground" : "bg-border text-heading")}>{i + 1}</span>
                <span className="grid gap-0.5">
                  <span className={cn("font-medium", s.id === step ? "text-primary" : "text-heading")}>{s.title}</span>
                  <span className={cn("text-xs", TONE[notes[s.id].tone])}>{notes[s.id].text}</span>
                </span>
              </button>
            </li>
          ))}
        </ol>
      </nav>}
      {!locked && <div className="grid gap-2 lg:hidden">
        <p className="text-sm text-muted-foreground">Mục {index + 1}/{STEPS.length} · <span className={TONE[notes[step].tone]}>{notes[step].text}</span></p>
        <div className="flex gap-2">
          {prev && <Button type="button" size="icon-lg" variant="outline" aria-label={`Quay lại ${prev.title}`} onClick={() => go(prev.id)}><ChevronLeft aria-hidden /></Button>}
          <NativeSelect aria-label="Mở mục hồ sơ" className="bg-white" value={step} onChange={(e) => go(e.target.value as StepId)}>
            {STEPS.map((s, i) => <option key={s.id} value={s.id}>{i + 1}. {s.title} ({notes[s.id].text})</option>)}
          </NativeSelect>
        </div>
      </div>}

      <div className="grid min-w-0 gap-4">
        <h2 ref={heading} tabIndex={-1} className={locked ? "sr-only" : "text-xl font-semibold text-heading outline-none"}>{locked ? "Hồ sơ dạy học" : STEPS[index].title}</h2>
        {!locked && profile?.rejectReason && (
          <div className="rounded-lg border border-destructive/30 bg-destructive/5 p-3 text-sm">
            <p><span className="font-medium">Admin trả lại hồ sơ:</span> {profile.rejectReason}</p>
            <p className="mt-1 text-muted-foreground">Sửa các mục cần sửa rồi gửi lại ở mục 4. Mục đã duyệt được giữ nguyên.</p>
          </div>
        )}
        {profile?.status === "PENDING" && <p className="rounded-lg bg-accent p-3 text-sm">Hồ sơ đang chờ duyệt nên thông tin và môn tạm khóa. Bạn vẫn gửi thêm được minh chứng và video.</p>}
        {profile?.status === "APPROVED" && <p className="rounded-lg bg-accent p-3 text-sm">Hồ sơ đã được duyệt nên thông tin cá nhân đã khóa. Bạn vẫn gửi thêm được môn, minh chứng và video.</p>}

        {locked && (
          <Card>
            <CardHeader><CardTitle>Thông tin cá nhân</CardTitle></CardHeader>
            <CardContent>
              <dl className="grid gap-2">
                <Row label="Họ tên">{form.fullName}</Row>
                <Row label="Giới thiệu">{form.bio || "Chưa nhập"}</Row>
                <Row label="Kinh nghiệm">{form.experience || "Chưa nhập"}</Row>
                <Row label="Hình thức dạy">{MODE_LABEL[form.teachingMode]}</Row>
                {form.teachingMode !== "ONLINE" && <Row label="Địa bàn">{form.areaCodes.map(names.area).join("; ") || "Chưa chọn"}</Row>}
              </dl>
            </CardContent>
          </Card>
        )}
        <form id="ho-so" noValidate hidden={locked || step !== "thong-tin"} onSubmit={(e) => { e.preventDefault(); void saveDraft("mon-day"); }}>
          <fieldset disabled={busy} className="min-w-0">
            <Card>
              <CardContent className="grid gap-4">
                <Field label="Họ tên">
                  <Input required maxLength={100} autoComplete="name" aria-invalid={nameMissing && !form.fullName.trim()} value={form.fullName} onChange={(e) => set({ fullName: e.target.value })} />
                </Field>
                {nameMissing && !form.fullName.trim() && <p role="alert" className="-mt-2 text-sm text-destructive">Nhập họ tên để lưu hồ sơ.</p>}
                <Field label="Giới thiệu" optional hint="Học sinh đọc phần này đầu tiên: bạn dạy thế nào, hợp với ai.">
                  <Textarea maxLength={2000} value={form.bio} onChange={(e) => set({ bio: e.target.value })} />
                </Field>
                <Field label="Kinh nghiệm" optional hint="Tự khai. Giấy tờ chứng minh gửi ở mục Minh chứng và video.">
                  <Textarea maxLength={2000} value={form.experience} onChange={(e) => set({ experience: e.target.value })} />
                </Field>
              </CardContent>
            </Card>
          </fieldset>
        </form>

        <div hidden={!shows("mon-day")}>
          <div className="grid gap-4">
            {profile && (locked || profile.submittedAt) && <SubjectResults extras={extras} status={profile.status} names={names} onAddEvidence={() => (locked ? document.getElementById("minh-chung")?.scrollIntoView() : go("minh-chung"))} reload={reload} />}
            {/* Once locked, the results above list the subjects and the first card the rest. */}
            <fieldset disabled={busy} className={cn("min-w-0 gap-4", locked ? "hidden" : "grid")}>
              <Card>
                <CardHeader><CardTitle>Môn và cấp học <span aria-hidden className="text-destructive">*</span></CardTitle></CardHeader>
                <CardContent className="grid gap-3">
                  <p className="text-muted-foreground">Chọn ít nhất một môn. Lưu nháp xong mới gắn được minh chứng và video cho môn đó.</p>
                  <ErrorBox error={names.error} onRetry={() => void names.reload()} />
                  {!catalog && !names.error && <><span role="status" className="sr-only">Đang tải danh sách môn…</span><Skeleton className="h-60" /></>}
                  {catalog && (
                    <div className="overflow-x-auto">
                      <table className="w-full text-sm">
                        <thead>
                          <tr><th className="py-1 text-left font-medium">Môn</th>{catalog.levels.map((l) => <th key={l.code} className="px-1 font-medium">{l.name}</th>)}</tr>
                        </thead>
                        <tbody>
                          {catalog.subjects.map((s) => (
                            <tr key={s.code} className="border-t">
                              <td>{s.name}</td>
                              {catalog.levels.map((l) => {
                                const sl = { subjectCode: s.code, levelCode: l.code };
                                if (l.code === "TIEU_HOC" && !s.primarySchool) return <td key={l.code} />;
                                return (
                                  <td key={l.code}>
                                    <label className="flex min-h-10 items-center justify-center">
                                      <input type="checkbox" aria-label={`${s.name} ${l.name}`} className="size-4 accent-primary"
                                        checked={form.subjects.some((x) => key(x) === key(sl))} onChange={() => toggleSubject(sl)} />
                                    </label>
                                  </td>
                                );
                              })}
                            </tr>
                          ))}
                        </tbody>
                      </table>
                    </div>
                  )}
                  {dropped.length > 0 && (
                    <p role="status" className="rounded-lg bg-accent p-3">
                      {dropped.length} video gắn với môn không còn trong hồ sơ nên học sinh sẽ không thấy. Lưu nháp rồi đổi môn của video ở mục Minh chứng và video.
                    </p>
                  )}
                </CardContent>
              </Card>
              <Card>
                <CardContent className="grid gap-4">
                  <Field label="Hình thức dạy">
                    <NativeSelect value={form.teachingMode} onChange={(e) => set({ teachingMode: e.target.value as Mode })}>
                      {(Object.keys(MODE_LABEL) as Mode[]).map((m) => <option key={m} value={m}>{MODE_LABEL[m]}</option>)}
                    </NativeSelect>
                  </Field>
                  {form.teachingMode !== "ONLINE" && (
                    <fieldset>
                      <legend className="mb-1.5 text-sm font-medium">Địa bàn dạy trực tiếp <span className="font-normal text-muted-foreground">(tùy chọn)</span></legend>
                      <p className="mb-2 text-xs text-muted-foreground">Nên chọn: học sinh lọc theo khu vực chỉ thấy gia sư có địa bàn đó.</p>
                      <div className="grid gap-2 text-sm sm:grid-cols-2">
                        {catalog?.areas.map((a) => (
                          <label key={a.code} className="flex items-center gap-2">
                            <input type="checkbox" className="size-4 accent-primary" checked={form.areaCodes.includes(a.code)} onChange={() => toggleArea(a.code)} />
                            {a.name}, {a.province}
                          </label>
                        ))}
                      </div>
                    </fieldset>
                  )}
                </CardContent>
              </Card>
            </fieldset>
          </div>
        </div>

        <div id="minh-chung" className="scroll-mt-20" hidden={!shows("minh-chung")}>
          <div className="grid gap-4">
            {unsavedSubjects && form.subjects.length > 0 && (
              <div className="grid justify-items-start gap-2 rounded-lg bg-accent p-3 text-sm">
                <p>Thay đổi về môn chưa được lưu. Lưu nháp để gắn minh chứng và video cho đúng môn{openForms.length > 0 && "; phần đang nhập bên dưới được giữ nguyên"}.</p>
                <ErrorBox error={save.error} />
                {saveButton}
              </div>
            )}
            {extras.subjects.length === 0 && form.subjects.length === 0 && (
              <div className="grid justify-items-start gap-2 rounded-lg border border-dashed bg-white p-4 text-sm">
                <p>Mỗi minh chứng và video gắn với một môn bạn dạy. Hãy chọn môn trước.</p>
                <Button type="button" variant="outline" onClick={() => go("mon-day")}>Chọn môn</Button>
              </div>
            )}
            {extras.subjects.length > 0 && (
              <>
                {!locked && <p className="text-sm text-muted-foreground">Mỗi minh chứng và video được gửi riêng. Admin xem chúng sau khi bạn gửi hồ sơ ở mục 4.</p>}
                <EvidenceSection extras={extras} names={names} forms={forms} reload={reload} />
                <VideoSection extras={extras} status={profile?.status} dropped={dropped} names={names} forms={forms} reload={reload} />
              </>
            )}
          </div>
        </div>

        <div hidden={!shows("kiem-tra")}>
          <Summary form={form} extras={extras} names={names} go={go} />
          {openForms.length > 0 && <p className="mt-4 rounded-lg bg-accent p-3 text-sm">Bạn đang nhập dở minh chứng hoặc video ở mục 3. Phần chưa gửi không nằm trong hồ sơ.</p>}
        </div>

        <ErrorBox error={submit.error ?? (step === "minh-chung" ? null : save.error)} />
        {!locked && <div className="grid gap-3 border-t pt-4">
          <p role="status" className="text-sm text-muted-foreground">
            {step === "kiem-tra" && !hasRequired ? "Chưa gửi được: còn mục bắt buộc chưa điền." : dirty ? "Có thay đổi chưa lưu." : profile && "Đã lưu nháp."}
          </p>
          <div className="flex flex-wrap items-center gap-2">
            {prev && <Button type="button" variant="ghost" onClick={() => go(prev.id)}><ChevronLeft aria-hidden /> Quay lại</Button>}
            <div className="ml-auto flex flex-wrap justify-end gap-2">
              {step !== "minh-chung" && saveButton}
              {step === "kiem-tra" && <Button type="button" disabled={busy || !hasRequired} onClick={submitProfile}>{submit.pending ? "Đang gửi…" : "Gửi hồ sơ để duyệt"}</Button>}
              {step === "thong-tin" && <Button type="submit" form="ho-so" disabled={busy}>Lưu và tiếp tục <ChevronRight aria-hidden /></Button>}
              {step === "mon-day" && <Button type="button" disabled={busy} onClick={() => saveDraft("minh-chung")}>Lưu và tiếp tục <ChevronRight aria-hidden /></Button>}
              {/* While an evidence or video form is open, its own send button is the main action. */}
              {next && step === "minh-chung" && (
                <Button type="button" variant={openForms.length > 0 ? "outline" : "default"} onClick={() => go(next.id)}>Tiếp tục <ChevronRight aria-hidden /></Button>
              )}
            </div>
          </div>
        </div>}
      </div>
    </div>
  );
}

/** Section 4: what will be sent, each part with its way back. */
function Summary({ form, extras, names, go }: {
  form: Form; extras: ProfileExtras; names: ReturnType<typeof useCatalog>; go: (id: StepId) => void;
}) {
  const header = (index: number) => {
    const { id, title } = STEPS[index];
    return (
      <CardHeader>
        <CardTitle>{index + 1}. {title}</CardTitle>
        <CardAction><Button type="button" size="sm" variant="outline" aria-label={`Sửa ${title}`} onClick={() => go(id)}>Sửa</Button></CardAction>
      </CardHeader>
    );
  };
  return (
    <div className="grid gap-4">
      <Card>
        {header(0)}
        <CardContent>
          <dl className="grid gap-2">
            <Row label="Họ tên">{form.fullName.trim() || <Missing>Chưa nhập (bắt buộc)</Missing>}</Row>
            <Row label="Giới thiệu">{form.bio || "Chưa nhập"}</Row>
            <Row label="Kinh nghiệm">{form.experience || "Chưa nhập"}</Row>
          </dl>
        </CardContent>
      </Card>
      <Card>
        {header(1)}
        <CardContent>
          <dl className="grid gap-2">
            <Row label="Môn và cấp">
              {form.subjects.length === 0 ? <Missing>Chưa chọn môn (bắt buộc)</Missing> : (
                <ul className="grid gap-1">{groupSubjects(form.subjects.map(({ subjectCode, levelCode }) => ({ subjectCode, levelCode }))).map((g) => <li key={g.key}>{names.subject(g.subjectCode)} · {names.levels(g.levelCodes)}</li>)}</ul>
              )}
            </Row>
            <Row label="Hình thức">{MODE_LABEL[form.teachingMode]}</Row>
            {form.teachingMode !== "ONLINE" && <Row label="Địa bàn">{form.areaCodes.map(names.area).join("; ") || "Chưa chọn"}</Row>}
          </dl>
        </CardContent>
      </Card>
      <Card>
        {header(2)}
        <CardContent>
          <dl className="grid gap-2">
            <Row label="Minh chứng">
              {extras.evidence.length === 0 ? "Chưa có (tùy chọn)" : (
                <ul className="grid gap-1">
                  {extras.evidence.map((e) => (
                    <li key={e.id} className="flex flex-wrap items-center gap-2">{e.title} · {e.subjectCodes.map(names.subject).join(", ")} <StatusBadge value={REVIEW_STATUS[e.status]} /></li>
                  ))}
                </ul>
              )}
            </Row>
            <Row label="Video">
              {extras.videos.length === 0 ? "Chưa có. Vẫn gửi được, nhưng hồ sơ chỉ hiện công khai khi có video được duyệt." : (
                <ul className="grid gap-1">
                  {extras.videos.map((v) => (
                    <li key={v.id} className="flex flex-wrap items-center gap-2">
                      {v.title ?? v.url}{v.subjectCode && v.levelCode && ` · ${names.subjectLevel({ subjectCode: v.subjectCode, levelCode: v.levelCode })}`} <StatusBadge value={REVIEW_STATUS[v.status]} />
                    </li>
                  ))}
                </ul>
              )}
            </Row>
          </dl>
        </CardContent>
      </Card>
    </div>
  );
}

function Row({ label, children }: { label: string; children: React.ReactNode }) {
  return <div className="grid gap-0.5 sm:grid-cols-[8rem_1fr] sm:gap-3"><dt className="text-muted-foreground">{label}</dt><dd className="min-w-0 break-words whitespace-pre-line">{children}</dd></div>;
}

function Missing({ children }: { children: React.ReactNode }) {
  return <span className="font-medium text-destructive">{children}</span>;
}
