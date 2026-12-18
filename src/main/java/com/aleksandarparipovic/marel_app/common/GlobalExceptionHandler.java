package com.aleksandarparipovic.marel_app.common;

import jakarta.persistence.EntityNotFoundException;
import org.springframework.context.support.DefaultMessageSourceResolvable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import com.aleksandarparipovic.marel_app.work_shift.WorkShiftOverlapException;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(EntityNotFoundException.class)
    public ResponseEntity<?> handleNotFound(EntityNotFoundException ex) {
        return ResponseEntity
                .status(HttpStatus.NOT_FOUND)
                .body(Map.of(
                        "timestamp", LocalDateTime.now(),
                        "error", ex.getMessage()
                ));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<?> handleIllegalArgument(IllegalArgumentException ex) {
        return ResponseEntity
                .status(HttpStatus.BAD_REQUEST)
                .body(Map.of(
                        "timestamp", LocalDateTime.now(),
                        "error", ex.getMessage()
                ));
    }

    /**
     * A request body refused by bean validation.
     *
     * <p>{@code error} carries the sentence the screen shows — Serbian, naming the
     * field by its form label — because the client reads only {@code error}. It
     * used to send just {@code errors: ["must be in the past"]}, so the user saw a
     * bare "Greška" and no hint which field was wrong. {@code errors} stays for
     * compatibility; {@code fieldErrors} lets a form mark the field itself.
     */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<?> handleValidationErrors(MethodArgumentNotValidException ex) {
        Map<String, String> fieldErrors = new LinkedHashMap<>();
        ex.getBindingResult().getFieldErrors()
                .forEach(fe -> fieldErrors.putIfAbsent(fe.getField(), ValidationErrorMessages.describe(fe)));

        List<String> errors = new ArrayList<>(new LinkedHashSet<>(fieldErrors.values()));
        ex.getBindingResult().getGlobalErrors().stream()
                .map(DefaultMessageSourceResolvable::getDefaultMessage)
                .filter(m -> m != null && !m.isBlank())
                .forEach(errors::add);

        return validationResponse(errors, fieldErrors);
    }

    /** Constraints on path/query parameters (method validation). */
    @ExceptionHandler(HandlerMethodValidationException.class)
    public ResponseEntity<?> handleMethodValidation(HandlerMethodValidationException ex) {
        List<String> errors = ex.getParameterValidationResults().stream()
                .flatMap(result -> result.getResolvableErrors().stream().map(err -> {
                    try {
                        return ValidationErrorMessages.describe(result.unwrap(err, ConstraintViolation.class));
                    } catch (IllegalArgumentException notAViolation) {
                        return err.getDefaultMessage();
                    }
                }))
                .filter(m -> m != null && !m.isBlank())
                .distinct()
                .toList();
        return validationResponse(errors, Map.of());
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<?> handleConstraintViolation(ConstraintViolationException ex) {
        List<String> errors = ex.getConstraintViolations().stream()
                .map(ValidationErrorMessages::describe)
                .distinct()
                .toList();
        return validationResponse(errors, Map.of());
    }

    private ResponseEntity<?> validationResponse(List<String> errors, Map<String, String> fieldErrors) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("timestamp", LocalDateTime.now());
        body.put("error", summarize(errors));
        body.put("code", "VALIDATION_FAILED");
        body.put("errors", errors);
        body.put("fieldErrors", fieldErrors);
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(body);
    }

    /** One readable line for a toast: up to three problems, then a count. */
    private static String summarize(List<String> errors) {
        if (errors.isEmpty()) {
            return "Neki podaci nisu ispravno popunjeni. Proverite formu i pokušajte ponovo.";
        }
        if (errors.size() <= 3) {
            return String.join(" ", errors);
        }
        return String.join(" ", errors.subList(0, 3)) + " (i još " + (errors.size() - 3) + ")";
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<?> handleMissingParameter(MissingServletRequestParameterException ex) {
        return error(HttpStatus.BAD_REQUEST,
                "Zahtevu nedostaje podatak „" + ex.getParameterName() + "\". Osvežite stranicu i pokušajte ponovo.");
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<?> handleTypeMismatch(MethodArgumentTypeMismatchException ex) {
        return error(HttpStatus.BAD_REQUEST,
                "Podatak „" + ex.getName() + "\" ima neispravan format. Osvežite stranicu i pokušajte ponovo.");
    }

    /**
     * A database constraint refused the write — almost always a duplicate (same
     * number, code or name) or a reference to something that no longer exists.
     * Services that can name the clash catch it themselves; this is the fallback
     * that used to surface as an English 500.
     */
    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<?> handleDataIntegrity(DataIntegrityViolationException ex) {
        log.warn("Data integrity violation reached the controller: {}", ex.getMostSpecificCause().getMessage());
        return error(HttpStatus.CONFLICT,
                "Podaci nisu sačuvani jer se sukobljavaju sa postojećim zapisom — verovatno već postoji "
                        + "zapis sa istim brojem, šifrom ili nazivom, ili je povezani zapis u međuvremenu obrisan.");
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<?> handleNoResource(NoResourceFoundException ex) {
        return error(HttpStatus.NOT_FOUND, "Tražena adresa ne postoji na serveru.");
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<?> handleMethodNotSupported(HttpRequestMethodNotSupportedException ex) {
        return error(HttpStatus.METHOD_NOT_ALLOWED, "Ova akcija nije podržana na serveru.");
    }

    private static ResponseEntity<?> error(HttpStatus status, String message) {
        return ResponseEntity.status(status).body(Map.of(
                "timestamp", LocalDateTime.now(),
                "error", message
        ));
    }

    /**
     * Correct password, unusable account. 403 rather than 401 so the client knows
     * the credentials were fine, plus an explicit accountStatus so it can render
     * the pending-approval screen instead of a login error.
     */
    @ExceptionHandler(com.aleksandarparipovic.marel_app.auth.AccountNotUsableException.class)
    public ResponseEntity<?> handleAccountNotUsable(
            com.aleksandarparipovic.marel_app.auth.AccountNotUsableException ex
    ) {
        return ResponseEntity
                .status(HttpStatus.FORBIDDEN)
                .body(Map.of(
                        "timestamp", LocalDateTime.now(),
                        "error", ex.getMessage(),
                        "code", "ACCOUNT_NOT_USABLE",
                        "accountStatus", ex.getAccountStatus().name()
                ));
    }

    /**
     * A malformed or unparseable request body — an invalid enum value, a JSON type
     * that does not match the target field, or plain broken JSON. This is the
     * client's mistake, so 400; without this handler it fell through to the generic
     * 500 and reported "Something went wrong" for a simple typo.
     */
    @ExceptionHandler({
            org.springframework.http.converter.HttpMessageNotReadableException.class,
            org.springframework.http.converter.HttpMessageConversionException.class
    })
    public ResponseEntity<?> handleUnreadableBody(Exception ex) {
        return ResponseEntity
                .status(HttpStatus.BAD_REQUEST)
                .body(Map.of(
                        "timestamp", LocalDateTime.now(),
                        // The exception message can quote the offending payload, so it
                        // is deliberately not echoed back.
                        "error", "Neispravan format zahteva."
                ));
    }

    /**
     * A shift collides with one the employee already has.
     *
     * <p>409 like any other conflict, but with the collision and the ways out in
     * the body: the client is meant to ASK the user, not report a failure. Before
     * this, ex_work_shifts_no_overlap reached the screen as a raw SQL error naming
     * a tstzrange.
     */
    @ExceptionHandler(WorkShiftOverlapException.class)
    public ResponseEntity<?> handleWorkShiftOverlap(WorkShiftOverlapException ex) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("timestamp", LocalDateTime.now());
        body.put("error", ex.getMessage());
        body.put("code", "WORK_SHIFT_OVERLAP");
        body.put("details", Map.of(
                "conflicts", ex.getConflicts(),
                "options", ex.getOptions()));
        return ResponseEntity.status(HttpStatus.CONFLICT).body(body);
    }

    /**
     * The payroll month has not been started. 409 with the month in the body, so
     * the screen can offer to start it rather than report a failure.
     */
    @ExceptionHandler(com.aleksandarparipovic.marel_app.payroll_run.PayrollMonthNotStartedException.class)
    public ResponseEntity<?> handlePayrollMonthNotStarted(
            com.aleksandarparipovic.marel_app.payroll_run.PayrollMonthNotStartedException ex
    ) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("timestamp", LocalDateTime.now());
        body.put("error", ex.getMessage());
        body.put("code", "PAYROLL_MONTH_NOT_STARTED");
        body.put("details", Map.of("year", ex.getYear(), "month", ex.getMonth()));
        return ResponseEntity.status(HttpStatus.CONFLICT).body(body);
    }

    /**
     * The worker's obračun is not kept here. 409 with its own code, so the
     * screen says so instead of offering to start the month.
     */
    @ExceptionHandler(com.aleksandarparipovic.marel_app.payroll_run.PayrollNotTrackedException.class)
    public ResponseEntity<?> handlePayrollNotTracked(
            com.aleksandarparipovic.marel_app.payroll_run.PayrollNotTrackedException ex
    ) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("timestamp", LocalDateTime.now());
        body.put("error", ex.getMessage());
        body.put("code", "PAYROLL_NOT_TRACKED");
        return ResponseEntity.status(HttpStatus.CONFLICT).body(body);
    }

    @ExceptionHandler(ConflictException.class)
    public ResponseEntity<?> handleConflict(ConflictException ex) {
        return ResponseEntity
                .status(HttpStatus.CONFLICT)
                .body(Map.of(
                        "timestamp", LocalDateTime.now(),
                        "error", ex.getMessage()
                ));
    }

    /**
     * Two users changed the same row concurrently and this one lost. The message
     * is generic on purpose — the loser only needs to know to reload and retry,
     * and the winner's identity is not theirs to learn from an error body.
     */
    @ExceptionHandler(org.springframework.dao.OptimisticLockingFailureException.class)
    public ResponseEntity<?> handleOptimisticLock(
            org.springframework.dao.OptimisticLockingFailureException ex
    ) {
        return ResponseEntity
                .status(HttpStatus.CONFLICT)
                .body(Map.of(
                        "timestamp", LocalDateTime.now(),
                        "error", "Neko drugi je u međuvremenu izmenio ovaj zapis. Osvežite i pokušajte ponovo."
                ));
    }

    @ExceptionHandler(org.springframework.security.access.AccessDeniedException.class)
    public ResponseEntity<?> handleAccessDenied(
            org.springframework.security.access.AccessDeniedException ex
    ) {
        // Rethrown rather than swallowed into the generic 500 handler below, which
        // would otherwise turn every authorization failure into "Something went wrong".
        //
        // Our own refusals carry a Serbian sentence saying WHY ("Obračun još nije
        // predat.") and that sentence is passed on. Only Spring's own bare
        // "Access Denied" (a failed @PreAuthorize) gets the generic wording.
        String message = ex.getMessage();
        if (message == null || message.isBlank() || "Access Denied".equalsIgnoreCase(message.trim())) {
            message = "Nemate ovlašćenje za ovu akciju.";
        }
        return ResponseEntity
                .status(HttpStatus.FORBIDDEN)
                .body(Map.of(
                        "timestamp", LocalDateTime.now(),
                        "error", message
                ));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<?> handleGeneric(Exception ex) {
        // Logged, because the body deliberately hides the cause from the user.
        log.error("Unhandled exception", ex);
        return ResponseEntity
                .status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(Map.of(
                        "timestamp", LocalDateTime.now(),
                        "error", "Došlo je do neočekivane greške na serveru. Pokušajte ponovo; "
                                + "ako se ponovi, javite administratoru."
                ));
    }

    @ExceptionHandler(WrongPasswordException.class)
    public ResponseEntity<?> handleWrongPassword(WrongPasswordException ex) {
        return ResponseEntity
                .status(HttpStatus.BAD_REQUEST)
                .body(Map.of(
                        "timestamp", LocalDateTime.now(),
                        "error", ex.getMessage(),
                        "code", "WRONG_PASSWORD"
                ));
    }
}
