package com.aleksandarparipovic.marel_app.user.activity;

import com.aleksandarparipovic.marel_app.user.activity.ActivityCatalog.Parent;
import com.aleksandarparipovic.marel_app.user.activity.ActivityCatalog.TableSpec;
import com.aleksandarparipovic.marel_app.user.activity.ActivityEventDto.Detail;
import com.aleksandarparipovic.marel_app.user.activity.ActivityEventDto.EntityRef;
import com.fasterxml.jackson.databind.JsonNode;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Turns {@code audit_logs} rows into sentences a colleague can read.
 *
 * <p><b>One save, one event.</b> The audit trigger stamps every row with
 * {@code now()} — the start of the transaction — so all rows one "Sačuvaj"
 * wrote carry the same {@code change_time}. Rows are grouped on it (the feed is
 * already one person's, so the user is fixed), and the highest-ranked row
 * headlines the group (see {@link ActivityCatalog}): a new order with its line
 * items and recipients is "Kreiran proizvodni nalog · Stavke: dodato 2".
 *
 * <p><b>A run of the same act, one event.</b> Some screens save each thing in
 * its own transaction (adding five operations from the drawer). Consecutive
 * events with the same sentence within {@value #MERGE_WINDOW_SECONDS} seconds
 * fold into one, the extra things listed after the first.
 *
 * <p>Pure apart from {@link ActivityLookups}, which says what a thing is called
 * today and where it opens.
 */
public final class ActivityTranslator {

    static final long MERGE_WINDOW_SECONDS = 20;
    static final int MAX_DETAILS = 3;

    private final ActivityLookups lookups;

    public ActivityTranslator(ActivityLookups lookups) {
        this.lookups = lookups;
    }

    /** @param rows newest first, as the feed query returns them */
    public List<ActivityEventDto> translate(List<ActivityRow> rows) {
        Map<Instant, List<ActivityRow>> groups = new LinkedHashMap<>();
        for (ActivityRow row : rows) {
            groups.computeIfAbsent(row.changeTime().toInstant(), k -> new ArrayList<>()).add(row);
        }

        List<ActivityEventDto> events = new ArrayList<>();
        for (List<ActivityRow> group : groups.values()) {
            ActivityEventDto event = translateGroup(group);
            if (event == null) continue;
            int last = events.size() - 1;
            if (last >= 0 && mergeable(events.get(last), event)) {
                events.set(last, merge(events.get(last), event));
            } else {
                events.add(event);
            }
        }
        return events;
    }

    /* ------------------------------------------------------------------ */
    /* One save                                                            */
    /* ------------------------------------------------------------------ */

    private record Built(String kind, ActivityEntity entity, String title, List<EntityRef> entities,
                         List<Detail> details) {
    }

    ActivityEventDto translateGroup(List<ActivityRow> group) {
        List<ActivityRow> rows = group.stream()
                .filter(r -> !ActivityCatalog.hidden(r.table()))
                /* An image row only changes on its own for sort order / primary flag. */
                .filter(r -> !("images".equals(r.table()) && "update".equals(r.action())))
                .toList();
        if (rows.isEmpty()) return null;

        ActivityRow primary = rows.stream()
                .min(Comparator.comparingInt((ActivityRow r) -> ActivityCatalog.rankOf(r.table(), r.action()))
                        .thenComparingLong(ActivityRow::id))
                .orElseThrow();
        TableSpec spec = ActivityCatalog.spec(primary.table());

        Built built;
        if (spec == null) {
            built = generic(primary);
        } else if (spec.direct()) {
            built = direct(spec, primary, rows);
        } else {
            built = part(spec, primary, rows);
        }

        List<Detail> details = built.details();
        int more = Math.max(0, details.size() - MAX_DETAILS);
        if (more > 0) details = details.subList(0, MAX_DETAILS);

        String key = primary.changeTime().toInstant() + "#" + group.get(0).id();
        return new ActivityEventDto(key, primary.changeTime(), built.kind(), built.entity().name(),
                built.title(), built.entities(), List.copyOf(details), more);
    }

    /** A thing in its own right: created, deleted, archived, restored, moved on, or edited. */
    private Built direct(TableSpec spec, ActivityRow primary, List<ActivityRow> rows) {
        ActivityEntity e = spec.entity();
        JsonNode c = primary.changes();
        List<Detail> details = new ArrayList<>();
        String kind;
        String title;

        switch (primary.action()) {
            case "insert" -> {
                kind = "CREATE";
                title = cap(e.agree(e.createdVerb())) + " " + e.noun();
            }
            case "delete" -> {
                kind = "DELETE";
                title = cap(e.agree("obrisan")) + " " + e.noun();
            }
            default -> {
                String statusTitle = statusChanged(c) ? statusTitle(e, newText(c, "status")) : null;
                if (becameArchived(c)) {
                    kind = "ARCHIVE";
                    title = cap(e.agree("arhiviran")) + " " + e.noun();
                } else if (becameRestored(c)) {
                    kind = "RESTORE";
                    title = cap(e.noun()) + " " + e.agree("vraćen") + " iz arhive";
                } else if (statusTitle != null) {
                    kind = "STATUS";
                    title = statusTitle;
                } else {
                    kind = "UPDATE";
                    title = cap(e.agree("izmenjen")) + " " + e.noun();
                }
                details.addAll(fieldChanges(primary, statusTitle != null));
            }
        }
        details.addAll(partSummary(rows, e));

        /* The same act on several things of this kind in one save: list them all. */
        Map<Long, ActivityRow> same = new LinkedHashMap<>();
        if (primary.recordId() != null) same.put(primary.recordId(), primary);
        for (ActivityRow r : rows) {
            if (r.table().equals(primary.table()) && r.action().equals(primary.action()) && r.recordId() != null) {
                same.putIfAbsent(r.recordId(), r);
            }
        }
        List<EntityRef> refs = new ArrayList<>();
        same.forEach((id, row) -> refs.add(ref(e, id, row)));
        return new Built(kind, e, title, refs, details);
    }

    /** Only parts of a thing changed — its line items, its norm, a note on it, a photo of it. */
    private Built part(TableSpec spec, ActivityRow primary, List<ActivityRow> rows) {
        Ref parent = resolve(spec, primary.changes(), primary.action(), primary.recordId(), 0);
        ActivityEntity e = parent != null ? parent.entity() : staticEntity(spec);
        EntityRef ref = parent != null
                ? ref(e, parent.id(), null)
                : new EntityRef(null, "(više ne postoji)", null);
        JsonNode c = primary.changes();
        List<Detail> details = new ArrayList<>();
        String kind;
        String title;

        switch (primary.table()) {
            case "order_notes" -> {
                boolean removed = "delete".equals(primary.action()) || becameArchived(c);
                if (removed) {
                    kind = "DELETE";
                    title = "Obrisana beleška";
                } else {
                    kind = "NOTE";
                    title = "insert".equals(primary.action()) ? "Dodata beleška" : "Izmenjena beleška";
                    String body = newText(c, "body_text");
                    if (body != null && !body.isBlank()) {
                        details.add(new Detail("Beleška", null, ActivityFields.shorten(body, 160)));
                    }
                }
            }
            case "images" -> {
                kind = "PHOTO";
                title = "delete".equals(primary.action()) ? "Uklonjena slika" : "Postavljena slika";
            }
            case "operation_norm_versions" -> {
                kind = "UPDATE";
                title = "Promenjena norma";
                if ("insert".equals(primary.action())) {
                    for (String col : ActivityFields.labelledColumns(primary.table())) {
                        String value = ActivityFields.format(col, c == null ? null : c.get(col));
                        if (value != null) {
                            details.add(new Detail(ActivityFields.label(primary.table(), col), null, value));
                        }
                    }
                } else {
                    details.addAll(fieldChanges(primary, false));
                }
            }
            default -> {
                kind = "UPDATE";
                title = cap(e.agree("izmenjen")) + " " + e.noun();
                details.addAll(partSummary(rows, e));
            }
        }
        return new Built(kind, e, title, List.of(ref), details);
    }

    /** A table the first round does not translate: "Izmenjen zapis · Sektori". */
    private Built generic(ActivityRow primary) {
        ActivityEntity e = ActivityEntity.RECORD;
        String kind;
        String verb;
        switch (primary.action()) {
            case "insert" -> {
                kind = "CREATE";
                verb = "dodat";
            }
            case "delete" -> {
                kind = "DELETE";
                verb = "obrisan";
            }
            default -> {
                kind = becameArchived(primary.changes()) ? "ARCHIVE" : "UPDATE";
                verb = "ARCHIVE".equals(kind) ? "arhiviran" : "izmenjen";
            }
        }
        return new Built(kind, e, cap(verb) + " " + e.noun(),
                List.of(new EntityRef(null, ActivityCatalog.recordName(primary.table()), null)),
                new ArrayList<>());
    }

    /* ------------------------------------------------------------------ */
    /* Details                                                             */
    /* ------------------------------------------------------------------ */

    /** The labelled columns an update changed, old → new. */
    private static List<Detail> fieldChanges(ActivityRow row, boolean statusSaidInTitle) {
        List<Detail> out = new ArrayList<>();
        JsonNode c = row.changes();
        if (c == null || !c.isObject()) return out;
        for (String col : ActivityFields.labelledColumns(row.table())) {
            if (statusSaidInTitle && "status".equals(col)) continue;
            JsonNode change = c.get(col);
            if (change == null || !change.isObject()) continue;
            String label = ActivityFields.label(row.table(), col);
            if (ActivityFields.masked(col)) {
                out.add(new Detail(label, null, "izmenjeno"));
            } else {
                /* An empty side reads as a dash, so a field that was filled in
                   still reads as a change ("— → 4000"), not as a plain fact. */
                String from = ActivityFields.format(col, change.get("old"));
                out.add(new Detail(label, from != null ? from : "—",
                        ActivityFields.format(col, change.get("new"))));
            }
        }
        return out;
    }

    /** "Stavke: dodato 2, uklonjeno 1" — the parts of {@code whole} this save touched. */
    private static List<Detail> partSummary(List<ActivityRow> rows, ActivityEntity whole) {
        Map<String, int[]> counts = new LinkedHashMap<>();
        for (ActivityRow r : rows) {
            TableSpec spec = ActivityCatalog.spec(r.table());
            if (spec == null || spec.direct() || spec.partLabel() == null) continue;
            if (spec.parents().stream().noneMatch(p -> staticEntity(p) == whole)) continue;
            int[] c = counts.computeIfAbsent(spec.partLabel(), k -> new int[3]);
            if ("insert".equals(r.action())) c[0]++;
            else if ("delete".equals(r.action()) || becameArchived(r.changes())) c[2]++;
            else c[1]++;
        }
        List<Detail> out = new ArrayList<>();
        counts.forEach((label, c) -> {
            List<String> parts = new ArrayList<>();
            if (c[0] > 0) parts.add("dodato " + c[0]);
            if (c[1] > 0) parts.add("izmenjeno " + c[1]);
            if (c[2] > 0) parts.add("uklonjeno " + c[2]);
            out.add(new Detail(label, null, String.join(", ", parts)));
        });
        return out;
    }

    /* ------------------------------------------------------------------ */
    /* Status                                                              */
    /* ------------------------------------------------------------------ */

    /** The sentence for a status move, or null when the move has no words of its own. */
    static String statusTitle(ActivityEntity e, String status) {
        if (status == null) return null;
        String s = status.toUpperCase();
        String verb = switch (e) {
            case SCOPE_REQUEST, TIME_REQUEST -> switch (s) {
                case "IN_REVIEW" -> "preuzet";
                case "COMPLETED" -> "završen";
                case "DECLINED" -> "odbijen";
                case "CANCELLED" -> "otkazan";
                default -> null;
            };
            case PRODUCTION_ORDER -> switch (s) {
                case "DELIVERED" -> "završen";
                case "CANCELLED" -> "otkazan";
                default -> null;
            };
            case SAMPLE_ORDER -> switch (s) {
                case "CLOSED" -> "zatvoren";
                case "CANCELLED" -> "otkazan";
                default -> null;
            };
            case PAYROLL_RUN, PAYROLL_ITEM -> switch (s) {
                case "APPROVED" -> "odobren";
                case "SENT" -> "predat";
                case "LOCKED" -> "zaključan";
                default -> null;
            };
            case PAYROLL_CHANGE_REQUEST -> switch (s) {
                case "ACCEPTED" -> "prihvaćen";
                case "DECLINED" -> "odbijen";
                default -> null;
            };
            case REGISTRATION -> switch (s) {
                case "APPROVED" -> "odobren";
                case "DECLINED" -> "odbijen";
                case "CANCELLED" -> "otkazan";
                default -> null;
            };
            default -> null;
        };
        if (verb != null) return cap(e.agree(verb)) + " " + e.noun();

        return switch (e) {
            case PRODUCTION_ORDER, SAMPLE_ORDER ->
                    "CREATED".equals(s) ? "Ponovo otvoren " + e.noun() : null;
            case SCOPE_REQUEST, TIME_REQUEST ->
                    "PENDING".equals(s) ? cap(e.noun()) + " " + e.agree("vraćen") + " na čekanje" : null;
            case PAYROLL_RUN, PAYROLL_ITEM ->
                    "DRAFT".equals(s) ? cap(e.noun()) + " " + e.agree("vraćen") + " u pripremu" : null;
            default -> null;
        };
    }

    /* ------------------------------------------------------------------ */
    /* What a thing is called                                              */
    /* ------------------------------------------------------------------ */

    private EntityRef ref(ActivityEntity e, long id, ActivityRow row) {
        ActivityLookups.Described d = lookups.describe(e, id);
        if (d != null) return new EntityRef(id, d.label(), d.path());
        String label = row == null ? null : fallbackLabel(e, row.changes());
        if (label == null) {
            /* An update carries no name: ask the audit for the last whole row it kept. */
            String table = ActivityCatalog.tableOf(e);
            JsonNode known = table == null ? null : lookups.lastKnownRow(table, id);
            label = fallbackLabel(e, known);
            if (label == null && e == ActivityEntity.SCOPE_REQUEST && known != null) {
                Long order = foreignKey(known, "production_order_id");
                if (order != null) label = ref(ActivityEntity.PRODUCTION_ORDER, order, null).label();
            }
        }
        /* Gone without a trace (deleted while the audit was switched off): say so. */
        return new EntityRef(id, label != null ? label : "#" + id + " (" + e.agree("obrisan") + ")", null);
    }

    /** A thing that no longer exists is named from the row the audit kept of it. */
    static String fallbackLabel(ActivityEntity e, JsonNode c) {
        if (c == null) return null;
        return switch (e) {
            case PRODUCTION_ORDER, SAMPLE_ORDER -> join(newText(c, "code"), newText(c, "name"));
            case PRODUCT -> newText(c, "product_name");
            case PRODUCT_TYPE, PRODUCT_FAMILY, CUSTOMER -> newText(c, "name");
            case OPERATION -> newText(c, "op_name");
            case EMPLOYEE -> {
                String full = newText(c, "full_name");
                yield full != null ? full : join(newText(c, "first_name"), newText(c, "last_name"), " ");
            }
            case SETTING -> {
                String d = newText(c, "description");
                yield d != null ? d : newText(c, "setting_key");
            }
            case CALENDAR_DAY -> join(ActivityFields.format("calendar_date", c.get("calendar_date")),
                    newText(c, "label"));
            case MANUFACTURING_TIME -> {
                String t = newText(c, "title");
                yield t != null ? t : newText(c, "product_name");
            }
            case SHIFT -> ActivityFields.format("work_date", c.get("work_date"));
            case KARTON -> ActivityFields.format("start_date", c.get("start_date"));
            case LEAVE -> join(ActivityFields.format("date_from", c.get("date_from")),
                    ActivityFields.format("date_to", c.get("date_to")), " – ");
            case MONTHLY_BONUS_RULE -> monthOf(newText(c, "period"));
            case WORK_CATEGORY, BONUS_CATEGORY -> newText(c, "category_name");
            case PERFORMANCE_MARK -> newText(c, "mark");
            case USER_ACCOUNT -> firstOf(c, "display_name", "full_name", "username");
            case ROLE, DISPLAY_NAME -> firstOf(c, "display_name", "role_name");
            default -> firstOf(c, "name", "code");
        };
    }

    private static final String[] MONTHS = {
            "januar", "februar", "mart", "april", "maj", "jun",
            "jul", "avgust", "septembar", "oktobar", "novembar", "decembar"
    };

    /** "2026-12-01" → "decembar 2026". */
    static String monthOf(String isoDate) {
        if (isoDate == null || isoDate.length() < 7) return null;
        try {
            int year = Integer.parseInt(isoDate.substring(0, 4));
            int month = Integer.parseInt(isoDate.substring(5, 7));
            return month >= 1 && month <= 12 ? MONTHS[month - 1] + " " + year : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String firstOf(JsonNode c, String... columns) {
        for (String column : columns) {
            String value = newText(c, column);
            if (value != null) return value;
        }
        return null;
    }

    /* ------------------------------------------------------------------ */
    /* From a part to its whole                                            */
    /* ------------------------------------------------------------------ */

    private record Ref(ActivityEntity entity, long id) {
    }

    private Ref resolve(TableSpec spec, JsonNode changes, String action, Long recordId, int depth) {
        if (depth > 3) return null;
        for (Parent p : spec.parents()) {
            Long value = foreignKey(changes, p.column());
            /* An insert or delete carries the whole row; only an update must ask the table. */
            if (value == null && "update".equals(action) && recordId != null) {
                value = lookups.column(spec.table(), recordId, p.column());
            }
            if (value == null) continue;
            if (p.viaTable() == null) return new Ref(p.entity(), value);
            TableSpec via = ActivityCatalog.spec(p.viaTable());
            if (via != null) {
                Ref found = resolve(via, null, "update", value, depth + 1);
                if (found != null) return found;
            }
        }
        return null;
    }

    /** The entity a part belongs to, known without the database (first parent). */
    static ActivityEntity staticEntity(TableSpec spec) {
        if (spec.direct()) return spec.entity();
        return staticEntity(spec.parents().get(0));
    }

    private static ActivityEntity staticEntity(Parent p) {
        if (p.entity() != null) return p.entity();
        TableSpec via = ActivityCatalog.spec(p.viaTable());
        return via == null ? null : staticEntity(via);
    }

    private static Long foreignKey(JsonNode changes, String column) {
        if (changes == null) return null;
        JsonNode n = changes.get(column);
        if (n != null && n.isObject()) n = n.get("new");
        return n != null && n.isNumber() ? n.longValue() : null;
    }

    /* ------------------------------------------------------------------ */
    /* Folding a run                                                       */
    /* ------------------------------------------------------------------ */

    private static final Set<String> FOLD_ACROSS_THINGS =
            Set.of("CREATE", "DELETE", "ARCHIVE", "RESTORE", "STATUS", "PHOTO");

    private static boolean mergeable(ActivityEventDto newer, ActivityEventDto older) {
        if (!newer.title().equals(older.title()) || !newer.entityType().equals(older.entityType())) return false;
        if (Duration.between(older.occurredAt(), newer.occurredAt()).abs().getSeconds() > MERGE_WINDOW_SECONDS) {
            return false;
        }
        if (FOLD_ACROSS_THINGS.contains(newer.kind())) return true;
        /* Edits fold only when they are edits of the same one thing. */
        return sameSingleThing(newer, older);
    }

    private static boolean sameSingleThing(ActivityEventDto a, ActivityEventDto b) {
        return a.entities().size() == 1 && b.entities().size() == 1
                && a.entities().get(0).id() != null
                && a.entities().get(0).id().equals(b.entities().get(0).id());
    }

    private static ActivityEventDto merge(ActivityEventDto newer, ActivityEventDto older) {
        Set<String> seen = new LinkedHashSet<>();
        List<EntityRef> entities = new ArrayList<>();
        for (EntityRef r : newer.entities()) if (seen.add(r.id() + "|" + r.label())) entities.add(r);
        for (EntityRef r : older.entities()) if (seen.add(r.id() + "|" + r.label())) entities.add(r);

        List<Detail> details = newer.details();
        if (sameSingleThing(newer, older)) {
            /* Two edits of one thing: each field from where it started to where it ended. */
            Map<String, Detail> byLabel = new LinkedHashMap<>();
            for (Detail d : newer.details()) byLabel.put(d.label(), d);
            for (Detail d : older.details()) {
                Detail now = byLabel.get(d.label());
                if (now == null) byLabel.put(d.label(), d);
                else if (now.from() != null || d.from() != null) {
                    byLabel.put(d.label(), new Detail(d.label(), d.from(), now.to()));
                }
            }
            details = new ArrayList<>(byLabel.values());
        }
        int more = newer.moreDetails() + Math.max(0, details.size() - MAX_DETAILS);
        if (details.size() > MAX_DETAILS) details = details.subList(0, MAX_DETAILS);
        return new ActivityEventDto(newer.key(), newer.occurredAt(), newer.kind(), newer.entityType(),
                newer.title(), List.copyOf(entities), List.copyOf(details), more);
    }

    /* ------------------------------------------------------------------ */
    /* JSON helpers                                                        */
    /* ------------------------------------------------------------------ */

    private static boolean becameArchived(JsonNode c) {
        return turned(c, "archived_at", false, true) || flipped(c, "is_active", true, false);
    }

    private static boolean becameRestored(JsonNode c) {
        return turned(c, "archived_at", true, false) || flipped(c, "is_active", false, true);
    }

    private static boolean statusChanged(JsonNode c) {
        return c != null && c.has("status") && c.get("status").isObject();
    }

    /** {@code column} went from (non-)null to (non-)null in an update. */
    private static boolean turned(JsonNode c, String column, boolean wasSet, boolean isSet) {
        if (c == null) return false;
        JsonNode change = c.get(column);
        if (change == null || !change.isObject()) return false;
        boolean oldSet = change.hasNonNull("old");
        boolean newSet = change.hasNonNull("new");
        return oldSet == wasSet && newSet == isSet;
    }

    private static boolean flipped(JsonNode c, String column, boolean from, boolean to) {
        if (c == null) return false;
        JsonNode change = c.get(column);
        if (change == null || !change.isObject()) return false;
        JsonNode o = change.get("old");
        JsonNode n = change.get("new");
        return o != null && n != null && o.isBoolean() && n.isBoolean()
                && o.booleanValue() == from && n.booleanValue() == to;
    }

    /** A column's value: the row's for insert/delete, the new side for an update. */
    static String newText(JsonNode c, String column) {
        if (c == null) return null;
        JsonNode n = c.get(column);
        if (n != null && n.isObject() && (n.has("new") || n.has("old"))) {
            n = n.hasNonNull("new") ? n.get("new") : n.get("old");
        }
        if (n == null || n.isNull()) return null;
        String text = n.isTextual() ? n.textValue() : n.toString();
        return text.isBlank() ? null : text;
    }

    private static String join(String a, String b) {
        return join(a, b, " · ");
    }

    private static String join(String a, String b, String sep) {
        if (a == null) return b;
        if (b == null) return a;
        return a + sep + b;
    }

    private static String cap(String s) {
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }
}
