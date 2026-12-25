"use client";
import { useState } from "react";
import Link from "next/link";
import { CheckCircle2, KeyRound, Send, ShieldCheck, Trash2, TriangleAlert, UserCheck } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { Textarea } from "@/components/ui/textarea";
import { ErrorBox, NativeSelect, PageTitle, Skeleton, TabBar, useAction } from "@/components/common";
import { ROLE_LABEL } from "@/components/layout/nav-config";
import { AI_PROVIDER } from "@/config/labels";
import { AiFeatures } from "@/features/ai/ai-features";
import { AiPrices } from "@/features/ai/ai-prices";
import { AiPrompts } from "@/features/ai/ai-prompts";
import { AiProviderRules } from "@/features/ai/ai-provider-rules";
import { fmtCost } from "@/features/ai/cost";
import { useLoad } from "@/hooks/use-load";
import { api, ApiError, fmtDateTime } from "@/lib/api";
import type { AdminAccount, AiConfig, AiProvider, AiProviderRule, AiScope, AiTestAccount } from "@/types/api";

type ConfigInput = Omit<AiConfig, "costTodayUsd" | "updatedBy" | "updatedAt" | "providers">;
const toInput = ({ provider, model, temperature, maxTokens, dailyLimitPerUser, enabled, rollout, hasMinors, dailyCostLimitUsd }: AiConfig): ConfigInput =>
  ({ provider, model, temperature, maxTokens, dailyLimitPerUser, enabled, rollout, hasMinors, dailyCostLimitUsd });

const DEFAULT_TEMPERATURE = 0.3;
const SCOPES: [AiScope, string, string][] = [
  ["TEST_ACCOUNTS", "Chỉ tài khoản thử", "Tài khoản khác nhận nội dung mô phỏng, có nhãn."],
  ["EVERYONE", "Mọi tài khoản đã đồng ý điều khoản AI", "Cần xác nhận trước ở tab Điều kiện provider."],
];
const TABS = [["general", "Chung"], ["features", "Chức năng và hạn mức"], ["prompts", "Hướng dẫn cho AI"], ["rules", "Điều kiện provider"], ["prices", "Giá"]] as const;
type Tab = (typeof TABS)[number][0];

/** /admin/ai-config?tab=: everything an admin decides about AI (P17). */
export function AiConfigPage({ tab: asked }: { tab: string | undefined }) {
  const [tab, setTab] = useState<Tab>(TABS.find(([t]) => t === asked)?.[0] ?? "general");
  return (
    <>
      <PageTitle title="Cấu hình AI" description="Đổi provider, model, hạn mức hoặc tắt AI. Có hiệu lực ngay cho lần gọi tiếp theo, không cần triển khai lại." />
      <TabBar tabs={TABS} value={tab} onChange={(t) => { setTab(t); window.history.replaceState(null, "", `?tab=${t}`); }} />
      {/* Stays mounted: a price or a confirmation is often missing half way through this form. */}
      <div hidden={tab !== "general"}><General /></div>
      {tab === "features" && <AiFeatures />}
      {tab === "prompts" && <AiPrompts />}
      {tab === "rules" && <AiProviderRules />}
      {tab === "prices" && <AiPrices />}
    </>
  );
}

function General() {
  const { data, error, reload } = useLoad<AiConfig>("/v1/ai/admin/config");
  // The PUT reply replaces the loaded settings, so saving needs no second request.
  const [saved, setSaved] = useState<AiConfig | null>(null);
  const config = saved ?? data;
  return (
    <>
      <ErrorBox error={error} onRetry={() => void reload()} />
      {!config && !error && <div role="status"><span className="sr-only">Đang tải</span><Skeleton className="h-80 w-full" /></div>}
      {config && <Settings config={config} onSaved={setSaved} />}
    </>
  );
}

function Settings({ config, onSaved }: { config: AiConfig; onSaved: (c: AiConfig) => void }) {
  const [form, setForm] = useState(() => toInput(config));
  return (
    <div className="grid items-start gap-4 lg:grid-cols-[minmax(0,1.25fr)_minmax(0,1fr)]">
      <ConfigForm config={config} form={form} setForm={setForm} onSaved={onSaved} />
      <div className="grid gap-4">
        <TestPrompt form={form} enabled={config.enabled} />
        <TestAccounts />
      </div>
    </div>
  );
}

