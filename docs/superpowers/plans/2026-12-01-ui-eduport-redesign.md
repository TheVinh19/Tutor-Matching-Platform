# Làm mới giao diện web kiểu Eduport — Kế hoạch triển khai

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Đổi diện mạo toàn bộ `web/` sang phong cách Eduport (xanh dương giáo dục, nhấn vàng, thẻ pastel): theme mới, khung riêng cho trang công khai / đăng nhập / workspace có sidebar, làm lại trang chủ, tìm gia sư, hồ sơ gia sư, đăng nhập và trang Tổng quan.

**Architecture:** Theme đi qua token CSS trong `globals.css`, nên mọi trang đổi màu cùng lúc. Root layout chỉ còn `<html>/<body>`. Mỗi route group có layout riêng: `(public)` có header và footer, `(auth)` có header và khung 2 cột, `(workspace)` có `WorkspaceShell` với sidebar theo vai trò. Logic nghiệp vụ, route và API giữ nguyên. Ngoại lệ duy nhất: trang `/tutors` khởi tạo bộ lọc từ URL.

**Tech Stack:** Next.js 16 App Router, React 19, Tailwind v4 (`@theme inline`), shadcn trên Base UI 1.9, lucide-react 1.75, `node:test` có sẵn trong Node 24 cho unit test (không thêm dependency).

**Spec:** `docs/superpowers/specs/2026-12-01-ui-eduport-redesign-design.md`

## Global Constraints

- Không thêm dependency npm. Không đổi route, backend hay cách gọi API. Ngoại lệ: `/tutors` đọc `subjects`/`mode` từ URL (Task 3).
- Tên thương hiệu **Lumi**. Font **Be Vietnam Pro**, thêm weight `800`.
- Màu (hex): primary `#C2410C` (cam, người dùng yêu cầu giữ màu cam), heading/foreground `#24292D`, muted-foreground `#595D69`, border `#E8ECF1`, accent `#FFF1E6`, page `#F5F7F9`, navy `#1D3B53`, highlight `#F7C32E`, pastel `#FEF5E4` / `#ECEEF1` / `#F1EEFB` / `#E7F5F6`, info `#066AC9` trên `#E6F0FA`, radius `0.5rem`.
- **Điều chỉnh so với spec để đạt WCAG AA** (đã tính tương phản): chữ success `#047857` (spec `#0A8F67` chỉ đạt 3.7:1) trên `#E7F8F3`; chữ warning `#92400E` (spec `#B7791F` chỉ đạt 3.4:1) trên `#FEF5E4`; destructive `#C42032` (spec `#D6293E` chỉ đạt 4.3:1 trên nền badge); viền control `--input` `#8C939E` (viền `#E8ECF1` chỉ đạt 1.2:1, cần ≥3:1). `--border` vẫn là `#E8ECF1` cho card và đường kẻ.
- Không chép code, hình hay tài nguyên của Eduport. Không có số liệu giả: con số chỉ lấy từ API sẵn có; không có thì dùng câu mô tả không kèm số. Không tải ảnh ngoài lúc runtime. Hình hero là SVG tự vẽ, có `aria-hidden="true"`.
- Không bao giờ truyền `session.token` xuống client component. Chỉ truyền `Pick<Session, "email" | "role">`.
- Responsive: dưới 768px một cột, `px-4`; từ 768px `px-6`; từ 1024px (`lg`) hiện sidebar và hero 2 cột. Không tràn ngang ở 360px.
- Mỗi trang đúng một `<h1>`. Focus ring 2px theo `--ring`. Chỉ làm light theme, không sửa khối `.dark`.
- Sau mỗi task, rebuild container web (chạy từ gốc repo): `docker compose -p giasu --env-file .env -f infra/compose.yaml up -d --build web`, rồi kiểm tra ở http://localhost:3000. Đăng nhập bằng nút tài khoản demo trên `/login`.
- Commit theo Conventional Commits (`feat(web): …`), kết thúc bằng `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.

## Review Focus

1. **Viewport 360px:** trang chủ, `/tutors`, `/tutors/[id]`, `/login` và một trang workspace có bảng rộng (`/support`) không cuộn ngang cả trang. Bảng cuộn trong khung của nó, vì vậy `<main>` của shell phải có `min-w-0`. Kiểm tra ở Task 2, 3, 4, 5 và Task 7.
2. **Mọi trạng thái đăng nhập trên header công khai** (khách, LEARNER, TUTOR, ADMIN, SUPPORT): "Vào trang của tôi" trỏ đúng `HOME_BY_ROLE`; ẩn "Trở thành gia sư" khi đã đăng nhập; "Đăng xuất" đưa về `/login`; `email` rỗng không làm vỡ avatar. Kiểm tra ở Task 2.
3. **API lỗi hoặc rỗng ở trang chủ:** tutor-service tắt hoặc không có gia sư thì không hiện ErrorBox, ẩn mục gia sư, thẻ số liệu hiện "—", form tìm kiếm vẫn gửi được. Kiểm tra ở Task 4.
4. **Chỉ dùng bàn phím:** nút menu mobile đổi `aria-expanded`; menu tài khoản mở bằng Enter, đóng bằng Esc và trả focus về nút; link sidebar có focus ring và `aria-current="page"` đúng mục. Kiểm tra ở Task 2.
5. **Tham số URL lạ ở `/tutors`:** `?subjects=&mode=HACK` tải danh sách không lọc; mã môn không tồn tại hiện trạng thái rỗng hoặc ErrorBox, không crash. Unit test phần parse ở Task 3, kiểm tra tay ở Task 3.

---

## Bản đồ file

| File | Trách nhiệm |
|---|---|
| `web/src/app/globals.css` | Token màu và mapping `@theme inline` |
| `web/src/components/ui/{button,input,badge}.tsx` | Cỡ control, 3 biến thể badge mới |
| `web/src/components/common.tsx` | `PageTitle` đổi kiểu, `StatusBadge` nhận `Tone`, `StatCard` mới |
| `web/src/config/labels.ts` | `Tone` và màu trạng thái |
| `web/src/components/layout/active-href.ts` (+ `.test.ts`) | Chọn mục menu đang mở theo pathname |
| `web/src/components/layout/nav-config.ts` | Menu theo vai trò, nhãn vai trò, link thông báo |
| `web/src/components/layout/{logo,account-menu,public-header,site-footer,workspace-shell,auth-showcase}.tsx` | Khung giao diện |
| `web/src/app/{layout,(public)/layout,(auth)/layout,(workspace)/layout}.tsx` | Gắn khung theo route group |
| `web/src/features/tutors/search-params.ts` (+ `.test.ts`) | Parse `subjects`/`mode` từ URL |
| `web/src/features/tutors/tutor-card.tsx` | Thẻ gia sư dùng chung (trang chủ và `/tutors`) |
| `web/src/features/home/{hero-art,home-top}.tsx` | Hero, ô tìm kiếm, số liệu, gia sư trên trang chủ |
| Xoá `web/src/components/layout/{site-header,logout-button}.tsx` | Được thay bằng khung mới |

---

### Task 1: Theme token và component nền tảng

**Files:**
- Modify: `web/src/app/globals.css` (khối `@theme inline` và `:root`)
- Modify: `web/src/app/layout.tsx:8` (weight font)
- Modify: `web/src/components/ui/button.tsx`, `input.tsx`, `badge.tsx`
- Modify: `web/src/components/common.tsx`
- Modify: `web/src/config/labels.ts`

**Interfaces:**
- Produces: utility Tailwind `bg-page`, `text-heading`, `bg-navy`, `bg-highlight`, `bg-pastel-1..4`, `text-success`/`bg-success-soft`, `text-warning`/`bg-warning-soft`, `text-info`/`bg-info-soft`.
- Produces: `Badge` có thêm `variant: "success" | "warning" | "info"`.
- Produces: `export type Tone = "default" | "secondary" | "outline" | "destructive" | "success" | "warning" | "info"` trong `config/labels.ts`; `StatusBadge({ value }: { value: [string, Tone] })`.
- Produces: `export function StatCard({ label, value, hint, icon, tone, href }: { label: React.ReactNode; value: React.ReactNode; hint?: string; icon: LucideIcon; tone: 1 | 2 | 3 | 4; href?: string })` trong `components/common.tsx`.

- [ ] **Step 1: Đổi giá trị trong `:root`** (chỉ các dòng dưới đây; giữ nguyên `--chart-*`, `--sidebar-*` và `.dark`)

```css
    --background: #FFFFFF;
    --foreground: #24292D;
    --card: #FFFFFF;
    --card-foreground: #24292D;
    --popover: #FFFFFF;
    --popover-foreground: #24292D;
    --primary: #C2410C;
    --primary-foreground: #FFFFFF;
    --secondary: #F5F7F9;
    --secondary-foreground: #24292D;
    --muted: #F5F7F9;
    --muted-foreground: #595D69;
    --accent: #FFF1E6;
    --accent-foreground: #C2410C;
    --destructive: #C42032;
    --border: #E8ECF1;
    --input: #8C939E;
    --ring: #C2410C;
    --radius: 0.5rem;
    --page: #F5F7F9;
    --heading: #24292D;
    --navy: #1D3B53;
    --highlight: #F7C32E;
    --pastel-1: #FEF5E4;
    --pastel-2: #ECEEF1;
    --pastel-3: #F1EEFB;
    --pastel-4: #E7F5F6;
    --success: #047857;
    --success-soft: #E7F8F3;
    --warning: #92400E;
    --warning-soft: #FEF5E4;
    --info: #066AC9;
    --info-soft: #E6F0FA;
