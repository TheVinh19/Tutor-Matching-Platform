// Response shapes of the backend (see docs/api/README.md).
import type { Place } from "@/features/places/place";

export type Mode = "ONLINE" | "OFFLINE" | "FLEX";
export type SubjectLevel = { subjectCode: string; levelCode: string };
export type Catalog = {
  subjects: { code: string; name: string; primarySchool: boolean }[];
  levels: { code: string; name: string }[];
};

export type ProfileStatus = "DRAFT" | "PENDING" | "APPROVED" | "REJECTED";
export type Language = "VI" | "EN" | "ZH" | "JA" | "KO" | "FR" | "DE";
/** The part an admin approves as a whole. */
export type ProfileContent = {
  fullName: string; bio: string; experience: string; education: string; teachingMethod: string; avatarId: string | null; coverId: string | null;
  headline: string; /** A year, as the tutor says. */ teachingSince: number | null;
};
/** The part an approved tutor may change at once. */
export type TeachingSettings = { teachingMode: Mode; languages: Language[]; coverPreset: CoverPreset | null };
export type TutorProfile = ProfileContent & TeachingSettings & {
  accountId: string; rank: number; status: ProfileStatus; rejectReason: string | null; submittedAt: string | null; reviewedAt: string | null;
  subjects: SubjectLevel[];
  /** Where lessons in person are taught; null until the tutor says so. */
  reach: { ward: string; province: string; radiusKm: number } | null;
};
/** Only the tutor gets the point they set out from. */
export type TravelRange = { lat: number; lng: number; ward: string; province: string; radiusKm: number };
export type ProfileRevision = { id: number; status: "PENDING" | "REJECTED"; rejectReason: string | null; createdAt: string; reviewedAt: string | null; content: ProfileContent };
/** publicVisible: learners can open the page. revision: an edit that waits, or the last one if the admin sent it back. contentVersion: goes back with an edit, so the server notices one started from old content. */
export type MyTutorProfile = TutorProfile & { publicVisible: boolean; revision: ProfileRevision | null; contentVersion: string; travelRange: TravelRange | null; stats: { taughtSessions: number; distinctLearners: number; reviewCount: number } };
export type PublicTutor = Pick<TutorProfile, "accountId" | "fullName" | "bio" | "experience" | "teachingMode" | "rank" | "subjects" | "headline"> & {
  avatarUrl: string | null; ward: string | null; province: string | null;
  /** In search results and recommendations, for lessons in person at a place the learner chose. */
  distanceKm?: number | null;
  /**
   * In search results and recommendations, one row per mode the tutor teaches; null while the service that knows them does not answer.
   * fees: VND for one session, an estimate. freeDays: weekdays (1-7) with room in each of the next four weeks, none when empty.
   */
  fees?: { mode: "ONLINE" | "OFFLINE"; perSession: number }[] | null; freeDays?: { mode: "ONLINE" | "OFFLINE"; days: number[] }[] | null;
  reviewCount?: number;
  /** Also in search results. newcomer: within 30 days of the first approval. */
  taughtSessions?: number; newcomer?: boolean;
  /** Only on the profile endpoint, like everything below. */
  coverUrl?: string | null; coverPreset?: CoverPreset | null; education?: string; teachingMethod?: string; languages?: Language[]; teachingSince?: number | null;
  /** null = no data yet. */
  completionRate?: number | null; tutorFaultFailed?: number;
  /** Approved videos (subject null on old ones) and checked evidence. */
  videos?: { url: string; title: string | null; subjectCode: string | null; levelCode: string | null }[];
  credentials?: Credential[];
};
export type EvidenceKind = "DEGREE" | "EXPERIENCE";
export type Credential = { kind: EvidenceKind; title: string; subjectCodes: string[] };
export type SearchPage = { items: PublicTutor[]; page: number; size: number; total: number };
/** One recommended tutor; reasons and notes are ready to show. mode: the study mode they are about. */
export type Recommendation = {
  tutor: PublicTutor; newcomer: boolean; newTutorPick: boolean; mode: "ONLINE" | "OFFLINE"; score: number; reasons: string[]; notes: string[];
};
export type Recommendations = { items: Recommendation[]; candidates: number };
export type Review = { id: string; planId: string; content: string; createdAt: string; reply: string | null; repliedAt: string | null };
export type FullReview = Review & {
  tutorId: string; learnerId: string; hidden: boolean;
  /** Its period counts for nothing (a test, or found to be cheating), so it is not public. */ excluded: boolean; reportReason: string | null; reportedAt: string | null;
};
export type ReviewModeration = { action: "HIDE" | "RESTORE"; reason: string; actorId: string; createdAt: string };

export type RankFlag = "OK" | "ELIGIBLE_UP" | "MUST_REVIEW";
export type ExpStats = { taughtSessions: number; tutorFaultFailed: number; distinctLearners: number; renewals: number; openIssues: number; syncedAt: string | null };
export type RankView = {
  accountId: string; fullName: string; rank: number; entryRank2: boolean; rankSince: string | null; exp: number;
  stats: ExpStats; completionRate: number | null; flag: RankFlag;
  /** Signs of cheating are being looked into: some EXP stands still and the rank does not go up (P13). */
  verifying: boolean;
};
export type ExpEntry = {
  id: string; sourceKey: string; type: "INITIAL" | "SESSION_ON_TIME" | "PERIOD_COMPLETED" | "RENEWAL" | "PENALTY";
  points: number; refType: string | null; refId: string | null; reason: string | null; occurredAt: string; createdAt: string;
};
export type RankDecision = { fromRank: number; toRank: number; reason: string; actorId: string; createdAt: string };
export type RankDetail = { view: RankView; entries: ExpEntry[]; decisions: RankDecision[] };
export type FraudStatus = "REVIEWING" | "CONFIRMED" | "DISMISSED";
export type FraudFlag = {
  id: string; kind: "SHARED_PHONE" | "SHARED_ACCOUNT" | "DENSE_RENEWALS" | "MANUAL"; basis: string; status: FraudStatus;
  /** Null when the system raised it. */ raisedBy: string | null; createdAt: string; planIds: string[];
  decisions: { outcome: Exclude<FraudStatus, "REVIEWING">; reason: string; actorId: string; createdAt: string }[];
};
/** A period of a tutor that was paid for, as the admin sees it. test: earns nothing and counts nowhere. */
export type PaidPlan = {
  id: string; learnerId: string; subjectCode: string; levelCode: string; status: PlanStatus; confirmedAt: string | null; closedAt: string | null;
  renewedFrom: string | null; test: boolean; marks: { test: boolean; reason: string; markedBy: string; markedAt: string }[];
};
export type HistoryEntry = { action: string; reason: string | null; actorId: string; createdAt: string };

export type Slot = {
  id: string; tutorId: string; dayOfWeek: number; startTime: string; endTime: string; mode: Mode;
  effectiveFrom: string; effectiveTo: string | null;
};

export type PlanStatus = "REQUESTED" | "PROPOSED" | "CONFIRMED" | "HOAN_TAT_NGHIA_VU" | "KET_THUC_CO_HOAN_MOT_PHAN" | "HET_KY_CON_NGHIA_VU"
  | "REJECTED" | "CANCELLED" | "EXPIRED";
export type Plan = {
  id: string; learnerId: string; tutorId: string; subjectCode: string; levelCode: string; mode: "ONLINE" | "OFFLINE";
  note: string; status: PlanStatus; paymentStatus: string | null; rejectReason: string | null;
  startDate: string | null; endDate: string | null; holdExpiresAt: string | null; meetLink: string | null;
  createdAt: string; proposedAt: string | null; confirmedAt: string | null; closedAt: string | null;
  /** Grid flow; null on older free-text requests. */
  sessionsPerWeek: number | null; weeks: number | null;
  /** Renewal: the period this one continues; renewalQualifiedAt is set once the old period completed and this one is paid. */
  renewedFrom: string | null; renewalQualifiedAt: string | null;
  /** Where its lessons in person are from now on, one of the places of the plan; null online and on old plans. */
  placeId: string | null;
  /** Once closed: false when a whole lesson was given back (P07) or the period was a test (P13). */
  reviewsOpen: boolean;
  /** Added by the web (useMyPlans), not by the API: how the last payment of a plan that waits for one went. */
  lastPayment?: "none" | "verifying" | "unknown";
};
export type SessionStatus = "HELD" | "SCHEDULED" | "IN_PROGRESS" | "CANCEL_REPORTED" | "COMPLETED_PENDING_CONFIRM" | "CONFIRMED" | "DISPUTED"
  | "LEARNER_ABSENT_PENDING" | "LEARNER_ABSENT" | "TUTOR_ABSENT_REPORTED" | "FAILED_TUTOR" | "CANCELLED" | "RELEASED"
  | "MAKEUP_PENDING" | "LOCKED" | "FORFEITED" | "PARTIAL_REFUND";
/** What calling a session off now means for the learner (TASK 6.6.1); the backend decides, the page only shows it. */
export type CancelKind = "LEARNER_EARLY" | "LEARNER_LATE" | "LEARNER_REPEAT";
/** One cancellation or absence. pausedAt: a case about the session is open, its deadlines stand still. */
export type Incident = {
  id: string; sessionId: string; kind: CancelKind | "LEARNER_ABSENT" | "TUTOR_CANCEL"; reason: string; slotStart: string; createdAt: string;
  penalty: "NONE" | "DUE" | "PAID" | "FORFEITED" | "WAIVED"; penaltyDeadline: string | null; pickDeadline: string; makeupUntil: string;
  pausedAt: string | null; result: string | null; closedAt: string | null;
};
export type Obligation = {
  incident: Incident | null; penaltyAmount: number | null;
  cancel: { kind: CancelKind; freeCancelsLeft: number; pickDeadline: string; makeupUntil: string } | null;
};

/** TUTOR_SHORT: taught, but only the missing minutes are refunded. */
export type CaseOutcome = "TUTOR_FAULT" | "TUTOR_SHORT" | "LEARNER_WRONG" | "NO_FAULT";
export type CaseInfo = {
  id: string; sessionId: string; planId: string; learnerId: string; tutorId: string; kind: "DISPUTE" | "TUTOR_ABSENT" | "MAKEUP" | "PLACE" | "SHORT";
  status: "OPEN" | "DECIDED" | "APPEALED"; reason: string; /** null until the tutor has been told: the 72 hours count from there. */ evidenceDeadline: string | null; outcome: CaseOutcome | null;
  decisionReason: string | null; decidedBy: string | null; decidedAt: string | null; createdAt: string; updatedAt: string;
  /** Staff and admin only: the two parties never get what CSKH proposed. */
  proposedOutcome?: CaseOutcome | null; proposalReason?: string | null; proposedBy?: string | null; proposedAt?: string | null;
  /** Staff and admin, when the tutor was reported missing: until when at least 2 tries to reach the tutor count (P11), and how many there were. */
  contactUntil?: string | null; tutorContacts?: number | null;
  /** 14 days after the period ended, while the case is open. */
  reviewOn?: string | null;
};
export type CaseEvidence = { id: number; submittedBy: string; party: "LEARNER" | "TUTOR"; note: string | null; createdAt: string;
  /** A link, or a file with the fields after it. */ url: string | null; fileId: string | null; fileName: string | null; mime: string | null; size: number | null; purgedAt: string | null };
