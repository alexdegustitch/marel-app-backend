package com.aleksandarparipovic.marel_app;

import com.aleksandarparipovic.marel_app.auth.PasswordConfirmationService;
import com.aleksandarparipovic.marel_app.support.AbstractIntegrationTest;
import jakarta.persistence.EntityManager;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.util.List;

import static org.springframework.http.HttpMethod.DELETE;
import static org.springframework.http.HttpMethod.PATCH;
import static org.springframework.http.HttpMethod.POST;
import static org.springframework.http.HttpMethod.PUT;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

/**
 * The other half of {@link CatalogueIsReadByTheWholeCompanyIT}: families and
 * what a product varies by are READ by everybody and WRITTEN by whoever holds
 * APP_SETTING_MANAGE, or PRODUCT_MANAGE (OPERATION_MANAGE for its template
 * operations) for the product's own.
 *
 * <p>WHY THIS EXISTS. These writes used to be hidden by the screens alone; the
 * endpoints themselves let any signed-in account through.
 *
 * <p>Both roles send the SAME requests, in an order the supervisor can actually
 * complete. That is what makes the 403 mean something: the request is valid, and
 * the role is the only thing wrong with it.
 */
@Transactional
class CatalogueIsWrittenBySettingsManagersIT extends AbstractIntegrationTest {

    enum Group { FAMILIES, VARIANT_ATTRIBUTES, VARIANT_ATTRIBUTE_OPTIONS, OPERATION_TEMPLATES }

    private record Call(HttpMethod method, String url, String body) {
        Call(HttpMethod method, String url) {
            this(method, url, null);
        }
    }

    @Autowired private WebApplicationContext context;
    @Autowired private EntityManager em;
    /** The signature has tests of its own; here every password is right. */
    @MockitoBean private PasswordConfirmationService passwordConfirmation;

    private MockMvc mvc;

    private long family;
    private long type;
    private long product;
    private long variantAttribute;
    private long option;
    private long specAttribute;
    private long templateOperation;
    private long operationTemplate;

    @BeforeEach
    void aCatalogue() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();

