package com.aleksandarparipovic.marel_app.common;

import jakarta.validation.ConstraintViolation;
import org.springframework.validation.FieldError;

import java.util.Collection;
import java.util.Map;

/**
 * Turns a bean-validation failure into a sentence a factory/admin user can act on.
 *
 * <p>Until now a refused request body came back as {@code errors: ["must be in
 * the past"]} — English, without saying WHICH field — and the client, which only
 * reads {@code error}, showed a bare "Greška". A constraint that already carries
 * its own (Serbian) {@code message} is used verbatim; a default one is rewritten
 * here from the constraint type and the field's label.
 */
public final class ValidationErrorMessages {

    private ValidationErrorMessages() {
    }

    /**
     * Request-field name → the label the form shows. Keys are the LAST segment of
     * the property path, so {@code departmentHead.validFrom} and
     * {@code items[2].quantity} resolve too. A field missing here still gets a
     * readable sentence, just without its name.
     */
    private static final Map<String, String> FIELD_LABELS = Map.ofEntries(
            Map.entry("address", "Adresa"),
            Map.entry("amount", "Iznos"),
            Map.entry("birthDate", "Datum rođenja"),
            Map.entry("body", "Tekst"),
            Map.entry("bonusCategoryId", "Kategorija bonusa"),
            Map.entry("bonusValue", "Vrednost bonusa"),
            Map.entry("categoryId", "Kategorija"),
            Map.entry("city", "Mesto"),
            Map.entry("code", "Šifra"),
            Map.entry("compensationSchemeId", "Tip obračuna"),
            Map.entry("customerId", "Kupac"),
            Map.entry("dateFrom", "Datum od"),
            Map.entry("dateTo", "Datum do"),
            Map.entry("dayType", "Tip dana"),
            Map.entry("deadline", "Rok"),
            Map.entry("deadlineDateTo", "Rok"),
            Map.entry("departmentId", "Odeljenje"),
            Map.entry("description", "Opis"),
            Map.entry("effectiveFrom", "Važi od"),
            Map.entry("email", "Email adresa"),
            Map.entry("employeeId", "Radnik"),
            Map.entry("employeeNo", "Broj radnika"),
            Map.entry("employeeRecordId", "Karton"),
            Map.entry("employmentStartDate", "Početak rada"),
            Map.entry("endAt", "Kraj"),
            Map.entry("endTime", "Kraj"),
            Map.entry("firstName", "Ime"),
            Map.entry("fromDate", "Datum od"),
            Map.entry("hourlyRate", "Vrednost radnog sata"),
            Map.entry("label", "Naziv"),
            Map.entry("language", "Jezik"),
            Map.entry("lastName", "Prezime"),
            Map.entry("manualMinNumHours", "Minimalan broj sati"),
            Map.entry("message", "Poruka"),
            Map.entry("minNumHours", "Minimalan broj sati"),
            Map.entry("mobilePhone", "Mobilni telefon"),
            Map.entry("month", "Mesec"),
            Map.entry("name", "Naziv"),
            Map.entry("normGraceDays", "Probni period (dana)"),
            Map.entry("note", "Napomena"),
            Map.entry("notes", "Napomena"),
            Map.entry("numericValue", "Vrednost"),
            Map.entry("operationId", "Operacija"),
            Map.entry("operationName", "Naziv operacije"),
            Map.entry("password", "Lozinka"),
            Map.entry("payrollAdjustmentCategoryId", "Kategorija korekcije"),
            Map.entry("payrollRunId", "Obračun"),
            Map.entry("payrollRunItemId", "Stavka obračuna"),
            Map.entry("period", "Period"),
            Map.entry("productId", "Proizvod"),
            Map.entry("productName", "Naziv proizvoda"),
            Map.entry("quantity", "Količina"),
            Map.entry("reason", "Razlog"),
            Map.entry("reportMonth", "Mesec"),
            Map.entry("reportYear", "Godina"),
            Map.entry("shiftId", "Smena"),
            Map.entry("shiftType", "Tip smene"),
            Map.entry("startAt", "Početak"),
            Map.entry("startTime", "Početak"),
            Map.entry("supervisorId", "Supervizor"),
            Map.entry("title", "Naslov"),
            Map.entry("toDate", "Datum do"),
            Map.entry("transportAllowanceRsd", "Iznos naknade za prevoz"),
            Map.entry("username", "Korisničko ime"),
            Map.entry("validFrom", "Važi od"),
            Map.entry("validTo", "Važi do"),
            Map.entry("value", "Vrednost"),
            Map.entry("values", "Vrednosti"),
            Map.entry("workCategoryCodeId", "Kategorija rada"),
            Map.entry("workCodeCategoryId", "Kategorija rada"),
            Map.entry("defaultWorkCategoryId", "Podrazumevana kategorija rada"),
            Map.entry("workDate", "Datum rada"),
            Map.entry("workShiftId", "Smena"),
            Map.entry("year", "Godina")
    );

