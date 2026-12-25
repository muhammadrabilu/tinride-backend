package com.tinride.commission;

import com.tinride.common.ApiException;
import com.tinride.ride.FareService;
import com.tinride.ride.Ride;
import com.tinride.ride.RideRepository;
import com.tinride.ride.RideStatus;
import com.tinride.user.DriverProfile;
import com.tinride.user.DriverProfileRepository;
import com.tinride.user.DriverStatus;
import com.tinride.user.User;
import com.tinride.user.UserRepository;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Commission: what a driver owes (commission of their completed rides minus the payments Tin HQ approved), the flag
 * at the limit, and payments.
 *
 * Flagging is automatic: a completed ride that brings what they owe to the limit, a reversal that does, or a lower
 * limit saved in Fares. Tin HQ can also flag (it stays until Tin HQ clears it) or clear (until the next ride brings them
 * to the limit). Approved payments only ever clear an automatic flag, never set one. Every approval issues a receipt.
 */
@Service
public class CommissionService {

    private static final ZoneId LAGOS = ZoneId.of("Africa/Lagos");
    private static final long MAX_FILE = 10L * 1024 * 1024;

    private final RideRepository rides;
    private final DriverProfileRepository drivers;
    private final UserRepository users;
    private final CommissionPaymentRepository payments;
    private final PaymentReceiptRepository receipts;
    private final FlagLogRepository flagLog;
    private final FareService fares;
    private final FileStore files;
    private final SignedLinks links;
    private final CommissionProperties properties;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    public CommissionService(RideRepository rides, DriverProfileRepository drivers, UserRepository users,
                             CommissionPaymentRepository payments, PaymentReceiptRepository receipts, FlagLogRepository flagLog,
                             FareService fares, FileStore files, SignedLinks links, CommissionProperties properties,
                             ApplicationEventPublisher events, Clock clock) {
        this.rides = rides;
        this.drivers = drivers;
        this.users = users;
        this.payments = payments;
        this.receipts = receipts;
        this.flagLog = flagLog;
        this.fares = fares;
        this.files = files;
        this.links = links;
        this.properties = properties;
        this.events = events;
        this.clock = clock;
    }

    /** Commission of completed rides minus approved payments; below 0 when they paid ahead (credit). */
    @Transactional(readOnly = true)
    public long balance(UUID driverId) {
        return rides.commissionOwed(driverId) - payments.approvedTotal(driverId);
    }

    public long owed(UUID driverId) {
        return Math.max(0, balance(driverId));
    }

    public long limit() {
        return fares.current().commissionLimit();
    }

    /** "You owe ₦5,200 in commission. …": why a flagged driver can't go online. */
    public String blockedMessage(DriverProfile d) {
        return "You owe " + Naira.format(owed(d.getUserId())) + " in commission. Pay it and upload the receipt to keep driving.";
    }

    // ---- Automatic flag ----

    /** A ride just completed (same transaction): flag them if it brought what they owe to the limit. */
    @Transactional
    public void afterRide(DriverProfile d) {
        if (d.isCommissionFlagged()) return;
        long owed = owed(d.getUserId());
        if (owed >= limit()) flag(d, false, "Unpaid commission reached " + Naira.format(limit()) + ".", null, owed);
    }

    /**
     * A new limit was saved in Fares: drivers at or over it are flagged; drivers the system flagged who are now under
     * it are cleared. Hand-set flags aren't touched.
     */
    @Transactional
    public void limitChanged() {
        long limit = limit();
        for (DriverProfile d : drivers.findByStatus(DriverStatus.APPROVED)) {
            long owed = owed(d.getUserId());
            if (!d.isCommissionFlagged() && owed >= limit) {
                flag(d, false, "Unpaid commission is over the new limit of " + Naira.format(limit) + ".", null, owed);
            } else if (d.isCommissionFlagged() && !d.isFlaggedManually() && owed < limit) {
                clear(d, "Under the new limit of " + Naira.format(limit) + ".", null, owed);
            }
        }
    }

    private void flag(DriverProfile d, boolean manually, String reason, String by, long owed) {
        Instant now = clock.instant();
        d.flag(manually, reason, now);
        flagLog.save(new FlagLog(d.getUserId(), true, reason, by, owed, now));
        // DispatchService takes them offline now, or when the trip in progress ends; Notifier tells the phone
        events.publishEvent(new CommissionEvents.Flagged(d.getUserId(), owed));
    }

