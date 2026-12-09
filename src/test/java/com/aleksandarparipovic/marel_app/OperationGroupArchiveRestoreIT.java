package com.aleksandarparipovic.marel_app;

import com.aleksandarparipovic.marel_app.common.ConflictException;
import com.aleksandarparipovic.marel_app.operation.Operation;
import com.aleksandarparipovic.marel_app.operation.OperationGroupService;
import com.aleksandarparipovic.marel_app.operation.dto.OperationGroupDtos.FormerMemberDto;
import com.aleksandarparipovic.marel_app.operation.dto.OperationGroupDtos.LeftOutMemberDto;
import com.aleksandarparipovic.marel_app.operation.dto.OperationGroupDtos.OperationGroupCreateRequest;
import com.aleksandarparipovic.marel_app.operation.dto.OperationGroupDtos.OperationGroupDto;
import com.aleksandarparipovic.marel_app.operation.dto.OperationGroupDtos.OperationGroupMemberDto;
import com.aleksandarparipovic.marel_app.operation.dto.OperationGroupDtos.OperationGroupRestoreResult;
import com.aleksandarparipovic.marel_app.operation.repository.OperationGroupRepository;
import com.aleksandarparipovic.marel_app.operation.repository.OperationRepository;
import com.aleksandarparipovic.marel_app.product.Product;
import com.aleksandarparipovic.marel_app.support.AbstractIntegrationTest;
import com.aleksandarparipovic.marel_app.support.PayrollScenarioFixture;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * V97 (vlasnik 2026-12-09): a group with members archives — the operations
 * live on outside it — and a restore brings back the ones still free; one a
 * live group holds now stays there and is named. Members that no longer match
 * block the restore. Deleting works with any number of members; the
 * operations always survive.
 */
@Transactional
class OperationGroupArchiveRestoreIT extends AbstractIntegrationTest {

    @Autowired private OperationGroupService groupService;
    @Autowired private OperationGroupRepository groupRepository;
    @Autowired private OperationRepository operationRepository;
    @Autowired private PayrollScenarioFixture fixture;
    @Autowired private JdbcTemplate jdbc;

    private record Setup(Product product, Operation a, Operation b, Operation c, OperationGroupDto group) {
    }

    private Setup groupOfThree(String tag) {
        PayrollScenarioFixture.Scenario scenario = fixture.scenario().build();
        Product product = fixture.product("IT-Proizvod-" + tag);
        Operation a = fixture.operation(product, scenario.workCategory(), 40);
        Operation b = fixture.operation(product, scenario.workCategory(), 60);
        Operation c = fixture.operation(product, scenario.workCategory(), 80);
        OperationGroupDto group = newGroup(product, "IT-Grupa-" + tag);
        groupService.addMember(group.getId(), a.getId());
        groupService.addMember(group.getId(), b.getId());
        groupService.addMember(group.getId(), c.getId());
        groupService.setDefault(group.getId(), b.getId());
        return new Setup(product, a, b, c, group);
    }

    private OperationGroupDto newGroup(Product product, String name) {
        OperationGroupCreateRequest create = new OperationGroupCreateRequest();
        create.setProductId(product.getId());
        create.setName(name);
        return groupService.create(create);
    }

    @Test
    @DisplayName("archiving a group with members frees them; restoring puts them back with the old default")
    void archiveAndRestoreRoundTrip() {
        Setup s = groupOfThree("arhiva");

        groupService.archive(s.group().getId());

        assertThat(operationRepository.findByOperationGroup_Id(s.group().getId())).isEmpty();
        assertThat(operationRepository.findById(s.a().getId())).isPresent();
        OperationGroupDto archived = groupService.listForProduct(s.product().getId()).getFirst();
        assertThat(archived.isArchived()).isTrue();
        assertThat(archived.getFormerMembers()).extracting(FormerMemberDto::getOperationId)
                .containsExactly(s.a().getId(), s.b().getId(), s.c().getId());
        assertThat(archived.getFormerMembers()).filteredOn(FormerMemberDto::isWasDefault)
                .extracting(FormerMemberDto::getOperationId).containsExactly(s.b().getId());

        OperationGroupRestoreResult restored = groupService.restore(s.group().getId());

        assertThat(restored.getLeftOut()).isEmpty();
        assertThat(restored.getGroup().isArchived()).isFalse();
        assertThat(restored.getGroup().getMembers()).extracting(OperationGroupMemberDto::getOperationId)
                .containsExactly(s.a().getId(), s.b().getId(), s.c().getId());
        assertThat(restored.getGroup().getMembers()).filteredOn(OperationGroupMemberDto::isGroupDefault)
                .extracting(OperationGroupMemberDto::getOperationId).containsExactly(s.b().getId());
        assertThat(formerRows(s.group().getId())).isZero();
    }

