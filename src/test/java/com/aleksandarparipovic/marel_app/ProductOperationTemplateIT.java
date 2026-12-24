package com.aleksandarparipovic.marel_app;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.aleksandarparipovic.marel_app.work_code.repository.WorkCodeCategoryRepository;
import com.aleksandarparipovic.marel_app.common.ConflictException;
import com.aleksandarparipovic.marel_app.product_operation_template.ProductOperationTemplateService;
import com.aleksandarparipovic.marel_app.product_operation_template.dto.ProductOperationTemplateCreateRequest;
import com.aleksandarparipovic.marel_app.product_operation_template.dto.ProductOperationTemplateDto;
import com.aleksandarparipovic.marel_app.product_operation_template.dto.ProductOperationTemplateUpdateRequest;
import com.aleksandarparipovic.marel_app.product.Product;
import com.aleksandarparipovic.marel_app.product.ProductDeletionService;
import com.aleksandarparipovic.marel_app.product_copy.ProductCopyRequest;
import com.aleksandarparipovic.marel_app.product_copy.ProductCopyResult;
import com.aleksandarparipovic.marel_app.product_copy.ProductCopyService;
import com.aleksandarparipovic.marel_app.support.AbstractIntegrationTest;
import com.aleksandarparipovic.marel_app.support.PayrollScenarioFixture;
import com.aleksandarparipovic.marel_app.variant_attribute.VariantAttribute;
import com.aleksandarparipovic.marel_app.variant_attribute.VariantAttributeOption;
import com.aleksandarparipovic.marel_app.variant_attribute.VariantAttributeOptionRepository;
import com.aleksandarparipovic.marel_app.variant_attribute.VariantAttributeRepository;
import com.aleksandarparipovic.marel_app.variant_attribute.VariantAttributeService;
import com.aleksandarparipovic.marel_app.variant_attribute.dto.VariantAttributeDtos.VariantAttributeUpdateRequest;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

/**
 * V115 — a product's template operations keep the rules a type's template had:
 * attributes without values, a group of machines that is a shared NAME with one
 * default, and conditions without chains.
 */
@Transactional
class ProductOperationTemplateIT extends AbstractIntegrationTest {

    @Autowired private ProductOperationTemplateService service;
    @Autowired private PayrollScenarioFixture fixture;
    @Autowired private VariantAttributeService attributeService;
    @Autowired private VariantAttributeOptionRepository optionRepository;
    @Autowired private ProductDeletionService deletionService;
    @Autowired private ProductCopyService copyService;
    @Autowired private EntityManager em;
    @Autowired private VariantAttributeRepository attributeRepository;
    @Autowired private WorkCodeCategoryRepository workCodeCategoryRepository;

    private Product product;
    private Product other;
    private VariantAttribute boja;
    private VariantAttribute navrtka;
    private VariantAttribute tudji;

    private void fixtures() {
        product = fixture.product("IT-Šablon-" + System.nanoTime());
        other = fixture.product("IT-Drugi-" + System.nanoTime());
        boja = attributeRepository.saveAndFlush(VariantAttribute.builder()
                .product(product).name("Boja").build());
        navrtka = attributeRepository.saveAndFlush(VariantAttribute.builder()
                .product(product).name("Navrtka").build());
        tudji = attributeRepository.saveAndFlush(VariantAttribute.builder()
                .product(other).name("Dužina").build());
    }

    private ProductOperationTemplateCreateRequest named(String opName) {
        ProductOperationTemplateCreateRequest request = new ProductOperationTemplateCreateRequest();
        request.setOpName(opName);
        return request;
    }

