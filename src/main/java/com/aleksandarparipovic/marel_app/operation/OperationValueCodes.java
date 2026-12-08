package com.aleksandarparipovic.marel_app.operation;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Pattern;

/**
 * The value CODES an operation is bound to, so every screen can show them next
 * to its name: „Livenje PAL" bound to Šraf = Geomet shows as „Livenje PAL (GEO)"
 * (vlasnik 2026-12-09). Two „Livenje" for two value sets (V93) stop looking
 * the same anywhere the name travels.
 *
 * <p>Display only — {@code op_name} is never touched, so uniqueness (V93),
 * the name template (V92), edit forms (standardName) and search keep working
 * on the bare name. A code the name ALREADY carries is not repeated: a name
 * filled from a template („Livenje PAL GEO") or typed with the code stays as
 * it is, and a snapshot written with the suffix never gets it twice.
 *
 * <p>The code is the option's short code (V91), else its value — the same
 * {@link OperationNameTemplate#labelOf} rule the template uses. Codes are
 * ordered by attribute name, as the binding labels are.
 *
 * <p>Held in memory: the bound operations are a small set and every list and
 * dropdown asks per row. Writers that change a binding or an option call
 * {@link #invalidate()} (now and again when the transaction ends, so nothing
 * read mid-transaction is kept); a five-minute age limit is the safety net.
 */
@Component
@RequiredArgsConstructor
public class OperationValueCodes {

    static final long MAX_AGE_MILLIS = 5 * 60 * 1000L;

    private static final Collator SR = Collator.getInstance(Locale.forLanguageTag("sr"));

    private final JdbcTemplate jdbc;

    private record Snapshot(Map<Long, List<String>> codes, long loadedAt) {
    }

    private volatile Snapshot snapshot;
    private final AtomicLong generation = new AtomicLong();

    /** The name with the codes it does not already carry, in parentheses. */
    public String decorate(Long operationId, String name) {
        if (operationId == null || name == null) {
            return name;
        }
        List<String> codes = codesOf(operationId);
        return codes.isEmpty() ? name : decorate(name, codes);
    }

    /** The codes of the operation's bound values, ordered by attribute name; empty when unbound. */
    public List<String> codesOf(Long operationId) {
        return current().codes().getOrDefault(operationId, List.of());
    }

    /**
     * Drop the cache now AND once the surrounding transaction ends (commit or
     * rollback): whatever was re-read meanwhile — possibly rows not yet
     * committed, or not yet flushed — never outlives the transaction.
     */
    public void invalidate() {
        clear();
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCompletion(int status) {
                    clear();
                }
            });
        }
    }

    private void clear() {
        generation.incrementAndGet();
        snapshot = null;
    }

    private Snapshot current() {
        Snapshot s = snapshot;
        if (s != null && System.currentTimeMillis() - s.loadedAt() < MAX_AGE_MILLIS) {
            return s;
        }
        long before = generation.get();
        Snapshot loaded = new Snapshot(load(), System.currentTimeMillis());
        // An invalidation that raced the load wins: keep serving, do not cache.
        if (generation.get() == before) {
            snapshot = loaded;
        }
        return loaded;
    }

    private record Row(long operationId, String attribute, String code) {
    }

    private Map<Long, List<String>> load() {
        List<Row> rows = jdbc.query("""
                SELECT ovo.operation_id, va.name AS attribute_name, vao.code, vao.value
                FROM operation_variant_options ovo
                JOIN variant_attribute_options vao ON vao.id = ovo.variant_attribute_option_id
                JOIN variant_attributes va ON va.id = ovo.variant_attribute_id
                """,
                (rs, i) -> {
                    String code = rs.getString("code");
                    String shown = code != null && !code.isBlank() ? code.trim() : rs.getString("value");
                    return new Row(rs.getLong("operation_id"), rs.getString("attribute_name"), shown);
                });
        Map<Long, List<Row>> byOperation = new HashMap<>();
        for (Row row : rows) {
            byOperation.computeIfAbsent(row.operationId(), id -> new ArrayList<>()).add(row);
        }
        Map<Long, List<String>> codes = new HashMap<>();
        byOperation.forEach((id, list) -> codes.put(id, list.stream()
                .sorted(Comparator.comparing(Row::attribute, SR))
                .map(Row::code)
                .filter(c -> c != null && !c.isBlank())
                .toList()));
        return Map.copyOf(codes);
    }

    /**
     * The pure rule: append the codes the name does not already contain as a
     * whole word (case-insensitive), „Livenje" + [GEO, CRV] → „Livenje (GEO, CRV)".
     */
    static String decorate(String name, List<String> codes) {
        List<String> missing = codes.stream()
                .filter(code -> !containsWord(name, code))
                .toList();
        if (missing.isEmpty()) {
            return name;
        }
        return name.strip() + " (" + String.join(", ", missing) + ")";
    }

    private static boolean containsWord(String name, String code) {
        Pattern word = Pattern.compile(
                "(?<![\\p{L}\\p{N}])" + Pattern.quote(code.strip()) + "(?![\\p{L}\\p{N}])",
                Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
        return word.matcher(name).find();
    }
}
