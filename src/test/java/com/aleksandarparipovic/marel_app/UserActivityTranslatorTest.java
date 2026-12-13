package com.aleksandarparipovic.marel_app;

import com.aleksandarparipovic.marel_app.user.activity.ActivityEntity;
import com.aleksandarparipovic.marel_app.user.activity.ActivityEventDto;
import com.aleksandarparipovic.marel_app.user.activity.ActivityEventDto.Detail;
import com.aleksandarparipovic.marel_app.user.activity.ActivityEventDto.EntityRef;
import com.aleksandarparipovic.marel_app.user.activity.ActivityLookups;
import com.aleksandarparipovic.marel_app.user.activity.ActivityRow;
import com.aleksandarparipovic.marel_app.user.activity.ActivityTranslator;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * How audit rows read in a person's activity feed — grouping one save into one
 * event, picking the thing it was about, and saying it in Serbian.
 */
class UserActivityTranslatorTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final OffsetDateTime T = OffsetDateTime.parse("2026-12-11T21:05:01.808968+01:00");

    /** Live names and links; anything not listed "no longer exists". */
    private static final class FakeLookups implements ActivityLookups {
        final Map<String, Described> things = new HashMap<>();
        final Map<String, Long> columns = new HashMap<>();

        FakeLookups thing(ActivityEntity e, long id, String label, String path) {
            things.put(e + "#" + id, new Described(label, path));
            return this;
        }

        FakeLookups column(String table, long id, String column, long value) {
            columns.put(table + "#" + id + "#" + column, value);
            return this;
        }

        @Override
        public Described describe(ActivityEntity entity, long id) {
            return things.get(entity + "#" + id);
        }

        @Override
        public Long column(String table, long id, String column) {
            return columns.get(table + "#" + id + "#" + column);
        }
    }

    private long nextId = 1000;

    private ActivityRow row(OffsetDateTime at, String table, String action, long recordId, String json) {
        try {
            JsonNode changes = JSON.readTree(json.replace('\'', '"'));
            return new ActivityRow(nextId--, at, table, action, recordId, changes);
        } catch (Exception e) {
            throw new IllegalArgumentException(e);
        }
    }

    private static List<ActivityEventDto> translate(FakeLookups lookups, ActivityRow... rows) {
        return new ActivityTranslator(lookups).translate(List.of(rows));
    }

    @Test
    @DisplayName("A new order with its items, recipients and list is one event about the order")
    void newOrderIsOneEvent() {
        FakeLookups lookups = new FakeLookups()
                .thing(ActivityEntity.PRODUCTION_ORDER, 57, "2026P · PANOS DEC", "/app/production-orders/57");

        List<ActivityEventDto> events = translate(lookups,
                row(T, "production_order_line_items", "insert", 267, "{'id':267,'production_order_id':57}"),
                row(T, "production_order_line_items", "insert", 266, "{'id':266,'production_order_id':57}"),
                row(T, "production_order_recipients", "insert", 21, "{'id':21,'production_order_id':57}"),
                row(T, "production_order_recipients", "insert", 20, "{'id':20,'production_order_id':57}"),
                row(T, "production_order_mailing_lists", "insert", 11, "{'id':11,'production_order_id':57}"),
                row(T, "production_orders", "insert", 57, "{'id':57,'code':'2026P','name':'PANOS DEC'}"));

        assertThat(events).hasSize(1);
        ActivityEventDto e = events.get(0);
        assertThat(e.kind()).isEqualTo("CREATE");
        assertThat(e.entityType()).isEqualTo("PRODUCTION_ORDER");
        assertThat(e.title()).isEqualTo("Kreiran proizvodni nalog");
        assertThat(e.entities()).containsExactly(new EntityRef(57L, "2026P · PANOS DEC", "/app/production-orders/57"));
        assertThat(e.details()).containsExactly(
                new Detail("Stavke", null, "dodato 2"),
                new Detail("Primaoci", null, "dodato 2"),
                new Detail("Mailing liste", null, "dodato 1"));
    }

    @Test
    @DisplayName("Taking and answering a request are status moves of the request, not edits of what it produced")
    void requestStatusMoves() {
        FakeLookups lookups = new FakeLookups()
                .thing(ActivityEntity.TIME_REQUEST, 35, "CDRSp/CNT 95", "/app/requests?requestId=35");
        OffsetDateTime later = T.plusMinutes(3);

        List<ActivityEventDto> events = translate(lookups,
                row(later, "product_manufacturing_times", "update", 22, "{'source_request_id':{'new':35,'old':null}}"),
                row(later, "manufacturing_time_requests", "update", 35,
                        "{'status':{'new':'COMPLETED','old':'IN_REVIEW'},'version':{'new':2,'old':1}}"),
                row(later, "product_manufacturing_times", "insert", 22, "{'id':22,'product_id':3698}"),
                row(T, "manufacturing_time_requests", "update", 35,
                        "{'status':{'new':'IN_REVIEW','old':'PENDING'},'assigned_to':{'new':3,'old':null}}"));

        assertThat(events).extracting(ActivityEventDto::title)
                .containsExactly("Završen zahtev za vreme izrade", "Preuzet zahtev za vreme izrade");
        assertThat(events).allSatisfy(e -> {
            assertThat(e.kind()).isEqualTo("STATUS");
            assertThat(e.entities().get(0).path()).isEqualTo("/app/requests?requestId=35");
            /* The status is said in the title; it is not repeated as a detail. */
            assertThat(e.details()).noneMatch(d -> d.label().equals("Status"));
        });
    }

    @Test
    @DisplayName("An edit lists the labelled fields old → new, masks private ones and counts its parts")
    void editListsFields() {
        FakeLookups lookups = new FakeLookups()
                .thing(ActivityEntity.EMPLOYEE, 148, "Petar Petrović", "/app/employees/148");

        List<ActivityEventDto> events = translate(lookups,
                row(T, "employees", "update", 148,
                        "{'transport_allowance_rsd':{'new':4000.00,'old':null},"
                                + "'transport_allowance_mode':{'new':'FIXED','old':'AUTO'},"
                                + "'jmbg':{'new':'0101990123456','old':null},'updated_at':{'new':'x','old':'y'}}"),
                row(T, "employee_payroll_value_history", "insert", 203, "{'id':203,'employee_id':148}"));

        ActivityEventDto e = events.get(0);
        assertThat(e.title()).isEqualTo("Izmenjen radnik");
        assertThat(e.details()).containsExactly(
                new Detail("Prevoz (RSD)", null, "4000"),
                new Detail("Prevoz", "Automatski", "Fiksni iznos"),
                new Detail("JMBG", null, "izmenjeno"));
        assertThat(e.moreDetails()).isEqualTo(1); // "Vrednosti za obračun: dodato 1"
    }

    @Test
    @DisplayName("Archiving and restoring are said as such, agreeing with the thing's gender")
    void archiveAndRestore() {
        FakeLookups lookups = new FakeLookups().thing(ActivityEntity.OPERATION, 155, "Presovanje", "/app/operations/155");

        List<ActivityEventDto> events = translate(lookups,
                row(T.plusHours(1), "operations", "update", 155,
                        "{'archived_at':{'new':null,'old':'2026-12-11T20:00:00+01:00'},'is_active':{'new':true,'old':false}}"),
                row(T, "operations", "update", 155,
                        "{'archived_at':{'new':'2026-12-11T20:00:00+01:00','old':null},'is_active':{'new':false,'old':true}}"));

        assertThat(events).extracting(ActivityEventDto::title)
                .containsExactly("Operacija vraćena iz arhive", "Arhivirana operacija");
        assertThat(events).extracting(ActivityEventDto::kind).containsExactly("RESTORE", "ARCHIVE");
    }

    @Test
    @DisplayName("Changing only a quantity finds the order through the line item")
    void partFindsItsWholeThroughTheTable() {
        FakeLookups lookups = new FakeLookups()
                .column("production_order_line_item_quantities", 9, "production_order_line_item_id", 266)
                .column("production_order_line_items", 266, "production_order_id", 57)
                .thing(ActivityEntity.PRODUCTION_ORDER, 57, "2026P · PANOS DEC", "/app/production-orders/57");

        List<ActivityEventDto> events = translate(lookups,
                row(T, "production_order_line_item_quantities", "update", 9, "{'quantity':{'new':750,'old':500}}"));

        ActivityEventDto e = events.get(0);
        assertThat(e.title()).isEqualTo("Izmenjen proizvodni nalog");
        assertThat(e.entities()).extracting(EntityRef::id).containsExactly(57L);
        assertThat(e.details()).containsExactly(new Detail("Količine", null, "izmenjeno 1"));
    }

    @Test
    @DisplayName("A deleted thing is named from the row the audit kept, without a link")
    void deletedThingKeepsItsName() {
        List<ActivityEventDto> events = translate(new FakeLookups(),
                row(T, "products", "delete", 3702, "{'id':3702,'product_name':'Zatezna PA'}"));

        ActivityEventDto e = events.get(0);
        assertThat(e.title()).isEqualTo("Obrisan proizvod");
        assertThat(e.entities()).containsExactly(new EntityRef(3702L, "Zatezna PA", null));
    }

    @Test
    @DisplayName("The same act repeated in separate saves seconds apart folds into one event")
    void runFolds() {
        FakeLookups lookups = new FakeLookups()
                .thing(ActivityEntity.OPERATION, 3, "C", "/app/operations/3")
                .thing(ActivityEntity.OPERATION, 2, "B", "/app/operations/2")
                .thing(ActivityEntity.OPERATION, 1, "A", "/app/operations/1");

        List<ActivityEventDto> events = translate(lookups,
                row(T.plusSeconds(2), "operations", "insert", 3, "{'id':3}"),
                row(T.plusSeconds(2), "operations_history", "insert", 30, "{'id':30}"),
                row(T.plusSeconds(1), "operations", "insert", 2, "{'id':2}"),
                row(T, "operations", "insert", 1, "{'id':1}"),
                row(T.minusMinutes(10), "operations", "insert", 9, "{'id':9,'op_name':'Starija'}"));

        assertThat(events).hasSize(2);
        assertThat(events.get(0).title()).isEqualTo("Kreirana operacija");
        assertThat(events.get(0).entities()).extracting(EntityRef::label).containsExactly("C", "B", "A");
        assertThat(events.get(1).entities()).extracting(EntityRef::label).containsExactly("Starija");
    }

    @Test
    @DisplayName("Two edits of the same order fold, each field from where it started to where it ended")
    void editsOfOneThingFold() {
        FakeLookups lookups = new FakeLookups().thing(ActivityEntity.PRODUCTION_ORDER, 57, "2026P", "/x");

        List<ActivityEventDto> events = translate(lookups,
                row(T.plusSeconds(5), "production_orders", "update", 57, "{'name':{'new':'C','old':'B'}}"),
                row(T, "production_orders", "update", 57, "{'name':{'new':'B','old':'A'},'note':{'new':'n','old':null}}"));

        assertThat(events).hasSize(1);
        assertThat(events.get(0).details()).containsExactly(
                new Detail("Naziv", "A", "C"),
                new Detail("Napomena", null, "n"));
    }

    @Test
    @DisplayName("Edits of DIFFERENT things in a row stay apart, so no detail is pinned on the wrong one")
    void editsOfDifferentThingsStayApart() {
        FakeLookups lookups = new FakeLookups()
                .thing(ActivityEntity.PRODUCTION_ORDER, 57, "2026P", "/x")
                .thing(ActivityEntity.PRODUCTION_ORDER, 58, "2027P", "/y");

        List<ActivityEventDto> events = translate(lookups,
                row(T.plusSeconds(5), "production_orders", "update", 58, "{'name':{'new':'C','old':'B'}}"),
                row(T, "production_orders", "update", 57, "{'name':{'new':'B','old':'A'}}"));

        assertThat(events).hasSize(2);
    }

    @Test
    @DisplayName("A note says what it says; a save of bookkeeping alone says nothing; other tables read generically")
    void notesBookkeepingAndGeneric() {
        FakeLookups lookups = new FakeLookups().thing(ActivityEntity.SAMPLE_ORDER, 4, "U-4", "/app/sample-orders/4");

        List<ActivityEventDto> events = translate(lookups,
                row(T.plusHours(2), "order_notes", "insert", 1,
                        "{'id':1,'production_order_id':null,'sample_order_id':4,'body_text':'Kupac traži   ranije.'}"),
                row(T.plusHours(1), "files", "insert", 27, "{'id':27}"),
                row(T, "departments", "update", 3, "{'name':{'new':'Livnica','old':'Livaonica'}}"));

        assertThat(events).hasSize(2);
        assertThat(events.get(0).kind()).isEqualTo("NOTE");
        assertThat(events.get(0).title()).isEqualTo("Dodata beleška");
        assertThat(events.get(0).entities()).extracting(EntityRef::path).containsExactly("/app/sample-orders/4");
        assertThat(events.get(0).details()).containsExactly(new Detail("Beleška", null, "Kupac traži ranije."));
        assertThat(events.get(1).title()).isEqualTo("Izmenjen zapis");
        assertThat(events.get(1).entities()).containsExactly(new EntityRef(null, "Sektori", null));
    }

    @Test
    @DisplayName("Saves are grouped by their exact change time, never by proximity")
    void groupingIsByChangeTime() {
        List<ActivityRow> rows = new ArrayList<>();
        rows.add(row(T.plusNanos(1000), "employees", "insert", 1, "{'id':1,'full_name':'A A'}"));
        rows.add(row(T, "employees", "update", 2, "{'city':{'new':'Novi Sad','old':null}}"));
        List<ActivityEventDto> events = new ActivityTranslator(new FakeLookups()).translate(rows);

        assertThat(events).extracting(ActivityEventDto::title).containsExactly("Dodat radnik", "Izmenjen radnik");
    }
}