```

- [ ] **Step 2: Thêm mapping vào `@theme inline`:** `--color-page`, `--color-heading`, `--color-navy`, `--color-highlight`, `--color-pastel-1` … `--color-pastel-4`, `--color-success`, `--color-success-soft`, `--color-warning`, `--color-warning-soft`, `--color-info`, `--color-info-soft`. Mỗi biến trỏ `var(--<tên>)`.

- [ ] **Step 3: Font và cỡ control**
  - `layout.tsx`: `weight: ["400", "500", "600", "700", "800"]`.
  - `button.tsx`: size `default` thành `h-9 gap-1.5 px-3` (giữ các class `has-data-[icon=…]` đang có); size `lg` thành `h-10 gap-2 px-4`. Không đổi các size khác.
  - `input.tsx` và `selectClass` trong `common.tsx`: đổi `h-8` thành `h-9`.

- [ ] **Step 4: Badge.** Thêm vào `badgeVariants.variants.variant`: `success: "bg-success-soft text-success"`, `warning: "bg-warning-soft text-warning"`, `info: "bg-info-soft text-info"`.

- [ ] **Step 5: `labels.ts`.** Export `Tone` với 7 giá trị như trên. Đổi màu trạng thái theo quy tắc: đang chờ là `warning`, đang diễn ra là `info`, đạt hoặc xong là `success`, trung tính là `outline`, xấu là `destructive`:

| Map | Giá trị mới (giá trị không ghi thì giữ nguyên) |
|---|---|
| `PROFILE_STATUS` | PENDING `warning`, APPROVED `success` |
| `PLAN_STATUS` | REQUESTED `warning`, PROPOSED `warning`, CONFIRMED `info`, HOAN_TAT_NGHIA_VU `success` |
| `SESSION_STATUS` | HELD `warning`, SCHEDULED `info`, IN_PROGRESS `info`, COMPLETED_PENDING_CONFIRM `warning`, CONFIRMED `success` |
| `RANK_FLAG` | ELIGIBLE_UP `success` |
| `CASE_STATUS` | OPEN `warning` |
| `REVIEW_STATUS`, `QUESTION_STATUS` | PENDING `warning`, APPROVED `success` |
| `TICKET_STATUS` | NEW `warning`, IN_PROGRESS `info`, RESOLVED `success` |
| `TIER_LABEL` | 1 `success`, 2 `info`, 3 `warning` |
| `PROPOSAL_STATUS` | PENDING `warning`, APPROVED `success` |

- [ ] **Step 6: `common.tsx`.**
  - `StatusBadge` nhận `value: [string, Tone]`, import `Tone` từ `@/config/labels`.
  - `PageTitle`: thẻ h1 dùng `text-2xl font-bold tracking-tight text-heading`.
  - Thêm `StatCard`: khối `rounded-xl p-4` với nền pastel theo `tone`. Dùng map tĩnh `{1: "bg-pastel-1", …}` vì Tailwind không sinh được class ghép động. Icon nằm trong ô trắng `size-10 rounded-lg`. `value` dùng `text-2xl font-bold text-heading tabular-nums`. `label` dùng `text-sm text-heading`, `hint` dùng `text-xs text-muted-foreground`. Có `href` thì bọc bằng `next/link`, thêm hover viền primary và `focus-visible:ring-2 ring-ring`.

- [ ] **Step 7: Kiểm tra**

Chạy trong `web/`: `npm run typecheck`. Kết quả mong đợi: exit 0, không in lỗi.
Chạy: `npm run build`. Kết quả mong đợi: in "Compiled successfully" và bảng route.
Rebuild docker. Trên trình duyệt, kiểm tra: nút chính màu cam `#C2410C` và cao 36px; `/tutors` hiện badge Hạng màu xanh; đăng nhập learner1, mở một kế hoạch thì badge trạng thái có màu theo bảng Step 5; không trang nào vỡ bố cục. Lúc này header cũ vẫn còn, đó là đúng.

