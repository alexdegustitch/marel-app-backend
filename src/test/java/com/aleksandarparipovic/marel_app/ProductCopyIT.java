package com.aleksandarparipovic.marel_app;

import com.aleksandarparipovic.marel_app.operation.Operation;
import com.aleksandarparipovic.marel_app.operation.OperationGroup;
import com.aleksandarparipovic.marel_app.operation.OperationGroupService;
import com.aleksandarparipovic.marel_app.operation.OperationService;
import com.aleksandarparipovic.marel_app.operation.dto.OperationCreateRequest;
import com.aleksandarparipovic.marel_app.operation.dto.OperationGroupDtos.OperationGroupCreateRequest;
import com.aleksandarparipovic.marel_app.operation.repository.OperationRepository;
import com.aleksandarparipovic.marel_app.product.Product;
import com.aleksandarparipovic.marel_app.product_copy.ProductCopyRequest;
import com.aleksandarparipovic.marel_app.product_copy.ProductCopyResult;
import com.aleksandarparipovic.marel_app.product_copy.ProductCopyResult.Item;
import com.aleksandarparipovic.marel_app.product_copy.ProductCopyService;
import com.aleksandarparipovic.marel_app.product_custom_attribute.ProductCustomAttribute;
import com.aleksandarparipovic.marel_app.product_custom_attribute.ProductCustomAttributeRepository;
import com.aleksandarparipovic.marel_app.support.AbstractIntegrationTest;
import com.aleksandarparipovic.marel_app.support.PayrollScenarioFixture;
import com.aleksandarparipovic.marel_app.variant_attribute.VariantAttribute;
import com.aleksandarparipovic.marel_app.variant_attribute.VariantAttributeOption;
import com.aleksandarparipovic.marel_app.variant_attribute.VariantAttributeOptionRepository;
import com.aleksandarparipovic.marel_app.variant_attribute.VariantAttributeRepository;
import com.aleksandarparipovic.marel_app.variant_attribute.VariantAttributeService;
import com.aleksandarparipovic.marel_app.work_code.WorkCodeCategory;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Taking over from another product: nothing already there is changed, machine
 * groups and conditions are rebuilt among the copies, and a second copy adds
 * nothing.
 */
@Transactional
class ProductCopyIT extends AbstractIntegrationTest {

    @Autowired private ProductCopyService copyService;
    @Autowired private OperationService operationService;
    @Autowired private OperationGroupService groupService;
    @Autowired private OperationRepository operationRepository;
    @Autowired private ProductCustomAttributeRepository lineRepository;
    @Autowired private VariantAttributeRepository attributeRepository;
    @Autowired private VariantAttributeOptionRepository optionRepository;
    @Autowired private VariantAttributeService attributeService;
    @Autowired private PayrollScenarioFixture fixture;
    @Autowired private EntityManager em;

    private WorkCodeCategory category;
    private Product source;
    private Product target;
    private VariantAttribute sraf;
    private VariantAttributeOption prohrom;
    private VariantAttributeOption geomet;

    /**
     * Source: Šraf {Prohrom, Geomet}; step 1 Livenje, for each Šraf; step 2 the
     * group Presovanje on two machines; Sečenje lima goes only beside that group.
     */
    @BeforeEach
    void aSource() {
        category = fixture.scenario().build().workCategory();
        source = fixture.product("IT-Uzor-" + System.nanoTime());
        target = fixture.product("IT-Cilj-" + System.nanoTime());
        sraf = attribute(source, "Šraf");
        prohrom = option(sraf, "Prohrom", "PH");
        geomet = option(sraf, "Geomet", "GEO");

        operation(source, "Livenje PH", 1, "Livenje {Šraf}", prohrom);
        operation(source, "Livenje GEO", 1, "Livenje {Šraf}", geomet);
        Operation old = operation(source, "Presa 1", 2, null);
        Operation young = operation(source, "Presa 2", 2, null);
        OperationGroupCreateRequest group = new OperationGroupCreateRequest();
        group.setProductId(source.getId());
        group.setName("Presovanje");
        Long groupId = groupService.create(group).getId();
        groupService.addMember(groupId, old.getId());
        groupService.addMember(groupId, young.getId());
        groupService.setDefault(groupId, young.getId());
        Operation cutting = operation(source, "Sečenje lima", 3, null);
        operationService.setDependencies(cutting.getId(), List.of(), List.of(groupId));
        em.flush();
        em.clear();
    }

    private VariantAttribute attribute(Product product, String name) {
        return attributeRepository.saveAndFlush(VariantAttribute.builder().product(product).name(name).build());
    }

    private VariantAttributeOption option(VariantAttribute attribute, String value, String code) {
        return optionRepository.saveAndFlush(
                VariantAttributeOption.builder().attribute(attribute).value(value).code(code).build());
    }