/** liftedAt null: in force. */
export type TutorBlock = { id: string; reason: string; blockedAt: string; liftedAt: string | null; liftReason: string | null };
export type CaseEvent = { action: "OPENED" | "DECIDED" | "APPEALED" | "PROPOSED" | "TICKET" | "NOTICE_RETURNED" | "NOTICE_REVIEWED"; actorId: string | null; note: string | null; createdAt: string };
export type Channel = "PHONE" | "MESSAGE" | "EMAIL" | "OTHER";
export type CaseContact = { id: number; actorId: string; party: "LEARNER" | "TUTOR"; channel: Channel; reached: boolean; note: string; createdAt: string };
export type CaseDetail = {
  caseInfo: CaseInfo; session: Session; evidence: CaseEvidence[]; events: CaseEvent[]; suggestedOutcome: CaseOutcome | null; contacts?: CaseContact[];
  /** Staff and admin only. */ places?: StudyPlace[];
  /** What became of the notice to the tutor; null on a case from before it was followed. */ tutorNotice: NoticeState | null;
};
export type NoticeState = "WAITING" | "DELIVERED" | "FAILED" | "RETURNED";
export type CheckReason = "NO_REPORT" | "ODD_TIME" | "NO_CONTACT_LOG" | "NOTICE_FAILED" | "EMAIL_RETURNED";
/** A session the system may not accept by itself, waiting for an admin; its money is locked meanwhile. */
export type SessionCheck = {
  sessionId: string; planId: string; learnerId: string; tutorId: string; startAt: string; endAt: string; status: SessionStatus;
  startedAt: string | null; completedAt: string | null; absentNote: string | null; contactChannel: Channel | "UNKNOWN" | null; contactedAt: string | null;
  reasons: CheckReason[]; openedAt: string;
};
export type Strike = {
  id: number; kind: "SELF_CANCEL" | "NO_SHOW" | "FALSE_COMPLAINT"; caseId: string | null; sessionId: string | null; reason: string;
  restrictedUntil: string | null; revokedAt: string | null; createdAt: string;
};
export type Restriction = { activeStrikes: number; restrictedUntil: string | null; strikes: Strike[] };

export type ReviewStatus = "PENDING" | "APPROVED" | "REJECTED";
/** rejectReason stays while a resubmitted item is PENDING: it is the previous decision. */
export type TutorVideo = {
  id: string; accountId: string; url: string; title: string | null; subjectCode: string | null; levelCode: string | null;
  status: ReviewStatus; rejectReason: string | null; reviewedAt: string | null; createdAt: string;
};
export type SubjectItem = { accountId: string; subjectCode: string; levelCode: string; status: ReviewStatus; rejectReason: string | null };
export type TutorEvidence = {
  id: number; kind: EvidenceKind; title: string; url: string; note: string | null; status: ReviewStatus; rejectReason: string | null;
  createdAt: string; subjectCodes: string[];
};
/** itemId: evidence id, video id, or subject code. actorEmail null on decisions made before it was recorded. */
export type ItemDecision = {
  itemType: "SUBJECT" | "EVIDENCE" | "VIDEO" | "REVISION"; itemId: string; status: "APPROVED" | "REJECTED"; reason: string | null; actorEmail: string | null; createdAt: string;
};
export type ProfileExtras = { videos: TutorVideo[]; subjects: SubjectItem[]; evidence: TutorEvidence[]; /** An edit of the profile itself waits too. */ pendingRevision: boolean };
export type Session = {
  id: string; planId: string; tutorId: string; learnerId: string; startAt: string; endAt: string; status: SessionStatus;
  meetLink: string | null; cancelReason: string | null; cancelledBy: string | null; cancelledAt: string | null;
  completedAt: string | null; confirmDeadline: string | null; confirmedAt: string | null; autoConfirmed: boolean; disputeReason: string | null;
  /** Date range of the learner's "can attend" offer on a CANCEL_REPORTED session, waiting for the tutor to pick a slot. */
  offerFrom: string | null; offerTo: string | null;
  /** Study mode of this session: the plan's, or the one a slot change moved it to. */
  mode: "ONLINE" | "OFFLINE";
  /** Server time the tutor pressed "start"; lateMinutes only when more than 10 minutes late. */
  startedAt: string | null; lateMinutes: number | null;
  earlyEndBy: "LEARNER" | "TUTOR" | null; earlyEndNote: string | null;
  absentNote: string | null; absentDeadline: string | null; cancelDeadline: string | null;
  /** Fixed when the period was paid; null on sample data. */
  price: number | null;
  placeId: string | null;
  /** An admin has to look at it before it is accepted; its money waits. */
  checking: boolean;
  /** Minutes taught by the tutor's last report. reportDue: a finished lesson still without one. refundMinutes: refunded by a decided case. */
  reportedMinutes: number | null; reportDue: boolean; refundMinutes: number | null;
};
/** What a side said for itself before or in a lesson. onBehalfOf: the child, when a parent holds the account. */
export type AttendanceMark = { party: "LEARNER" | "TUTOR"; kind: "READY" | "PRESENT"; at: string; onBehalfOf: string | null };
export type SessionContact = { party: "LEARNER" | "TUTOR"; channel: Channel; note: string; at: string };
export type SessionRoom = { session: Session; marks: AttendanceMark[]; contacts: SessionContact[] };
/** For a tutor: two of their lessons close to each other. UNKNOWN: one is online or has no place, so there is no needMinutes. sessionId: null for one not made yet. */
export type TravelLeg = { sessionId: string | null; startAt: string; otherStart: string; verdict: "TIGHT" | "UNKNOWN"; gapMinutes: number; needMinutes: number | null };
/** barredBy: why this learner cannot ask. */
export type TrialOffer = { open: boolean; minutes: number; barredBy: "ALREADY_LEARNING" | "TRIAL_USED" | "TRIAL_LIMIT" | null };
export type TrialStatus = "REQUESTED" | "ACCEPTED" | "DECLINED" | "CANCELLED" | "EXPIRED" | "DONE";
/** address, meetLink: only while the two have to meet. student: for the tutor. */
export type Trial = {
  id: string; learnerId: string; tutorId: string; partnerName: string | null; partnerAvatarUrl: string | null;
  student: { kind: "SELF" | "CHILD" | null; studentName: string | null; grade: number | null; goal: string | null } | null;
  subjectCode: string; levelCode: string; mode: "ONLINE" | "OFFLINE"; startAt: string; endAt: string; note: string; status: TrialStatus; expiresAt: string;
  ward: string | null; province: string | null; km: number | null; address: Place | null; meetLink: string | null; reason: string | null; cancelledBy: string | null;
  learnerFeedback: string | null; tutorFeedback: string | null; choice: "CONTINUE" | "STOP" | null; createdAt: string;
};
/** breakMinutes: time lost in between, not taught. */
export type LessonDraft = { content: string; actualStart: string; actualEnd: string; breakMinutes: number; lengthNote: string | null; timeNote: string | null; editReason: string | null };
export type SessionReport = LessonDraft & { version: number; minutes: number; authorId: string; createdAt: string };
/** Minutes missing in one lesson that the tutor offers to teach on top of a later one. Only the learner confirms them. */
export type MinutePromise = {
  id: string; fromSession: string; fromStart: string; toSession: string; toStart: string; minutes: number; note: string;
  status: "PROPOSED" | "AGREED" | "DECLINED" | "WITHDRAWN" | "DONE" | "REFUNDED";
  proposedAt: string; answeredAt: string | null; answerNote: string | null; doneMinutes: number | null; doneAt: string | null;
};
/** reports: newest first. missing: minutes short of 120 nobody made up. mayAsk: the learner can still ask an admin about them. */
export type SessionReports = { reports: SessionReport[]; promises: MinutePromise[]; missing: number; mayAsk: boolean };
export type WeekCell = { dayOfWeek: number; startTime: string };
export type WeekWindow = { dayOfWeek: number; startTime: string; endTime: string };
export type SlotChange = {
  id: string; planId: string; requestedBy: string; fromDay: number; fromTime: string; toDay: number; toTime: string;
  /** toMode: null keeps the mode. amount: what all sessions cost more (above 0) or less (below 0) after the change. */
  toMode: "ONLINE" | "OFFLINE" | null; amount: number;
  effectiveFrom: string; status: "PENDING" | "AWAITING_PAYMENT" | "ACCEPTED" | "DECLINED" | "EXPIRED" | "CANCELLED"; declineReason: string | null;
  expiresAt: string; createdAt: string; decidedAt: string | null; toPlaceId: string | null;
};
/** A copy kept with the period, never changed. km: in a straight line when it was sent; null when the tutor had set no range. address: null for whoever may not read it. */
export type StudyPlace = { id: string; ward: string; province: string; km: number | null; within: boolean | null; createdAt: string; address: Place | null };
/** The learner asks to study somewhere else; toPlaceId is one of the places of the plan. */
export type PlaceChange = {
  id: string; planId: string; requestedBy: string; toPlaceId: string; effectiveFrom: string; status: "PENDING" | "ACCEPTED" | "DECLINED" | "EXPIRED" | "CANCELLED";
  declineReason: string | null; expiresAt: string; createdAt: string; decidedAt: string | null;
};
/** One session moved on its own, and where it was before. A session moved twice is listed twice, oldest first. */
export type SessionMove = { sessionId: string; fromStart: string; movedAt: string };
/** slotChanges: the weekly changes in force, oldest first. */
export type PlanDetail = {
  plan: Plan; sessions: Session[]; preferredSlots: WeekCell[]; pendingSlotChange: SlotChange | null; moves: SessionMove[]; slotChanges: SlotChange[];
  places: StudyPlace[]; pendingPlaceChange: PlaceChange | null;
};
/** Who studies, as the learner's profile said it when the request was sent. goal and area: only on the page of one plan, while the request is alive. */
export type PlanLearner = { kind: "SELF" | "CHILD" | null; studentName: string | null; grade: number | null; goal: string | null; area: string | null };
/** The other person of a plan. name: null when it is not known. avatarUrl: an API path. learner: for the tutor only. */
export type Partner = { id: string; name: string | null; avatarUrl: string | null; learner: PlanLearner | null };
/** One of my plans. courseId: the first period of the course it belongs to, null while it is only a request. */
export type PlanCard = Plan & {
  courseId: string | null; partner: Partner; sessionCounts: Partial<Record<SessionStatus, number>>; weekly: WeekCell[];
  nextSession: Pick<Session, "id" | "startAt" | "endAt" | "status" | "mode"> | null;
  /** Never with the address. */ place: StudyPlace | null;
};
/** One period of a course, or a renewal that came to nothing. */
export type Period = { planId: string; renewedFrom: string | null; status: PlanStatus; startDate: string | null; endDate: string | null; holdExpiresAt: string | null; rejectReason: string | null; sessionCounts: Partial<Record<SessionStatus, number>> };
/** partner: null for an admin. periods: the whole course, oldest first. */
export type PlanPage = PlanDetail & { partner: Partner | null; periods: Period[] };
export type PlanContact = { learnerPhone: string | null; tutorPhone: string | null };
export type Me = { accountId: string; username: string | null; email: string | null; phone: string | null; /** Learners only; empty until they enter it. */ fullName: string | null; role: string; status: string;
  /** Learners only. An uploaded cover comes before the ready-made one. */ avatarId: string | null; coverId: string | null; coverPreset: CoverPreset | null;
  /** Only the account holder ever gets it. */ birthDate: string | null; emailVerified: boolean; facebookLinked: boolean };