- [ ] **Step 8: Commit**

```bash
git add web/src/app/globals.css web/src/app/layout.tsx web/src/components web/src/config/labels.ts
git commit -m "feat(web): Eduport theme tokens, status colors and StatCard"
```

---

### Task 2: Khung giao diện cho 3 route group

**Files:**
- Modify: `web/tsconfig.json` (thêm `"allowImportingTsExtensions": true` sau `"noEmit": true`)
- Modify: `web/package.json` (script `"test": "node --test \"src/**/*.test.ts\""`)
- Modify: `.github/workflows/ci.yml` (thêm `- run: npm test` sau `npm run typecheck` trong job `frontend`)
- Create: `web/src/components/layout/active-href.ts`, `active-href.test.ts`
- Create: `web/src/components/layout/nav-config.ts`, `logo.tsx`, `account-menu.tsx`, `public-header.tsx`, `site-footer.tsx`, `workspace-shell.tsx`
- Create: `web/src/app/(public)/layout.tsx`, `web/src/app/(auth)/layout.tsx`, `web/src/app/(workspace)/layout.tsx`
- Modify: `web/src/app/layout.tsx` (chỉ còn `<html lang="vi">` + `<body className="min-h-screen bg-background text-foreground antialiased">{children}</body>`)
- Modify (tạm, Task 3/4 viết lại): `web/src/app/(public)/page.tsx`, `tutors/page.tsx`, `tutors/[id]/page.tsx`: bọc nội dung trong `<div className="mx-auto max-w-6xl px-4 py-8">`
- Delete: `web/src/components/layout/site-header.tsx`, `logout-button.tsx`

**Interfaces:**
- Produces: `export function activeHref(pathname: string, hrefs: readonly string[]): string | null`. Trả về href dài nhất thoả `pathname === h || pathname.startsWith(h + "/")`, không có thì `null`. File không import gì, để `node --test` chạy được.
- Produces (`nav-config.ts`): `export type NavItem = { href: string; label: string; icon: LucideIcon }`, `export type NavGroup = { title: string; items: NavItem[] }`, `export const NAV: Record<Role, NavGroup[]>`, `export const ROLE_LABEL: Record<Role, string>` (chuyển từ `site-header.tsx`), `export const NOTIFICATIONS_HREF: Partial<Record<Role, string>> = { LEARNER: "/learner/notifications", TUTOR: "/tutor/notifications" }`.
- Lưu ý: `Session` trong Task này là type của `@/lib/session` (phiên đăng nhập), không phải `Session` của `@/types/api` (buổi học).
- Produces: `Logo({ inverse }: { inverse?: boolean })`, `AccountMenu({ email, role }: Pick<Session, "email" | "role">)`, `PublicHeader({ account }: { account: Pick<Session, "email" | "role"> | null })`, `SiteFooter()`, `WorkspaceShell({ email, role, children }: Pick<Session, "email" | "role"> & { children: React.ReactNode })`.

- [ ] **Step 1: Cấu hình test** (sửa tsconfig, package.json và ci.yml như phần Files)

- [ ] **Step 2: Viết test trước** (`web/src/components/layout/active-href.test.ts`)

```ts
import test from "node:test";
import assert from "node:assert/strict";
import { activeHref } from "./active-href.ts";

const LEARNER = ["/learner", "/learner/schedule", "/learner/exams", "/tutors"];

test("exact match picks the item", () => assert.equal(activeHref("/learner", LEARNER), "/learner"));
test("deep link picks the longest prefix", () => assert.equal(activeHref("/learner/exams/42", LEARNER), "/learner/exams"));
test("detail page without its own item falls back to the area home", () => assert.equal(activeHref("/learner/plans/7", LEARNER), "/learner"));
test("prefix must end at a path segment", () => assert.equal(activeHref("/tutors", ["/tutor", "/tutor/profile"]), null));
test("no match returns null", () => assert.equal(activeHref("/admin", LEARNER), null));
```

- [ ] **Step 3: Chạy test và xác nhận đang fail.** Chạy trong `web/`: `npm test`. Kết quả mong đợi: FAIL với `ERR_MODULE_NOT_FOUND` vì chưa có `active-href.ts`.

- [ ] **Step 4: Viết `activeHref`** trong `active-href.ts` theo Interfaces.