        family = insert("INSERT INTO product_families (name) VALUES ('IT-Porodica') RETURNING id");
        type = insert("INSERT INTO product_types (family_id, name, code) VALUES (" + family + ", 'IT-Tip', 'IT-T') RETURNING id");
        product = insert("INSERT INTO products (product_name) VALUES ('IT-Proizvod') RETURNING id");
        variantAttribute = insert("INSERT INTO variant_attributes (product_id, name) VALUES (" + product + ", 'Šraf') RETURNING id");
        option = insert("INSERT INTO variant_attribute_options (variant_attribute_id, value) VALUES (" + variantAttribute + ", 'Prohrom') RETURNING id");
        specAttribute = insert("INSERT INTO product_type_attributes (product_type_id, name) VALUES (" + type + ", 'Presek') RETURNING id");
        templateOperation = insert("INSERT INTO product_type_operations (product_type_id, op_name) VALUES (" + type + ", 'Sečenje') RETURNING id");
        operationTemplate = insert("INSERT INTO product_operation_templates (product_id, op_name) VALUES (" + product + ", 'Sečenje') RETURNING id");
    }

    private long insert(String sql) {
        return ((Number) em.createNativeQuery(sql).getSingleResult()).longValue();
    }

    private List<Call> writes(Group group) {
        return switch (group) {
            case FAMILIES -> List.of(
                    new Call(POST, "/api/product-families", "{\"name\":\"IT-Nova porodica\"}"),
                    new Call(PATCH, "/api/product-families/" + family, "{\"description\":\"x\"}"),
                    new Call(POST, "/api/product-families/" + family + "/archive", "{\"password\":\"x\"}"),
                    new Call(PUT, "/api/product-families/" + family + "/restore"));
            case VARIANT_ATTRIBUTES -> List.of(
                    new Call(POST, "/api/products/" + product + "/variant-attributes", "{\"name\":\"Boja\"}"),
                    new Call(PATCH, "/api/variant-attributes/" + variantAttribute, "{\"required\":false}"),
                    new Call(DELETE, "/api/variant-attributes/" + variantAttribute),
                    new Call(PUT, "/api/variant-attributes/" + variantAttribute + "/restore"),
                    new Call(DELETE, "/api/variant-attributes/" + variantAttribute + "/permanent"));
            case VARIANT_ATTRIBUTE_OPTIONS -> List.of(
                    new Call(POST, "/api/variant-attributes/" + variantAttribute + "/options", "{\"value\":\"Pocinkovan\"}"),
                    new Call(PATCH, "/api/variant-attribute-options/" + option, "{\"code\":\"PH\"}"),
                    new Call(DELETE, "/api/variant-attribute-options/" + option),
                    new Call(PUT, "/api/variant-attribute-options/" + option + "/restore"),
                    new Call(DELETE, "/api/variant-attribute-options/" + option + "/permanent"));
            case OPERATION_TEMPLATES -> List.of(
                    new Call(POST, "/api/products/" + product + "/operation-templates",
                            "{\"opName\":\"Montaža {Šraf} šraf\",\"bindingAttributeIds\":[" + variantAttribute + "]}"),
                    new Call(PATCH, "/api/product-operation-templates/" + operationTemplate, "{\"defaultMinNorm\":100}"),
                    new Call(DELETE, "/api/product-operation-templates/" + operationTemplate),
                    new Call(PUT, "/api/product-operation-templates/" + operationTemplate + "/restore"),
                    new Call(DELETE, "/api/product-operation-templates/" + operationTemplate + "/permanent"));
        };
    }

    private int send(Call call) throws Exception {
        var builder = request(call.method(), call.url());
        if (call.body() != null) {
            builder.contentType(MediaType.APPLICATION_JSON).content(call.body());
        }
        return mvc.perform(builder).andReturn().getResponse().getStatus();
    }

    @ParameterizedTest
    @EnumSource(Group.class)
    @WithMockUser(roles = "commercial")
    @DisplayName("commercial staff are refused every write, with 403")
    void commercialWritesNothing(Group group) throws Exception {
        SoftAssertions softly = new SoftAssertions();
        for (Call call : writes(group)) {
            softly.assertThat(send(call)).as(call.method() + " " + call.url()).isEqualTo(403);
        }
        softly.assertAll();
    }

    @ParameterizedTest
    @EnumSource(Group.class)
    @WithMockUser(roles = "supervisor")
    @DisplayName("the supervisor completes the very same requests")
    void supervisorWritesAll(Group group) throws Exception {
        SoftAssertions softly = new SoftAssertions();
        for (Call call : writes(group)) {
            softly.assertThat(send(call)).as(call.method() + " " + call.url()).isBetween(200, 299);
        }
        softly.assertAll();
    }

    @Test
    @WithMockUser(roles = "supervisor")
    @DisplayName("types are retired: every write to them asks for a reload, whoever sends it")
    void typesAreReadOnly() throws Exception {
        SoftAssertions softly = new SoftAssertions();
        for (Call call : List.of(
                new Call(POST, "/api/product-types", "{\"familyId\":" + family + ",\"name\":\"N\",\"code\":\"N\"}"),
                new Call(PATCH, "/api/product-types/" + type, "{\"description\":\"x\"}"),
                new Call(PUT, "/api/product-types/" + type + "/restore"),
                new Call(DELETE, "/api/product-types/" + type),
                new Call(POST, "/api/product-types/" + type + "/variant-attributes", "{\"name\":\"Boja\"}"),
                new Call(POST, "/api/product-types/" + type + "/images", "{\"fileId\":1}"),
                new Call(PATCH, "/api/product-type-attributes/" + specAttribute, "{\"unit\":\"mm\"}"),
                new Call(DELETE, "/api/product-type-operations/" + templateOperation),
                new Call(PUT, "/api/products/" + product + "/attributes", "{\"values\":[]}"))) {
            softly.assertThat(send(call)).as(call.method() + " " + call.url()).isEqualTo(409);
        }
        softly.assertAll();
    }

    @Test
    @WithMockUser(roles = "commercial")
    @DisplayName("reading all of it stays open to commercial staff")
    void commercialStillReads() throws Exception {
        SoftAssertions softly = new SoftAssertions();
        for (String url : List.of(
                "/api/product-families",
                "/api/product-families/options",
                "/api/product-families/" + family,
                "/api/product-types",
                "/api/product-types/options",
                "/api/product-types/" + type,
                "/api/product-types/" + type + "/archive-preview",
                "/api/product-types/" + type + "/delete-blockers",
                "/api/product-types/" + type + "/variant-attributes",
                "/api/products/" + product + "/variant-attributes",
                "/api/variant-attributes/" + variantAttribute + "/options",
                "/api/variant-attributes/" + variantAttribute + "/delete-blockers",
                "/api/variant-attribute-options/" + option + "/delete-blockers",
                "/api/product-types/" + type + "/attributes",
                "/api/product-types/" + type + "/operations")) {
            softly.assertThat(send(new Call(HttpMethod.GET, url))).as("GET " + url).isEqualTo(200);
        }
        softly.assertAll();
    }
}