export type CoverPreset = "cover-1" | "cover-2" | "cover-3" | "cover-4";
/** Everything is optional. studentName: only when the account holder rents for a child. */
export type LearnerInfo = {
  bio: string | null; area: string | null; learnerKind: "SELF" | "CHILD" | null; studentName: string | null; grade: number | null; goal: string | null;
  interests: string[]; preferredMode: "ONLINE" | "OFFLINE" | null; coverPreset: CoverPreset | null;
  /** headline is changed through /me/basics only. */ headline: string | null; hobbies: string | null; school: string | null;
};

/** One entry of the learner's own address book; no one else reads it. */
export type SavedAddress = { id: string; name: string; place: Place; isDefault: boolean };

export type Notice = { id: string; type: string; title: string; body: string; refType: string | null; refId: string | null; createdAt: string; readAt: string | null };
export type DeliveryStatus = "PENDING" | "FAILED" | "SENT";
export type Delivery = {
  noticeId: string; recipientId: string; type: string; title: string; status: DeliveryStatus; attempts: number; nextTryAt: string | null; sentAt: string | null; error: string | null; createdAt: string;
  /** An admin saw the email come back; error is RETURNED until it is sent again. */ returnedAt: string | null; returnReason: string | null;
};
/** Emails of notices. retrying: of the pending ones, those that failed at least once. */
export type Deliveries = { pending: number; retrying: number; failed: number; items: Delivery[] };

// ---- Assessment (P16) ----
export type ExamKind = "PLACEMENT" | "PERIODIC" | "MIDTERM" | "FINAL" | "CUSTOM";
export type Exam = {
  id: string; planId: string; tutorId: string; learnerId: string; kind: ExamKind; subjectCode: string; levelCode: string; title: string;
  /** Newline-separated; null = every topic. */
  topics: string | null; questionCount: number; durationMinutes: number; instructions: string; shuffleOptions: boolean;
  /** null: open at once / no due time. */
  openAt: string | null; dueAt: string | null; answerPolicy: AnswerPolicy;
  /** answersOpen, explanationsOpen: the learner may read them now. */
  answersVisibleAt: string | null; answersOpen: boolean; explanationsOpen: boolean; cancelledAt: string | null;
  tutorComment: string | null; createdAt: string;
  /** How often it may be taken, and which attempt counts. retakeBelow: only while the official score is less. */
  maxAttempts: number; retakeBelow: number | null; retakeWaitMinutes: number; officialRule: OfficialRule; endedAt: string | null;
  /** answersOpened: they were open once, so nobody takes it again. answerPolicy is for the answers alone. */
  answersOpened: boolean; scorePolicy: AnswerPolicy; explanationPolicy: AnswerPolicy; /** The tutor sees when the page was left during an attempt. */ watch: boolean;
};
/** When something shows. AFTER_SUBMIT: the score with the attempt; answers and explanations once there is no attempt left. */
export type AnswerPolicy = "AFTER_SUBMIT" | "AFTER_DUE" | "WHEN_RELEASED";
export type OfficialRule = "BEST" | "LATEST" | "FIRST";
export type ExamState = "SCHEDULED" | "OPEN" | "IN_PROGRESS" | "GRADING" | "SUBMITTED" | "MISSED" | "CANCELLED";
/** correctCount, total: without essays. correctCount is null for a learner while the answers are closed, score while scoreOpen is false. */
export type AttemptSummary = {
  id: string; /** Counts from 1. */ no: number; variantCode: string | null; startedAt: string; deadlineAt: string; submittedAt: string | null; late: boolean; correctCount: number | null; total: number;
  submitKind: "LEARNER" | "AUTO" | null; /** Out of 10; null until submitted and every essay is graded. */ score: number | null; /** For the tutor to grade and hand back; else a score of null is one that is not open. */ waiting: boolean; scoreOpen: boolean;
  returnedAt: string | null; /** Until when the learner may ask for another look at a question. */ reviewUntil: string | null;
};
/** Whether the learner may (still) take it. at: when the exam opens or the wait ends. left: attempts not started. */
export type RetakeRight = { kind: "NOT_OPEN" | "FIRST" | "CONTINUE" | "AGAIN" | "WAIT" | "WAIT_GRADING" | "NONE"; at: string | null; left: number };
/** attempt: the running one, else the latest; state is about it. official: the one that counts, null while there is none or its score is closed. grading: some attempt waits for the tutor. */
export type ExamView = { exam: Exam; attempt: AttemptSummary | null; state: ExamState; official: AttemptSummary | null; used: number; grading: boolean; right: RetakeRight };
export type AttemptList = { attempts: AttemptSummary[]; officialId: string | null; right: RetakeRight };
/** What an exam is made of, by section. points: of all questions of the group together. */
export type ExamPart = { title: string; instructions: string; points: number; groups: { type: QuestionType; rule: MarkRule | null; count: number; points: number }[] };
export type ExamDetail = ExamView & { parts: ExamPart[] };
/** id null: the only section of an exam nobody divided. points null: every question has points of its own. */
export type ExamSection = { id: string | null; title: string; instructions: string; points: number | null; shuffle: boolean };
/** A text several questions of a section share. */
export type Stimulus = { id: string; sectionId: string | null; format: TextFormat; content: string };
export type ExamLayout = { sections: ExamSection[]; stimuli: Stimulus[] };
export type TextFormat = "PLAIN" | "RICH";
/** STEPS: 10, 25, 50, 100 percent for 1 to 4 right statements. */
export type MarkRule = "ALL_OR_NOTHING" | "PARTIAL" | "STEPS" | "EQUAL";
export type QuestionType = "MULTIPLE_CHOICE" | "MULTI_SELECT" | "TRUE_FALSE" | "SHORT_ANSWER" | "ESSAY";
/** One answer that counts as right. tolerance is for numbers, matchCase and spaces are for text. */
export type AcceptedAnswer = { kind: "NUMBER" | "TEXT"; value: string; tolerance: string | null; matchCase: boolean; spaces: "COLLAPSE" | "IGNORE" | "KEEP" | null };
/** What depends on the type. The id of an option is its letter and stays when options move. correct is written like an answer: "B", "AC", "A1B0C1D0". */
export type QuestionBody = {
  format: TextFormat; options: { id: string; text: string }[]; correct: string | null; rule: MarkRule | null;
  accepted: AcceptedAnswer[]; fixedOrder: boolean; rubric: { id: string; name: string; points: number }[]; paper: PaperPlace & { fileId: string } | null;
};
/** Where a question of an exam on pages is: page counts from 1, no is the number printed there, box what was cut out of it, in parts of the page. */
export type PaperPlace = { page: number; no: number; box: [number, number, number, number] | null };
/** An essay has text and files, the other types chosen: "B", "AC", "A1B0" or what was typed. numeric: a number is asked for. */
export type AttemptItem = {
  position: number; sectionId: string | null; stimulusId: string | null; topic: string; type: QuestionType; format: TextFormat; maxPoints: number; rule: MarkRule | null;
  numeric: boolean; content: string; options: string[]; chosen: string | null; text: string | null; version: number; answerId: string | null;
  files: UsedFile[]; filesVersion: number; paper: PaperPlace | null;
};
/** An exam or a draft for a file or for paper. key is missing in the copy for learners. code: one of codes, the orders the exam has; none for the order the tutor wrote. */
export type ExportItem = {
  position: number; sectionId: string | null; stimulusId: string | null; type: QuestionType; format: TextFormat; maxPoints: number; content: string; options: string[];
  numeric: boolean; paper?: PaperPlace; key?: { correct: string | null; accepted: AcceptedAnswer[]; rubric: QuestionBody["rubric"]; explanation: string };
};
export type ExamExport = ExamLayout & { title: string; durationMinutes: number; instructions: string; questions: ExportItem[]; pages: string[]; code?: string; codes: string[] };
/** now: the server's business time, because the clock of this device may be wrong. pages: the files of an exam taken on its pages, else none. */
export type AttemptView = { attemptId: string; no: number; variantCode: string | null; examId: string; deadlineAt: string; now: string; pages: string[]; items: AttemptItem[] } & ExamLayout;
export type Choice = "A" | "B" | "C" | "D";
/** correct, total: multiple-choice questions. points and percent count all questions of the topic; null while an essay is not graded. */
export type TopicScore = { topic: string; correct: number; total: number; points: number | null; maxPoints: number; percent: number | null };
export type ResultItem = {
  position: number; topic: string; type: QuestionType; content: string; options: string[]; chosen: string | null; correctOption: string | null;
  correct: boolean | null; explanation: string | null; maxPoints: number; text: string | null; points: number | null; comment: string | null;
  outcome: Outcome; sectionId: string | null; stimulusId: string | null; format: TextFormat; files: UsedFile[]; accepted: AcceptedAnswer[]; paper: PaperPlace | null;
  /** What an essay is marked by, with the points for each criterion. marked: files of the tutor with the corrections. gradeVersion: to be sent back when marking. */
  rubric: { id: string; name: string; points: number }[]; criteria: Record<string, number> | null; marked: UsedFile[]; gradeVersion: number;
  review: ScoreReview | null; /** After the attempt was handed back, the first one first. */ changes: { before: number; after: number; reason: string; createdAt: string }[];
};
export type WatchKind = "HIDDEN" | "SHOWN" | "FULLSCREEN_LEFT" | "OFFLINE" | "ONLINE";
/** deviceAt: by the clock of the learner's device, null when that is far off. */
export type AttemptEvent = { kind: WatchKind; receivedAt: string; deviceAt: string | null };
/** The learner asked for another look at the points of a question. answer: what the tutor said to it. */
export type ScoreReview = { id: string; position: number; reason: string; status: "OPEN" | "KEPT" | "CHANGED"; answer: string | null; createdAt: string; decidedAt: string | null };
export type AskedReview = ScoreReview & { examId: string; title: string; kind: Exam["kind"]; planId: string; learnerId: string; attemptId: string; attemptNo: number };
export type Outcome = "RIGHT" | "PARTIAL" | "WRONG" | "BLANK" | "WAITING";
/** byTopic, items, pages, sections and stimuli are empty while answersVisible is false. percent is null while an essay is not graded. */
export type ExamResult = { exam: Exam; attempt: AttemptSummary; percent: number | null; byTopic: TopicScore[]; answersVisible: boolean; explanationsVisible: boolean; pages: string[]; items: ResultItem[] } & ExamLayout;
export type Gradebook = {
  planChain: string[];
  /** attempt: the official one. grading: another one waits for the tutor. */
  exams: { exam: Exam; attempt: AttemptSummary | null; percent: number | null; used: number; grading: boolean }[];
};
export type Trend = "IMPROVED" | "DECLINED" | "UNCLEAR" | "NOT_ENOUGH_DATA" | "NOT_COMPARABLE";
/** cells: one per exam, null where it has no question of the topic. change: percentage points from the first exam to the last. */
export type TopicLine = { topic: string; grade: number | null; cells: (TopicCell | null)[]; change: number | null; trend: Trend };
/** correct: null when an essay is among the questions. */
export type TopicCell = { correct: number | null; total: number; percent: number };
/** Exams in the order they were submitted. A learner gets no cell of an exam whose answers are closed. warnings[].exam is an index into it, null when all of them are meant. */
export type ExamComparison = {
  exams: { exam: Exam; attempt: AttemptSummary; percent: number; averageDifficulty: number }[];
  overall: { change: number | null; trend: Trend };
  topics: TopicLine[];
  warnings: { code: "DIFFERENT_TOPICS" | "HARDER" | "EASIER"; exam: number | null }[];
};
export type ReportSection = "SUMMARY" | "STRENGTHS" | "WEAKNESSES" | "ADVICE" | "NOTE";
export type ReportFinding = { topic: string; text: string; evidence: string[] };
/** What AI wrote about the results; only the tutor gets it. evidence: names of topics and places of questions. */
export type ReportDraft = { strengths: ReportFinding[]; weaknesses: ReportFinding[]; advice: string[]; summary: string; simulated: boolean };
/** content: what is published. The fields after publishedAt are null for everyone but the tutor. enoughData: AI has something to go on. */
export type LearningReport = {
  id: string; planId: string; examIds: string[]; status: "DRAFT" | "PUBLISHED"; metrics: ExamComparison; content: Partial<Record<ReportSection, string>> | null;
  publishedAt: string | null; sections: ReportSection[] | null; aiContent: ReportDraft | null; tutorContent: Partial<Record<ReportSection, string>> | null;
  enoughData: boolean | null; task: Omit<AiTask, "kind"> | null; updatedAt: string | null;
  /** Exams whose topics the learner does not see now. */ closedExamIds: string[] | null;
  /** For the tutor: a score is another one now than in the report. */ scoresChanged: boolean | null;
};
export type AnswerExplanation = { text: string; simulated: boolean };
export type PracticeMode = "PRACTICE" | "MOCK_EXAM";
/** note: why there are fewer questions than asked for, or none. correctCount and score: once it is done.
 * closed: questions of an exam or homework that keeps its answers closed now; total and the rest leave them out. */