- [ ] **Step 5: Chạy lại test.** Chạy: `npm test`. Kết quả mong đợi: `ℹ pass 5`, `ℹ fail 0`. Cảnh báo "Reparsing as ES module" là bình thường.

- [ ] **Step 6: `nav-config.ts`.** Icon lấy từ `lucide-react`. Giữ nguyên mọi href:

| Vai trò | Nhóm và mục `(href · nhãn · icon)` |
|---|---|
| LEARNER | **Học tập**: `/learner` Tổng quan LayoutDashboard · `/learner/schedule` Lịch học CalendarDays · `/learner/exams` Bài kiểm tra ClipboardList · `/tutors` Tìm gia sư UserSearch. **Tài khoản**: `/learner/notifications` Thông báo Bell · `/learner/support` Hỗ trợ LifeBuoy |
| TUTOR | **Giảng dạy**: `/tutor` Tổng quan LayoutDashboard · `/tutor/availability` Lịch rảnh CalendarClock · `/tutor/schedule` Lịch dạy CalendarDays · `/tutor/exams` Khảo thí ClipboardList. **Phát triển**: `/tutor/profile` Hồ sơ UserRound · `/tutor/rank` EXP & Hạng Trophy · `/tutor/reviews` Nhận xét MessageSquareText. **Tài khoản**: `/tutor/notifications` Thông báo Bell · `/tutor/support` Hỗ trợ LifeBuoy |
| ADMIN | **Kiểm duyệt**: `/admin` Duyệt hồ sơ BadgeCheck · `/admin/ranks` Xét Hạng Trophy · `/admin/reviews` Nhận xét MessageSquareText · `/admin/questions` Câu hỏi ListChecks. **Vận hành**: `/admin/cases` Vụ việc Scale · `/admin/support` CSKH HeartHandshake · `/tutors` Xem gia sư UserSearch |
| SUPPORT | **Chăm sóc**: `/support` Tổng quan LayoutDashboard · `/support/care` Chăm sóc HeartHandshake · `/support/tickets` Phiếu hỗ trợ Ticket. **Xử lý**: `/support/cases` Vụ việc Scale · `/support/faqs` FAQ CircleQuestionMark |

`ROLE_LABEL = { LEARNER: "Học sinh", TUTOR: "Gia sư", ADMIN: "Quản trị", SUPPORT: "CSKH" }`.

- [ ] **Step 7: `logo.tsx` và `account-menu.tsx`**
  - `Logo` là link về `/`. Bên trái là icon `GraduationCap` trong ô `size-8 rounded-lg bg-primary text-white`, bên phải chữ "Lumi" `text-lg font-extrabold`. Màu chữ là `text-heading`, khi `inverse` thì `text-white`.
  - `AccountMenu` (`"use client"`) dùng Base UI Menu: `Menu.Root` › `Menu.Trigger` › `Menu.Portal` › `Menu.Positioner` (`sideOffset={8}`, `align="end"`) › `Menu.Popup`.
    - Trigger: avatar tròn `size-9 bg-accent text-primary font-semibold`, chữ là `email?.charAt(0).toUpperCase() || "?"`. Từ `md` hiện thêm email cắt ngắn (`max-w-40 truncate`) và `ChevronDown`. Có `aria-label={"Tài khoản " + email}`.
    - Popup: `z-50 min-w-56 rounded-xl border bg-popover p-1 shadow-[0_12px_40px_rgb(29_59_83/0.12)]`. Dòng đầu là email kèm `ROLE_LABEL[role]`. Tiếp theo là `Menu.LinkItem render={<Link href={HOME_BY_ROLE[role]} />}` "Trang của tôi", và `Menu.Item` "Đăng xuất" (icon LogOut) chạy `await fetch("/auth/logout", { method: "POST" }); window.location.href = "/login"` (chuyển từ `logout-button.tsx`). Item dùng `rounded-lg px-3 py-2 text-sm data-highlighted:bg-muted`.

- [ ] **Step 8: `public-header.tsx` (`"use client"`) và `site-footer.tsx`**
  - Header: `sticky top-0 z-30 border-b bg-white/95 backdrop-blur`. Phần trong `mx-auto flex h-16 max-w-6xl items-center gap-6 px-4`.
    - Link nav: Trang chủ `/`, Tìm gia sư `/tutors`, Trở thành gia sư `/register` (ẩn khi `account` khác null). Mục đang mở do `activeHref(usePathname(), …)` quyết định, được tô `text-primary` và gắn `aria-current="page"`.
    - Từ `md`, bên phải: khách thấy `Đăng nhập` (outline) và `Đăng ký` (default); đã đăng nhập thấy `Vào trang của tôi` (link tới `HOME_BY_ROLE[account.role]`) và `AccountMenu`.
    - Dưới `md`: nút icon `Menu`/`X` có `aria-label` "Mở menu"/"Đóng menu", `aria-expanded`, `aria-controls="public-menu"`. Nút mở panel `#public-menu` dưới header chứa các link và nút trên; bấm link thì đóng panel.
  - Footer: `bg-navy text-white/80`, viền trên `border-t-4 border-highlight`, lưới 3 cột từ `md`:
    1. `Logo inverse` và câu "Nền tảng kết nối gia sư: tìm đúng người, học theo kế hoạch, theo dõi tiến bộ."
    2. **Khám phá**: Trang chủ, Tìm gia sư.
    3. **Tài khoản**: Đăng nhập, Đăng ký, Trở thành gia sư (`/register`).

    Dòng cuối "© 2026 Lumi". Không ghi số điện thoại hay email liên hệ.

