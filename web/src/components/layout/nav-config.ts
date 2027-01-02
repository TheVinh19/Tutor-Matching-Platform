import {
  BadgeCheck, Banknote, Bell, BookOpen, CalendarClock, CalendarDays, ChartColumn, CircleQuestionMark, ClipboardList, Dumbbell, FastForward, HeartHandshake, FolderOpen, NotebookPen, NotebookText, Inbox, LayoutDashboard, LifeBuoy, MailWarning,
  ListChecks, MessageSquareText, Percent, ReceiptText, Scale, ScrollText, Send, SlidersHorizontal, Ticket, Trophy, UserRound, UserSearch, Wallet, type LucideIcon,
} from "lucide-react";
import type { Role } from "@/lib/session";

export type NavItem = { href: string; label: string; icon: LucideIcon };
export type NavGroup = { title: string; items: NavItem[] };

export const NAV: Record<Role, NavGroup[]> = {
  LEARNER: [
    { title: "Học tập", items: [
      { href: "/learner", label: "Tổng quan", icon: LayoutDashboard },
      { href: "/learner/courses", label: "Khóa học của tôi", icon: BookOpen },
      { href: "/learner/schedule", label: "Thời khóa biểu", icon: CalendarDays },
      { href: "/learner/requests", label: "Yêu cầu đã gửi", icon: Send },
      { href: "/learner/materials", label: "Tài liệu", icon: FolderOpen },
      { href: "/learner/homework", label: "Bài tập", icon: NotebookPen },
      { href: "/learner/exams", label: "Bài kiểm tra", icon: ClipboardList },
      { href: "/learner/practice", label: "Tự luyện", icon: Dumbbell },
      { href: "/learner/mistakes", label: "Sổ tay lỗi sai", icon: NotebookText },
      { href: "/tutors", label: "Tìm gia sư", icon: UserSearch },
    ] },
    { title: "Tài khoản", items: [
      { href: "/learner/profile", label: "Hồ sơ cá nhân", icon: UserRound },
      { href: "/learner/notifications", label: "Thông báo", icon: Bell },
      { href: "/learner/support", label: "Hỗ trợ", icon: LifeBuoy },
    ] },
  ],
  TUTOR: [
    { title: "Giảng dạy", items: [
      { href: "/tutor", label: "Tổng quan", icon: LayoutDashboard },
      { href: "/tutor/courses", label: "Lớp học của tôi", icon: BookOpen },
      { href: "/tutor/requests", label: "Yêu cầu học", icon: Inbox },
      { href: "/tutor/schedule", label: "Thời khóa biểu", icon: CalendarDays },
      { href: "/tutor/availability", label: "Lịch rảnh", icon: CalendarClock },
      { href: "/tutor/library", label: "Kho học liệu", icon: FolderOpen },
      { href: "/tutor/homework", label: "Bài tập", icon: NotebookPen },
      { href: "/tutor/exams", label: "Khảo thí", icon: ClipboardList },
      { href: "/tutor/income", label: "Thu nhập", icon: Banknote },
    ] },
    { title: "Phát triển", items: [
      { href: "/tutor/teaching-profile", label: "Hồ sơ giảng dạy", icon: BadgeCheck },
      { href: "/tutor/rank", label: "EXP & Hạng", icon: Trophy },
      { href: "/tutor/reviews", label: "Nhận xét", icon: MessageSquareText },
    ] },
    { title: "Tài khoản", items: [
      { href: "/tutor/profile", label: "Hồ sơ cá nhân", icon: UserRound },
      { href: "/tutor/notifications", label: "Thông báo", icon: Bell },
      { href: "/tutor/support", label: "Hỗ trợ", icon: LifeBuoy },
    ] },
  ],
  ADMIN: [
    { title: "Kiểm duyệt", items: [
      { href: "/admin", label: "Duyệt hồ sơ", icon: BadgeCheck },
      { href: "/admin/ranks", label: "Xét Hạng", icon: Trophy },
      { href: "/admin/reviews", label: "Nhận xét", icon: MessageSquareText },
      { href: "/admin/questions", label: "Câu hỏi", icon: ListChecks },
    ] },
    { title: "Vận hành", items: [
      { href: "/admin/cases", label: "Vụ việc", icon: Scale },
      { href: "/admin/support", label: "CSKH", icon: HeartHandshake },
      { href: "/admin/notifications", label: "Gửi thông báo", icon: MailWarning },
      { href: "/tutors", label: "Xem gia sư", icon: UserSearch },
      { href: "/admin/demo", label: "Đồng hồ demo", icon: FastForward },
    ] },
    { title: "Tài chính", items: [
      { href: "/admin/finance", label: "Giao dịch", icon: ReceiptText },
      { href: "/admin/payments", label: "Giao dịch chờ xử lý", icon: Wallet },
      { href: "/admin/payouts", label: "Chi trả gia sư", icon: Banknote },
      { href: "/admin/fee", label: "Phí hệ thống", icon: Percent },
    ] },
    { title: "Trợ lý AI", items: [
      { href: "/admin/ai-config", label: "Cấu hình AI", icon: SlidersHorizontal },
      { href: "/admin/ai-logs", label: "Nhật ký AI", icon: ScrollText },
    ] },
  ],
  SUPPORT: [
    { title: "Chăm sóc", items: [
      { href: "/support", label: "Tổng quan", icon: LayoutDashboard },
      { href: "/support/tickets", label: "Yêu cầu hỗ trợ", icon: Ticket },
    ] },
    { title: "Xử lý", items: [
      { href: "/support/cases", label: "Khiếu nại và tranh chấp", icon: Scale },
      { href: "/support/faqs", label: "Kho kiến thức", icon: CircleQuestionMark },
      { href: "/support/reports", label: "Báo cáo", icon: ChartColumn },
    ] },
  ],
};

export const ROLE_LABEL: Record<Role, string> = { LEARNER: "Học sinh", TUTOR: "Gia sư", ADMIN: "Quản trị", SUPPORT: "CSKH" };
/** Inside a sentence: "tài khoản học sinh". */
export const ROLE_WORD: Record<Role, string> = { LEARNER: "học sinh", TUTOR: "gia sư", ADMIN: "quản trị", SUPPORT: "CSKH" };

/** Only learners and tutors have a notifications page. */
export const NOTIFICATIONS_HREF: Partial<Record<Role, string>> = { LEARNER: "/learner/notifications", TUTOR: "/tutor/notifications" };