    private Operation operation(Product product, String name, Integer step, String template, VariantAttributeOption... values) {
        OperationCreateRequest request = new OperationCreateRequest();
        request.setProductId(product.getId());
        request.setOperationName(name);
        request.setOperationNameTemplate(template);
        request.setWorkCodeCategoryId(category.getId());
        request.setMinNorm(40);
        request.setMaxNorm(50);
        request.setUnitsPerProduct(2);
        request.setSortOrder(step);
        request.setVariantAttributeOptionIds(java.util.Arrays.stream(values).map(VariantAttributeOption::getId).toList());
        Long id = operationService.create(request).getOperationId();
        em.flush();
        return operationRepository.findById(id).orElseThrow();
    }

    private void line(Product product, String name, String unit, String value) {
        lineRepository.saveAndFlush(ProductCustomAttribute.builder()
                .product(product).name(name).unit(unit).value(value).build());
    }

    private ProductCopyRequest request(Consumer<ProductCopyRequest> what) {
        ProductCopyRequest request = new ProductCopyRequest();
        request.setSourceProductId(source.getId());
        what.accept(request);
        return request;
    }

    private ProductCopyResult copy(Consumer<ProductCopyRequest> what) {
        ProductCopyResult result = copyService.copy(target.getId(), request(what));
        em.flush();
        em.clear();
        return result;
    }

    private static void everything(ProductCopyRequest request) {
        request.setSpecLines(true);
        request.setSpecValues(true);
        request.setVariantAttributes(true);
        request.setOperations(true);
        request.setNorms(true);
    }

    private Operation onTarget(String name) {
        return operationRepository.findByProductIdAndArchivedAtIsNull(target.getId()).stream()
                .filter(operation -> operation.getOpName().equals(name)).findFirst().orElseThrow();
    }

    private static List<String> names(List<Item> items) {
        return items.stream().map(Item::name).toList();
    }

    @Test
    @DisplayName("everything arrives rebuilt on the target's own rows: values, groups, default, conditions, steps")
    void rebuildsTheWholeRoute() {
        ProductCopyResult result = copy(ProductCopyIT::everything);

        assertThat(names(result.operations().added())).containsExactly(
                "Livenje PH (Prohrom)", "Livenje GEO (Geomet)", "Presa 1", "Presa 2", "Sečenje lima");
        assertThat(names(result.operationGroups().added())).containsExactly("Presovanje");
        assertThat(result.notes()).isEmpty();

        Operation bound = onTarget("Livenje PH");
        assertThat(bound.getVariantBindings()).singleElement().satisfies(binding -> {
            assertThat(binding.getOption().getValue()).isEqualTo("Prohrom");
            assertThat(binding.getOption().getId()).isNotEqualTo(prohrom.getId());
            assertThat(binding.getAttribute().getProduct().getId()).isEqualTo(target.getId());
            assertThat(bound.getBindingSignature()).isEqualTo(String.valueOf(binding.getOption().getId()));
        });
        assertThat(bound.getSortOrder()).isEqualTo(1);
        assertThat(bound.getMinNorm()).isEqualTo(40);
        assertThat(bound.getOpNameTemplate()).isEqualTo("Livenje {Šraf}");

        OperationGroup group = onTarget("Presa 1").getOperationGroup();
        assertThat(group.getProduct().getId()).isEqualTo(target.getId());
        assertThat(onTarget("Presa 1").isGroupDefault()).isFalse();
        assertThat(onTarget("Presa 2").isGroupDefault()).isTrue();

        Operation cutting = onTarget("Sečenje lima");
        assertThat(cutting.isConditional()).isTrue();
        assertThat(cutting.getDependsOn()).singleElement()
                .satisfies(row -> assertThat(row.getOperationGroup().getId()).isEqualTo(group.getId()));
    }

    @Test
    @DisplayName("the same copy twice adds nothing the second time")
    void repeatedCopyAddsNothing() {
        line(source, "Presek", "mm²", "95");
        copy(ProductCopyIT::everything);
        ProductCopyResult again = copy(ProductCopyIT::everything);

        assertThat(again.specLines().added()).isEmpty();
        assertThat(again.variantAttributes().added()).isEmpty();
        assertThat(again.operations().added()).isEmpty();
        assertThat(again.operations().skipped()).hasSize(5);
        assertThat(again.operationGroups().added()).isEmpty();
        assertThat(operationRepository.findByProductIdAndArchivedAtIsNull(target.getId())).hasSize(5);
        assertThat(attributeRepository.findByProduct_IdOrderBySortOrderAscNameAsc(target.getId())).hasSize(1);
    }