    /** The user-facing sentence for one refused field of a request body. */
    public static String describe(FieldError fieldError) {
        ConstraintViolation<?> violation = unwrap(fieldError);
        String template = violation != null ? violation.getMessageTemplate() : null;
        if (template != null && !template.startsWith("{")) {
            // The DTO spelled out its own message — it already says it best.
            return fieldError.getDefaultMessage();
        }
        Map<String, Object> attributes = violation != null
                ? violation.getConstraintDescriptor().getAttributes()
                : Map.of();
        return describe(fieldError.getField(), fieldError.getCode(), attributes, fieldError.getRejectedValue());
    }

    /** Same, for a violation raised by method validation (path params, query params). */
    public static String describe(ConstraintViolation<?> violation) {
        String template = violation.getMessageTemplate();
        if (template != null && !template.startsWith("{")) {
            return violation.getMessage();
        }
        String code = violation.getConstraintDescriptor().getAnnotation().annotationType().getSimpleName();
        return describe(
                violation.getPropertyPath() == null ? null : violation.getPropertyPath().toString(),
                code,
                violation.getConstraintDescriptor().getAttributes(),
                violation.getInvalidValue());
    }

    static String describe(String fieldPath, String code, Map<String, Object> attributes, Object rejected) {
        String label = labelOf(fieldPath);
        String field = label == null ? "Polje" : "Polje „" + label + "\"";
        String valueOf = label == null ? "Vrednost" : "Vrednost polja „" + label + "\"";
        String dateIn = label == null ? "Datum" : "Datum u polju „" + label + "\"";
        boolean isCollection = rejected instanceof Collection<?> || rejected instanceof Map<?, ?>
                || (rejected != null && rejected.getClass().isArray());

        if (code == null) {
            return field + " nije ispravno popunjeno.";
        }
        return switch (code) {
            case "NotNull", "NotBlank" -> field + " je obavezno.";
            case "NotEmpty" -> isCollection
                    ? field + " mora imati bar jednu stavku."
                    : field + " je obavezno.";
            case "Size", "Length" -> sizeMessage(field, attributes, isCollection);
            case "Min" -> valueOf + " ne može biti manja od " + attributes.get("value") + ".";
            case "Max" -> valueOf + " ne može biti veća od " + attributes.get("value") + ".";
            case "DecimalMin" -> valueOf + (Boolean.FALSE.equals(attributes.get("inclusive"))
                    ? " mora biti veća od " : " ne može biti manja od ") + attributes.get("value") + ".";
            case "DecimalMax" -> valueOf + (Boolean.FALSE.equals(attributes.get("inclusive"))
                    ? " mora biti manja od " : " ne može biti veća od ") + attributes.get("value") + ".";
            case "Positive" -> valueOf + " mora biti veća od 0.";
            case "PositiveOrZero" -> valueOf + " ne može biti negativna.";
            case "Negative" -> valueOf + " mora biti manja od 0.";
            case "NegativeOrZero" -> valueOf + " ne može biti veća od 0.";
            case "Digits" -> valueOf + " ima previše cifara (najviše " + attributes.get("integer")
                    + " celih i " + attributes.get("fraction") + " decimalnih).";
            case "Past" -> dateIn + " mora biti pre današnjeg dana.";
            case "PastOrPresent" -> dateIn + " ne može biti u budućnosti.";
            case "Future" -> dateIn + " mora biti posle današnjeg dana.";
            case "FutureOrPresent" -> dateIn + " ne može biti u prošlosti.";
            case "Email" -> field + " ne sadrži ispravnu email adresu.";
            case "Pattern" -> field + " nije u ispravnom formatu.";
            case "typeMismatch" -> field + " ima neispravan format vrednosti.";
            default -> field + " nije ispravno popunjeno.";
        };
    }

    private static String sizeMessage(String field, Map<String, Object> attributes, boolean isCollection) {
        int min = attributes.get("min") instanceof Integer i ? i : 0;
        int max = attributes.get("max") instanceof Integer i ? i : Integer.MAX_VALUE;
        String unit = isCollection ? "stavki" : "znakova";
        if (max == Integer.MAX_VALUE) {
            return field + " mora imati bar " + min + " " + unit + ".";
        }
        if (min <= 0) {
            return field + " može imati najviše " + max + " " + unit + ".";
        }
        return field + " mora imati između " + min + " i " + max + " " + unit + ".";
    }

    /** {@code items[2].validFrom} → {@code validFrom} → its label, or null. */
    static String labelOf(String fieldPath) {
        if (fieldPath == null || fieldPath.isBlank()) {
            return null;
        }
        String leaf = fieldPath;
        int dot = leaf.lastIndexOf('.');
        if (dot >= 0) {
            leaf = leaf.substring(dot + 1);
        }
        int bracket = leaf.indexOf('[');
        if (bracket >= 0) {
            leaf = leaf.substring(0, bracket);
        }
        return FIELD_LABELS.get(leaf);
    }

    private static ConstraintViolation<?> unwrap(FieldError fieldError) {
        try {
            return fieldError.unwrap(ConstraintViolation.class);
        } catch (IllegalArgumentException notAViolation) {
            return null;
        }
    }
}
