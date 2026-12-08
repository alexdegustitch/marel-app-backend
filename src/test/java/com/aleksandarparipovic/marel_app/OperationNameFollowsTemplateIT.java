package com.aleksandarparipovic.marel_app;

import com.aleksandarparipovic.marel_app.common.ConflictException;
import com.aleksandarparipovic.marel_app.operation.Operation;
import com.aleksandarparipovic.marel_app.operation.OperationService;
import com.aleksandarparipovic.marel_app.operation.dto.OperationCreateRequest;
import com.aleksandarparipovic.marel_app.operation.repository.OperationRepository;
import com.aleksandarparipovic.marel_app.product.Product;
import com.aleksandarparipovic.marel_app.product.repository.ProductRepository;
import com.aleksandarparipovic.marel_app.product_family.ProductFamily;
import com.aleksandarparipovic.marel_app.product_family.ProductFamilyRepository;
import com.aleksandarparipovic.marel_app.product_type.ProductType;
import com.aleksandarparipovic.marel_app.product_type.ProductTypeRepository;
import com.aleksandarparipovic.marel_app.product_type_operation.ProductTypeOperation;
import com.aleksandarparipovic.marel_app.product_type_operation.ProductTypeOperationRepository;
import com.aleksandarparipovic.marel_app.support.AbstractIntegrationTest;
import com.aleksandarparipovic.marel_app.support.PayrollScenarioFixture;
import com.aleksandarparipovic.marel_app.variant_attribute.VariantAttribute;
import com.aleksandarparipovic.marel_app.variant_attribute.VariantAttributeOption;
import com.aleksandarparipovic.marel_app.variant_attribute.VariantAttributeOptionRepository;
import com.aleksandarparipovic.marel_app.variant_attribute.VariantAttributeRepository;
import com.aleksandarparipovic.marel_app.variant_attribute.VariantAttributeService;
import com.aleksandarparipovic.marel_app.variant_attribute.dto.VariantAttributeDtos.VariantAttributeOptionDto;
import com.aleksandarparipovic.marel_app.variant_attribute.dto.VariantAttributeDtos.VariantAttributeOptionUpdateRequest;
import com.aleksandarparipovic.marel_app.variant_attribute.dto.VariantAttributeDtos.VariantAttributeUpdateRequest;
import com.aleksandarparipovic.marel_app.work_code.WorkCodeCategory;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * V92 — an operation created from a placeholder template ("Montaža {Navrtka}
 * {Šraf} šraf") keeps the template, and its name follows the code/value of the
 * bound values, the binding and the attribute's name. A hand-written name is
 * never rebuilt over.
 */
@Transactional
class OperationNameFollowsTemplateIT extends AbstractIntegrationTest {

    private static final String TEMPLATE = "Montaža {Navrtka} {Šraf} šraf";

    @Autowired private OperationService operationService;
    @Autowired private VariantAttributeService attributeService;
    @Autowired private OperationRepository operationRepository;
    @Autowired private ProductRepository productRepository;
    @Autowired private ProductTypeRepository typeRepository;
    @Autowired private ProductFamilyRepository familyRepository;
    @Autowired private ProductTypeOperationRepository templateRepository;
    @Autowired private VariantAttributeRepository attributeRepository;
    @Autowired private VariantAttributeOptionRepository optionRepository;
    @Autowired private PayrollScenarioFixture fixture;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private EntityManager entityManager;

    private ProductType type;
    private Product product;
    private WorkCodeCategory category;
    private VariantAttribute navrtka;
    private VariantAttributeOption pa;
    private VariantAttributeOption al;
    private VariantAttributeOption obican;

    @BeforeEach
    void setUp() {
        category = fixture.scenario().build().workCategory();
        ProductFamily family = familyRepository.saveAndFlush(
                ProductFamily.builder().name("IT-Fam-optpl-" + System.nanoTime()).build());
        type = typeRepository.saveAndFlush(ProductType.builder()
                .family(family).name("IT-Tip-optpl").code("ITOPTPL").build());
        navrtka = attributeRepository.saveAndFlush(VariantAttribute.builder()
                .productType(type).name("Navrtka").build());
        VariantAttribute sraf = attributeRepository.saveAndFlush(VariantAttribute.builder()
                .productType(type).name("Šraf").build());
        pa = optionRepository.saveAndFlush(VariantAttributeOption.builder()
                .attribute(navrtka).value("PA moment navrtka").code("PA").build());
        al = optionRepository.saveAndFlush(VariantAttributeOption.builder()
                .attribute(navrtka).value("Aluminijumska").code("AL").build());
        obican = optionRepository.saveAndFlush(VariantAttributeOption.builder()
                .attribute(sraf).value("običan").build());

        product = fixture.product("IT-Proizvod-optpl");
        product.setProductType(type);
        product = productRepository.saveAndFlush(product);
    }

    private Operation create(String name, String template, Long... optionIds) {
        OperationCreateRequest request = new OperationCreateRequest();
        request.setProductId(product.getId());
        request.setOperationName(name);
        request.setOperationNameTemplate(template);
        request.setWorkCodeCategoryId(category.getId());
        request.setNormRequired(false);
        request.setVariantAttributeOptionIds(List.of(optionIds));
        Long id = operationService.create(request).getOperationId();
        entityManager.flush();
        return operationRepository.findById(id).orElseThrow();
    }

    private VariantAttributeOptionDto setCode(VariantAttributeOption option, String code) {
        VariantAttributeOptionUpdateRequest request = new VariantAttributeOptionUpdateRequest();
        request.setCode(code);
        VariantAttributeOptionDto dto = attributeService.updateOption(option.getId(), request);
        entityManager.flush();
        return dto;
    }

    private String nameOf(Operation operation) {
        entityManager.flush();
        entityManager.clear();
        return operationRepository.findById(operation.getId()).orElseThrow().getOpName();
    }

    @Test
    @DisplayName("changing a value's code renames every operation built from a template with it")
    void codeChangeRenames() {
        Operation operation = create("Montaža PA običan šraf", TEMPLATE, pa.getId(), obican.getId());
        assertThat(operation.getOpNameTemplate()).isEqualTo(TEMPLATE);

        VariantAttributeOptionDto dto = setCode(pa, "PAC");

        assertThat(dto.getRenamedOperations()).isEqualTo(1);
        assertThat(nameOf(operation)).isEqualTo("Montaža PAC običan šraf");
    }

    @Test
    @DisplayName("removing the code puts the full value into the name; changing that value follows too")
    void valueWithoutCodeFollows() {
        Operation operation = create("Montaža PA običan šraf", TEMPLATE, pa.getId(), obican.getId());

        setCode(pa, "");
        assertThat(nameOf(operation)).isEqualTo("Montaža PA moment navrtka običan šraf");

        VariantAttributeOptionUpdateRequest request = new VariantAttributeOptionUpdateRequest();
        request.setValue("Obični");
        attributeService.updateOption(obican.getId(), request);
        assertThat(nameOf(operation)).isEqualTo("Montaža PA moment navrtka Obični šraf");
    }

    @Test
    @DisplayName("a template that does not produce the given name is not kept")
    void mismatchingTemplateIgnored() {
        Operation operation = create("Montaža navrtke ručno", TEMPLATE, pa.getId(), obican.getId());
        assertThat(operation.getOpNameTemplate()).isNull();

        assertThat(setCode(pa, "PAC").getRenamedOperations()).isZero();
        assertThat(nameOf(operation)).isEqualTo("Montaža navrtke ručno");
    }

    @Test
    @DisplayName("a manual rename drops the template; later code changes leave the name alone")
    void manualRenameStopsFollowing() {
        Operation operation = create("Montaža PA običan šraf", TEMPLATE, pa.getId(), obican.getId());
        operationService.renameOperation(operation.getId(), "Montaža posebna");
        entityManager.flush();

        assertThat(operationRepository.findById(operation.getId()).orElseThrow().getOpNameTemplate()).isNull();
        setCode(pa, "PAC");
        assertThat(nameOf(operation)).isEqualTo("Montaža posebna");
    }

    @Test
    @DisplayName("renaming to the same name keeps the template")
    void sameNameKeepsTemplate() {
        Operation operation = create("Montaža PA običan šraf", TEMPLATE, pa.getId(), obican.getId());
        operationService.renameOperation(operation.getId(), "Montaža PA običan šraf");
        entityManager.flush();

        setCode(pa, "PAC");
        assertThat(nameOf(operation)).isEqualTo("Montaža PAC običan šraf");
    }

    @Test
    @DisplayName("a new binding rebuilds the name; a binding that cannot fill it drops the template")
    void bindingChange() {
        Operation operation = create("Montaža PA običan šraf", TEMPLATE, pa.getId(), obican.getId());

        operationService.setBinding(operation.getId(), List.of(al.getId(), obican.getId()));
        assertThat(nameOf(operation)).isEqualTo("Montaža AL običan šraf");

        operationService.setBinding(operation.getId(), List.of(al.getId()));
        entityManager.flush();
        Operation reloaded = operationRepository.findById(operation.getId()).orElseThrow();
        assertThat(reloaded.getOpName()).isEqualTo("Montaža AL običan šraf");
        assertThat(reloaded.getOpNameTemplate()).isNull();
    }

    @Test
    @DisplayName("a rename that would collide on the product is refused and nothing changes")
    void collisionRefused() {
        Operation operation = create("Montaža PA običan šraf", TEMPLATE, pa.getId(), obican.getId());
        // V93 — a clash is the same name for the SAME values, so the other
        // operation carries the same binding under the would-be name.
        Operation other = fixture.operation(product, category, 10);
        operationService.renameOperation(other.getId(), "Montaža PAC običan šraf");
        operationService.setBinding(other.getId(), List.of(pa.getId(), obican.getId()));
        entityManager.flush();

        VariantAttributeOptionUpdateRequest request = new VariantAttributeOptionUpdateRequest();
        request.setCode("PAC");
        assertThatThrownBy(() -> attributeService.updateOption(pa.getId(), request))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("Montaža PAC običan šraf");
        assertThat(operationRepository.findById(operation.getId()).orElseThrow().getOpName())
                .isEqualTo("Montaža PA običan šraf");
    }

    @Test
    @DisplayName("renaming the attribute renames its placeholder in operation and type templates")
    void attributeRenameCarriesPlaceholders() {
        Operation operation = create("Montaža PA običan šraf", TEMPLATE, pa.getId(), obican.getId());
        ProductTypeOperation typeTemplate = templateRepository.saveAndFlush(ProductTypeOperation.builder()
                .productType(type).opName(TEMPLATE).workCodeCategory(category).normRequired(false).build());

        VariantAttributeUpdateRequest request = new VariantAttributeUpdateRequest();
        request.setName("Matica");
        attributeService.update(navrtka.getId(), request);
        entityManager.flush();
        entityManager.clear();

        assertThat(operationRepository.findById(operation.getId()).orElseThrow().getOpNameTemplate())
                .isEqualTo("Montaža {Matica} {Šraf} šraf");
        assertThat(templateRepository.findById(typeTemplate.getId()).orElseThrow().getOpName())
                .isEqualTo("Montaža {Matica} {Šraf} šraf");

        setCode(optionRepository.findById(pa.getId()).orElseThrow(), "PAC");
        assertThat(nameOf(operation)).isEqualTo("Montaža PAC običan šraf");
    }

    @Test
    @DisplayName("the V92 backfill recognises names made before a code change and rebuilds them; never collides")
    void backfill() throws Exception {
        templateRepository.saveAndFlush(ProductTypeOperation.builder()
                .productType(type).opName(TEMPLATE).workCodeCategory(category).normRequired(false).build());
        templateRepository.saveAndFlush(ProductTypeOperation.builder()
                .productType(type).opName("Brizganje {Navrtka}").workCodeCategory(category).normRequired(false).build());
        Operation matching = create("Montaža PA običan šraf", null, pa.getId(), obican.getId());
        Operation edited = create("Montaža PA običan šraf (stara)", null, al.getId(), obican.getId());
        Operation blocked = create("Brizganje PA", null, pa.getId());
        create("Brizganje PAC", null);
        assertThat(matching.getOpNameTemplate()).isNull();
        // The code changes BEFORE the migration: the names still say PA, the
        // audit trail remembers that PA was this value's code.
        setCode(pa, "PAC");
        assertThat(nameOf(matching)).isEqualTo("Montaža PA običan šraf");

        String migration = new String(getClass().getResourceAsStream(
                "/db/migration/V92__an_operation_name_remembers_its_template.sql").readAllBytes(),
                StandardCharsets.UTF_8);
        jdbc.execute(migration.substring(migration.indexOf("DO $$")));

        assertThat(jdbc.queryForObject("select op_name_template from operations where id = ?",
                String.class, matching.getId())).isEqualTo(TEMPLATE);
        assertThat(jdbc.queryForObject("select op_name from operations where id = ?",
                String.class, matching.getId())).isEqualTo("Montaža PAC običan šraf");

        assertThat(jdbc.queryForObject("select op_name_template from operations where id = ?",
                String.class, edited.getId())).isNull();
        assertThat(jdbc.queryForObject("select op_name from operations where id = ?",
                String.class, edited.getId())).isEqualTo("Montaža PA običan šraf (stara)");

        // "Brizganje PAC" already exists on the product: left exactly as it was.
        assertThat(jdbc.queryForObject("select op_name_template from operations where id = ?",
                String.class, blocked.getId())).isNull();
        assertThat(jdbc.queryForObject("select op_name from operations where id = ?",
                String.class, blocked.getId())).isEqualTo("Brizganje PA");
    }
}