    @Test
    @DisplayName("a former member another live group holds stays there and is named; the rest come back")
    void restoreLeavesTakenMembersOut() {
        Setup s = groupOfThree("zauzeta");
        groupService.archive(s.group().getId());

        OperationGroupDto other = newGroup(s.product(), "IT-Grupa-nova");
        groupService.addMember(other.getId(), s.b().getId()); // bivši default

        OperationGroupRestoreResult restored = groupService.restore(s.group().getId());

        assertThat(restored.getGroup().getMembers()).extracting(OperationGroupMemberDto::getOperationId)
                .containsExactly(s.a().getId(), s.c().getId());
        // Bivši default je zauzet — radio dobija prvi koji se vratio.
        assertThat(restored.getGroup().getMembers()).filteredOn(OperationGroupMemberDto::isGroupDefault)
                .hasSize(1);
        assertThat(restored.getLeftOut()).extracting(LeftOutMemberDto::getOperationId)
                .containsExactly(s.b().getId());
        assertThat(restored.getLeftOut().getFirst().getReason()).contains("IT-Grupa-nova");
        assertThat(operationRepository.findById(s.b().getId()).orElseThrow().getOperationGroup().getId())
                .isEqualTo(other.getId());
    }

    @Test
    @DisplayName("members that no longer match block the restore and change nothing")
    void restoreRefusesMismatchedMembers() {
        Setup s = groupOfThree("neslaganje");
        groupService.archive(s.group().getId());

        Operation c = operationRepository.findById(s.c().getId()).orElseThrow();
        c.setUnitsPerProduct(5);
        operationRepository.saveAndFlush(c);

        assertThatThrownBy(() -> groupService.restore(s.group().getId()))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("ne može vratiti")
                .hasMessageContaining("KP");
        assertThat(groupRepository.findById(s.group().getId()).orElseThrow().isArchived()).isTrue();
        assertThat(operationRepository.findByOperationGroup_Id(s.group().getId())).isEmpty();
        assertThat(formerRows(s.group().getId())).isEqualTo(3);
    }

    @Test
    @DisplayName("delete works with any number of members; the operations survive outside the group")
    void deleteKeepsOperations() {
        Setup s = groupOfThree("brisanje");
        groupService.delete(s.group().getId());

        assertThat(groupRepository.findById(s.group().getId())).isEmpty();
        for (Operation op : new Operation[] {s.a(), s.b(), s.c()}) {
            Operation fresh = operationRepository.findById(op.getId()).orElseThrow();
            assertThat(fresh.getOperationGroup()).isNull();
            assertThat(fresh.isGroupDefault()).isFalse();
        }

        // Prazna grupa i arhivirana (sa memorijom članova) se brišu isto.
        OperationGroupDto empty = newGroup(s.product(), "IT-Grupa-prazna");
        groupService.delete(empty.getId());
        assertThat(groupRepository.findById(empty.getId())).isEmpty();

        OperationGroupDto archived = newGroup(s.product(), "IT-Grupa-arhivirana");
        groupService.addMember(archived.getId(), s.a().getId());
        groupService.archive(archived.getId());
        groupService.delete(archived.getId());
        assertThat(groupRepository.findById(archived.getId())).isEmpty();
        assertThat(formerRows(archived.getId())).isZero();
    }

    private int formerRows(Long groupId) {
        Integer n = jdbc.queryForObject(
                "SELECT count(*) FROM operation_group_former_members WHERE operation_group_id = ?",
                Integer.class, groupId);
        return n == null ? 0 : n;
    }
}