export type PracticeSession = {
  id: string; mode: PracticeMode; origin: "NORMAL" | "MISTAKES" | "SIMILAR"; subjectCode: string; levelCode: string; grade: number | null;
  config: { questionCount: number; topicIds: string[]; difficulty: number | null; minutes: number | null };
  status: "GENERATING" | "IN_PROGRESS" | "DONE" | "FAILED"; note: string | null; deadlineAt: string | null; total: number; answered: number; closed: number;
  correctCount: number | null; score: number | null; sourceSessionId: string | null; createdAt: string; finishedAt: string | null;
};
export type PracticeTurn = { question: string; answer: string; simulated: boolean };
export type PracticeSource = "BANK" | "AI" | "EXAM" | "HOMEWORK";
/**
 * closed: what it was copied from keeps its answers closed now. outcome, correctOption, accepted and explanation stay empty until the learner may see them.
 * explanationClosed: only the explanation is kept closed there. askable: AI can explain it.
 */
export type PracticeQuestion = { id: string; position: number; source: PracticeSource } & ({ closed: true } | {
  closed: false; topic: string; difficulty: number; type: QuestionType; format: TextFormat; rule: MarkRule | null; numeric: boolean; passage: string; passageFormat: TextFormat;
  content: string; options: string[]; chosen: string | null; correct: boolean | null; outcome: Outcome | null; correctOption: string | null; accepted: AcceptedAnswer[];
  explanation: string | null; explanationClosed: boolean; askable: boolean; turns: PracticeTurn[]; reported: boolean;
});
export type PracticeView = { session: PracticeSession; now: string; questions: PracticeQuestion[] };
export type PracticeProgress = {
  topics: { topicId: string; topic: string; correct: number; total: number; percent: number; weak: boolean }[]; sessions: PracticeSession[];
};
export type MistakeStatus = "UNFIXED" | "PRACTISING" | "MASTERED" | "WAITING";
export type MistakeSource = "EXAM" | "PRACTICE" | "MOCK_EXAM" | "HOMEWORK" | "SIMILAR";
/** One question of the notebook. topic: null for one typed into homework. wrong: how often it went wrong. practicable: false for an essay and for a question that is only on a page. nextReview: null once it is mastered. */
export type Mistake = {
  key: string; subjectCode: string; topicId: string | null; topic: string | null; difficulty: number; type: QuestionType; format: TextFormat; content: string; paper: PaperPlace | null;
  status: MistakeStatus; streak: number; nextReview: string | null; selfCheckedAt: string | null; wrong: number; lastAt: string; sources: MistakeSource[]; practicable: boolean;
};
/** waiting: questions that wait for the tutor, not in total. */
export type MistakeList = { items: Mistake[]; total: number; waiting: number };
export type MistakeTopic = { subjectCode: string; topicId: string | null; topic: string | null; total: number; mastered: number; due: number };
/** due: of every subject, now. */
export type Reminders = { enabled: boolean; due: number };
/** observed: seen in what the learner wrote. possible: guesses. findings: once it is DONE; message: why it FAILED. */
export type MistakeAnalysis = {
  id: string; status: "RUNNING" | "DONE" | "FAILED"; message: string | null; simulated: boolean; createdAt: string;
  findings: { observed: string[]; possible: string[]; ask: string | null; steps: string[]; review: string[] } | null;
};
/** What a session of similar questions counts as. outcome: null when too few questions count. */
export type SimilarDone = { sessionId: string; at: string; right: number; total: number; outcome: Outcome | null };
export type SimilarFor = Omit<SimilarDone, "sessionId" | "at"> & { key: string; title: string | null; occurrence: Pick<MistakeAnswer, "source" | "ref" | "item"> };
/** source, ref, item: name this answer in a request. analyses: the latest first. chosen, correctOption: in the letters shown there. link: the page of this very answer. pages: of an exam on pages. */
export type MistakeAnswer = {
  source: MistakeSource; ref: string; item: string | null; analyses: MistakeAnalysis[]; title: string | null; at: string; outcome: Outcome; link: string; type: QuestionType; format: TextFormat; numeric: boolean; passage: string; passageFormat: TextFormat;
  content: string; options: string[]; chosen: string | null; text: string | null; correctOption: string | null; accepted: AcceptedAnswer[]; explanation: string | null; explanationClosed: boolean;
  comment: string | null; paper: PaperPlace | null; pages: string[];
};
export type MistakeView = Pick<Mistake, "key" | "subjectCode" | "topic" | "difficulty" | "type" | "status" | "streak" | "nextReview" | "selfCheckedAt" | "practicable"> & { note: string; answers: MistakeAnswer[]; similar: SimilarDone[] };
/** created: false when an unfinished session of the subject was there already, which this is. */
export type MistakePractice = { sessionId: string; created: boolean; skipped: { key: string; reason: "ESSAY" | "PAPER" | "CLOSED" }[] };
/** A question some learner says is wrong; bankQuestionId is empty for one written by AI. */
export type PracticeReport = {
  id: string; source: PracticeSource; bankQuestionId: string | null; subjectCode: string; levelCode: string; grade: number | null; topic: string;
  difficulty: number; type: QuestionType; content: string; body: QuestionBody; explanation: string;
  reason: string; reportedAt: string; resolvedAt: string | null;
};
/** questionCount: approved questions of the shared bank. mergedInto: this name now belongs to another topic. */
export type Topic = {
  id: string; subjectCode: string; levelCode: string; grade: number | null; name: string; status: "ACTIVE" | "HIDDEN";
  mergedInto: string | null; questionCount: number;
};
export type QuestionStatus = "PENDING" | "APPROVED" | "REJECTED";
export type Question = {
  id: string; subjectCode: string; levelCode: string; grade: number | null; topicId: string | null; topic: string; difficulty: number; type: QuestionType;
  content: string; body: QuestionBody; explanation: string | null; source: string | null;
  origin: string; status: QuestionStatus; ownerTutorId: string | null; createdBy: string;
  reviewedBy: string | null; reviewNote: string | null; createdAt: string; reviewedAt: string | null;
};
/** options and correct repeat body, for questions AI works with. version: the draft revision of its last change. reviewed is false for text written by AI that the tutor has not read. */
export type DraftQuestion = {
  id: string; position: number; type: QuestionType; maxPoints: number | null; topicId: string | null; topic: string | null;
  difficulty: number; content: string; body: QuestionBody; options: string[]; correct: string | null; explanation: string; version: number; locked: boolean;
  reviewed: boolean; origin: "MANUAL" | "AI" | "BANK" | "REUSED" | "IMPORT"; lastChangedBy: "TUTOR" | "AI"; sourceQuestionId: string | null;
  sectionId: string | null; stimulusId: string | null; /** Stays where it is when the questions are mixed. */ pinned: boolean;
  /** What an import could not settle; the question cannot count as read before that. */ problems: ImportProblem[];
};
export type DraftStatus = "ACTIVE" | "ARCHIVED";
/** revision grows with every change of the draft. */
export type Draft = {
  id: string; planId: string | null; title: string; kind: ExamKind; subjectCode: string; levelCode: string; grade: number | null;
  instructions: string; durationMinutes: number; config: DraftConfig; layout: ExamLayout; revision: number; status: DraftStatus; createdAt: string; updatedAt: string; deletedAt: string | null;
  /** The exam is taken on these pictures of pages. checkedAt: when the tutor saw them as the learner will. */ paper: { pages: { fileId: string }[]; checkedAt: string | null } | null;
};
/** What to ask AI for; null: not chosen. easy, medium and hard are percentages. */
export type DraftConfig = {
  questionCount: number | null; easy: number | null; medium: number | null; hard: number | null; topics: { topicId: string; weight: number }[] | null; note: string | null;
};
export type DraftView = { draft: Draft; questions: DraftQuestion[] };
/** What an exam or question of the tutor's own library has besides its text. In the bin once deletedAt is set. */
export type Kept = { id: string; folderId: string | null; tags: string[]; starred: boolean; deletedAt: string | null };
/** exams: how many were given from it. */
export type DraftSummary = Omit<Draft, "instructions" | "config" | "layout" | "createdAt" | "paper"> & Kept & { questionCount: number; exams: number };
/** answers: those that are marked. The first four numbers add up to it; waiting is apart. */
export type StatCount = { answers: number; right: number; partial: number; wrong: number; blank: number; waiting: number };
/** version: only when the question was changed between two classes. missed, fixed: learners who got it wrong and those who have it in hand now, null for fewer than three. */
export type StatQuestion = {
  id: string; position: number; type: QuestionType; format: TextFormat; content: string; topic: string; section: string; difficulty: number; version: number | null; count: StatCount;
  /** An estimate. */ seconds: number | null; timed: number; missed: number | null; fixed: number | null;
};
export type ExamStats = {
  exam: { exams: number; attempts: number; count: StatCount; averageScore: number | null; scored: number; timed: number; untimed: number; missed: number | null; fixed: number | null };
  sections: { name: string; count: StatCount }[]; topics: { name: string; count: StatCount }[]; questions: StatQuestion[]; difficulty: { difficulty: number; questions: number; count: StatCount }[]; hardest: string[];
};
/** versionNo: the version of the draft the class got. */
export type DraftUse = { examId: string; title: string; planId: string; learnerId: string; versionNo: number; assignedAt: string };
/** version counts its changes. attempts and right: of the learners whose exam has its score. */
export type OwnQuestion = Question & Kept & { passage: string; passageFormat: TextFormat; version: number; exams: number; attempts: number; right: number };
export type QuestionVersion = { no: number; createdAt: string; question: Pick<OwnQuestion, "type" | "topicId" | "difficulty" | "content" | "body" | "explanation" | "source" | "passage" | "passageFormat"> };
/** A question of a draft that the library has in the same words; sameAs: another question of the same request has them. */
export type Duplicate = { questionId: string; position: number; existing: OwnQuestion | null; sameAs: string | null };
export type DuplicateDecision = "KEEP_OLD" | "KEEP_BOTH" | "REPLACE";
export type KeptQuestions = { saved: { questionId: string; id: string; outcome: "ADDED" | "REPLACED" | "KEPT" }[]; similar: { questionId: string; id: string; content: string }[] };
export type FillCell = { topicId: string; difficulty: number; count: number };
export type MissingCell = { topicId: string; difficulty: number; wanted: number; available: number };
/** newItems: approved, with something sent since that still waits for a decision. */
export type ProfileQueueRow = Pick<TutorProfile, "accountId" | "fullName" | "status" | "submittedAt" | "subjects"> & { newItems: boolean };
export type Page<T> = { items: T[]; page: number; size: number; total: number };
/** questionId and position are null for a problem of the whole draft. */
export type DraftIssue = { questionId: string | null; position: number | null; level: "ERROR" | "WARNING"; code: string; message: string };
export type DraftVersion = {
  no: number; reason: "MANUAL" | "BEFORE_AI" | "BEFORE_RESTORE" | "BEFORE_IMPORT" | "ASSIGNED"; note: string | null; questionCount: number; createdAt: string;
};