- [ ] **Step 9: `workspace-shell.tsx` (`"use client"`)**
  - Bố cục `min-h-screen bg-page lg:grid lg:grid-cols-[240px_1fr]`.
  - Sidebar (`hidden lg:flex sticky top-0 h-screen flex-col border-r bg-white`):
    - Trên cùng là `Logo` trong dải `h-14 border-b px-4`.
    - Giữa là `<nav aria-label="Điều hướng chính">`, mỗi `NavGroup` có tiêu đề `px-3 pt-4 pb-1 text-[11px] font-semibold uppercase tracking-wider text-muted-foreground`. Mục menu: `flex items-center gap-3 rounded-lg px-3 py-2 text-sm font-medium text-heading hover:bg-muted`. Mục đang mở (`activeHref(pathname, mọi href của vai trò)`) thêm `bg-accent text-primary` và `aria-current="page"`.
    - Dưới cùng là chip `ROLE_LABEL[role]`.
  - Cột phải `min-w-0 flex flex-col`:
    - Top bar `sticky top-0 z-30 flex h-14 items-center gap-3 border-b bg-white px-4 md:px-6`. Bên trái có nút menu mobile (`lg:hidden`, cùng pattern với public header, `aria-controls="workspace-nav-mobile"`) và `Logo` (`lg:hidden`). Bên phải có chuông `Bell` (chỉ khi có `NOTIFICATIONS_HREF[role]`, là link thường có `aria-label="Thông báo"`, không có badge số) và `AccountMenu`.
    - Panel mobile `#workspace-nav-mobile` (`lg:hidden border-b bg-white`) hiện cùng component nav; bấm link thì đóng.
    - `<main className="min-w-0 flex-1 px-4 py-6 md:px-6 lg:px-8"><div className="mx-auto max-w-6xl">{children}</div></main>`.

- [ ] **Step 10: Layout và dọn file**
  - `(public)/layout.tsx` (server): `const s = await getSession()` rồi render `<PublicHeader account={s && { email: s.email, role: s.role }} />`, `<main>{children}</main>`, `<SiteFooter />`.
  - `(auth)/layout.tsx` (tạm, Task 5 làm lại): `<PublicHeader account={null} />` và `<main className="mx-auto max-w-6xl px-4 py-8">{children}</main>`.
  - `(workspace)/layout.tsx` (server): có session thì render `<WorkspaceShell email={s.email} role={s.role}>{children}</WorkspaceShell>`; không có thì `redirect("/login")` từ `next/navigation`.
  - Sửa root layout, bọc container tạm cho 3 trang public, xoá 2 file cũ. Grep `site-header` và `logout-button` phải không còn kết quả.

- [ ] **Step 11: Kiểm tra lệnh.** Chạy trong `web/`: `npm run typecheck && npm test && npm run build`. Kết quả mong đợi: cả ba thành công, `ℹ fail 0`.

- [ ] **Step 12: Kiểm tra trình duyệt** (sau khi rebuild docker)
  - Review Focus 2: lần lượt là khách, rồi đăng nhập learner1, tutor1, admin, support. Ở mỗi lần kiểm tra trên `/` và `/tutors`: nút "Vào trang của tôi" đúng trang nhà, "Trở thành gia sư" chỉ hiện với khách, "Đăng xuất" về `/login`.
  - Review Focus 4: dùng phím Tab để đi qua header và sidebar; mở rồi đóng menu tài khoản bằng Enter và Esc; mở `/learner/exams/<id>` thì mục "Bài kiểm tra" sáng.
  - Review Focus 1: thu cửa sổ về 360px, mở `/support` và `/learner`. Không cuộn ngang trang; nút "Mở menu" mở được nav.

- [ ] **Step 13: Commit**

```bash
git add -A web/src web/tsconfig.json web/package.json .github/workflows/ci.yml
git commit -m "feat(web): role-based workspace shell, public header and footer"
```

---

### Task 3: Tìm gia sư và hồ sơ gia sư

**Files:**
- Create: `web/src/features/tutors/search-params.ts`, `search-params.test.ts`
- Create: `web/src/features/tutors/tutor-card.tsx`
- Modify: `web/src/app/(public)/tutors/page.tsx`, `web/src/app/(public)/tutors/[id]/page.tsx`
- Modify: `web/src/features/tutors/search-page.tsx`, `tutor-detail.tsx`

**Interfaces:**
- Consumes: `StatCard`/`Badge` (Task 1), container và public layout (Task 2).
- Produces: `export type InitialFilters = { subjects: string[]; mode: "" | "ONLINE" | "OFFLINE" }`, `export function filtersFromParams(sp: Record<string, string | string[] | undefined>): InitialFilters` (file không import gì).
- Produces: `TutorSearchPage({ initial }: { initial: InitialFilters })`.
- Produces: `export function TutorCard({ tutor, subjectLevel, area }: { tutor: PublicTutor; subjectLevel: (s: SubjectLevel) => string; area: (code: string) => string })` và `export function initials(name: string): string` (chữ cái đầu của từ cuối, viết hoa; chuỗi rỗng trả `"?"`).

- [ ] **Step 1: Viết test trước** (`search-params.test.ts`)

```ts
import test from "node:test";
import assert from "node:assert/strict";
import { filtersFromParams } from "./search-params.ts";

test("reads a comma list and a valid mode", () =>
  assert.deepEqual(filtersFromParams({ subjects: "MATH,ENG", mode: "ONLINE" }), { subjects: ["MATH", "ENG"], mode: "ONLINE" }));
test("empty and unknown values fall back to no filter", () =>
  assert.deepEqual(filtersFromParams({ subjects: "", mode: "HACK" }), { subjects: [], mode: "" }));
test("repeated subjects params are merged", () =>
  assert.deepEqual(filtersFromParams({ subjects: ["MATH", "PHYS"] }).subjects, ["MATH", "PHYS"]));
test("repeated mode takes the first value", () =>
  assert.equal(filtersFromParams({ mode: ["OFFLINE", "ONLINE"] }).mode, "OFFLINE"));
```

- [ ] **Step 2: Chạy test và xác nhận đang fail.** Chạy: `npm test`. Kết quả mong đợi: FAIL với `ERR_MODULE_NOT_FOUND` cho `search-params.ts`.

