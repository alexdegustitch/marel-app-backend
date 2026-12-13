package com.aleksandarparipovic.marel_app.user.activity;

import com.fasterxml.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Serbian labels for the columns a reader cares about, and how their values read.
 *
 * <p>Only a labelled column is ever shown. A column missing here — an id, a
 * version counter, a timestamp the application keeps for itself — is not a change
 * the reader made, and naming it ("version: 1 → 2") would be noise.
 */
final class ActivityFields {

    private static final ZoneId ZONE = ZoneId.of("Europe/Belgrade");
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy");
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm");

    /** Shown as changed, never with their values. */
    private static final Set<String> MASKED = Set.of("jmbg", "bank_account");

    private static final Map<String, Map<String, String>> LABELS = new LinkedHashMap<>();

    private static void labels(String table, String... pairs) {
        Map<String, String> map = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            map.put(pairs[i], pairs[i + 1]);
        }
        LABELS.put(table, map);
    }

    static {
        labels("production_orders",
                "code", "Šifra", "name", "Naziv", "status", "Status", "order_date", "Datum naloga",
                "delivery_deadline", "Rok isporuke", "is_high_priority", "Hitno", "is_announced", "Najavljen",
                "testing_required", "Potrebno testiranje", "has_successive_deliveries", "Sukcesivne isporuke",
                "note", "Napomena");
        labels("sample_orders",
                "code", "Šifra", "name", "Naziv", "status", "Status", "deadline_date", "Rok",
                "deadline_note", "Napomena roka", "note", "Napomena");
        labels("production_order_scope_requests", "status", "Status", "decision_note", "Odgovor");
        labels("manufacturing_time_requests", "status", "Status", "description", "Opis", "decision_note", "Odgovor");
        labels("product_manufacturing_times", "title", "Naziv", "products_per_hour", "Komada na sat", "note", "Napomena");
        labels("products",
                "product_name", "Naziv", "catalog_number", "Kataloški broj", "product_code", "Kod",
                "subtype", "Podtip", "description", "Opis");
        labels("product_types",
                "name", "Naziv", "code", "Kod", "standard", "Standard", "description", "Opis", "note", "Napomena");
        labels("product_families", "name", "Naziv", "description", "Opis");
        labels("operations",
                "op_name", "Naziv", "description", "Opis", "min_norm", "Min. norma", "max_norm", "Maks. norma",
                "units_per_product", "Kom. po proizvodu", "norm_date", "Datum norme", "sort_order", "Redosled",
                "is_conditional", "Uslovna", "norm_required", "Norma obavezna", "is_temporary", "Privremena norma");
        labels("operation_norm_versions",
                "min_norm", "Min. norma", "max_norm", "Maks. norma", "units_per_product", "Kom. po proizvodu",
                "norm_date", "Datum norme");
        labels("customers",
                "name", "Naziv", "code", "Šifra", "tax_id", "PIB", "email", "Email", "phone", "Telefon",
                "website", "Sajt");
        labels("employees",
                "first_name", "Ime", "last_name", "Prezime", "mobile_phone", "Telefon", "email", "Email",
                "address", "Adresa", "city", "Grad", "birth_date", "Datum rođenja",
                "employment_start_date", "Početak rada", "employment_end_date", "Prestanak rada",
                "probation_end_date", "Kraj probnog rada", "hourly_rate", "Satnica",
                "transport_allowance_rsd", "Prevoz (RSD)", "transport_allowance_mode", "Prevoz",
                "notes", "Napomena", "jmbg", "JMBG", "bank_account", "Tekući račun");
        labels("employee_records", "start_date", "Od", "end_date", "Do", "archive_reason", "Razlog");
        labels("work_shifts", "work_date", "Datum", "start_at", "Početak", "end_at", "Kraj", "note", "Napomena");
        labels("employee_leave_periods", "date_from", "Od", "date_to", "Do", "note", "Napomena");
        labels("payroll_runs", "status", "Status", "note", "Napomena");
        labels("payroll_run_items",
                "status", "Status", "hourly_rate_manual", "Satnica", "director_note", "Napomena direktora",
                "note", "Napomena");
        labels("app_settings",
                "setting_value_numeric", "Vrednost", "setting_value_text", "Vrednost",
                "setting_value_boolean", "Vrednost", "valid_from", "Važi od", "description", "Opis");
        labels("work_calendar_days", "day_type", "Vrsta dana", "label", "Naziv");
        labels("order_notes", "body_text", "Beleška");
    }

    /** Words for stored codes, keyed by column. Statuses are upper-cased before the lookup. */
    private static final Map<String, Map<String, String>> VALUES = Map.of(
            "status", Map.ofEntries(
                    Map.entry("CREATED", "U radu"),
                    Map.entry("DELIVERED", "Završeno"),
                    Map.entry("CLOSED", "Zatvoreno"),
                    Map.entry("CANCELLED", "Otkazano"),
                    Map.entry("PENDING", "Na čekanju"),
                    Map.entry("IN_REVIEW", "Preuzeto"),
                    Map.entry("COMPLETED", "Završeno"),
                    Map.entry("DECLINED", "Odbijeno"),
                    Map.entry("DRAFT", "U pripremi"),
                    Map.entry("APPROVED", "Odobreno"),
                    Map.entry("SENT", "Predato"),
                    Map.entry("LOCKED", "Zaključano")),
            "transport_allowance_mode", Map.of(
                    "FIXED", "Fiksni iznos", "AUTO", "Automatski", "NONE", "Bez prevoza"),
            "day_type", Map.of(
                    "WORKDAY", "Radni dan", "NON_WORKING", "Neradni dan", "HOLIDAY", "Praznik")
    );

    private ActivityFields() {
    }

    /** The label for a column of a table, or null when the column is not for the reader. */
    static String label(String table, String column) {
        Map<String, String> map = LABELS.get(table);
        return map == null ? null : map.get(column);
    }

    /** Labelled columns of a table, in the order they should be listed. */
    static Iterable<String> labelledColumns(String table) {
        Map<String, String> map = LABELS.get(table);
        return map == null ? java.util.List.of() : map.keySet();
    }

    static boolean masked(String column) {
        return MASKED.contains(column);
    }

    /** One stored value as a reader would say it. Null stays null (the UI prints a dash). */
    static String format(String column, JsonNode value) {
        if (value == null || value.isNull() || value.isMissingNode()) return null;
        if (value.isBoolean()) return value.booleanValue() ? "Da" : "Ne";
        if (value.isNumber()) {
            BigDecimal number = value.decimalValue().stripTrailingZeros();
            return number.toPlainString().replace('.', ',');
        }
        String text = value.isTextual() ? value.textValue() : value.toString();
        Map<String, String> words = VALUES.get(column);
        if (words != null) {
            String word = words.get(text.toUpperCase());
            if (word != null) return word;
        }
        String asDate = asDate(text);
        if (asDate != null) return asDate;
        return shorten(text, 80);
    }

    static String shorten(String text, int max) {
        String flat = text.replaceAll("\\s+", " ").trim();
        return flat.length() <= max ? flat : flat.substring(0, max - 1).trim() + "…";
    }

    private static String asDate(String text) {
        if (text.length() == 10 && text.charAt(4) == '-') {
            try {
                return LocalDate.parse(text).format(DATE);
            } catch (DateTimeParseException ignored) {
                return null;
            }
        }
        if (text.length() > 18 && text.charAt(4) == '-' && text.charAt(10) == 'T') {
            try {
                return OffsetDateTime.parse(text).atZoneSameInstant(ZONE).format(DATE_TIME);
            } catch (DateTimeParseException ignored) {
                return null;
            }
        }
        return null;
    }
}