    @Test
    @DisplayName("a template operation names the attributes that determine it — no values — and reads back whole")
    void bindingAttributesRoundTrip() {
        fixtures();
        ProductOperationTemplateCreateRequest request = named("Štancovanje");
        request.setBindingAttributeIds(List.of(navrtka.getId(), boja.getId()));

        ProductOperationTemplateDto created = service.create(product.getId(), request);

        assertThat(created.getBindingAttributes())
                .extracting(ProductOperationTemplateDto.BindingAttributeRef::attributeName)
                .containsExactly("Boja", "Navrtka"); // sr collation order
        assertThat(created.getGroupName()).isNull();
        assertThat(created.getConditional()).isFalse();

        // Update replaces the whole list; an empty list clears it.
        ProductOperationTemplateUpdateRequest update = new ProductOperationTemplateUpdateRequest();
        update.setBindingAttributeIds(List.of(boja.getId()));
        assertThat(service.update(created.getId(), update).getBindingAttributes())
                .extracting(ProductOperationTemplateDto.BindingAttributeRef::attributeId)
                .containsExactly(boja.getId());

        // Re-sending the SAME list is idempotent (the UI sends the whole list
        // on every PATCH — delete+reinsert would trip uq_ptoba_operation_attr).
        update.setBindingAttributeIds(List.of(boja.getId()));
        assertThat(service.update(created.getId(), update).getBindingAttributes())
                .extracting(ProductOperationTemplateDto.BindingAttributeRef::attributeId)
                .containsExactly(boja.getId());

        update.setBindingAttributeIds(List.of());
        assertThat(service.update(created.getId(), update).getBindingAttributes()).isEmpty();
    }

    @Test
    @DisplayName("an emptied norm, units or category is cleared; a field the body leaves out is not touched")
    void clearedFieldsAreSavedAbsentOnesKept() throws Exception {
        fixtures();
        ProductOperationTemplateCreateRequest request = named("Brizganje");
        request.setDefaultMinNorm(250);
        request.setDefaultMaxNorm(250);
        request.setDefaultUnitsPerProduct(2);
        request.setWorkCodeCategoryId(workCodeCategoryRepository.findAll().getFirst().getId());
        Long id = service.create(product.getId(), request).getId();

        // Through JSON, as the screen sends it — that is where null and absent differ.
        ObjectMapper json = new ObjectMapper();
        ProductOperationTemplateDto renamed = service.update(id,
                json.readValue("{\"opName\":\"Brizganje tela\"}", ProductOperationTemplateUpdateRequest.class));
        assertThat(renamed.getDefaultMinNorm()).isEqualTo(250);
        assertThat(renamed.getDefaultUnitsPerProduct()).isEqualTo(2);
        assertThat(renamed.getWorkCodeCategoryId()).isNotNull();

        ProductOperationTemplateDto cleared = service.update(id, json.readValue("""
                {"defaultMinNorm":null,"defaultMaxNorm":null,"defaultUnitsPerProduct":null,"workCodeCategoryId":null}
                """, ProductOperationTemplateUpdateRequest.class));
        assertThat(cleared.getDefaultMinNorm()).isNull();
        assertThat(cleared.getDefaultMaxNorm()).isNull();
        assertThat(cleared.getDefaultUnitsPerProduct()).isNull();
        assertThat(cleared.getWorkCodeCategoryId()).isNull();
        assertThat(cleared.getOpName()).isEqualTo("Brizganje tela");
    }

    @Test
    @DisplayName("an attribute of another product is refused by name")
    void foreignAttributeRefused() {
        fixtures();
        ProductOperationTemplateCreateRequest request = named("Štancovanje");
        request.setBindingAttributeIds(List.of(tudji.getId()));

        assertThatThrownBy(() -> service.create(product.getId(), request))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Dužina");
    }