    @Test
    @DisplayName("what the target has stays as it is; a value is matched by name and keeps its own code")
    void nothingPresentIsChanged() {
        line(source, "Presek", "mm²", "95");
        line(source, "Masa", "g", "120");
        line(target, "presek", "mm²", "70");
        VariantAttributeOption mine = option(attribute(target, "šraf"), "PROHROM", "P");

        ProductCopyResult result = copy(ProductCopyIT::everything);

        assertThat(names(result.specLines().added())).containsExactly("Masa");
        assertThat(names(result.specLines().skipped())).containsExactly("Presek");
        assertThat(lineRepository.findByProduct_IdOrderBySortOrderAscNameAsc(target.getId()))
                .extracting(ProductCustomAttribute::getValue).containsExactlyInAnyOrder("70", "120");
        assertThat(result.variantAttributes().added()).containsExactly(new Item("Šraf", "Geomet"));
        // The name shows the code, and here Prohrom's code is P.
        assertThat(onTarget("Livenje P").getVariantBindings()).singleElement()
                .satisfies(binding -> assertThat(binding.getOption().getId()).isEqualTo(mine.getId()));
    }

    @Test
    @DisplayName("what was archived on the target is not brought back; the operation bound to it stays out")
    void archivedIsNotRevived() {
        VariantAttributeOption mine = option(attribute(target, "Šraf"), "Prohrom", null);
        attributeService.archiveOption(mine.getId());
        em.flush();

        ProductCopyResult result = copy(ProductCopyIT::everything);

        assertThat(names(result.variantAttributes().skipped())).containsExactly("Šraf: Prohrom");
        assertThat(result.operations().skipped()).singleElement().satisfies(item -> {
            assertThat(item.name()).isEqualTo("Livenje PH");
            assertThat(item.detail()).contains("Prohrom");
        });
        assertThat(optionRepository.findById(mine.getId()).orElseThrow().isArchived()).isTrue();
    }

    @Test
    @DisplayName("chosen operations bring only the values they need, and say what stayed behind")
    void onlyWhatIsChosen() {
        List<Operation> all = operationRepository.findByProductIdAndArchivedAtIsNull(source.getId());
        List<Long> chosen = all.stream()
                .filter(operation -> List.of("Livenje GEO", "Presa 1").contains(operation.getOpName()))
                .map(Operation::getId).toList();
        ProductCopyResult result = copy(request -> {
            request.setOperations(true);
            request.setOperationIds(chosen);
        });

        assertThat(result.variantAttributes().added()).containsExactly(new Item("Šraf", "Geomet"));
        assertThat(result.operationGroups().added()).isEmpty();
        assertThat(result.notes()).anySatisfy(note -> assertThat(note).contains("Presovanje"));
        // Without norms: none, and none required, or the row could not stand.
        Operation bare = onTarget("Presa 1");
        assertThat(bare.getMinNorm()).isNull();
        assertThat(bare.isNormRequired()).isFalse();
        assertThat(bare.getUnitsPerProduct()).isEqualTo(2);
        assertThat(result.notes()).anySatisfy(note -> assertThat(note).contains("bez normi"));
    }

    @Test
    @DisplayName("a condition whose trigger was not taken over is dropped and said")
    void lostConditionIsSaid() {
        Long cutting = operationRepository.findByProductIdAndArchivedAtIsNull(source.getId()).stream()
                .filter(operation -> operation.getOpName().equals("Sečenje lima")).findFirst().orElseThrow().getId();
        ProductCopyResult result = copy(request -> {
            request.setOperations(true);
            request.setOperationIds(List.of(cutting));
            request.setNorms(true);
        });

        assertThat(onTarget("Sečenje lima").isConditional()).isFalse();
        assertThat(result.notes()).singleElement().asString().contains("Sečenje lima").contains("Presovanje");
    }

    @Test
    @DisplayName("a target with its own route keeps it: the copies wait to be placed")
    void ownRouteIsNotMixed() {
        operation(target, "Pakovanje", 1, null);
        ProductCopyResult result = copy(ProductCopyIT::everything);

        assertThat(onTarget("Pakovanje").getSortOrder()).isEqualTo(1);
        assertThat(onTarget("Presa 1").getSortOrder()).isNull();
        assertThat(result.notes()).singleElement().asString().contains("redosled izrade");
    }

    @Test
    @DisplayName("nothing chosen, itself, and another product's operation are refused")
    void refusals() {
        assertThatThrownBy(() -> copyService.copy(target.getId(), request(r -> { })))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> copyService.copy(source.getId(), request(ProductCopyIT::everything)))
                .isInstanceOf(IllegalArgumentException.class);
        Operation foreign = operation(target, "Pakovanje", 1, null);
        assertThatThrownBy(() -> copyService.copy(target.getId(), request(r -> {
            r.setOperations(true);
            r.setOperationIds(List.of(foreign.getId()));
        }))).isInstanceOf(jakarta.persistence.EntityNotFoundException.class);
    }
}
