package com.aleksandarparipovic.marel_app;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.aleksandarparipovic.marel_app.work_code.repository.WorkCodeCategoryRepository;
import com.aleksandarparipovic.marel_app.common.ConflictException;
import com.aleksandarparipovic.marel_app.product_family.ProductFamily;
import com.aleksandarparipovic.marel_app.product_family.ProductFamilyRepository;
import com.aleksandarparipovic.marel_app.product_type.ProductType;
import com.aleksandarparipovic.marel_app.product_type.ProductTypeRepository;
import com.aleksandarparipovic.marel_app.product_type_operation.ProductTypeOperationService;
import com.aleksandarparipovic.marel_app.product_type_operation.dto.ProductTypeOperationCreateRequest;
import com.aleksandarparipovic.marel_app.product_type_operation.dto.ProductTypeOperationDto;
import com.aleksandarparipovic.marel_app.product_type_operation.dto.ProductTypeOperationUpdateRequest;
import com.aleksandarparipovic.marel_app.support.AbstractIntegrationTest;
import com.aleksandarparipovic.marel_app.variant_attribute.VariantAttribute;
import com.aleksandarparipovic.marel_app.variant_attribute.VariantAttributeRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

/**
 * V90 — the type's template carries what the copy flow materializes on a
 * product: binding ATTRIBUTES (no values — those are chosen at copy time),
 * a template group of interchangeable machines (a shared NAME with one
 * default), and dependencies between template operations (okidač → uslovna,
 * the V89 rules at template level).
 */
@Transactional
class TypeTemplateCarriesAttributesGroupsAndDependenciesIT extends AbstractIntegrationTest {

    @Autowired private ProductTypeOperationService service;
    @Autowired private ProductTypeRepository typeRepository;
    @Autowired private ProductFamilyRepository familyRepository;
    @Autowired private VariantAttributeRepository attributeRepository;
    @Autowired private WorkCodeCategoryRepository workCodeCategoryRepository;

    private ProductType type;
    private ProductType otherType;
    private VariantAttribute boja;
    private VariantAttribute navrtka;
    private VariantAttribute tudji;

    private void fixtures() {
        ProductFamily family = familyRepository.saveAndFlush(
                ProductFamily.builder().name("IT-Fam-template-" + System.nanoTime()).build());
        type = typeRepository.saveAndFlush(ProductType.builder()
                .family(family).name("IT-Tip-šablon-" + System.nanoTime()).code("ITT" + (System.nanoTime() % 100000)).build());
        otherType = typeRepository.saveAndFlush(ProductType.builder()
                .family(family).name("IT-Tip-drugi-" + System.nanoTime()).code("ITD" + (System.nanoTime() % 100000)).build());
        boja = attributeRepository.saveAndFlush(VariantAttribute.builder()
                .productType(type).name("Boja").build());
        navrtka = attributeRepository.saveAndFlush(VariantAttribute.builder()
                .productType(type).name("Navrtka").build());
        tudji = attributeRepository.saveAndFlush(VariantAttribute.builder()
                .productType(otherType).name("Dužina").build());
    }

    private ProductTypeOperationCreateRequest named(String opName) {
        ProductTypeOperationCreateRequest request = new ProductTypeOperationCreateRequest();
        request.setOpName(opName);
        return request;
    }

    @Test
    @DisplayName("a template operation names the attributes that determine it — no values — and reads back whole")
    void bindingAttributesRoundTrip() {
        fixtures();
        ProductTypeOperationCreateRequest request = named("Štancovanje");
        request.setBindingAttributeIds(List.of(navrtka.getId(), boja.getId()));

        ProductTypeOperationDto created = service.create(type.getId(), request);

        assertThat(created.getBindingAttributes())
                .extracting(ProductTypeOperationDto.BindingAttributeRef::attributeName)
                .containsExactly("Boja", "Navrtka"); // sr collation order
        assertThat(created.getGroupName()).isNull();
        assertThat(created.getConditional()).isFalse();

        // Update replaces the whole list; an empty list clears it.
        ProductTypeOperationUpdateRequest update = new ProductTypeOperationUpdateRequest();
        update.setBindingAttributeIds(List.of(boja.getId()));
        assertThat(service.update(created.getId(), update).getBindingAttributes())
                .extracting(ProductTypeOperationDto.BindingAttributeRef::attributeId)
                .containsExactly(boja.getId());

        // Re-sending the SAME list is idempotent (the UI sends the whole list
        // on every PATCH — delete+reinsert would trip uq_ptoba_operation_attr).
        update.setBindingAttributeIds(List.of(boja.getId()));
        assertThat(service.update(created.getId(), update).getBindingAttributes())
                .extracting(ProductTypeOperationDto.BindingAttributeRef::attributeId)
                .containsExactly(boja.getId());

        update.setBindingAttributeIds(List.of());
        assertThat(service.update(created.getId(), update).getBindingAttributes()).isEmpty();
    }