    @Test
    @DisplayName("the first member of a template group takes the default; a later wantsDefault hands the radio over")
    void groupDefaultRadio() {
        fixtures();
        ProductOperationTemplateCreateRequest obicna = named("Štancovanje obično");
        obicna.setGroupName("Presa");
        ProductOperationTemplateDto first = service.create(product.getId(), obicna);
        assertThat(first.getGroupName()).isEqualTo("Presa");
        assertThat(first.getGroupDefault()).isTrue();

        ProductOperationTemplateCreateRequest hico = named("Štancovanje HICO");
        hico.setGroupName("Presa");
        ProductOperationTemplateDto second = service.create(product.getId(), hico);
        assertThat(second.getGroupDefault()).isFalse();

        // The radio moves — the partial unique index demands the two-step flush.
        ProductOperationTemplateUpdateRequest takeOver = new ProductOperationTemplateUpdateRequest();
        takeOver.setGroupDefault(true);
        assertThat(service.update(second.getId(), takeOver).getGroupDefault()).isTrue();
        assertThat(dtoOf(first.getId()).getGroupDefault()).isFalse();

        // The default leaves the group — the radio goes to the remaining member.
        ProductOperationTemplateUpdateRequest leave = new ProductOperationTemplateUpdateRequest();
        leave.setGroupName("");
        ProductOperationTemplateDto left = service.update(second.getId(), leave);
        assertThat(left.getGroupName()).isNull();
        assertThat(left.getGroupDefault()).isFalse();
        assertThat(dtoOf(first.getId()).getGroupDefault()).isTrue();
    }

    @Test
    @DisplayName("okidač → uslovna between template operations: flag follows the list, V89 rules hold")
    void dependenciesFollowV89Rules() {
        fixtures();
        ProductOperationTemplateDto okidac = service.create(product.getId(), named("Štancovanje obično"));
        ProductOperationTemplateDto uslovna;
        {
            ProductOperationTemplateCreateRequest request = named("Sečenje lima");
            request.setTriggerIds(List.of(okidac.getId()));
            uslovna = service.create(product.getId(), request);
        }
        assertThat(uslovna.getConditional()).isTrue();
        assertThat(uslovna.getDependsOn())
                .extracting(ProductOperationTemplateDto.DependencyRef::templateOperationId)
                .containsExactly(okidac.getId());

        // No chains: a conditional operation cannot be somebody's trigger …
        ProductOperationTemplateCreateRequest lanac = named("Lanac");
        lanac.setTriggerIds(List.of(uslovna.getId()));
        assertThatThrownBy(() -> service.create(product.getId(), lanac))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("lanci");

        // … and a trigger cannot itself become conditional.
        ProductOperationTemplateDto treca = service.create(product.getId(), named("Treća"));
        ProductOperationTemplateUpdateRequest okidacPostajeUslovna = new ProductOperationTemplateUpdateRequest();
        okidacPostajeUslovna.setTriggerIds(List.of(treca.getId()));
        assertThatThrownBy(() -> service.update(okidac.getId(), okidacPostajeUslovna))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("lanci");

        // A trigger of another product is refused.
        ProductOperationTemplateDto tudjaOperacija = service.create(other.getId(), named("Tuđa"));
        ProductOperationTemplateUpdateRequest tudjiOkidac = new ProductOperationTemplateUpdateRequest();
        tudjiOkidac.setTriggerIds(List.of(tudjaOperacija.getId()));
        assertThatThrownBy(() -> service.update(treca.getId(), tudjiOkidac))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("istom proizvodu");

        // Re-sending the SAME trigger list is idempotent (uq_ptod_pair).
        ProductOperationTemplateUpdateRequest isto = new ProductOperationTemplateUpdateRequest();
        isto.setTriggerIds(List.of(okidac.getId()));
        assertThat(service.update(uslovna.getId(), isto).getDependsOn())
                .extracting(ProductOperationTemplateDto.DependencyRef::templateOperationId)
                .containsExactly(okidac.getId());

        // An empty list returns the operation to ordinary.
        ProductOperationTemplateUpdateRequest skini = new ProductOperationTemplateUpdateRequest();
        skini.setTriggerIds(List.of());
        ProductOperationTemplateDto obicnaOpet = service.update(uslovna.getId(), skini);
        assertThat(obicnaOpet.getConditional()).isFalse();
        assertThat(obicnaOpet.getDependsOn()).isEmpty();
    }

