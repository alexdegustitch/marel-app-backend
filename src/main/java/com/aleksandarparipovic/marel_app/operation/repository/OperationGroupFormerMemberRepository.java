package com.aleksandarparipovic.marel_app.operation.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;

/**
 * V97 — who was in a group when it was archived ({@code
 * operation_group_former_members}). Plain JDBC: the rows are a memory the
 * group service writes on archive and consumes on restore, not an entity
 * anything navigates to.
 */
@Repository
@RequiredArgsConstructor
public class OperationGroupFormerMemberRepository {

    private final NamedParameterJdbcTemplate jdbc;

    public record FormerMember(Long operationId, boolean wasDefault) {
    }

    public void remember(Long groupId, Long operationId, boolean wasDefault) {
        jdbc.update("""
                INSERT INTO operation_group_former_members (operation_group_id, operation_id, was_default)
                VALUES (:groupId, :operationId, :wasDefault)
                ON CONFLICT (operation_group_id, operation_id)
                DO UPDATE SET was_default = EXCLUDED.was_default, archived_at = now()
                """, new MapSqlParameterSource()
                .addValue("groupId", groupId)
                .addValue("operationId", operationId)
                .addValue("wasDefault", wasDefault));
    }

    public List<FormerMember> findByGroup(Long groupId) {
        return jdbc.query("""
                SELECT operation_id, was_default
                FROM operation_group_former_members
                WHERE operation_group_id = :groupId
                ORDER BY operation_id
                """, new MapSqlParameterSource("groupId", groupId),
                (rs, i) -> new FormerMember(rs.getLong("operation_id"), rs.getBoolean("was_default")));
    }

    public void forget(Long groupId) {
        jdbc.update("DELETE FROM operation_group_former_members WHERE operation_group_id = :groupId",
                new MapSqlParameterSource("groupId", groupId));
    }
}