function ConfigForm({ config, form, setForm, onSaved }: {
  config: AiConfig; form: ConfigInput; setForm: React.Dispatch<React.SetStateAction<ConfigInput>>; onSaved: (c: AiConfig) => void;
}) {
  const { data: rules } = useLoad<AiProviderRule[]>("/v1/ai/admin/provider-rules");
  const [done, setDone] = useState(false);
  const [noMinors, setNoMinors] = useState(false);
  const act = useAction();
  const set = <K extends keyof ConfigInput>(key: K, value: ConfigInput[K]) => { setDone(false); setForm((f) => ({ ...f, [key]: value })); };
  const option = config.providers.find((p) => p.provider === form.provider);
  const dirty = JSON.stringify(form) !== JSON.stringify(toInput(config));
  const real = form.provider !== "MOCK";
  const banned = real && form.hasMinors && rules?.find((r) => r.provider === form.provider)?.minorsRule === "NOT_ALLOWED";
  const needsWord = config.hasMinors && !form.hasMinors && !noMinors;

  return (
    <Card>
      <CardHeader className="border-b">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <CardTitle className="flex items-center gap-2"><ShieldCheck className="size-4 text-primary" aria-hidden />Cấu hình đang dùng</CardTitle>
          <span className="text-xs text-muted-foreground">Cập nhật {fmtDateTime(config.updatedAt)}{!config.updatedBy && " (tạo từ biến môi trường)"}</span>
        </div>
      </CardHeader>
      <CardContent>
        <form className="grid gap-4 text-sm" onSubmit={(e) => {
          e.preventDefault();
          void act.run(async () => {
            const next = await api<AiConfig>("/v1/ai/admin/config", { method: "PUT", body: form });
            setForm(toInput(next));
            onSaved(next);
            setNoMinors(false);
            setDone(true);
          });
        }}>
          <label className="flex cursor-pointer items-center gap-3 rounded-xl border p-3">
            <input type="checkbox" role="switch" checked={form.enabled} onChange={(e) => set("enabled", e.target.checked)}
              className="relative h-6 w-11 shrink-0 cursor-pointer appearance-none rounded-full bg-input transition-colors after:absolute after:top-[3px] after:left-[3px] after:size-[18px] after:rounded-full after:bg-white after:transition-transform checked:bg-success checked:after:translate-x-5 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-ring motion-reduce:transition-none motion-reduce:after:transition-none" />
            <span>
              <strong className="block text-heading">{form.enabled ? "AI đang bật" : "AI đang tắt"}</strong>
              <span className="block text-xs text-muted-foreground">{form.enabled ? "Mọi tính năng AI gọi mô hình theo cấu hình dưới đây." : "Mọi tính năng AI báo “AI đang tạm tắt”, không gọi mô hình."}</span>
            </span>
          </label>

          <div className="grid items-start gap-4 sm:grid-cols-2">
            <div className="grid gap-1.5">
              <Label htmlFor="ai-provider">Provider</Label>
              <NativeSelect id="ai-provider" value={form.provider} onChange={(e) => {
                // A model name and a temperature belong to one provider, so switching falls back to the new provider's defaults.
                const provider = e.target.value as AiProvider;
                const { model, temperature } = provider === config.provider ? config : { model: "", temperature: null };
                setDone(false);
                setForm((f) => ({ ...f, provider, model, temperature }));
              }}>
                {config.providers.map((p) => <option key={p.provider} value={p.provider}>{AI_PROVIDER[p.provider]}</option>)}
              </NativeSelect>
              {option && !option.keyConfigured && (
                <p className="flex items-start gap-1.5 text-xs font-medium text-warning">
                  <KeyRound className="mt-0.5 size-3.5 shrink-0" aria-hidden />
                  Chưa có API key cho {AI_PROVIDER[form.provider]} trong biến môi trường của ai-service, nên chưa dùng được.
                </p>
              )}
            </div>
            <div className="grid gap-1.5">
              <Label htmlFor="ai-model">Model</Label>
              <Input id="ai-model" value={form.model} maxLength={100} placeholder={option?.defaultModel} aria-describedby="ai-model-hint" onChange={(e) => set("model", e.target.value)} />
              <p id="ai-model-hint" className="text-xs text-muted-foreground">Để trống thì dùng {option?.defaultModel}.</p>
            </div>
          </div>

          {real && (
            <fieldset className="grid gap-2">
              <legend className="mb-1.5 font-medium">Ai dùng {AI_PROVIDER[form.provider]}</legend>
              {SCOPES.map(([value, label, hint]) => (
                <label key={value} className="flex cursor-pointer items-start gap-2.5 rounded-lg border p-3 has-checked:border-primary has-checked:bg-accent">
                  <input type="radio" name="ai-rollout" className="mt-0.5 size-4 shrink-0 accent-primary" checked={form.rollout === value} onChange={() => set("rollout", value)} />
                  <span><strong className="block font-medium text-heading">{label}</strong><span className="block text-xs text-muted-foreground">{hint}</span></span>
                </label>
              ))}
              {banned && (
                <p className="flex items-start gap-1.5 text-xs font-medium text-warning">
                  <TriangleAlert className="mt-0.5 size-3.5 shrink-0" aria-hidden />
                  Điều khoản của {AI_PROVIDER[form.provider]} xét cả ứng dụng: không dùng khi người dưới 18 tuổi có thể vào, kể cả khi chỉ tài khoản thử gọi. Nên thử trên một bản cài riêng mà học sinh không vào được.
                </p>
              )}
            </fieldset>
          )}

          <div className="grid gap-2">
            <label className="flex cursor-pointer items-start gap-2.5">
              <input type="checkbox" className="mt-0.5 size-4 shrink-0 accent-primary" checked={form.hasMinors} onChange={(e) => { setNoMinors(false); set("hasMinors", e.target.checked); }} />
              <span>
                <strong className="block font-medium text-heading">Hệ thống có người dùng dưới 18 tuổi</strong>
                <span className="block text-xs text-muted-foreground">Khi mục này bật, provider cấm người dưới 18 tuổi không mở được cho mọi tài khoản.</span>
              </span>
            </label>
            {config.hasMinors && !form.hasMinors && (
              <label className="flex cursor-pointer items-start gap-2.5 rounded-lg border border-warning/40 bg-pastel-1 p-3 font-medium text-warning">
                <input type="checkbox" className="mt-0.5 size-4 shrink-0 accent-primary" checked={noMinors} onChange={(e) => setNoMinors(e.target.checked)} />
                Tôi xác nhận Lumi không có người dùng dưới 18 tuổi. Lần đổi này được ghi lại cùng tên tôi.
              </label>
            )}
          </div>

          <div className="grid gap-1.5">
            <Label htmlFor="ai-temp">Nhiệt độ: {form.temperature === null ? "mô hình tự chọn" : form.temperature.toFixed(2)}</Label>
            <label className="flex w-fit items-center gap-2 py-1.5">
              <input type="checkbox" className="size-4 accent-primary" checked={form.temperature === null}
                onChange={(e) => set("temperature", e.target.checked ? null : config.temperature ?? DEFAULT_TEMPERATURE)} />
              Để mô hình tự chọn
            </label>
            <input id="ai-temp" type="range" min={0} max={2} step={0.05} className="accent-primary disabled:opacity-50" disabled={form.temperature === null}
              value={form.temperature ?? DEFAULT_TEMPERATURE} aria-describedby="ai-temp-hint" onChange={(e) => set("temperature", Number(e.target.value))} />
            <p id="ai-temp-hint" className="text-xs text-muted-foreground">
              {form.provider === "CLAUDE" ? "Claude không nhận nhiệt độ nên giá trị này không được gửi."
                : "Thấp: trả lời ổn định, sát quy định. Cao: đa dạng hơn. Một số mô hình mới chỉ nhận giá trị của chính nó và báo lỗi với số khác."}
            </p>
          </div>

          <div className="grid items-start gap-4 sm:grid-cols-2">
            <div className="grid gap-1.5">
              <Label htmlFor="ai-tokens">Số token tối đa mỗi câu trả lời</Label>
              <Input id="ai-tokens" type="number" required min={1} max={8192} value={form.maxTokens || ""} aria-describedby="ai-tokens-hint" onChange={(e) => set("maxTokens", Number(e.target.value))} />
              <p id="ai-tokens-hint" className="text-xs text-muted-foreground">Dùng cho hỏi đáp và thử prompt. Các chức năng khác có mức riêng.</p>
            </div>
            <div className="grid gap-1.5">
              <Label htmlFor="ai-limit">Hạn mức mỗi tài khoản (lượt/ngày)</Label>
              <Input id="ai-limit" type="number" required min={1} max={10000} value={form.dailyLimitPerUser || ""} aria-describedby="ai-limit-hint"
                onChange={(e) => set("dailyLimitPerUser", Number(e.target.value))} />
              <p id="ai-limit-hint" className="text-xs text-muted-foreground">Tính chung mọi chức năng AI. 1 lượt = 1 thao tác của người dùng.</p>
            </div>
            <div className="grid gap-1.5">
              <Label htmlFor="ai-cost">Trần chi phí mỗi ngày (USD)</Label>
              <Input id="ai-cost" type="number" min={0.01} max={100000} step={0.01} value={form.dailyCostLimitUsd ?? ""} placeholder="Không giới hạn" aria-describedby="ai-cost-hint"
                onChange={(e) => set("dailyCostLimitUsd", e.target.value === "" ? null : Number(e.target.value))} />
              <p id="ai-cost-hint" className="text-xs text-muted-foreground">Hôm nay khoảng {fmtCost(config.costTodayUsd)}. Chạm trần thì provider thật dừng tới 0 giờ, bản mô phỏng vẫn chạy.</p>
            </div>
          </div>

          <ErrorBox error={act.error} />
          {done && !dirty && <p role="status" className="flex items-center gap-1.5 font-medium text-success"><CheckCircle2 className="size-4" aria-hidden />Đã lưu. Lần gọi AI tiếp theo dùng cấu hình mới.</p>}
          <div className="flex flex-wrap gap-2">
            <Button type="submit" disabled={act.pending || !dirty || needsWord}>{act.pending ? "Đang lưu…" : "Lưu cấu hình"}</Button>
            <Button type="button" variant="outline" disabled={act.pending || !dirty} onClick={() => { setDone(false); setNoMinors(false); setForm(toInput(config)); }}>Hoàn tác</Button>
          </div>
        </form>
      </CardContent>
    </Card>
  );
}

