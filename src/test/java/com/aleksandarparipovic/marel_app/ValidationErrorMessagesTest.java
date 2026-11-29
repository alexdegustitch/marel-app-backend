package com.aleksandarparipovic.marel_app;

import com.aleksandarparipovic.marel_app.common.GlobalExceptionHandler;
import com.aleksandarparipovic.marel_app.employee.dto.EmployeeCreateRequest;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.beanvalidation.SpringValidatorAdapter;
import org.springframework.web.bind.MethodArgumentNotValidException;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A refused request body must reach the screen as a Serbian sentence naming the
 * field — not as {@code errors: ["must be in the past"]} that the client turned
 * into a bare "Greška".
 */
class ValidationErrorMessagesTest {

    private static ValidatorFactory factory;
    private static SpringValidatorAdapter validator;

    @BeforeAll
    static void setUp() {
        factory = Validation.buildDefaultValidatorFactory();
        Validator v = factory.getValidator();
        validator = new SpringValidatorAdapter(v);
    }

    @AfterAll
    static void tearDown() {
        factory.close();
    }

    private static EmployeeCreateRequest validRequest() {
        EmployeeCreateRequest r = new EmployeeCreateRequest();
        r.setEmployeeNo("42");
        r.setFirstName("Ana");
        r.setLastName("Anić");
        r.setDepartmentId(1L);
        r.setCompensationSchemeId(1L);
        r.setEmploymentStartDate(LocalDate.now());
        return r;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> handle(EmployeeCreateRequest request) throws Exception {
        BeanPropertyBindingResult result = new BeanPropertyBindingResult(request, "request");
        validator.validate(request, result);
        MethodParameter param = new MethodParameter(
                ValidationErrorMessagesTest.class.getDeclaredMethod("handle", EmployeeCreateRequest.class), 0);
        ResponseEntity<?> response = new GlobalExceptionHandler()
                .handleValidationErrors(new MethodArgumentNotValidException(param, result));
        assertThat(response.getStatusCode().value()).isEqualTo(400);
        return (Map<String, Object>) response.getBody();
    }

    @Test
    void birthDateToday_isAccepted() {
        EmployeeCreateRequest r = validRequest();
        r.setBirthDate(LocalDate.now());
        BeanPropertyBindingResult result = new BeanPropertyBindingResult(r, "request");
        validator.validate(r, result);
        assertThat(result.getAllErrors()).isEmpty();
    }

    @Test
    void birthDateInFuture_namesTheFieldInSerbian() throws Exception {
        EmployeeCreateRequest r = validRequest();
        r.setBirthDate(LocalDate.now().plusDays(1));

        Map<String, Object> body = handle(r);

        assertThat(body.get("error")).isEqualTo("Datum rođenja ne može biti u budućnosti.");
        assertThat(body.get("code")).isEqualTo("VALIDATION_FAILED");
        assertThat(((Map<?, ?>) body.get("fieldErrors")).containsKey("birthDate")).isTrue();
    }

    @Test
    void defaultConstraintMessages_areRewrittenWithTheFormLabel() throws Exception {
        EmployeeCreateRequest r = validRequest();
        r.setFirstName(" ");
        r.setNormGraceDays(-1);
        r.setCity("x".repeat(121));

        Map<String, Object> body = handle(r);

        @SuppressWarnings("unchecked")
        Map<String, String> fieldErrors = (Map<String, String>) body.get("fieldErrors");
        assertThat(fieldErrors.get("firstName")).isEqualTo("Polje „Ime\" je obavezno.");
        assertThat(fieldErrors.get("normGraceDays"))
                .isEqualTo("Vrednost polja „Probni period (dana)\" ne može biti manja od 0.");
        assertThat(fieldErrors.get("city")).isEqualTo("Polje „Mesto\" može imati najviše 120 znakova.");
        assertThat((String) body.get("error")).contains("Polje „Ime\" je obavezno.");
        assertThat((List<?>) body.get("errors")).hasSize(3);
    }
}