- [ ] **Step 3: Viết `filtersFromParams`.** Mảng `subjects` thì nối lại rồi tách theo dấu phẩy, `trim`, bỏ phần tử rỗng, bỏ trùng. Mảng `mode` thì lấy phần tử đầu. Chỉ chấp nhận `ONLINE`/`OFFLINE`, còn lại là `""`.

- [ ] **Step 4: Chạy lại test.** Chạy: `npm test`. Kết quả mong đợi: `ℹ fail 0` (9 test cùng với Task 2).

- [ ] **Step 5: Trang `/tutors`.**
  - `page.tsx` nhận `searchParams: Promise<Record<string, string | string[] | undefined>>` và render `<TutorSearchPage initial={filtersFromParams(await searchParams)} />` trong container `mx-auto max-w-6xl px-4 py-8`.
  - `search-page.tsx`: khởi tạo `draft = { ...START, ...initial }` và `applied = { ...EMPTY, ...initial }`. Phần còn lại của logic lọc, `toQuery` và "Xóa lọc" giữ nguyên.
  - Thay `PageTitle` bằng banner `relative mb-6 overflow-hidden rounded-2xl bg-navy px-6 py-8 text-white`: h1 "Tìm gia sư" (`text-3xl font-extrabold`), giữ nguyên câu mô tả cũ (`text-white/80`), thêm 2 vòng tròn trang trí `bg-white/5` có `aria-hidden`.
  - **Bộ lọc giữ ở cột trái** (lệch khỏi spec 5.3 "bộ lọc ở trên" vì bộ chọn buổi có tới 7 dòng). Form thêm `bg-card shadow-sm`.
  - Lưới kết quả `grid gap-4 sm:grid-cols-2` dùng `TutorCard`.

- [ ] **Step 6: `tutor-card.tsx`.** Chỉ hiện các trường có trong `PublicTutor`: không có giá, sao hay số buổi.
  - Dải đầu thẻ `h-16` có nền pastel theo `(tổng mã ký tự của subjects[0].subjectCode % 4) + 1` (map tĩnh như `StatCard`), kèm chip trắng `subjectLevel(subjects[0])`.
  - Avatar `size-14 rounded-full border-4 border-white bg-accent text-primary font-bold` chồng lên dải, chữ là `initials(fullName)`.
  - Tên là link tới `/tutors/{accountId}`. Badge `Hạng {rank}` và `MODE_LABEL[teachingMode]` (outline). Dòng "Dạy: …" `line-clamp-2`, dòng "Khu vực: …" khi có.
  - Chân thẻ `border-t` có link "Xem hồ sơ →".
  - Trạng thái rỗng giữ `Empty` hiện tại.

- [ ] **Step 7: Hồ sơ gia sư.**
  - `[id]/page.tsx` bọc container.
  - `tutor-detail.tsx`: thay khối đầu (link quay lại, h1, badge) bằng link "← Danh sách gia sư" và một `Card`. Card có dải `h-20 bg-navy`, avatar `size-20 -mt-10 border-4 border-white` (chữ là `initials`), h1 tên (`text-2xl sm:text-3xl font-bold text-heading`), các badge hiện có, và dòng `{taughtSessions ?? 0} buổi đã dạy · {reviews?.length ?? 0} nhận xét`.
  - Phần còn lại của trang và aside đặt lịch giữ nguyên.

- [ ] **Step 8: Kiểm tra.** Chạy `npm run typecheck && npm test && npm run build`, sau đó rebuild docker. Trên trình duyệt:
  - Lấy một mã môn từ `/bff/v1/tutors/catalog`. Mở `/tutors?subjects=<mã>&mode=ONLINE`: nút môn đó đang bật, ô Hình thức là Online, kết quả đã lọc.
  - Review Focus 5: `/tutors?subjects=&mode=HACK` ra danh sách đầy đủ; `/tutors?subjects=ZZZ` ra trạng thái rỗng hoặc ErrorBox, không trắng trang.
  - Mở hồ sơ gia sư `tutor1` ở 1280px và 360px: header đúng, aside sticky từ 1024px, không cuộn ngang.

- [ ] **Step 9: Commit**

```bash
git add web/src/features/tutors "web/src/app/(public)/tutors"
git commit -m "feat(web): tutor search banner, tutor cards, URL filters and profile header"
```

---

### Task 4: Trang chủ

**Files:**
- Create: `web/src/features/home/hero-art.tsx`, `web/src/features/home/home-top.tsx`
- Modify: `web/src/app/(public)/page.tsx`

**Interfaces:**
- Consumes: `StatCard` (Task 1), `TutorCard` (Task 3), `useCatalog`, `useLoad<SearchPage>`.
- Produces: `HeroArt()` (SVG thuần, không phải client component), `HomeTop()` (`"use client"`: hero, ô tìm kiếm, số liệu, gia sư; gọi catalog **một** lần và `/v1/tutors/search?page=0&size=4` **một** lần).

- [ ] **Step 1: `HeroArt`.** Một `<svg aria-hidden="true">` gồm:
  - khối navy dạng blob;
  - nhân vật học sinh vẽ bằng hình khối đơn giản;
  - thẻ nổi xanh lá "Hồ sơ đã duyệt" có dấu tích;
  - thẻ nổi trắng "Đặt lịch thành công · Thứ 3, 19:00";
  - 3 ô icon môn học (vẽ lại hình của Calculator, FlaskConical, Languages, hoặc đặt icon Lucide trong `foreignObject`);
  - một ngôi sao vàng `var(--highlight)`.

  Chữ trong hình dùng `font-family: var(--font-sans)`. Không có con số thống kê.