    @Test
    @DisplayName("an emptied norm, units or category is cleared; a field the body leaves out is not touched")
    void clearedFieldsAreSavedAbsentOnesKept() throws Exception {
        fixtures();
        ProductTypeOperationCreateRequest request = named("Brizganje");
        request.setDefaultMinNorm(250);
        request.setDefaultMaxNorm(250);
        request.setDefaultUnitsPerProduct(2);
        request.setWorkCodeCategoryId(workCodeCategoryRepository.findAll().getFirst().getId());
        Long id = service.create(type.getId(), request).getId();

        // Through JSON, as the screen sends it — that is where null and absent differ.
        ObjectMapper json = new ObjectMapper();
        ProductTypeOperationDto renamed = service.update(id,
                json.readValue("{\"opName\":\"Brizganje tela\"}", ProductTypeOperationUpdateRequest.class));
        assertThat(renamed.getDefaultMinNorm()).isEqualTo(250);
        assertThat(renamed.getDefaultUnitsPerProduct()).isEqualTo(2);
        assertThat(renamed.getWorkCodeCategoryId()).isNotNull();

        ProductTypeOperationDto cleared = service.update(id, json.readValue("""
                {"defaultMinNorm":null,"defaultMaxNorm":null,"defaultUnitsPerProduct":null,"workCodeCategoryId":null}
                """, ProductTypeOperationUpdateRequest.class));
        assertThat(cleared.getDefaultMinNorm()).isNull();
        assertThat(cleared.getDefaultMaxNorm()).isNull();
        assertThat(cleared.getDefaultUnitsPerProduct()).isNull();
        assertThat(cleared.getWorkCodeCategoryId()).isNull();
        assertThat(cleared.getOpName()).isEqualTo("Brizganje tela");
    }

    @Test
    @DisplayName("an attribute of another type is refused by name")
    void foreignAttributeRefused() {
        fixtures();
        ProductTypeOperationCreateRequest request = named("Štancovanje");
        request.setBindingAttributeIds(List.of(tudji.getId()));

        assertThatThrownBy(() -> service.create(type.getId(), request))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Dužina");
    }

    @Test
    @DisplayName("the first member of a template group takes the default; a later wantsDefault hands the radio over")
    void groupDefaultRadio() {
        fixtures();
        ProductTypeOperationCreateRequest obicna = named("Štancovanje obično");
        obicna.setGroupName("Presa");
        ProductTypeOperationDto first = service.create(type.getId(), obicna);
        assertThat(first.getGroupName()).isEqualTo("Presa");
        assertThat(first.getGroupDefault()).isTrue();

        ProductTypeOperationCreateRequest hico = named("Štancovanje HICO");
        hico.setGroupName("Presa");
        ProductTypeOperationDto second = service.create(type.getId(), hico);
        assertThat(second.getGroupDefault()).isFalse();

        // The radio moves — the partial unique index demands the two-step flush.
        ProductTypeOperationUpdateRequest takeOver = new ProductTypeOperationUpdateRequest();
        takeOver.setGroupDefault(true);
        assertThat(service.update(second.getId(), takeOver).getGroupDefault()).isTrue();
        assertThat(dtoOf(first.getId()).getGroupDefault()).isFalse();

        // The default leaves the group — the radio goes to the remaining member.
        ProductTypeOperationUpdateRequest leave = new ProductTypeOperationUpdateRequest();
        leave.setGroupName("");
        ProductTypeOperationDto left = service.update(second.getId(), leave);
        assertThat(left.getGroupName()).isNull();
        assertThat(left.getGroupDefault()).isFalse();
        assertThat(dtoOf(first.getId()).getGroupDefault()).isTrue();
    }

