package vn.giasu.payment.finance;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.format.annotation.DateTimeFormat.ISO;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vn.giasu.common.time.AppTime;
import vn.giasu.common.web.ApiException;

/** The finance dashboard of the admin, and the single lookup support may do. */
@RestController
class FinanceController {
    private static final Logger log = LoggerFactory.getLogger(FinanceController.class);
    private static final MediaType XLSX = MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss");
    record Summary(LocalDate from, LocalDate to, Finance.Period period, Finance.Balance now) {}

    private final Finance finance;
    private final Invoices invoices;

    FinanceController(Finance finance, Invoices invoices) {
        this.finance = finance;
        this.invoices = invoices;
    }

    /** Without dates: this month so far. */
    @GetMapping("/api/v1/payments/admin/summary")
    @PreAuthorize("hasRole('ADMIN')")
    Summary summary(@RequestParam(required = false) @DateTimeFormat(iso = ISO.DATE) LocalDate from,
                    @RequestParam(required = false) @DateTimeFormat(iso = ISO.DATE) LocalDate to) {
        LocalDate last = last(to), first = first(from, last);
        return new Summary(first, last, finance.period(first, last), finance.balance());
    }

    /** count and amount cover the whole result, not the page. */
    @GetMapping("/api/v1/payments/admin/transactions")
    @PreAuthorize("hasRole('ADMIN')")
    Finance.Page transactions(@RequestParam Finance.Type type, @RequestParam(required = false) @DateTimeFormat(iso = ISO.DATE) LocalDate from,
                              @RequestParam(required = false) @DateTimeFormat(iso = ISO.DATE) LocalDate to, @RequestParam(required = false) @Size(max = 64) String q,
                              @RequestParam(required = false) @Size(max = 36) String learner, @RequestParam(required = false) @Size(max = 36) String tutor,
                              @RequestParam(required = false) String provider, @RequestParam(required = false) String status,
                              @RequestParam(defaultValue = "0") @Min(0) @Max(100_000) int page, @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        LocalDate last = last(to);
        return finance.page(new Finance.Filter(type, first(from, last), last, q, learner, tutor, provider, status), page, size);
    }

    /** The same filter as the page, every row, and a last row whose totals are those the page shows (TASK 6.9.1). */
    @GetMapping("/api/v1/payments/admin/transactions/export")
    @PreAuthorize("hasRole('ADMIN')")
    ResponseEntity<byte[]> export(@RequestParam Finance.Type type, @RequestParam(required = false) @DateTimeFormat(iso = ISO.DATE) LocalDate from,
                                  @RequestParam(required = false) @DateTimeFormat(iso = ISO.DATE) LocalDate to, @RequestParam(required = false) @Size(max = 64) String q,
                                  @RequestParam(required = false) @Size(max = 36) String learner, @RequestParam(required = false) @Size(max = 36) String tutor,
                                  @RequestParam(required = false) String provider, @RequestParam(required = false) String status) {
        LocalDate last = last(to), first = first(from, last);
        Finance.Page all = finance.all(new Finance.Filter(type, first, last, q, learner, tutor, provider, status));
        List<List<Object>> rows = new ArrayList<>();
        rows.add(List.of("Loại", "Thời điểm", "Mã", "Mã giao dịch", "Số tiền (VND)", "Cổng", "Trạng thái", "Lý do",
                "Hóa đơn", "Kế hoạch", "Học viên", "Gia sư", "Buổi", "Đợt chi"));
        for (Finance.Row r : all.items()) {
            rows.add(Arrays.asList(r.type().name(), r.at() == null ? null : TIME.format(r.at().atZoneSameInstant(AppTime.VN)), r.code(), r.txn(), r.amount(),
                    r.provider(), r.status(), r.reason(), r.chargeId(), r.planId(), r.learnerId(), r.tutorId(), r.sessionId(), r.batchId()));
        }
        rows.add(Arrays.asList("Tổng", all.count() + " giao dịch", null, null, all.amount()));
        String file = "giao-dich-%s-%s-%s.xlsx".formatted(type.name().toLowerCase(), first, last);
        return ResponseEntity.ok().contentType(XLSX).header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + file + "\"")
                .body(Xlsx.sheet("Giao dịch", rows));
    }

    @GetMapping("/api/v1/payments/admin/charges/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    Invoices.Detail charge(@PathVariable UUID id) { return invoices.detail(id); }

    /** Each lookup is logged: it shows one learner's payments. */
    @GetMapping("/api/v1/payments/support/charges")
    @PreAuthorize("hasRole('SUPPORT')")
    List<Invoices.SupportView> support(@AuthenticationPrincipal Jwt jwt, @RequestParam @NotBlank @Size(max = 64) String q) {
        List<Invoices.SupportView> found = invoices.forSupport(q);
        log.info("Support {} looked up {} invoices", jwt.getSubject(), found.stream().map(Invoices.SupportView::code).toList());
        return found;
    }

    private static LocalDate last(LocalDate to) { return to == null ? AppTime.today() : to; }

    private static LocalDate first(LocalDate from, LocalDate last) {
        LocalDate first = from == null ? last.withDayOfMonth(1) : from;
        if (first.isAfter(last)) throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_RANGE", "Ngày bắt đầu phải trước ngày kết thúc");
        return first;
    }
}