- [ ] **Step 2: `HomeTop`, phần hero** (2 cột từ `lg`, cột phải là `HeroArt` ẩn dưới `lg`)
  - h1 `text-4xl sm:text-5xl font-extrabold text-heading`: "Tìm gia sư phù hợp cho " + cụm "mục tiêu của bạn" được gạch chân vàng (span tuyệt đối `bg-highlight` cao khoảng 40% chữ, `-skew-x-6`, nằm dưới chữ).
  - Mô tả: "Tìm gia sư theo môn và lịch học, nhận kế hoạch học cụ thể, theo dõi từng buổi và xác nhận khi hoàn thành."
  - 3 dấu tích (icon CircleCheck): "Hồ sơ gia sư đã duyệt", "Ca học 120 phút", "Theo dõi điểm số".
  - Ô tìm kiếm là `<Form action="/tutors">` từ `next/form`, bên trong là thẻ trắng có bóng `shadow-[0_8px_24px_rgb(29_59_83/0.08)]`:
    - `select name="subjects"` có nhãn "Môn học": `""` "Tất cả môn" và các môn trong catalog;
    - `select name="mode"` có nhãn "Hình thức": `""` Tất cả, `ONLINE` Online, `OFFLINE` Trực tiếp;
    - nút `size="lg"` "Tìm gia sư" (icon Search).

    Dưới `sm` các ô xếp dọc.

- [ ] **Step 3: `HomeTop`, phần số liệu và gia sư**
  - 4 `StatCard`, lưới `grid-cols-2 lg:grid-cols-4`. Khi chưa có dữ liệu thì `value` là "—".
    1. `search.total`: "Gia sư đã duyệt", icon UserRound, tone 1.
    2. `catalog.subjects.length`: "Môn học", icon BookOpen, tone 2.
    3. `catalog.areas.length`: "Khu vực học trực tiếp", icon MapPin, tone 3.
    4. "120 phút": "Mỗi ca học, giữ chỗ 24 giờ", icon Clock, tone 4.
  - Mục "Gia sư trên Lumi" (h2) với phụ đề "Hồ sơ đã được duyệt, sẵn sàng nhận yêu cầu học." Hiện tối đa 4 `TutorCard` (`sm:grid-cols-2 lg:grid-cols-4`) và link "Xem tất cả gia sư →". **Ẩn cả mục** khi lỗi hoặc `items.length === 0`, không hiện ErrorBox.

- [ ] **Step 4: `(public)/page.tsx`** (server)
  - Bỏ container tạm của Task 2. Render `<HomeTop />`.
  - Tiếp theo là 3 khối `FEATURES` hiện có (giữ nguyên chữ), icon nằm trong ô `bg-accent text-primary`.
  - Cuối cùng là dải CTA `rounded-2xl bg-navy text-white`: h2 "Bạn muốn dạy kèm cùng Lumi?", câu "Khai hồ sơ, chờ duyệt rồi nhận học sinh.", nút trắng "Trở thành gia sư" tới `/register`. Dải này chỉ hiện khi chưa đăng nhập.
  - Mỗi section tự có container `mx-auto max-w-6xl px-4`.

- [ ] **Step 5: Kiểm tra.** Chạy `npm run typecheck && npm test && npm run build`, sau đó rebuild docker. Trên trình duyệt:
  - Ở 1280px, hero 2 cột có gạch vàng; số liệu khớp với `/bff/v1/tutors/search?page=0&size=1` (`total`) và catalog. Gửi form với một môn thì sang `/tutors?subjects=…` và bộ lọc đã bật.
  - Ở 360px không cuộn ngang và hình hero bị ẩn.
  - Review Focus 3: chạy `docker compose -p giasu --env-file .env -f infra/compose.yaml stop tutor-service`, tải lại `/`: không có ErrorBox, mục gia sư ẩn, số liệu hiện "—", form vẫn gửi được. Sau đó chạy `… start tutor-service`.

- [ ] **Step 6: Commit**

```bash
git add web/src/features/home "web/src/app/(public)/page.tsx"
git commit -m "feat(web): Eduport-style home page with live stats"
```

---

### Task 5: Đăng nhập và đăng ký

**Files:**
- Create: `web/src/components/layout/auth-showcase.tsx`
- Modify: `web/src/app/(auth)/layout.tsx`
- Modify: `web/src/features/identity/login-form.tsx`, `register-form.tsx`

**Interfaces:**
- Consumes: `PublicHeader` (Task 2).
- Produces: `AuthShowcase()` (server, trang trí và giới thiệu, không có heading).

- [ ] **Step 1: `AuthShowcase`.** Panel `relative overflow-hidden rounded-2xl bg-navy p-10 text-white` gồm:
  - eyebrow "LUMI" (`text-xs tracking-widest text-highlight`);
  - câu lớn ở thẻ `<p>` (không dùng heading, để h1 là của form): "Học đúng gia sư, tiến bộ rõ ràng";
  - 3 dòng có icon: BadgeCheck "Gia sư được duyệt hồ sơ, môn và cấp học" · CalendarDays "Kế hoạch học rõ ràng, ca 120 phút, tự kiểm tra trùng lịch" · Trophy "Bài kiểm tra và bảng điểm theo dõi tiến bộ";
  - vòng tròn trang trí `aria-hidden`.

- [ ] **Step 2: `(auth)/layout.tsx`.** Render `<PublicHeader account={null} />` rồi `<main className="mx-auto grid max-w-6xl gap-10 px-4 py-10 lg:grid-cols-[1fr_480px] lg:items-start">`. Bên trong là `<div className="hidden lg:block"><AuthShowcase /></div>` và `<div className="mx-auto w-full max-w-md lg:max-w-none">{children}</div>`.

- [ ] **Step 3: Form.**
  - `login-form.tsx`: khung ngoài đổi từ `mx-auto grid max-w-4xl gap-6 md:grid-cols-2` thành `grid gap-6`; thẻ demo nằm dưới thẻ đăng nhập.
  - `register-form.tsx`: `Card` đổi `mx-auto max-w-md` thành `w-full`.
  - Cả hai đặt `<h1 className="text-2xl font-bold text-heading">` (Đăng nhập / Tạo tài khoản) bên trong `CardTitle` thay cho chữ trơn.
  - Nút submit giữ `size="lg"`, nay cao 40px.
  - Logic đăng nhập, `safeNext` và tài khoản demo giữ nguyên.