    @Test
    @DisplayName("okidač → uslovna between template operations: flag follows the list, V89 rules hold")
    void dependenciesFollowV89Rules() {
        fixtures();
        ProductTypeOperationDto okidac = service.create(type.getId(), named("Štancovanje obično"));
        ProductTypeOperationDto uslovna;
        {
            ProductTypeOperationCreateRequest request = named("Sečenje lima");
            request.setTriggerIds(List.of(okidac.getId()));
            uslovna = service.create(type.getId(), request);
        }
        assertThat(uslovna.getConditional()).isTrue();
        assertThat(uslovna.getDependsOn())
                .extracting(ProductTypeOperationDto.DependencyRef::templateOperationId)
                .containsExactly(okidac.getId());

        // No chains: a conditional operation cannot be somebody's trigger …
        ProductTypeOperationCreateRequest lanac = named("Lanac");
        lanac.setTriggerIds(List.of(uslovna.getId()));
        assertThatThrownBy(() -> service.create(type.getId(), lanac))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("lanci");

        // … and a trigger cannot itself become conditional.
        ProductTypeOperationDto treca = service.create(type.getId(), named("Treća"));
        ProductTypeOperationUpdateRequest okidacPostajeUslovna = new ProductTypeOperationUpdateRequest();
        okidacPostajeUslovna.setTriggerIds(List.of(treca.getId()));
        assertThatThrownBy(() -> service.update(okidac.getId(), okidacPostajeUslovna))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("lanci");

        // A trigger of another type is refused.
        ProductTypeOperationDto tudjaOperacija = service.create(otherType.getId(), named("Tuđa"));
        ProductTypeOperationUpdateRequest tudjiOkidac = new ProductTypeOperationUpdateRequest();
        tudjiOkidac.setTriggerIds(List.of(tudjaOperacija.getId()));
        assertThatThrownBy(() -> service.update(treca.getId(), tudjiOkidac))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("istom tipu");

        // Re-sending the SAME trigger list is idempotent (uq_ptod_pair).
        ProductTypeOperationUpdateRequest isto = new ProductTypeOperationUpdateRequest();
        isto.setTriggerIds(List.of(okidac.getId()));
        assertThat(service.update(uslovna.getId(), isto).getDependsOn())
                .extracting(ProductTypeOperationDto.DependencyRef::templateOperationId)
                .containsExactly(okidac.getId());

        // An empty list returns the operation to ordinary.
        ProductTypeOperationUpdateRequest skini = new ProductTypeOperationUpdateRequest();
        skini.setTriggerIds(List.of());
        ProductTypeOperationDto obicnaOpet = service.update(uslovna.getId(), skini);
        assertThat(obicnaOpet.getConditional()).isFalse();
        assertThat(obicnaOpet.getDependsOn()).isEmpty();
    }