    private void clear(DriverProfile d, String reason, String by, long owed) {
        d.clearFlag();
        flagLog.save(new FlagLog(d.getUserId(), false, reason, by, owed, clock.instant()));
        events.publishEvent(new CommissionEvents.Cleared(d.getUserId()));
    }

    // ---- Tin HQ by hand ----

    @Transactional
    public void flagByHand(UUID driverId, String reason, UUID adminId) {
        DriverProfile d = driver(driverId);
        if (d.isCommissionFlagged() && d.isFlaggedManually()) throw new ApiException(HttpStatus.CONFLICT, "This driver is already flagged.");
        flag(d, true, required(reason, "Tell the driver why they're flagged."), adminName(adminId), owed(driverId));
    }

    @Transactional
    public void unflagByHand(UUID driverId, String reason, UUID adminId) {
        DriverProfile d = driver(driverId);
        if (!d.isCommissionFlagged()) throw new ApiException(HttpStatus.CONFLICT, "This driver isn't flagged.");
        clear(d, required(reason, "Note why, e.g. they promised to pay on Friday."), adminName(adminId), owed(driverId));
    }

    // ---- Payments ----

    /** The driver's proof of a bank transfer; waits for Tin HQ. One at a time. */
    @Transactional
    public CommissionDtos.DriverCommission submitProof(UUID driverId, byte[] bytes, Long claimedAmount) {
        DriverProfile d = driver(driverId);
        if (payments.existsByDriverIdAndStatus(driverId, PaymentStatus.PENDING)) {
            throw new ApiException(HttpStatus.CONFLICT, "Tin HQ is still checking your last receipt. You'll get a notification when it's done.");
        }
        if (bytes == null || bytes.length == 0) throw new ApiException(HttpStatus.BAD_REQUEST, "Choose a photo or PDF of your bank receipt.");
        if (bytes.length > MAX_FILE) throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "That file is over 10 MB. Choose a smaller photo or PDF.");
        String[] type = type(bytes);
        if (type == null) throw new ApiException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "Choose a JPEG, PNG or PDF of your bank receipt.");
        if (claimedAmount != null && claimedAmount <= 0) throw new ApiException(HttpStatus.BAD_REQUEST, "Enter the amount you paid.");
        CommissionPayment p = new CommissionPayment(d.getUser(), PaymentMethod.BANK_TRANSFER, PaymentStatus.PENDING, clock.instant());
        p.setClaimedAmount(claimedAmount);
        p.setProof(files.save(bytes, type[0]), type[1]);
        payments.save(p);
        return commission(driverId);
    }

    /** Tin HQ checked the proof and received [amount] (the claimed amount when left out). */
    @Transactional
    public CommissionDtos.AdminPayment approve(UUID paymentId, Long amount, UUID adminId) {
        CommissionPayment p = payment(paymentId);
        if (p.getStatus() != PaymentStatus.PENDING) throw new ApiException(HttpStatus.CONFLICT, "This payment was already " + p.getStatus().name().toLowerCase() + ".");
        long received = amount != null ? amount : p.getClaimedAmount() != null ? p.getClaimedAmount() : 0;
        if (received <= 0) throw new ApiException(HttpStatus.BAD_REQUEST, "Enter the amount Tin HQ received.");
        issue(p, received, adminName(adminId), null, null);
        return view(p);
    }

    @Transactional
    public CommissionDtos.AdminPayment reject(UUID paymentId, String reason, UUID adminId) {
        CommissionPayment p = payment(paymentId);
        if (p.getStatus() != PaymentStatus.PENDING) throw new ApiException(HttpStatus.CONFLICT, "This payment was already " + p.getStatus().name().toLowerCase() + ".");
        p.setStatus(PaymentStatus.REJECTED);
        p.setRejectReason(required(reason, "Tell the driver why, e.g. the money hasn't arrived."));
        p.reviewed(adminName(adminId), clock.instant());
        events.publishEvent(new CommissionEvents.PaymentRejected(p.getDriver().getId(), p.getRejectReason()));
        return view(p);
    }

    /** Cash paid at the office: approved and receipted at once. */
    @Transactional
    public CommissionDtos.AdminPayment recordCash(UUID driverId, Long amount, String note, UUID adminId) {
        DriverProfile d = driver(driverId);
        if (amount == null || amount <= 0) throw new ApiException(HttpStatus.BAD_REQUEST, "Enter the amount the driver paid.");
        CommissionPayment p = new CommissionPayment(d.getUser(), PaymentMethod.CASH, PaymentStatus.PENDING, clock.instant());
        p.setNote(blankToNull(note));
        payments.save(p);
        issue(p, amount, adminName(adminId), null, p.getNote());
        return view(p);
    }

    /**
     * Undoes an approved payment that was a mistake: a new entry of the opposite amount with its own receipt pointing
     * to the old one, which stays as it was.
     */
    @Transactional
    public CommissionDtos.AdminPayment reverse(UUID paymentId, String reason, UUID adminId) {
        CommissionPayment original = payment(paymentId);
        if (original.getStatus() != PaymentStatus.APPROVED || original.getMethod() == PaymentMethod.REVERSAL) {
            throw new ApiException(HttpStatus.CONFLICT, "Only an approved payment can be reversed.");
        }
        if (receipts.existsByReverses(original.getReceiptNumber())) throw new ApiException(HttpStatus.CONFLICT, "This payment was already reversed.");
        String why = required(reason, "Note why it's reversed, e.g. the transfer bounced.");
        CommissionPayment p = new CommissionPayment(original.getDriver(), PaymentMethod.REVERSAL, PaymentStatus.PENDING, clock.instant());
        p.setNote(why);
        payments.save(p);
        issue(p, -original.getAmount(), adminName(adminId), original.getReceiptNumber(), why);
        // Owing more again can bring them to the limit
        DriverProfile d = driver(original.getDriver().getId());
        long owed = owed(d.getUserId());
        if (!d.isCommissionFlagged() && owed >= limit()) flag(d, false, "A payment was reversed: " + why, null, owed);
        return view(p);
    }

    /** Approves [p] for [amount] and issues its receipt; clears an automatic flag when they're now under the limit. */
    private void issue(CommissionPayment p, long amount, String by, Long reverses, String note) {
        Instant now = clock.instant();
        User u = p.getDriver();
        DriverProfile d = driver(u.getId());
        long before = owed(u.getId());
        p.setStatus(PaymentStatus.APPROVED);
        p.setAmount(amount);
        p.reviewed(by, now);
        payments.saveAndFlush(p);
        long after = owed(u.getId());
        PaymentReceipt r = receipts.saveAndFlush(new PaymentReceipt(p.getId(), u.getId(), u.getName(), u.getPhoneNumber(),
                d.getIdNumber(), amount, p.getMethod(), before, after, by, now, reverses, note));
        p.setReceiptNumber(r.getNumber());
        if (amount > 0) {
            events.publishEvent(new CommissionEvents.PaymentApproved(u.getId(), amount, r.label(), after));
            if (d.isCommissionFlagged() && !d.isFlaggedManually() && after < limit()) {
                clear(d, "Payment " + r.label() + " of " + Naira.format(amount) + " received.", by, after);
            }
        }
    }

    // ---- Driver screens ----

    @Transactional(readOnly = true)
    public CommissionDtos.DriverCommission commission(UUID driverId) {
        DriverProfile d = driver(driverId);
        long balance = balance(driverId);
        List<CommissionDtos.CommissionLine> recent = rides.findTop20ByDriverIdAndStatusOrderByCompletedAtDesc(driverId, RideStatus.COMPLETED)
                .stream().map(r -> new CommissionDtos.CommissionLine(title(r), r.getFinalFare(), r.getCommission())).toList();
        var pending = payments.findFirstByDriverIdAndStatusOrderByCreatedAtDesc(driverId, PaymentStatus.PENDING);
        String rejected = payments.findByDriverIdOrderByCreatedAtDesc(driverId).stream()
                .filter(p -> p.getMethod() != PaymentMethod.REVERSAL).findFirst()
                .filter(p -> p.getStatus() == PaymentStatus.REJECTED).map(CommissionPayment::getRejectReason).orElse(null);
        List<CommissionDtos.ReceiptLine> lines = receipts.findByDriverIdOrderByNumberDesc(driverId).stream()
                .map(r -> new CommissionDtos.ReceiptLine(r.label(), r.getAmount(), r.getMethod().label(), r.getIssuedAt().toString(),
                        receiptLink(r.getNumber())))
                .toList();
        return new CommissionDtos.DriverCommission(Math.max(0, balance), Math.max(0, -balance), limit(), d.isCommissionFlagged(),
                d.isFlaggedManually(), d.getFlagReason(), recent, properties.bankName(), properties.accountNumber(), properties.accountName(),
                pending.isPresent(), pending.map(CommissionPayment::getClaimedAmount).orElse(null), rejected, lines);
    }

    /** Today, this week (Monday to today, with a bar per day) or this month. */
    @Transactional(readOnly = true)
    public CommissionDtos.DriverEarnings earnings(UUID driverId, String period) {
        DriverProfile d = driver(driverId);
        LocalDate today = LocalDate.now(clock.withZone(LAGOS));
        LocalDate from;
        String label;
        String p = period == null ? "week" : period.trim().toLowerCase();
        switch (p) {
            case "today" -> {
                from = today;
                label = "Today, " + today.format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH));
            }
            case "week" -> {
                from = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
                label = range(from, today);
            }
            case "month" -> {
                from = today.withDayOfMonth(1);
                label = from.getDayOfMonth() + " to " + today.getDayOfMonth() + " " + today.getMonth().getDisplayName(TextStyle.FULL, Locale.ENGLISH);
            }
            default -> throw new ApiException(HttpStatus.BAD_REQUEST, "Choose today, week or month.");
        }
        List<Ride> done = rides.findByDriverIdAndStatusAndCompletedAtAfter(driverId, RideStatus.COMPLETED, from.atStartOfDay(LAGOS).toInstant());
        long fares = done.stream().mapToLong(Ride::getFinalFare).sum();
        long commission = done.stream().mapToLong(Ride::getCommission).sum();
        List<CommissionDtos.DayKept> days = new ArrayList<>();
        if (p.equals("week")) {
            Map<LocalDate, Long> kept = done.stream().collect(Collectors.groupingBy(r -> LocalDate.ofInstant(r.getCompletedAt(), LAGOS),
                    Collectors.summingLong(r -> r.getFinalFare() - r.getCommission())));
            for (int i = 0; i < 7; i++) {
                LocalDate day = from.plusDays(i);
                days.add(new CommissionDtos.DayKept(day.getDayOfWeek().getDisplayName(TextStyle.SHORT, Locale.ENGLISH),
                        kept.getOrDefault(day, 0L), day.equals(today)));
            }
        }
        return new CommissionDtos.DriverEarnings(label, fares - commission, fares, commission, done.size(), days,
                owed(driverId), limit(), d.isCommissionFlagged());
    }

    /** "Mon to Sat, 9 to 14 Nov" (the month on both ends when the week spans two). */
    private static String range(LocalDate from, LocalDate to) {
        String days = from.getDayOfWeek().getDisplayName(TextStyle.SHORT, Locale.ENGLISH)
                + (from.equals(to) ? "" : " to " + to.getDayOfWeek().getDisplayName(TextStyle.SHORT, Locale.ENGLISH));
        String month = to.getMonth().getDisplayName(TextStyle.SHORT, Locale.ENGLISH);
        if (from.equals(to)) return days + ", " + to.getDayOfMonth() + " " + month;
        String start = from.getMonth() == to.getMonth() ? String.valueOf(from.getDayOfMonth())
                : from.getDayOfMonth() + " " + from.getMonth().getDisplayName(TextStyle.SHORT, Locale.ENGLISH);
        return days + ", " + start + " to " + to.getDayOfMonth() + " " + month;
    }

    private static String title(Ride r) {
        if (r.isGoAndCome()) return "Go & Come";
        String to = r.getDropoff() == null ? null : r.getDropoff().getName();
        return to == null || to.isBlank() ? "Ride" : to + " ride";
    }

    // ---- Admin views ----

    @Transactional(readOnly = true)
    public com.tinride.admin.AdminDtos.Page<CommissionDtos.AdminPayment> list(String status, int page, int size) {
        int pageSize = Math.max(1, Math.min(size, 100));
        var request = PageRequest.of(Math.max(0, page), pageSize, Sort.by(Sort.Direction.DESC, "createdAt"));
        var result = status == null || status.isBlank() || status.equalsIgnoreCase("all")
                ? payments.findAll(request) : payments.findByStatus(paymentStatus(status), request);
        return new com.tinride.admin.AdminDtos.Page<>(result.getContent().stream().map(this::view).toList(),
                result.getNumber(), pageSize, result.getTotalElements());
    }

    @Transactional(readOnly = true)
    public CommissionDtos.AdminDriverCommission forAdmin(UUID driverId) {
        DriverProfile d = driver(driverId);
        long balance = balance(driverId);
        return new CommissionDtos.AdminDriverCommission(Math.max(0, balance), Math.max(0, -balance), limit(), d.isCommissionFlagged(),
                d.isFlaggedManually(), d.getFlagReason(), d.getFlaggedAt() == null ? null : d.getFlaggedAt().toString(),
                payments.findByDriverIdOrderByCreatedAtDesc(driverId).stream().map(this::view).toList(),
                flagLog.findTop50ByDriverIdOrderByAtDesc(driverId).stream()
                        .map(f -> new CommissionDtos.FlagEntry(f.isFlagged(), f.getReason(), f.getByName() == null ? "Tin Ride (automatic)" : f.getByName(),
                                f.getOwed(), f.getAt().toString()))
                        .toList());
    }

    public long pendingCount() {
        return payments.countByStatus(PaymentStatus.PENDING);
    }

    private CommissionDtos.AdminPayment view(CommissionPayment p) {
        User u = p.getDriver();
        String idNumber = drivers.findById(u.getId()).map(DriverProfile::getIdNumber).orElse(null);
        boolean reversed = p.getReceiptNumber() != null && receipts.existsByReverses(p.getReceiptNumber());
        return new CommissionDtos.AdminPayment(p.getId().toString(), u.getId().toString(), u.getName(), u.getPhoneNumber(), idNumber,
                p.getMethod().name(), p.getStatus().name(), p.getClaimedAmount(), p.getAmount(), owed(u.getId()),
                p.getProofKey() == null ? null : links.link("/files/proofs/" + p.getId()), p.getProofType(),
                p.getCreatedAt().toString(), p.getReviewedAt() == null ? null : p.getReviewedAt().toString(), p.getReviewedBy(),
                p.getRejectReason(), p.getNote(),
                p.getReceiptNumber() == null ? null : PaymentReceipt.label(p.getReceiptNumber()),
                p.getReceiptNumber() == null ? null : receiptLink(p.getReceiptNumber()), reversed);
    }

    // ---- Files (FilesController) ----

    public String receiptLink(long number) {
        return links.link("/files/receipts/" + PaymentReceipt.label(number) + ".pdf");
    }

    @Transactional(readOnly = true)
    public PaymentReceipt receipt(String label) {
        if (label == null || !label.matches("TR-PAY-\\d{6,}")) return null;
        return receipts.findById(Long.parseLong(label.substring(7))).orElse(null);
    }

    /** The proof's bytes and type, or null. */
    @Transactional(readOnly = true)
    public Object[] proof(UUID paymentId) {
        return payments.findById(paymentId).filter(p -> p.getProofKey() != null)
                .map(p -> {
                    byte[] bytes = files.read(p.getProofKey());
                    return bytes == null ? null : new Object[]{bytes, p.getProofType()};
                })
                .orElse(null);
    }

    // ---- Helpers ----

    /** [extension, content type] from the file's first bytes, or null when it isn't a JPEG, PNG or PDF. */
    static String[] type(byte[] b) {
        if (b.length > 3 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8) return new String[]{"jpg", "image/jpeg"};
        if (b.length > 8 && (b[0] & 0xFF) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G') return new String[]{"png", "image/png"};
        if (b.length > 4 && b[0] == '%' && b[1] == 'P' && b[2] == 'D' && b[3] == 'F') return new String[]{"pdf", "application/pdf"};
        return null;
    }

    private DriverProfile driver(UUID id) {
        return drivers.findById(id).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "We couldn't find this driver."));
    }

    private CommissionPayment payment(UUID id) {
        return payments.findById(id).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "We couldn't find this payment."));
    }

    private String adminName(UUID adminId) {
        if (adminId == null) return null;
        return users.findById(adminId).map(u -> u.getName() != null ? u.getName() + " (" + u.getPhoneNumber() + ")" : u.getPhoneNumber())
                .orElse("Tin HQ");
    }

    private static PaymentStatus paymentStatus(String value) {
        for (PaymentStatus s : PaymentStatus.values()) if (s.name().equalsIgnoreCase(value.trim())) return s;
        throw new ApiException(HttpStatus.BAD_REQUEST, "Choose pending, approved, rejected or all.");
    }

    private static String required(String value, String message) {
        if (value == null || value.isBlank()) throw new ApiException(HttpStatus.BAD_REQUEST, message);
        return value.trim();
    }

    private static String blankToNull(String v) {
        return v == null || v.isBlank() ? null : v.trim();
    }
}