const SAMPLE = "Tôi là phụ huynh bé An, email a@b.com, số 0912345678. Gợi ý giúp tôi cách ôn Toán lớp 9 trước kỳ thi vào lớp 10.";

function TestPrompt({ form, enabled }: { form: ConfigInput; enabled: boolean }) {
  const [prompt, setPrompt] = useState(SAMPLE);
  const [result, setResult] = useState<{ maskedPrompt: string; response: string } | null>(null);
  const act = useAction();
  const reason = act.error instanceof ApiError ? (act.error.details as { reason?: string } | undefined)?.reason : undefined;
  return (
    <Card>
      <CardHeader className="border-b">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <CardTitle className="flex items-center gap-2"><Send className="size-4 text-primary" aria-hidden />Thử prompt</CardTitle>
          <Link href="/admin/ai-logs" className="text-sm font-medium text-primary hover:underline">Xem nhật ký</Link>
        </div>
      </CardHeader>
      <CardContent className="grid gap-3 text-sm">
        <p className="text-muted-foreground">
          Gọi {AI_PROVIDER[form.provider]} với cấu hình <strong>đang điền</strong>, kể cả khi chưa lưu. Dữ liệu cá nhân được che, tính lượt của bạn và ghi nhật ký (Thử prompt).
          {!enabled && " AI đang tắt nên sẽ nhận câu báo tạm tắt."}
        </p>
        <Textarea aria-label="Prompt thử" rows={5} maxLength={4000} value={prompt} onChange={(e) => setPrompt(e.target.value)} />
        <Button className="w-fit" disabled={act.pending || !prompt.trim()} onClick={() => {
          setResult(null);
          const { provider, model, temperature, maxTokens } = form;
          void act.run(async () => setResult(await api("/v1/ai/admin/config/test-prompt", { method: "POST", body: { prompt: prompt.trim(), provider, model, temperature, maxTokens } })));
        }}>
          <Send aria-hidden />{act.pending ? "Đang gọi…" : "Gửi thử"}
        </Button>
        <ErrorBox error={act.error} />
        {reason && <p className="text-xs break-words text-muted-foreground">Provider báo: {reason}</p>}
        {result && (
          <dl className="grid gap-1" role="status">
            <dt className="text-xs font-semibold text-muted-foreground">Prompt đã gửi mô hình (đã che)</dt>
            <dd className="rounded-lg bg-muted p-3 break-words whitespace-pre-wrap">{result.maskedPrompt}</dd>
            <dt className="mt-2 text-xs font-semibold text-muted-foreground">Phản hồi</dt>
            <dd className="rounded-lg bg-muted p-3 break-words whitespace-pre-wrap">{result.response}</dd>
          </dl>
        )}
      </CardContent>
    </Card>
  );
}