    @Test
    @DisplayName("V100: a template group may be conditional — its members share the triggers, as on a product")
    void conditionalGroupSharesItsTriggers() {
        fixtures();
        ProductOperationTemplateDto okidac = service.create(product.getId(), named("Štancovanje obično"));
        ProductOperationTemplateDto drugi = service.create(product.getId(), named("Savijanje"));
        ProductOperationTemplateDto secenje = service.create(product.getId(), inGroup("Sečenje lima", "Sečenje"));
        ProductOperationTemplateDto panco = service.create(product.getId(), inGroup("Sečenje PANCO", "Sečenje"));

        // Set on one member, carried by all.
        service.update(secenje.getId(), triggers(List.of(okidac.getId()), null));
        assertThat(dtoOf(panco.getId()).getConditional()).isTrue();
        assertThat(triggerIdsOf(panco.getId())).containsExactly(okidac.getId());

        // A plain joiner inherits; a different condition is refused.
        ProductOperationTemplateDto laser = service.create(product.getId(), inGroup("Laser", "sečenje"));
        assertThat(laser.getConditional()).isTrue();
        ProductOperationTemplateCreateRequest drugacija = inGroup("Ručno", "Sečenje");
        drugacija.setTriggerIds(List.of(drugi.getId()));
        assertThatThrownBy(() -> service.create(product.getId(), drugacija))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("iste uslove");

        // A member is not the group's own trigger.
        assertThatThrownBy(() -> service.update(secenje.getId(), triggers(List.of(panco.getId()), null)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("istoj grupi");

        // Leaving with the condition cleared frees only the one that leaves.
        ProductOperationTemplateUpdateRequest izlazi = triggers(List.of(), null);
        izlazi.setGroupName("");
        assertThat(service.update(laser.getId(), izlazi).getConditional()).isFalse();
        assertThat(dtoOf(secenje.getId()).getConditional()).isTrue();
    }

    @Test
    @DisplayName("V100: a template operation may wait on a whole group, by its name")
    void conditionOnATemplateGroup() {
        fixtures();
        ProductOperationTemplateDto hico = service.create(product.getId(), inGroup("HICO", "Štancovanje"));
        ProductOperationTemplateDto schuler = service.create(product.getId(), inGroup("Schuler", "Štancovanje"));
        ProductOperationTemplateCreateRequest req = named("Kontrola");
        req.setTriggerIds(List.of(hico.getId())); // redundant beside the group
        req.setTriggerGroupNames(List.of("štancovanje"));
        ProductOperationTemplateDto kontrola = service.create(product.getId(), req);

        assertThat(kontrola.getDependsOn())
                .extracting(ProductOperationTemplateDto.DependencyRef::templateOperationId,
                        ProductOperationTemplateDto.DependencyRef::groupName)
                .containsExactlyInAnyOrder(
                        tuple(hico.getId(), "Štancovanje"), tuple(schuler.getId(), "Štancovanje"));
        // Re-sending the same condition is idempotent.
        service.update(kontrola.getId(), triggers(List.of(), List.of("Štancovanje")));

        // No chains: neither a member nor the group can be conditional.
        ProductOperationTemplateDto treca = service.create(product.getId(), named("Treća"));
        assertThatThrownBy(() -> service.update(hico.getId(), triggers(List.of(treca.getId()), null)))
                .hasMessageContaining("lanci");
        assertThatThrownBy(() -> service.update(kontrola.getId(), moveTo("Štancovanje")))
                .hasMessageContaining("lanci");

        // The group is a NAME: its last member does not walk away from the condition …
        service.update(schuler.getId(), moveTo(""));
        assertThatThrownBy(() -> service.update(hico.getId(), moveTo("Druga")))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("Kontrola");

        // … but deleting is always allowed, and the conditional becomes ordinary.
        service.delete(hico.getId());
        assertThat(dtoOf(kontrola.getId()).getConditional()).isFalse();
        assertThat(dtoOf(kontrola.getId()).getDependsOn()).isEmpty();
    }

    private ProductOperationTemplateCreateRequest inGroup(String opName, String groupName) {
        ProductOperationTemplateCreateRequest request = named(opName);
        request.setGroupName(groupName);
        return request;
    }

    private static ProductOperationTemplateUpdateRequest triggers(List<Long> ids, List<String> groupNames) {
        ProductOperationTemplateUpdateRequest request = new ProductOperationTemplateUpdateRequest();
        request.setTriggerIds(ids);
        request.setTriggerGroupNames(groupNames);
        return request;
    }

    private static ProductOperationTemplateUpdateRequest moveTo(String groupName) {
        ProductOperationTemplateUpdateRequest request = new ProductOperationTemplateUpdateRequest();
        request.setGroupName(groupName);
        return request;
    }

    private List<Long> triggerIdsOf(Long id) {
        return dtoOf(id).getDependsOn().stream()
                .map(ProductOperationTemplateDto.DependencyRef::templateOperationId).toList();
    }

    @Test
    @DisplayName("delete is always allowed: a deleted trigger reverts its conditional, a deleted default hands the radio over")
    void deleteCleansTheTemplate() {
        fixtures();
        ProductOperationTemplateCreateRequest okidacReq = named("Štancovanje obično");
        okidacReq.setBindingAttributeIds(List.of(boja.getId()));
        ProductOperationTemplateDto okidac = service.create(product.getId(), okidacReq);
        ProductOperationTemplateCreateRequest uslovnaReq = named("Sečenje lima");
        uslovnaReq.setTriggerIds(List.of(okidac.getId()));
        ProductOperationTemplateDto uslovna = service.create(product.getId(), uslovnaReq);

        // The only trigger goes — the conditional becomes an ordinary operation.
        service.delete(okidac.getId());
        assertThat(service.listForProduct(product.getId()))
                .extracting(ProductOperationTemplateDto::getId)
                .doesNotContain(okidac.getId());
        assertThat(dtoOf(uslovna.getId()).getConditional()).isFalse();
        assertThat(dtoOf(uslovna.getId()).getDependsOn()).isEmpty();

        // A conditional itself deletes cleanly (its own trigger rows cascade).
        ProductOperationTemplateDto drugiOkidac = service.create(product.getId(), named("Štancovanje HICO"));
        ProductOperationTemplateUpdateRequest postaniUslovna = new ProductOperationTemplateUpdateRequest();
        postaniUslovna.setTriggerIds(List.of(drugiOkidac.getId()));
        service.update(uslovna.getId(), postaniUslovna);
        service.delete(uslovna.getId());
        assertThat(service.listForProduct(product.getId()))
                .extracting(ProductOperationTemplateDto::getId)
                .containsExactly(drugiOkidac.getId());

        // The group default goes — the remaining member takes the radio.
        ProductOperationTemplateCreateRequest a = named("Presa A");
        a.setGroupName("Presa");
        ProductOperationTemplateDto prvi = service.create(product.getId(), a);
        ProductOperationTemplateCreateRequest b = named("Presa B");
        b.setGroupName("Presa");
        ProductOperationTemplateDto drugi = service.create(product.getId(), b);
        assertThat(prvi.getGroupDefault()).isTrue();
        service.delete(prvi.getId());
        assertThat(dtoOf(drugi.getId()).getGroupDefault()).isTrue();
    }

    @Test
    @DisplayName("an attribute a template names cannot be deleted, and a rename carries the placeholder along")
    void theAttributeIsInUse() {
        fixtures();
        ProductOperationTemplateCreateRequest request = named("Montaža {Navrtka} navrtke");
        request.setBindingAttributeIds(List.of(navrtka.getId()));
        Long id = service.create(product.getId(), request).getId();
        em.flush();

        assertThat(attributeService.deletePreview(navrtka.getId()).blockers())
                .singleElement().asString().contains("šablonske operacije (1)");

        VariantAttributeUpdateRequest rename = new VariantAttributeUpdateRequest();
        rename.setName("Matica");
        attributeService.update(navrtka.getId(), rename);
        assertThat(dtoOf(id).getOpName()).isEqualTo("Montaža {Matica} navrtke");

        service.delete(id);
        em.flush();
        assertThat(attributeService.deletePreview(navrtka.getId()).deletable()).isTrue();
    }

    @Test
    @DisplayName("a deleted product takes its templates with it, and says so first")
    void theProductTakesThemAlong() {
        fixtures();
        ProductOperationTemplateCreateRequest request = named("Montaža {Navrtka} navrtke");
        request.setBindingAttributeIds(List.of(navrtka.getId()));
        Long trigger = service.create(product.getId(), request).getId();
        ProductOperationTemplateCreateRequest conditional = named("Kontrola");
        conditional.setTriggerIds(List.of(trigger));
        service.create(product.getId(), conditional);
        em.flush();

        assertThat(em.createNativeQuery("""
                SELECT count(DISTINCT t.table_name) FROM audit_logs l JOIN audit_tables t ON t.id = l.table_id
                WHERE t.table_name LIKE 'product_operation_template%'
                """).getSingleResult()).as("all three tables are audited").isEqualTo(3L);

        assertThat(deletionService.preview(product.getId()).operationTemplates()).isEqualTo(2);
        deletionService.delete(product.getId());
        em.clear();
        assertThat(service.listForProduct(other.getId())).isEmpty();
        assertThat(em.createNativeQuery("SELECT count(*) FROM product_operation_templates WHERE product_id = :id")
                .setParameter("id", product.getId()).getSingleResult()).isEqualTo(0L);
    }

    @Test
    @DisplayName("copied to another product: attributes with all values, group, default and condition; twice adds nothing")
    void copiedToAnotherProduct() {
        fixtures();
        optionRepository.saveAndFlush(VariantAttributeOption.builder().attribute(navrtka).value("Al").code("AL").build());
        ProductOperationTemplateCreateRequest request = named("Montaža {Navrtka} navrtke");
        request.setBindingAttributeIds(List.of(navrtka.getId()));
        request.setDefaultMinNorm(120);
        request.setDefaultMaxNorm(120);
        service.create(product.getId(), request);
        service.create(product.getId(), inGroup("Presa 1", "Presovanje"));
        ProductOperationTemplateCreateRequest second = inGroup("Presa 2", "Presovanje");
        second.setGroupDefault(true);
        service.create(product.getId(), second);
        ProductOperationTemplateCreateRequest cut = named("Sečenje");
        cut.setTriggerGroupNames(List.of("Presovanje"));
        service.create(product.getId(), cut);
        em.flush();
        em.clear();

        ProductCopyRequest copy = new ProductCopyRequest();
        copy.setSourceProductId(product.getId());
        copy.setOperationTemplates(true);
        ProductCopyResult result = copyService.copy(other.getId(), copy);
        em.flush();
        em.clear();

        assertThat(result.operationTemplates().added()).hasSize(4);
        assertThat(result.operations().added()).isEmpty();
        assertThat(result.notes()).isEmpty();
        List<ProductOperationTemplateDto> copies = service.listForProduct(other.getId());
        ProductOperationTemplateDto montaza = named(copies, "Montaža {Navrtka} navrtke");
        assertThat(montaza.getDefaultMinNorm()).isEqualTo(120);
        Long copiedAttribute = montaza.getBindingAttributes().getFirst().attributeId();
        assertThat(copiedAttribute).isNotEqualTo(navrtka.getId());
        assertThat(optionRepository.findByAttribute_IdOrderBySortOrderAscValueAsc(copiedAttribute))
                .extracting(VariantAttributeOption::getCode).containsExactly("AL");
        assertThat(named(copies, "Presa 1").getGroupDefault()).isFalse();
        assertThat(named(copies, "Presa 2").getGroupDefault()).isTrue();
        assertThat(named(copies, "Sečenje").getDependsOn())
                .extracting(ProductOperationTemplateDto.DependencyRef::groupName)
                .containsExactly("Presovanje", "Presovanje");

        ProductCopyResult again = copyService.copy(other.getId(), copy);
        assertThat(again.operationTemplates().added()).isEmpty();
        assertThat(again.operationTemplates().skipped()).hasSize(4);
    }

    private static ProductOperationTemplateDto named(List<ProductOperationTemplateDto> all, String name) {
        return all.stream().filter(dto -> dto.getOpName().equals(name)).findFirst().orElseThrow();
    }

    private ProductOperationTemplateDto dtoOf(Long id) {
        return service.listForProduct(product.getId()).stream()
                .filter(dto -> dto.getId().equals(id))
                .findFirst()
                .orElseThrow();
    }
}