export type ImportProblem = "ANSWER_UNCERTAIN" | "ANSWER_CONFLICT" | "ANSWER_MISSING" | "ANSWER_INCOMPLETE" | "UNREADABLE" | "HARD_TO_READ";
/** A piece of the original. no: which paragraph of the Word file. page and box, in parts of its width and height: where it is on a page. */
export type SourceBlock = {
  id: string; no: number; page: { fileId: string; index: number } | null; box: [number, number, number, number] | null; kind: "TEXT" | "TABLE" | "IMAGE" | "UNREADABLE";
  text: string; marks: { from: number; to: number; style: "BOLD" | "UNDERLINE" | "COLOR" | "HIGHLIGHT" }[]; note: string | null;
};
/** Where a question of the draft stands in the file. */
export type ImportOrigin = { questionId: string; refs: string[]; blocks: string[]; suggested: string | null; answerFrom: { where: "LINE" | "TABLE" | "EMPHASIS"; value: string; block: string }[] };
export type ImportKey = { part: number; no: number; value: string | null; block: string; question: string | null };
/** read: the last reading. pending: it waits for the tutor to choose what goes into the draft. shared: learners can read the file itself. */
export type ExamImport = {
  id: string; draftId: string; kind: "DOCX" | "PAGES"; files: { id: string; name: string; mime: string; size: number; purged: boolean }[]; shared: boolean;
  read: { no: number; status: "READING" | "READY" | "FAILED"; waiting: boolean; errorCode: string | null; message: string | null };
  appliedNo: number | null; pending: boolean; blocks: SourceBlock[]; questions: ImportOrigin[]; leftovers: { block: string; text: string }[]; keyTable: { keys: ImportKey[]; matched: boolean } | null;
  /** Numbers left out between two questions. */ missing: number[];
};
export type ImportedQuestion = { ref: string; no: number; type: QuestionType; content: string; options: string[]; correct: string | null; suggested: string | null; explanation: string; points: number | null; problems: ImportProblem[] };
export type ImportChange = { key: string; change: "ADDED" | "CHANGED" | "REMOVED" | "DELETED"; edited: boolean; chosen: boolean; position: number | null; before: ImportedQuestion | null; after: ImportedQuestion | null };
export type ImportChanges = { readNo: number; revision: number; items: ImportChange[] };

/** Settings read from a sentence. operationId goes with the task that follows, so both are one use. */
export type AiPlan = { operationId: string; durationMinutes: number | null; config: DraftConfig; simulated: boolean; basis: Standing[] };
/** How the learner last did in a topic. weak and trend come from the server. */
export type Standing = { topicId: string; topic: string; percent: number; trend: Trend; weak: boolean };
/** GENERATE adds questions, REVIEW only remarks on them, the others change the questions the tutor named. */
export type AiAction = "GENERATE" | "REPLACE" | "ADJUST" | "DISTRACTORS" | "EXPLANATION" | "METADATA" | "REVIEW";
/** What a sentence asks for; questionIds is empty when it names no question. operationId as above, null when the task is a use of its own. */
export type AiIntent = { operationId: string | null; action: AiAction; questionIds: string[]; simulated: boolean };
/** Work AI does for a draft while the tutor goes on. untouched: questions it left as they were. simulated: sample text, no real model. */
export type AiTask = {
  id: string; draftId: string | null; kind: AiAction; status: "RUNNING" | "SUCCEEDED" | "PARTIAL" | "FAILED" | "CANCELLED"; requested: number; produced: number;
  result: {
    missing?: { topicId: string; difficulty: number; count: number }[]; untouched?: string[]; remarks?: { questionId: string; text: string }[]; resetAt?: string;
  };
  errorCode: string | null; message: string | null; simulated: boolean; createdAt: string; finishedAt: string | null;
};
export type AiField = "CONTENT" | "OPTIONS" | "CORRECT" | "EXPLANATION" | "TOPIC" | "DIFFICULTY";
/**
 * ADD: a new question. UPDATE: fields of the question become those of after, which is the whole question. STALE: the question has changed since AI
 * was asked. action and instruction are those of the task. warning: what to look at after accepting.
 */
export type AiProposal = {
  id: string; taskId: string; no: number; op: "ADD" | "UPDATE"; questionId: string | null; fields: AiField[]; action: AiAction; instruction: string | null;
  after: Pick<DraftQuestion, "content" | "options" | "correct" | "explanation" | "topicId" | "topic" | "difficulty">;
  status: "PENDING" | "ACCEPTED" | "REJECTED" | "STALE"; warning: string | null;
};
export type AiDecision = Pick<AiProposal, "id" | "status">;
/** The last task of a draft, its last review and every proposal still waiting. */
export type AiWork = { task: AiTask | null; review: AiTask | null; proposals: AiProposal[] };

/** AI writes for a template of the library (TL-04). correct: the letter, null for an open question. */
export type MaterialKind = "THEORY" | "LESSON" | "EXERCISES" | "SUMMARY" | "REWRITE";
export type MaterialQuestion = { type: "OPEN" | "MULTIPLE_CHOICE"; content: string; options: string[]; correct: string | null; explanation: string; difficulty: number };
export type MaterialDraft = {
  text: string; goals: string[]; preparation: string; parts: { name: string; minutes: number; content: string; method: string }[]; examples: string; practice: string; answers: string; questions: MaterialQuestion[];
};
/** result: empty while it runs, after an error and once the draft is 90 days old. */
export type MaterialTask = Omit<AiTask, "kind" | "draftId" | "result"> & { result: { kind?: MaterialKind; draft?: MaterialDraft } };

// ---- Customer care (P18) ----
/** TUTOR and FEEDBACK only live in requests from before the current list. */
export type TicketCategory = "ACCOUNT" | "PROFILE" | "TUTOR_APPROVAL" | "TUTOR_BOOKING" | "STUDY_PLAN" | "SCHEDULE" | "CANCEL" | "ABSENCE" | "EXAM" | "PAYMENT" | "REFUND"
  | "PAYOUT" | "PLATFORM_FEE" | "RANK_EXP" | "DISPUTE" | "VIOLATION" | "AI" | "TECHNICAL" | "OTHER" | "TUTOR" | "FEEDBACK";