- [ ] **Step 4: Kiểm tra.** Chạy `npm run typecheck && npm run build`, sau đó rebuild docker. Trên trình duyệt:
  - Ở 1280px, `/login` có 2 cột: showcase bên trái, form và thẻ demo bên phải.
  - Ở 360px chỉ có form và không cuộn ngang.
  - Đăng nhập demo learner1 vào được `/learner`.
  - `/register` tạo được tài khoản thử (tên `uitest_<số ngẫu nhiên>`), vai trò Gia sư chuyển tới `/tutor/profile`.

- [ ] **Step 5: Commit**

```bash
git add web/src/components/layout/auth-showcase.tsx "web/src/app/(auth)/layout.tsx" web/src/features/identity
git commit -m "feat(web): two-column login and register layout"
```

---

### Task 6: Trang Tổng quan và danh sách buổi học

**Files:**
- Modify: `web/src/features/booking/plans-list.tsx`
- Modify: `web/src/features/booking/session-card.tsx` (vạch màu theo trạng thái, spec 5.4)
- Modify: `web/src/app/(workspace)/learner/page.tsx`, `web/src/app/(workspace)/tutor/page.tsx`
- Modify: `web/src/features/care/care-board.tsx` (`SupportHome`)

**Interfaces:**
- Consumes: `StatCard`, `StatusBadge` (Task 1).
- Produces: `PlansList({ base, title, emptyText, showStats }: { base: "/learner" | "/tutor"; title: string; emptyText: React.ReactNode; showStats?: boolean })`.

- [ ] **Step 1: `PlansList`.** Khi `showStats && data`, render lưới `mb-4 grid grid-cols-2 gap-3 lg:grid-cols-4` phía trên Card, tính từ chính `data` đã tải (không gọi thêm API):
  1. "Đang học": số plan `CONFIRMED`, icon GraduationCap, tone 3.
  2. "Chờ xử lý": `REQUESTED` và `PROPOSED`, icon Clock, tone 1.
  3. "Đã hoàn tất": `CLOSED_PLAN`, icon CircleCheck, tone 4.
  4. "Tổng số kế hoạch": `data.length`, icon ClipboardList, tone 2.

- [ ] **Step 2: Trang learner và tutor.** Cả hai đặt `PageTitle title="Chào bạn 👋"`. Mô tả learner: "Theo dõi yêu cầu học và kế hoạch bạn đứng tên."; mô tả tutor giữ câu hiện có. Nút giữ nguyên. Truyền `showStats` vào `PlansList`.

- [ ] **Step 3: `SupportHome`.** Thay 4 thẻ tầng (`Link … rounded-lg border p-3`) bằng `StatCard` với `href={/support/care?tier=${t}}`, `label={<StatusBadge value={TIER_LABEL[t]} />}`, `value` = số học viên của tầng, `hint={TIER_HINT[t]}`, icon Users. Tone theo tầng: 1→4, 2→2, 3→1, 4→3. Trang admin (`/admin`, hàng đợi duyệt hồ sơ) **không đổi**.

- [ ] **Step 4: `SessionCard`.** Thẻ `<li>` thêm `bg-card border-l-4`. Màu vạch trái lấy theo tone của `SESSION_STATUS[s.status][1]` qua một map tĩnh đặt trong file: success `border-l-success`, warning `border-l-warning`, info và default `border-l-info`, destructive `border-l-destructive`, secondary và outline `border-l-border`. Badge trạng thái giữ nguyên.

- [ ] **Step 5: Kiểm tra.** Chạy `npm run typecheck && npm run build`, sau đó rebuild docker. Trên trình duyệt:
  - learner1: 4 thẻ có số khớp với danh sách kế hoạch bên dưới. Trong `/learner/schedule`, mỗi buổi có vạch trái cùng màu với badge.
  - learner2 (không có kế hoạch): thẻ hiện 0 và có `Empty`.
  - tutor1: tương tự learner1.
  - support: 4 thẻ tầng có badge màu, bấm vào sang `/support/care?tier=n`.
  - Ở 360px thẻ xếp 2 cột, không cuộn ngang.

- [ ] **Step 6: Commit**

```bash
git add web/src/features/booking "web/src/app/(workspace)" web/src/features/care/care-board.tsx
git commit -m "feat(web): greeting and stat cards on overview pages"
```

---

### Task 7: Rà soát toàn bộ

**Files:** chỉ sửa khi phát hiện lỗi; sửa ở file sở hữu phần đó.

- [ ] **Step 1: Kiểm tra lệnh.** Chạy trong `web/`: `npm run typecheck && npm test && npm run build`. Kết quả mong đợi: cả ba thành công.

- [ ] **Step 2: Đi hết các trang theo ma trận.** Kiểm tra mỗi vai trò ở 1280px và 360px, sau khi rebuild docker:

| Vai trò | Trang |
|---|---|
| Khách | `/`, `/tutors`, `/tutors/<id>`, `/login`, `/register` |
| learner1 | `/learner`, `/learner/schedule`, `/learner/exams`, một `/learner/plans/<id>`, `/learner/notifications`, `/learner/support` |
| tutor1 | `/tutor`, `/tutor/availability` (lưới lịch), `/tutor/schedule`, `/tutor/profile`, `/tutor/rank`, `/tutor/reviews` |
| admin | `/admin`, `/admin/ranks`, `/admin/questions`, `/admin/cases`, `/admin/support` |
| support | `/support`, `/support/tickets`, `/support/care`, `/support/cases`, `/support/faqs` |

Ở mỗi trang kiểm tra: có đúng 1 h1, mục menu đang mở đúng, không cuộn ngang, badge trạng thái đọc được, form và nút vẫn chạy. Riêng lưới lịch (`time-grid.tsx`) phải còn kéo chọn được bên trong shell mới.

- [ ] **Step 3: Sửa lỗi và commit** (chỉ khi có lỗi)

```bash
git commit -am "fix(web): issues found in the redesign walkthrough"
```