    @Test
    @DisplayName("V100: a template group may be conditional — its members share the triggers, as on a product")
    void conditionalGroupSharesItsTriggers() {
        fixtures();
        ProductTypeOperationDto okidac = service.create(type.getId(), named("Štancovanje obično"));
        ProductTypeOperationDto drugi = service.create(type.getId(), named("Savijanje"));
        ProductTypeOperationDto secenje = service.create(type.getId(), inGroup("Sečenje lima", "Sečenje"));
        ProductTypeOperationDto panco = service.create(type.getId(), inGroup("Sečenje PANCO", "Sečenje"));

        // Set on one member, carried by all.
        service.update(secenje.getId(), triggers(List.of(okidac.getId()), null));
        assertThat(dtoOf(panco.getId()).getConditional()).isTrue();
        assertThat(triggerIdsOf(panco.getId())).containsExactly(okidac.getId());

        // A plain joiner inherits; a different condition is refused.
        ProductTypeOperationDto laser = service.create(type.getId(), inGroup("Laser", "sečenje"));
        assertThat(laser.getConditional()).isTrue();
        ProductTypeOperationCreateRequest drugacija = inGroup("Ručno", "Sečenje");
        drugacija.setTriggerIds(List.of(drugi.getId()));
        assertThatThrownBy(() -> service.create(type.getId(), drugacija))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("iste uslove");

        // A member is not the group's own trigger.
        assertThatThrownBy(() -> service.update(secenje.getId(), triggers(List.of(panco.getId()), null)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("istoj grupi");

        // Leaving with the condition cleared frees only the one that leaves.
        ProductTypeOperationUpdateRequest izlazi = triggers(List.of(), null);
        izlazi.setGroupName("");
        assertThat(service.update(laser.getId(), izlazi).getConditional()).isFalse();
        assertThat(dtoOf(secenje.getId()).getConditional()).isTrue();
    }

    @Test
    @DisplayName("V100: a template operation may wait on a whole group, by its name")
    void conditionOnATemplateGroup() {
        fixtures();
        ProductTypeOperationDto hico = service.create(type.getId(), inGroup("HICO", "Štancovanje"));
        ProductTypeOperationDto schuler = service.create(type.getId(), inGroup("Schuler", "Štancovanje"));
        ProductTypeOperationCreateRequest req = named("Kontrola");
        req.setTriggerIds(List.of(hico.getId())); // redundant beside the group
        req.setTriggerGroupNames(List.of("štancovanje"));
        ProductTypeOperationDto kontrola = service.create(type.getId(), req);

        assertThat(kontrola.getDependsOn())
                .extracting(ProductTypeOperationDto.DependencyRef::templateOperationId,
                        ProductTypeOperationDto.DependencyRef::groupName)
                .containsExactlyInAnyOrder(
                        tuple(hico.getId(), "Štancovanje"), tuple(schuler.getId(), "Štancovanje"));
        // Re-sending the same condition is idempotent.
        service.update(kontrola.getId(), triggers(List.of(), List.of("Štancovanje")));

        // No chains: neither a member nor the group can be conditional.
        ProductTypeOperationDto treca = service.create(type.getId(), named("Treća"));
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

    private ProductTypeOperationCreateRequest inGroup(String opName, String groupName) {
        ProductTypeOperationCreateRequest request = named(opName);
        request.setGroupName(groupName);
        return request;
    }

    private static ProductTypeOperationUpdateRequest triggers(List<Long> ids, List<String> groupNames) {
        ProductTypeOperationUpdateRequest request = new ProductTypeOperationUpdateRequest();
        request.setTriggerIds(ids);
        request.setTriggerGroupNames(groupNames);
        return request;
    }

    private static ProductTypeOperationUpdateRequest moveTo(String groupName) {
        ProductTypeOperationUpdateRequest request = new ProductTypeOperationUpdateRequest();
        request.setGroupName(groupName);
        return request;
    }

    private List<Long> triggerIdsOf(Long id) {
        return dtoOf(id).getDependsOn().stream()
                .map(ProductTypeOperationDto.DependencyRef::templateOperationId).toList();
    }

    @Test
    @DisplayName("delete is always allowed: a deleted trigger reverts its conditional, a deleted default hands the radio over")
    void deleteCleansTheTemplate() {
        fixtures();
        ProductTypeOperationCreateRequest okidacReq = named("Štancovanje obično");
        okidacReq.setBindingAttributeIds(List.of(boja.getId()));
        ProductTypeOperationDto okidac = service.create(type.getId(), okidacReq);
        ProductTypeOperationCreateRequest uslovnaReq = named("Sečenje lima");
        uslovnaReq.setTriggerIds(List.of(okidac.getId()));
        ProductTypeOperationDto uslovna = service.create(type.getId(), uslovnaReq);

        // The only trigger goes — the conditional becomes an ordinary operation.
        service.delete(okidac.getId());
        assertThat(service.listForType(type.getId()))
                .extracting(ProductTypeOperationDto::getId)
                .doesNotContain(okidac.getId());
        assertThat(dtoOf(uslovna.getId()).getConditional()).isFalse();
        assertThat(dtoOf(uslovna.getId()).getDependsOn()).isEmpty();

        // A conditional itself deletes cleanly (its own trigger rows cascade).
        ProductTypeOperationDto drugiOkidac = service.create(type.getId(), named("Štancovanje HICO"));
        ProductTypeOperationUpdateRequest postaniUslovna = new ProductTypeOperationUpdateRequest();
        postaniUslovna.setTriggerIds(List.of(drugiOkidac.getId()));
        service.update(uslovna.getId(), postaniUslovna);
        service.delete(uslovna.getId());
        assertThat(service.listForType(type.getId()))
                .extracting(ProductTypeOperationDto::getId)
                .containsExactly(drugiOkidac.getId());

        // The group default goes — the remaining member takes the radio.
        ProductTypeOperationCreateRequest a = named("Presa A");
        a.setGroupName("Presa");
        ProductTypeOperationDto prvi = service.create(type.getId(), a);
        ProductTypeOperationCreateRequest b = named("Presa B");
        b.setGroupName("Presa");
        ProductTypeOperationDto drugi = service.create(type.getId(), b);
        assertThat(prvi.getGroupDefault()).isTrue();
        service.delete(prvi.getId());
        assertThat(dtoOf(drugi.getId()).getGroupDefault()).isTrue();
    }

    private ProductTypeOperationDto dtoOf(Long id) {
        return service.listForType(type.getId()).stream()
                .filter(dto -> dto.getId().equals(id))
                .findFirst()
                .orElseThrow();
    }
}