export type TicketStatus = "NEW" | "IN_PROGRESS" | "WAITING_USER" | "WAITING_ADMIN" | "RESOLVED" | "CLOSED";
export type TicketPriority = "NORMAL" | "HIGH" | "URGENT";
export type SupportStatus = { online: boolean; inHours: boolean; nextOpenAt: string; replyBy: string };
/** A request as its author sees it: no staff, note or priority. */
export type MyTicket = {
  id: string; code: string; category: TicketCategory; subject: string; status: TicketStatus; source: "WEB" | "CHAT" | "CHATBOT"; planId: string | null; sessionId: string | null;
  chargeId: string | null; caseId: string | null; previousId: string | null; createdAt: string; updatedAt: string; replyDueAt: string | null; resolvedAt: string | null;
  unread: number; version: number;
};
/** purgedAt: the content was removed after the retention period. */
export type TicketFile = { id: string; name: string; mime: string; size: number; purgedAt: string | null };
export type TicketMessage = {
  id: number; authorRole: "LEARNER" | "TUTOR" | "SUPPORT" | "SYSTEM" | "BOT"; body: string; clientId: string | null; createdAt: string; file: TicketFile | null;
};
export type TicketRating = { stars: number; comment: string; badAttitude: boolean; unresolved: boolean };
export type MyThread = {
  ticket: MyTicket; messages: TicketMessage[]; staffOnline: boolean; waitingAhead: number | null; caseDraft: string | null; caseConfirming: boolean; rating: TicketRating | null;
};
export type TicketLine = {
  id: string; no: number; code: string; subject: string; category: TicketCategory; priority: TicketPriority; status: TicketStatus; source: MyTicket["source"];
  authorRole: "LEARNER" | "TUTOR"; authorName: string | null; assigneeId: string | null; assigneeName: string | null; adminWait: "ANSWER" | "CASE" | null; createdAt: string;
  replyDueAt: string | null; resolvedAt: string | null; unread: number; authorOnline: boolean; canTakeOver: boolean; version: number;
};
export type StaffTicket = {
  summary: TicketLine; authorId: string; planId: string | null; sessionId: string | null; chargeId: string | null; caseId: string | null; caseStatus: CaseInfo["status"] | null;
  caseDraft: string | null; caseConfirming: boolean; previousId: string | null; firstDueAt: string | null; firstResponseAt: string | null; reopenCount: number;
};
export type TicketEvent = { id: number; actorId: string | null; actorName: string | null; action: string; note: string | null; createdAt: string };
export type StaffThread = { ticket: StaffTicket; messages: TicketMessage[]; events: TicketEvent[] };
export type DutyCounts = { accepting: boolean; queue: number; mine: number; overdue: number; resolvedToday: number };
export type StaffMember = { accountId: string; name: string; online: boolean; lastSeenAt: string; active: boolean };
export type LookupSection = "ACCOUNT" | "TUTOR" | "PLANS" | "PAYMENTS" | "PAYOUTS";
export type AccountLookup = { accountId: string; fullName: string | null; role: string; status: string; email: string | null; emailVerified: boolean; createdAt: string };
export type TutorLookup = { fullName: string | null; status: ProfileStatus; teachingMode: Mode | null; rank: number; subjects: SubjectLevel[]; rankUnderReview: boolean };
export type PlanLookup = {
  plan: { id: string; subjectCode: string; levelCode: string; mode: "ONLINE" | "OFFLINE"; status: PlanStatus; startDate: string | null; endDate: string | null; createdAt: string; sessions: number };
  sessions: { id: string; startAt: string; endAt: string; status: SessionStatus; caseId: string | null; caseStatus: CaseInfo["status"] | null }[];
  incidents: { sessionId: string; kind: string; reason: string | null; slotStart: string | null; penalty: string | null; result: string | null; createdAt: string }[];
};
export type PayoutLookup = { month: string; amount: number; status: string; reference: string | null; updatedAt: string };
export type SupportStats = {
  from: string; to: string; total: number; byStatus: Partial<Record<TicketStatus, number>>; byCategory: Partial<Record<TicketCategory, number>>; avgFirstResponseHours: number | null;
  lateRate: number | null; avgResolveHours: number | null; reopenRate: number | null; toAdmin: number; avgStars: number | null; ratings: number;
  storageUsedBytes: number; storageMaxBytes: number;
};
/** Requests created in the period. Ratings only count for who ended the request last. */
export type StaffStats = { accountId: string; name: string; resolved: number; avgFirstResponseHours: number | null; avgStars: number | null; ratings: number };
/** The percentages are of the questions with an answer or without data. */
export type ChatbotStats = { turns: number; noData: number; selfResolvedPercent: number | null; escalatedPercent: number | null };
export type AccessLogLine = {
  id: number; staffId: string; staffName: string | null; staffRole: string; ticketId: string; code: string; resource: LookupSection; target: string | null; allowed: boolean; createdAt: string;
};
export type RatingLine = TicketRating & { ticketId: string; code: string; subject: string; staffName: string | null; updatedAt: string };
export type PublicFaq = { id: string; question: string; answer: string; tags: string; category: TicketCategory };
export type FaqStatus = "DRAFT" | "PUBLISHED" | "HIDDEN";
export type Faq = PublicFaq & { status: FaqStatus; sourceTicketId: string | null; replacesId: string | null; createdAt: string; updatedAt: string };
/** What AI proposes to staff; nothing is stored until they use it. sources: the rules and FAQ the text rests on. */
export type AiReplyDraft = { text: string; sources: { type: "FAQ" | "POLICY"; ref: string; title: string; text: string }[]; simulated: boolean };
export type AiTriage = { category: TicketCategory | null; priority: TicketPriority; simulated: boolean };
export type AiFaqDraft = { question: string; answer: string; tags: string; simulated: boolean };
export type FaqGap = { id: number; question: string; reason: "NO_ANSWER" | "UNHELPFUL"; accountId: string | null; resolved: boolean; createdAt: string };
export type StrikeProposal = {
  id: number; learnerId: string; kind: "SELF_CANCEL" | "NO_SHOW"; sessionId: string | null; reason: string; proposedBy: string | null;
  status: "PENDING" | "APPROVED" | "REJECTED"; decidedBy: string | null; decisionNote: string | null; createdAt: string; decidedAt: string | null;
};

// ---- P17 ----
export type AiProvider = "OPENAI" | "GEMINI" | "CLAUDE" | "MOCK";
export type AiFeature = "CHAT" | "GENERATE" | "EDIT" | "REVIEW" | "REPORT" | "PRACTICE" | "EXPLAIN" | "MATERIAL" | "TEST" | "SUPPORT_REPLY" | "SUPPORT_SUMMARY" | "SUPPORT_TRIAGE" | "SUPPORT_FAQ";
/** INVALID: the model answered in the wrong form. */
export type AiCallStatus = "OK" | "ERROR" | "INVALID" | "BLOCKED";
/** TEST_ACCOUNTS: only the accounts an admin named reach the real provider, all others get the mock. */
export type AiScope = "TEST_ACCOUNTS" | "EVERYONE";
export type AiConfig = {
  /** temperature null: the model uses its own. dailyCostLimitUsd null: no limit. */
  provider: AiProvider; model: string; temperature: number | null; maxTokens: number; dailyLimitPerUser: number; enabled: boolean;
  rollout: AiScope; hasMinors: boolean; dailyCostLimitUsd: number | null; costTodayUsd: number;
  updatedBy: string | null; updatedAt: string; providers: { provider: AiProvider; defaultModel: string; keyConfigured: boolean }[];
};
export type AiLog = {
  id: number; userId: string; accountRole: string | null; feature: AiFeature; step: string | null; operationId: string | null; provider: string; model: string;
  promptMasked: string; response: string | null; tokensIn: number | null; tokensOut: number | null; tokensThinking: number | null;
  /** An estimate; null without a price or without tokens. */
  costUsd: number | null; latencyMs: number | null; status: AiCallStatus; errorMessage: string | null;
  /** Of the admin's guidance; null for a prompt test and for old calls. */
  promptVersion: number | null; outOfScope: boolean; createdAt: string;
};
/** Content guidance of one feature. Exactly one version of each is ACTIVE. */
export type AiPrompt = {
  id: string; feature: AiFeature; version: number; guidance: string; status: "DRAFT" | "ACTIVE" | "ARCHIVED"; note: string | null; createdBy: string | null; createdAt: string;
};
export type AiFailure = { feature: AiFeature; step: string | null; provider: string; status: AiCallStatus; total: number; lastReason: string | null; lastAt: string };
export type AiAccountUsage = { accountId: string; total: number; blocked: number; outOfScope: number; blockedByAdmin: boolean };
export type AiBlockedAccount = { accountId: string; reason: string; blockedBy: string; blockedAt: string };
export type AiTaskKind = Exclude<AiAction, "REVIEW"> | "ADD" | "TOTAL";
/** acceptedPercent: of the decided proposals, null when there are none. */
export type AiProposalLine = { kind: AiTaskKind; tasks: number; failedTasks: number; accepted: number; rejected: number; pending: number; acceptedPercent: number | null };
export type AiProposalStats = { from: string; to: string; total: AiProposalLine; byKind: AiProposalLine[] };
export type AiLogPage = { items: AiLog[]; page: number; size: number; total: number };
/** key: the day in byDay, the feature in byFeature. error counts INVALID calls too. unpriced: calls that costUsd leaves out. */
export type AiUsage = { key: string; total: number; ok: number; error: number; blocked: number; tokensIn: number; tokensOut: number; costUsd: number; unpriced: number };
export type AiUsageSummary = { from: string; to: string; total: AiUsage; byDay: AiUsage[]; byFeature: AiUsage[] };
export type AiFeatureRule = {
  feature: AiFeature; role: "LEARNER" | "TUTOR" | "SUPPORT"; enabled: boolean; dailyLimit: number; maxItems: number | null; maxOutputTokens: number | null;
};
/** What a provider's terms say about people under 18. */
export type AiMinorsRule = "NOT_ALLOWED" | "GUARDIAN_CONSENT" | "SAFEGUARDS" | "NONE";
export type AiProviderRule = {
  provider: AiProvider; minorsRule: AiMinorsRule; termsUrl: string | null; reviewedOn: string | null; note: string | null;
  confirmedBy: string | null; confirmedAt: string | null;
};
export type AiTestAccount = { accountId: string; addedBy: string; addedAt: string };
export type AiPrice = { provider: AiProvider; model: string; inputUsdPerMillion: number; outputUsdPerMillion: number; effectiveFrom: string };
/** What AI the signed-in person may use today. simulated: answers come from the mock provider. */
export type AiStatus = {
  enabled: boolean; message: string | null; simulated: boolean; consentRequired: boolean; dailyLimit: number; usedToday: number; remainingToday: number; resetAt: string;
  features: { feature: AiFeature; enabled: boolean; dailyLimit: number; usedToday: number; remainingToday: number; maxItems: number | null }[];
  /** Operations that have taken a use and not spent it yet. After ten minutes the use goes back. */
  heldOperations: string[];
};
/** ANSWERED: from the sources. NO_DATA: about Lumi, but nothing to answer from. UNSURE: AI could not tell what it is about. */
export type ChatScope = "ANSWERED" | "NO_DATA" | "OUT_OF_SCOPE" | "UNSURE";
export type ChatSource = { type: "FAQ" | "POLICY"; ref: string; title: string };
export type ChatTurn = {
  id: string; conversationId: string; question: string; answer: string; scope: ChatScope; sources: ChatSource[]; helpful: boolean | null; ticketId: string | null;
  createdAt: string;
};
/** note: why AI took no part, the stored text of the source then answers. */
export type ChatReply = {
  turnId: string; conversationId: string; scope: ChatScope; answer: string; sources: ChatSource[]; related: string[]; note: { code: string; message: string } | null;
  remainingToday: number; createdAt: string;
};
/** kind and agreedAt are null when this text has not been agreed to. */
export type AiConsent = { textVersion: string; text: string[]; kind: "ADULT" | "GUARDIAN" | null; agreedAt: string | null };
/** One line of the admin's list of accounts. */
export type AdminAccount = { id: string; username: string | null; email: string | null; role: "LEARNER" | "TUTOR" | "SUPPORT" | "ADMIN"; status: "ACTIVE" | "RESTRICTED" };

/** Demo clock (profile demo): business time = real time + shiftSeconds; nextDue = the next deadline a jump stops at. */
export type DemoClock = { now: string; shiftSeconds: number; nextDue: string | null };
/** emailsWaiting: emails that keep failing, so the deadlines that count from them did not start. */
export type DemoJump = { now: string; shiftSeconds: number; steps: number; emailsWaiting: number };