/** The accounts that reach the real provider while it is not open to everyone. */
function TestAccounts() {
  const list = useLoad<AiTestAccount[]>("/v1/ai/admin/test-accounts");
  const accounts = useLoad<AdminAccount[]>("/v1/identity/admin/accounts");
  const [id, setId] = useState("");
  const [adult, setAdult] = useState(false);
  const act = useAction();
  const label = (accountId: string) => {
    const a = accounts.data?.find((x) => x.id === accountId);
    return a ? `${a.email ?? a.username} · ${ROLE_LABEL[a.role]}` : accountId;
  };
  const open = accounts.data?.filter((a) => (a.role === "LEARNER" || a.role === "TUTOR") && !list.data?.some((t) => t.accountId === a.id)) ?? [];

  return (
    <Card>
      <CardHeader className="border-b"><CardTitle className="flex items-center gap-2"><UserCheck className="size-4 text-primary" aria-hidden />Tài khoản thử</CardTitle></CardHeader>
      <CardContent className="grid gap-3 text-sm">
        <p className="text-muted-foreground">Dùng provider thật khi phạm vi là “Chỉ tài khoản thử”. Provider phải đọc nội dung họ nhập, nên chỉ nhập dữ liệu giả.</p>
        <ErrorBox error={list.error ?? accounts.error} onRetry={() => { void list.reload(); void accounts.reload(); }} />
        {!list.data && !list.error && <div role="status"><span className="sr-only">Đang tải</span><Skeleton className="h-16 w-full" /></div>}
        {list.data?.length === 0 && <p>Chưa có tài khoản nào.</p>}
        {!!list.data?.length && (
          <ul className="grid divide-y rounded-lg border">
            {list.data.map((t) => (
              <li key={t.accountId} className="flex items-center justify-between gap-2 px-3 py-1.5">
                <span className="min-w-0 break-words">{label(t.accountId)}</span>
                <Button variant="ghost" size="icon" disabled={act.pending} aria-label={`Bỏ tài khoản thử ${label(t.accountId)}`}
                  onClick={() => void act.run(async () => { await api(`/v1/ai/admin/test-accounts/${t.accountId}`, { method: "DELETE" }); await list.reload(); })}><Trash2 aria-hidden /></Button>
              </li>
            ))}
          </ul>
        )}
        <form className="grid gap-3" onSubmit={(e) => {
          e.preventDefault();
          void act.run(async () => { await api("/v1/ai/admin/test-accounts", { method: "POST", body: { accountId: id, adult } }); setId(""); setAdult(false); await list.reload(); });
        }}>
          <NativeSelect aria-label="Tài khoản thêm vào danh sách thử" required value={id} onChange={(e) => setId(e.target.value)}>
            <option value="">Chọn tài khoản</option>
            {open.map((a) => <option key={a.id} value={a.id}>{label(a.id)}</option>)}
          </NativeSelect>
          <label className="flex cursor-pointer items-start gap-2.5">
            <input type="checkbox" className="mt-0.5 size-4 shrink-0 accent-primary" checked={adult} onChange={(e) => setAdult(e.target.checked)} />
            Người dùng tài khoản này từ 18 tuổi trở lên và chỉ nhập dữ liệu giả.
          </label>
          <ErrorBox error={act.error} />
          <Button type="submit" variant="outline" className="w-fit" disabled={act.pending || !id || !adult}>Thêm tài khoản thử</Button>
        </form>
      </CardContent>
    </Card>
  );
}
