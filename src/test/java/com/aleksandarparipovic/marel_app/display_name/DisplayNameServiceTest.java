package com.aleksandarparipovic.marel_app.display_name;

import com.aleksandarparipovic.marel_app.auth.CurrentUserService;
import com.aleksandarparipovic.marel_app.operation.OperationValueCodes;
import com.aleksandarparipovic.marel_app.product.Product;
import com.aleksandarparipovic.marel_app.product.ProductMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The resolution order every screen relies on: the viewer's role's own name
 * wins, the global override is next, the standard name (product name + subtype)
 * is the floor — and a caller with NO authenticated viewer (emails, exports,
 * background jobs) never sees an override at all, which is the business rule
 * that outbound documents keep standard names.
 */
class DisplayNameServiceTest {

    private DisplayNameOverrideRepository repository;
    private DisplayNameService service;
    private ProductMapper productMapper;
    private OperationValueCodes valueCodes;

    @BeforeEach
    void setUp() {
        repository = mock(DisplayNameOverrideRepository.class);
        valueCodes = mock(OperationValueCodes.class);
        // Unbound operations: the name passes through untouched.
        when(valueCodes.decorate(any(), any())).thenAnswer(inv -> inv.getArgument(1));
        service = new DisplayNameService(repository, mock(CurrentUserService.class), valueCodes);
        productMapper = new ProductMapper(service);
    }

    @AfterEach
    void clearViewer() {
        SecurityContextHolder.clearContext();
    }

    private void signInAs(String roleName) {
        TestingAuthenticationToken auth =
                new TestingAuthenticationToken("user", "n/a", "ROLE_" + roleName);
        SecurityContextHolder.getContext().setAuthentication(auth);
    }

    private static DisplayNameOverride override(DisplayNameEntityType type, long id,
                                                String role, String name) {
        return DisplayNameOverride.builder()
                .entityType(type).entityId(id).roleName(role).displayName(name)
                .build();
    }

    private static Product product(long id, String name, String subtype) {
        Product p = new Product();
        p.setId(id);
        p.setProductName(name);
        p.setSubtype(subtype);
        return p;
    }

    @Test
    @DisplayName("the viewer's role's name wins over the standard name")
    void roleOverrideWins() {
        signInAs("commercial");
        when(repository.findAllByRoleName("commercial")).thenReturn(List.of(
                override(DisplayNameEntityType.PRODUCT, 7L, "commercial", "Interni CBM")));

        Product p = product(7L, "CBM", "95");

        // The override renames; the subtype always rides along after it.
        assertThat(productMapper.effectiveDisplayName(p)).isEqualTo("Interni CBM 95");
        // The standard computation is untouched by the viewer.
        assertThat(productMapper.standardDisplayName(p)).isEqualTo("CBM 95");
    }

    @Test
    @DisplayName("without a role override the standard name answers: name + subtype")
    void fallbackOrder() {
        signInAs("commercial");
        when(repository.findAllByRoleName("commercial")).thenReturn(List.of());

        assertThat(productMapper.effectiveDisplayName(product(7L, "CBM", "95")))
                .isEqualTo("CBM 95");
        assertThat(productMapper.effectiveDisplayName(product(7L, "CBM", null)))
                .isEqualTo("CBM");
    }

    @Test
    @DisplayName("another role's override is not the viewer's")
    void rolesDoNotLeak() {
        signInAs("supervisor");
        when(repository.findAllByRoleName("supervisor")).thenReturn(List.of());

        assertThat(service.productName(7L, "CBM 95")).isEqualTo("CBM 95");
    }

    @Test
    @DisplayName("no authenticated viewer means no override — outbound paths keep standard names")
    void noViewerNoOverride() {
        assertThat(service.overrideForViewer(DisplayNameEntityType.PRODUCT, 7L)).isEmpty();
        assertThat(service.productName(7L, "CBM 95")).isEqualTo("CBM 95");
        assertThat(service.viewerRoleOrEmpty()).isEmpty();
    }

    @Test
    @DisplayName("a role's map is read once, then served from memory until a write drops it")
    void cachePaysOnce() {
        signInAs("commercial");
        when(repository.findAllByRoleName("commercial")).thenReturn(List.of(
                override(DisplayNameEntityType.OPERATION, 3L, "commercial", "Štancovanje")));

        assertThat(service.operationName(3L, "OP-3")).isEqualTo("Štancovanje");
        assertThat(service.operationName(3L, "OP-3")).isEqualTo("Štancovanje");
        assertThat(service.operationName(99L, "Druga")).isEqualTo("Druga");
        verify(repository, times(1)).findAllByRoleName("commercial");

        // A write invalidates; the next read loads the new truth.
        when(repository.findByEntityTypeAndEntityIdAndRoleName(
                DisplayNameEntityType.OPERATION, 3L, "commercial"))
                .thenReturn(Optional.empty());
        when(repository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        service.upsertOwn(DisplayNameEntityType.OPERATION, 3L, "Presovanje");

        when(repository.findAllByRoleName("commercial")).thenReturn(List.of(
                override(DisplayNameEntityType.OPERATION, 3L, "commercial", "Presovanje")));
        assertThat(service.operationName(3L, "OP-3")).isEqualTo("Presovanje");
    }

    @Test
    @DisplayName("an upsert trims, refuses blank, and writes for the caller's own role")
    void upsertRules() {
        signInAs("accountant");
        when(repository.findByEntityTypeAndEntityIdAndRoleName(
                DisplayNameEntityType.PRODUCT, 5L, "accountant"))
                .thenReturn(Optional.empty());
        when(repository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        service.upsertOwn(DisplayNameEntityType.PRODUCT, 5L, "  Konto naziv  ");
        verify(repository).save(org.mockito.ArgumentMatchers.argThat(o ->
                o.getRoleName().equals("accountant")
                        && o.getDisplayName().equals("Konto naziv")
                        && o.getEntityType() == DisplayNameEntityType.PRODUCT
                        && o.getEntityId() == 5L));

        org.assertj.core.api.Assertions.assertThatThrownBy(
                        () -> service.upsertOwn(DisplayNameEntityType.PRODUCT, 5L, "   "))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("the value codes ride on top of a role's override, for every viewer")
    void codesRideOnTopOfTheOverride() {
        signInAs("commercial");
        when(repository.findAllByRoleName("commercial"))
                .thenReturn(List.of(override(DisplayNameEntityType.OPERATION, 5L, "commercial", "Casting")));
        when(valueCodes.decorate(5L, "Casting")).thenReturn("Casting (GEO)");
        when(valueCodes.decorate(5L, "Livenje")).thenReturn("Livenje (GEO)");

        assertThat(service.operationName(5L, "Livenje")).isEqualTo("Casting (GEO)");

        SecurityContextHolder.clearContext();
        assertThat(service.operationName(5L, "Livenje")).isEqualTo("Livenje (GEO)");
    }
}
