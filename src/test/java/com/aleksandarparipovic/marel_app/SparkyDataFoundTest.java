package com.aleksandarparipovic.marel_app;

import com.aleksandarparipovic.marel_app.analytics.dto.NoteOccurrenceDto;
import com.aleksandarparipovic.marel_app.analytics.repository.AnalyticsQueryRepository;
import com.aleksandarparipovic.marel_app.assistant.AssistantQuotaService;
import com.aleksandarparipovic.marel_app.assistant.OpenAiClient;
import com.aleksandarparipovic.marel_app.assistant.SparkyService;
import com.aleksandarparipovic.marel_app.assistant.SparkyTools;
import com.aleksandarparipovic.marel_app.assistant.dto.ChatRequest;
import com.aleksandarparipovic.marel_app.assistant.dto.ChatResponse;
import com.aleksandarparipovic.marel_app.auth.CurrentUserService;
import com.aleksandarparipovic.marel_app.auth.CustomUserDetails;
import com.aleksandarparipovic.marel_app.employee.repository.EmployeeRepository;
import com.aleksandarparipovic.marel_app.operation.repository.OperationRepository;
import com.aleksandarparipovic.marel_app.product.repository.ProductRepository;
import com.aleksandarparipovic.marel_app.production_order.repository.ProductionOrderRepository;
import com.aleksandarparipovic.marel_app.shift.ShiftRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * {@code dataFound} comes from what the queries returned and from the model's
 * [NEMA] mark, never from its wording. The tools are real; only the database
 * and the model are stubbed.
 */
class SparkyDataFoundTest {

    private static final Map<String, Object> NOTE =
            call("operations_with_note", "{\"noteLike\":\"dorada\"}");
    private static final Map<String, Object> UNKNOWN_PRODUCT =
            call("norm_basis", "{\"products\":[\"nepostojeci\"]}");
    private static final Map<String, Object> ANSWER = Map.of("content", "Odgovor.");

    private final AnalyticsQueryRepository queries = mock(AnalyticsQueryRepository.class);
    private final OpenAiClient model = mock(OpenAiClient.class);

    @Test
    @DisplayName("rows came back: found, even after an empty first try")
    void found() {
        when(queries.findNoteOccurrences(any(), anyInt()))
                .thenReturn(List.of(), List.of(mock(NoteOccurrenceDto.class)));
        assertThat(ask(NOTE, NOTE, ANSWER).dataFound()).isTrue();
    }

    @Test
    @DisplayName("every lookup came back empty, an unknown product included: not found")
    void empty() {
        when(queries.findNoteOccurrences(any(), anyInt())).thenReturn(List.of());
        assertThat(ask(NOTE, UNKNOWN_PRODUCT, ANSWER).dataFound()).isFalse();
    }

    @Test
    @DisplayName("the model marks a question it could not answer: not found, and the mark is not shown")
    void marked() {
        // No tool covers the question, so there is no lookup to go by.
        assertThat(ask(Map.of("content", "Ne pratim zalihe.\n\n[NEMA]")))
                .isEqualTo(new ChatResponse("Ne pratim zalihe.", false));

        // Rows did come back, but the model says they do not answer it.
        when(queries.findNoteOccurrences(any(), anyInt())).thenReturn(List.of(mock(NoteOccurrenceDto.class)));
        assertThat(ask(NOTE, Map.of("content", "Nema takvog radnika. [nema]")))
                .isEqualTo(new ChatResponse("Nema takvog radnika.", false));

        assertThat(ask(Map.of("content", "[NEMA]"))).isEqualTo(new ChatResponse("Nema podataka.", false));
    }

    @Test
    @DisplayName("rows for an unknown name are not about what was asked, so they are no find")
    void rowsForUnknownName() {
        when(queries.findNoteOccurrences(any(), anyInt())).thenReturn(List.of(mock(NoteOccurrenceDto.class)));
        Map<String, Object> unknownProduct = call("operations_with_note",
                "{\"noteLike\":\"dorada\",\"products\":[\"nepostojeci\"]}");
        assertThat(ask(unknownProduct, ANSWER).dataFound()).isNull();
    }

    @Test
    @DisplayName("small talk, a failed query or no answer from the model says nothing either way")
    void unknown() {
        assertThat(ask(ANSWER)).isEqualTo(new ChatResponse("Odgovor.", null));

        when(queries.findNoteOccurrences(any(), anyInt())).thenThrow(new IllegalStateException("db"));
        assertThat(ask(NOTE, UNKNOWN_PRODUCT, ANSWER).dataFound()).isNull();

        assertThat(ask(UNKNOWN_PRODUCT, Map.of("content", " ")).dataFound()).isNull();
    }

    @SafeVarargs
    private ChatResponse ask(Map<String, Object> first, Map<String, Object>... next) {
        when(model.chatWithTools(any(), any())).thenReturn(first, next);
        CurrentUserService users = mock(CurrentUserService.class);
        when(users.getCurrentUser()).thenReturn(mock(CustomUserDetails.class));
        SparkyTools tools = new SparkyTools(queries, mock(ProductRepository.class), mock(OperationRepository.class),
                mock(EmployeeRepository.class), mock(ProductionOrderRepository.class), mock(ShiftRepository.class));
        return new SparkyService(model, tools, mock(AssistantQuotaService.class), users)
                .chat(new ChatRequest("Pitanje", null));
    }

    private static Map<String, Object> call(String tool, String arguments) {
        return Map.of("tool_calls", List.of(
                Map.of("id", "1", "function", Map.of("name", tool, "arguments", arguments))));
    }
}