/** Payment of a study period (escrow, spec 2026-12-10): amount fixed per session at the P15 price of the tutor's rank. */
export type ChargeItem = { sessionId: string; startAt: string; rank: number; mode: "ONLINE" | "OFFLINE"; unitPrice: number; amount: number };
export type PaymentQuote = {
  planId: string; tutorId: string; planVersion: string; rank: number; mode: "ONLINE" | "OFFLINE"; unitPrice: number; amount: number;
  holdExpiresAt: string; items: ChargeItem[];
  /** CLOCK_AHEAD: SePay runs on real time, the demo clock does not. OFF: not set up here. */
  sepay: "READY" | "CLOCK_AHEAD" | "OFF";
};
export type PayProvider = "VNPAY_SANDBOX" | "SEPAY_SANDBOX" | "PARTNER_MOCK";
/** VOID: paid, but the schedule could not be confirmed, so the money goes back. */
export type ChargeKind = "PLAN" | "RENEWAL" | "TOP_UP" | "PENALTY";
export type ChargeStatus = "PENDING" | "EXPIRED" | "FAILED" | "PAID" | "VOID";
export type RefundReason = "LATE" | "MISMATCH" | "HOLD_FAILED" | "PLAN_EXPIRED" | "DUPLICATE" | "MANUAL" | "SESSION" | "PENALTY" | "PRICE_DROP" | "SHORT";
/** Money going back: a whole transaction that paid for nothing, or the part of one session (sessionId). REVIEW: the refund was refused, an admin is on it. */
export type Refund = {
  providerTxn: string; amount: number; paidAt: string; status: "REFUNDING" | "REFUNDED" | "REVIEW"; reason: RefundReason; updatedAt: string;
  kind: ChargeKind; sessionId: string | null;
  /** The masked account it goes to, bank first; null when it follows the original transaction. */
  account: string | null;
};
/** Where someone receives money; accountNo is masked. */
export type ReceivingAccount = { bankCode: string; accountNo: string; holder: string; updatedAt: string };
/** paypal: whether a PayPal account can be saved. account: null when refunds follow the original transaction. */
export type RefundAccount = { paypal: boolean; account: ReceivingAccount | null };
/** Money waiting for an admin: no usable invoice code, or a refund the partner refused. */
export type WaitingReceipt = {
  id: string; /** Only this session's part waits. */ sessionId: string | null; provider: string; providerTxn: string; amount: number; paidAt: string; content: string; reviewReason: "NO_INVOICE" | "REFUND_FAILED";
  chargeCode: string | null; planId: string | null; learnerId: string | null; refundReason: RefundReason | null;
};
/** payUrl (partner, VNPAY) or transfer (SePay) only while the request can still be paid. refunds cover every invoice of the plan. */
export type Charge = {
  id: string; code: string; planId: string; planVersion: string; kind: ChargeKind; amount: number; provider: PayProvider; payUrl: string | null;
  transfer: { bank: string; accountNumber: string; accountName: string; content: string; qrUrl: string } | null;
  expiresAt: string; status: ChargeStatus; providerTxn: string | null; paidAmount: number | null; paidAt: string | null;
  heldAmount: number; planConfirmedAt: string | null; createdAt: string; items: ChargeItem[]; refunds: Refund[];
  /** Why the checkout page failed it; null when not FAILED or for older invoices. */
  failReason: string | null;
};

// ---- Settlement per session (TASK 6.6-6.8) ----
export type FundKind = "SESSION" | "TOP_UP" | "PENALTY";
export type FundStatus = "HELD" | "LOCKED" | "ELIGIBLE" | "PAYING" | "PAID_OUT" | "REFUNDING" | "REFUNDED" | "REVIEW";
/** Where the money of one session is, as the learner sees it. */
export type SessionFund = {
  sessionId: string; kind: FundKind; amount: number; status: FundStatus; serviceDate: string | null; eligibleAt: string | null;
  returnedAt: string | null; updatedAt: string;
};
/** DUE: waiting for the learner. KEEP: paid and kept. LOCKED: a case is open. REFUND: given back. CLOSED: the session was given up. */
export type PenaltyView = {
  penalty: { id: string; sessionId: string; planId: string; amount: number; outcome: string; deadline: string | null; payable: boolean };
  sepay: PaymentQuote["sepay"]; charge: Charge | null;
};
export type TopUpView = {
  change: { id: string; planId: string; amount: number; sessions: number; mode: "ONLINE" | "OFFLINE"; status: string; deadline: string; payable: boolean };
  sepay: PaymentQuote["sepay"]; charge: Charge | null;
};
export type PayoutStatus = "PENDING" | "SENT" | "DONE" | "FAILED";
export type Income = {
  account: ReceivingAccount | null;
  /** Whether a PayPal account can be saved. */
  paypal: boolean;
  totals: { held: number; locked: number; eligible: number; paying: number; paid: number; owed: number };
  nextCutoff: string; nextPayday: string;
  funds: {
    sessionId: string; planId: string; kind: FundKind; amount: number; feePercent: number; tutorAmount: number; status: FundStatus;
    /** When the session was planned for when it was paid; serviceDate once the money counts for a day. */
    plannedAt: string | null; serviceDate: string | null; eligibleAt: string | null; payoutId: string | null; caseId: string | null; returnedAt: string | null;
  }[];
  /** usd: what was sent, for PayPal only. */
  payouts: { id: string; month: string; amount: number; usd: number | null; status: PayoutStatus; reference: string | null; updatedAt: string }[];
};
export type FeeConfig = { percent: number; history: { percent: number; oldPercent: number | null; changedBy: string | null; changedAt: string }[] };
export type PayoutBatch = {
  id: string; month: string; cutoff: string; payAt: string; paidAt: string | null; lines: number; tutorAmount: number; feeAmount: number; paid: number; failed: number;
};
export type PayoutLineResult = "PAYOUT" | "FEE_ONLY" | "LOCKED" | "CHANGED" | "NO_ACCOUNT";
export type PayoutBatchDetail = {
  batch: PayoutBatch;
  payouts: {
    id: string; tutorId: string; amount: number; usd: number | null; bankCode: string; accountNo: string; holder: string; status: PayoutStatus; reference: string | null;
    requestedBy: string | null; createdAt: string; updatedAt: string; retryable: boolean;
  }[];
  lines: {
    sessionId: string; planId: string; tutorId: string; kind: FundKind; amount: number; feePercent: number; tutorAmount: number;
    serviceDate: string | null; eligibleAt: string | null; /** Null from the closing on the 8th until payday. */ result: PayoutLineResult | null; payoutId: string | null; caseId: string | null;
  }[];
};
// ---- Finance dashboard (TASK 6.9.1) ----
export type TransactionType = "PAYMENT" | "REFUND" | "PAYOUT";
export type ReceiptStatus = "ALLOCATED" | "REFUNDING" | "REFUNDED" | "REVIEW";
export type OrderStatus = PayoutStatus;
export type FinanceSummary = {
  from: string; to: string;
  period: { received: number; refunded: number; paidOut: number; fee: number; recovered: number };
  now: {
    held: number; locked: number; eligible: number; paying: number; refunding: number; review: number; receivable: number; loss: number;
    waitingReceipts: number; failedPayouts: number; openIssues: number;
  };
};
export type TransactionRow = {
  type: TransactionType; id: string; at: string; /** The invoice, or the month of a payout. */ code: string | null; txn: string | null; amount: number; provider: string;
  status: ReceiptStatus | OrderStatus; reason: string; chargeId: string | null; planId: string | null; learnerId: string | null; tutorId: string | null;
  sessionId: string | null; batchId: string | null;
};
/** count and amount cover the whole filter. */
export type TransactionPage = { items: TransactionRow[]; page: number; size: number; count: number; amount: number };
export type InvoiceReceipt = { id: string; provider: string; providerTxn: string; amount: number; paidAt: string; status: ReceiptStatus; reviewReason: WaitingReceipt["reviewReason"] | null };
export type LedgerState = FundStatus | "EXTERNAL" | "FEE" | "RECEIVABLE" | "LOSS";
export type InvoiceDetail = {
  charge: {
    id: string; code: string; kind: ChargeKind; planId: string; learnerId: string; tutorId: string; amount: number; feePercent: number; provider: string;
    status: ChargeStatus; createdAt: string; expiresAt: string; planConfirmedAt: string | null;
  };
  receipts: InvoiceReceipt[];
  refunds: {
    id: string; providerTxn: string; sessionId: string | null; amount: number; status: OrderStatus; reason: RefundReason; requestedBy: string | null; note: string;
    createdAt: string; updatedAt: string; /** Masked account when not by the original transaction; usd for PayPal only. */ account: string | null; usd: number | null;
  }[];
  sessions: {
    sessionId: string; kind: FundKind; plannedAt: string | null; amount: number; tutorAmount: number; fee: number; status: FundStatus; serviceDate: string | null;
    eligibleAt: string | null; returnedAt: string | null; caseId: string | null; payoutId: string | null; batchId: string | null; payoutReference: string | null;
  }[];
  timeline: { at: string; fromState: LedgerState; toState: LedgerState; amount: number; sessionId: string | null; reason: string; actorId: string | null }[];
};
/** What support may see of an invoice: no tutor share, fee or payout. */
export type SupportInvoice = {
  id: string; code: string; kind: ChargeKind; planId: string; learnerId: string; amount: number; provider: string; status: ChargeStatus; createdAt: string;
  planConfirmedAt: string | null; receipts: InvoiceReceipt[];
  refunds: { providerTxn: string; sessionId: string | null; amount: number; status: OrderStatus; reason: RefundReason; updatedAt: string }[];
  sessions: { sessionId: string; kind: FundKind; plannedAt: string | null; amount: number; status: FundStatus }[];
};
export type ReconcileSource = "PARTNER" | "SEPAY" | "VNPAY" | "LEDGER";
export type ReconcileStatus = "OK" | "MISMATCH" | "FAILED" | "SKIPPED";
export type ReconcileKind = "MISSING_HERE" | "MISSING_THERE" | "AMOUNT" | "STATUS" | "BALANCE";
export type ReconcileIssue = {
  id: number; day: string; source: ReconcileSource; kind: ReconcileKind; ref: string; ours: number | null; theirs: number | null; detail: string;
  foundAt: string; resolvedAt: string | null; resolvedBy: string | null; note: string;
};
export type ReconcileView = {
  days: { day: string; source: ReconcileSource; status: ReconcileStatus; checked: number; ranAt: string }[]; issues: ReconcileIssue[];
};

/** Paid to the tutor, and the session is under review again. */
export type AtRisk = { receiptId: string; sessionId: string; planId: string; tutorId: string; kind: "SESSION" | "TOP_UP" | "PENALTY"; amount: number; at: string; caseId: string | null };
export type RecoveryKind = "RECOVERED" | "HARD_TO_RECOVER" | "SETTLED";
export type RecoveryView = {
  recovery: {
    id: string; sessionId: string; planId: string; tutorId: string; direction: "FROM_TUTOR" | "TO_TUTOR"; amount: number; recovered: number;
    status: "DUE" | RecoveryKind; appealWon: boolean; createdAt: string; updatedAt: string;
  };
  entries: { kind: RecoveryKind; amount: number; note: string; adminId: string; at: string }[];
};

// ---- Coursework (phase 5): library, materials of a class, lesson plans ----

export type StoredFile = { id: string; name: string; mime: string; size: number };
export type StorageUse = { usedBytes: number; maxBytes: number };
export type ItemKind = "DOC" | "LINK" | "LESSON" | "HOMEWORK";
/** version: null for a template. content: only when one item is asked for. */
export type LibraryItem = {
  id: string; folderId: string | null; kind: ItemKind; title: string; description: string; source: string; subjectCode: string | null; levelCode: string | null; topicId: string | null;
  tags: string[]; starred: boolean; inLibrary: boolean; content: unknown; revision: number; size: number; createdAt: string; updatedAt: string; deletedAt: string | null; purgedAt: string | null;
  version: { id: string; no: number; url: string | null; file: StoredFile | null } | null;
};
export type LibraryPage = { items: LibraryItem[]; total: number };
export type LibraryFolder = { id: string; parentId: string | null; name: string; starred: boolean; items: number; exams: number; questions: number; deletedAt: string | null };
export type ShareScope = "COURSE" | "PLAN" | "SESSION";
export type ReleaseMode = "PRIVATE" | "NOW" | "AT" | "BEFORE_SESSION" | "ON_START" | "AFTER_SESSION";
/** An item in a class. A learner only ever gets those that are released. version < latestVersion: the library has a newer one. */
export type Share = {
  id: string; itemId: string; kind: ItemKind; title: string; description: string; source: string; subjectCode: string | null; scope: ShareScope; courseId: string; planId: string | null;
  sessionId: string | null; learnerId: string; mode: ReleaseMode; releaseAt: string | null; offsetMinutes: number; canDownload: boolean; dueAt: string | null; releasedAt: string | null;
  stoppedReason: "CLASS_ENDED" | "SESSION_CANCELLED" | null; revokedAt: string | null; createdAt: string; version: number; latestVersion: number; inLibrary: boolean; url: string | null;
  file: StoredFile | null; view: { opens: number; downloads: number; firstOpenedAt: string | null; lastOpenedAt: string | null; readAt: string | null; starred: boolean };
};
/** One class of a request to share; code: why it was refused. */
export type ShareResult = { planId: string; sessionId: string | null; shareIds: string[]; code: string | null; message: string | null };
export type LessonActivity = { id: string; name: string; minutes: number; content: string; method: string; itemIds: string[] };
export type LessonPlan = {
  goals: string[]; preparation: string; activities: LessonActivity[]; examples: string; practice: string; homeworkItemId: string | null; answers: string; privateNotes: string; attachments: string[];
};
export type LearnerLesson = { goals: string[]; activities: { name: string; content: string }[] };
/** gone: no longer in the library, the plan keeps the file. */
export type LessonMaterial = { id: string; kind: ItemKind; title: string; url: string | null; file: StoredFile | null; gone: boolean };
/** content null and revision 0: no plan yet. */
export type SessionLesson = {
  sessionId: string; planId: string; startAt: string; minutes: number; sourceItemId: string | null; content: LessonPlan | null; revision: number; published: LearnerLesson | null;
  publishedAt: string | null; publishedIds: string[]; outdated: boolean; taught: string[]; materials: LessonMaterial[];
};

// ---- Homework ----

/** note: of the person who attached it. purged: the content is gone, the name is all there is. */
export type UsedFile = StoredFile & { note: string; purged: boolean };
export type FileRef = { fileId: string; note?: string | null };
export type AnswerMode = "TEXT" | "FILE" | "BOTH" | "CONFIRM";
export type HomeworkGrading = "OVERALL" | "PER_QUESTION" | "COMMENT";
/** correct: a letter. bankId: taken from that question of the bank, the server writes its text. */
export type HomeworkQuestion = { id: string; type: "OPEN" | "MULTIPLE_CHOICE"; content: string; options: string[]; correct: string | null; explanation: string | null; points: number | null; bankId?: string | null };
/** Either a file or a link. */
export type HomeworkReference = { title: string; fileId: string | null; url: string | null };
export type HomeworkContent = {
  instructions: string; mode: AnswerMode; grading: HomeworkGrading; maxPoints: number | null; questions: HomeworkQuestion[]; files: FileRef[]; references: HomeworkReference[]; solution: string; solutionFiles: FileRef[];
};
/** What the learner gets. solution and the right answers are null until they are released. */
export type LearnerContent = Omit<HomeworkContent, "files" | "solution" | "solutionFiles"> & { files: UsedFile[]; referenceFiles: UsedFile[]; solution: string | null; solutionFiles: UsedFile[] };
export type DueMode = "NONE" | "FIXED" | "NEXT_SESSION";
export type SolutionPolicy = "WITH_RESULT" | "AFTER_DUE" | "MANUAL";
export type HomeworkStatus = "DRAFT" | "SCHEDULED" | "OPEN" | "CLOSED" | "ARCHIVED" | "CANCELLED";
export type HomeworkProgress = "NOT_STARTED" | "IN_PROGRESS" | "SUBMITTED" | "GRADING" | "REDO" | "GRADED" | "DONE" | "CANCELLED";
export type SubmissionState = "SUBMITTED" | "REPLACED" | "GRADING" | "REDO" | "RETURNED";
export type Homework = {
  id: string; planId: string; courseId: string; sessionId: string | null; tutorId: string; learnerId: string; sourceItemId: string | null; title: string; version: number; grading: HomeworkGrading;
  maxPoints: number | null; answerMode: AnswerMode; maxSubmissions: number; dueMode: DueMode; dueSessionId: string | null; /** The lesson it is due at has no time at the moment. */ dueWaiting: boolean;
  dueAt: string | null; remind: boolean; latePolicy: "REFUSE" | "ACCEPT"; lateUntil: string | null; solutionPolicy: SolutionPolicy; solutionReleasedAt: string | null; status: HomeworkStatus;
  openAt: string | null; openedAt: string | null; closedAt: string | null; cancelledAt: string | null; replacesId: string | null; createdAt: string;
};
/** score: the official one. */
export type TutorHomeworkRow = { homework: Homework; progress: HomeworkProgress; latestNo: number; latestAt: string | null; latestLate: boolean; score: number | null; redoDueAt: string | null; unread: number };
export type LearnerHomeworkRow = {
  id: string; planId: string; courseId: string; sessionId: string | null; title: string; status: HomeworkStatus; progress: HomeworkProgress; right: "NORMAL" | "REDO" | "NONE"; dueAt: string | null;
  dueWaiting: boolean; lateUntil: string | null; acceptsLate: boolean; redoDueAt: string | null; latestNo: number; latestAt: string | null; latestLate: boolean; score: number | null; maxPoints: number | null;
  openedAt: string; unread: number;
};
/** of 0: nothing to say yet. average: out of 10. The lists are the learner's. */
export type CourseworkOverview = {
  counts: {
    assigned: number; waiting: number; overdue: number; toGrade: number; redo: number; completion: { done: number; of: number }; onTime: { done: number; of: number };
    average: { score: number | null; of: number };
  };
  todo: LearnerHomeworkRow[]; returned: { homeworkId: string; no: number; title: string; returnedAt: string }[];
  materials: { id: string; courseId: string; sessionId: string | null; title: string; releasedAt: string }[];
};
export type HomeworkRedo = { id: string; no: number; questionIds: string[]; notes: Record<string, string>; comment: string; dueAt: string | null; setAt: string };
/** correction: it answered a request for corrections. */
export type SubmissionLine = { no: number; versionNo: number; submittedAt: string; late: boolean; state: SubmissionState; returnedAt: string | null; correction: boolean; score: number | null; correctedAt: string | null };
export type HomeworkNote = { version: number; note: string; createdAt: string };
export type HomeworkFiles = { question: UsedFile[]; reference: UsedFile[]; solution: UsedFile[] };
export type TutorHomework = {
  homework: Homework; content: HomeworkContent; files: HomeworkFiles; progress: HomeworkProgress; canSubmit: boolean; /** The lesson it belongs to was cancelled. */ sessionStopped: boolean;
  redo: HomeworkRedo | null; notes: HomeworkNote[]; events: { actorId: string | null; kind: string; detail: Record<string, unknown>; createdAt: string }[]; submissions: SubmissionLine[]; unread: number;
};
export type LearnerHomework = {
  homework: LearnerHomeworkRow; version: number; maxSubmissions: number; attemptsLeft: number; content: LearnerContent; solutionShown: boolean; redo: HomeworkRedo | null; notes: HomeworkNote[];
  submissions: SubmissionLine[];
};
/** revision 0: nothing saved yet. */
export type HomeworkDraft = { revision: number; answers: Record<string, string>; text: string; files: UsedFile[]; savedAt: string | null };
export type HomeworkMarks = { total: number | null; points: Record<string, number>; notes: Record<string, string>; comment: string };
/** actorId null: the server marked it. reason: why an earlier result was corrected. */
export type HomeworkResult = { no: number; score: number | null; marks: HomeworkMarks; actorId: string | null; reason: string | null; createdAt: string; files: UsedFile[] };
type Handed = { no: number; versionNo: number; answers: Record<string, string>; text: string; submittedAt: string; late: boolean; state: SubmissionState; returnedAt: string | null; files: UsedFile[] };
export type TutorSubmission = {
  homework: Homework; submission: Handed & { id: string; autoMarks: { right: Record<string, boolean>; points: Record<string, number> } | null }; content: HomeworkContent; contentFiles: HomeworkFiles;
  draft: { revision: number; marks: HomeworkMarks; files: UsedFile[]; savedAt: string } | null; results: HomeworkResult[]; redo: HomeworkRedo | null; latestNo: number;
};
/** right: which choices were right, once the solution is shown. */
export type LearnerSubmission = Handed & { content: LearnerContent; right: Record<string, boolean> | null; results: HomeworkResult[]; redo: HomeworkRedo | null; latestNo: number };
export type GradingRow = {
  homeworkId: string; planId: string; learnerId: string; subjectCode: string; title: string; no: number; submittedAt: string; late: boolean; correction: boolean; state: SubmissionState; returnedAt: string | null;
  score: number | null; maxPoints: number | null;
};
export type GradingQueue = { items: GradingRow[]; total: number };
export type HomeworkComment = { id: string; submissionNo: number | null; authorId: string; body: string; createdAt: string };
/** One class of a batch; code: why it was refused. */
export type GiveResult = { planId: string; homeworkId: string | null; code: string | null; message: string | null };
