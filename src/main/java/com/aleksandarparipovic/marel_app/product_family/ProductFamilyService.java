package com.aleksandarparipovic.marel_app.product_family;

import com.aleksandarparipovic.marel_app.archive_event.ArchiveEntityType;
import com.aleksandarparipovic.marel_app.archive_event.ArchiveEvent;
import com.aleksandarparipovic.marel_app.archive_event.ArchiveEventService;
import com.aleksandarparipovic.marel_app.auth.PasswordConfirmationService;
import com.aleksandarparipovic.marel_app.common.ConflictException;
import com.aleksandarparipovic.marel_app.product.ProductService;
import com.aleksandarparipovic.marel_app.product_family.dto.ProductFamilyArchivePreview;
import com.aleksandarparipovic.marel_app.product_family.dto.ProductFamilyCreateRequest;
import com.aleksandarparipovic.marel_app.product_type.ProductType;
import com.aleksandarparipovic.marel_app.product_type.ProductTypeRepository;
import com.aleksandarparipovic.marel_app.product_type.ProductTypeService;
import com.aleksandarparipovic.marel_app.product_family.dto.ProductFamilyDto;
import com.aleksandarparipovic.marel_app.product_family.dto.ProductFamilyOptionDto;
import com.aleksandarparipovic.marel_app.product_family.dto.ProductFamilyUpdateRequest;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

/**
 * Looking after the top level of the catalogue.
 *
 * <p><b>Blank is not a value.</b> An empty description is stored as null, not as
 * "".
 *
 * <p><b>Archiving takes the family's types and their products along</b>, and is
 * refused while any of those products is on an open order; restoring brings
 * back exactly what it took. Deleting is {@link ProductFamilyDeletionService}'s.
 */
@Service
@RequiredArgsConstructor
public class ProductFamilyService {

    private final ProductFamilyRepository repository;
    private final ProductFamilyMapper mapper;
    private final PasswordConfirmationService passwordConfirmation;
    private final ArchiveEventService archiveEventService;
    private final ProductTypeRepository typeRepository;
    private final ProductTypeService typeService;
    private final ProductService productService;

    @Transactional
    public ProductFamilyDto create(ProductFamilyCreateRequest request) {
        String name = request.getName().trim();
        requireNameFree(name, null);

        ProductFamily family = ProductFamily.builder()
                .name(name)
                .description(blankToNull(request.getDescription()))
                .sortOrder(request.getSortOrder() != null ? request.getSortOrder() : 0)
                .isActive(true)
                .build();

        return mapper.toDto(repository.save(family));
    }

    @Transactional(readOnly = true)
    public Page<ProductFamilyDto> search(
            String query,
            Boolean active,
            int page,
            int size,
            Sort.Direction direction,
            String sortBy
    ) {
        Pageable pageable = PageRequest.of(page, size, Sort.by(direction, sortBy));

        Specification<ProductFamily> spec = Specification.allOf();
        if (query != null && !query.isBlank()) {
            spec = spec.and(ProductFamilySpecifications.matches(query));
        }
        if (active != null) {
            spec = spec.and(ProductFamilySpecifications.isActive(active));
        }

        return repository.findAll(spec, pageable).map(mapper::toDto);
    }

    /** What a picker offers: the active families, in list order. */
    @Transactional(readOnly = true)
    public List<ProductFamilyOptionDto> options() {
        return repository.findByIsActiveTrueOrderBySortOrderAscNameAsc()
                .stream()
                .map(mapper::toOptionDto)
                .toList();
    }

    @Transactional(readOnly = true)
    public ProductFamilyDto get(Long id) {
        return mapper.toDto(load(id));
    }

    @Transactional
    public ProductFamilyDto update(Long id, ProductFamilyUpdateRequest request) {
        ProductFamily family = load(id);

        if (request.getName() != null) {
            String name = request.getName().trim();
            if (name.isEmpty()) {
                throw new IllegalArgumentException("Naziv porodice je obavezan.");
            }
            requireNameFree(name, id);
            family.setName(name);
        }

        if (request.getDescription() != null) {
            family.setDescription(blankToNull(request.getDescription()));
        }
        if (request.getSortOrder() != null) {
            family.setSortOrder(request.getSortOrder());
        }

        // archived_at follows on its own — the triggers set it on deactivation
        // and clear it on the way back.
        if (request.getActive() != null) {
            family.setIsActive(request.getActive());
        }

        return mapper.toDto(repository.save(family));
    }

    /** Archive, signed with the caller's re-typed password. */
    @Transactional
    public void deactivate(Long id, String password, org.springframework.security.core.Authentication authentication) {
        passwordConfirmation.confirm(authentication, password);
        ProductFamily family = load(id);
        if (Boolean.FALSE.equals(family.getIsActive())) {
            return;
        }
        List<String> blockers = archivePreview(id).blockers();
        if (!blockers.isEmpty()) {
            throw new ConflictException("Porodica se ne može arhivirati: " + String.join("; ", blockers));
        }
        typeRepository.findByFamily_IdAndIsActiveTrueOrderBySortOrderAscNameAsc(id)
                .forEach(type -> typeService.archiveWithFamily(type.getId()));
        family.setIsActive(false);
        repository.save(family);
        archiveEventService.record(ArchiveEntityType.PRODUCT_FAMILY, id,
                ArchiveEvent.Action.ARCHIVE, null);
    }

    /** What archiving would take along and what stands in its way — read before the password. */
    @Transactional(readOnly = true)
    public ProductFamilyArchivePreview archivePreview(Long id) {
        load(id);
        List<String> blockers = new ArrayList<>();
        long products = 0;
        List<ProductType> types = typeRepository.findByFamily_IdAndIsActiveTrueOrderBySortOrderAscNameAsc(id);
        for (ProductType type : types) {
            blockers.addAll(productService.typeArchiveBlockers(type.getId()));
            products += productService.countLiveOfType(type.getId());
        }
        return new ProductFamilyArchivePreview(blockers, types.size(), products);
    }

    /** Back in use, together with the types (and their products) its archive took down. */
    @Transactional
    public void restore(Long id) {
        ProductFamily family = load(id);
        if (Boolean.TRUE.equals(family.getIsActive())) {
            return;
        }
        family.setIsActive(true);
        repository.save(family);
        List<Long> archivedTypes = typeRepository.findByFamily_IdOrderBySortOrderAscNameAsc(id).stream()
                .filter(type -> Boolean.FALSE.equals(type.getIsActive()))
                .map(ProductType::getId)
                .toList();
        archiveEventService.lastArchivedFor(ArchiveEntityType.PRODUCT_TYPE, archivedTypes,
                        ProductTypeService.ARCHIVED_WITH_FAMILY)
                .forEach(typeService::restore);
        archiveEventService.record(ArchiveEntityType.PRODUCT_FAMILY, id,
                ArchiveEvent.Action.RESTORE, null);
    }

    private ProductFamily load(Long id) {
        return repository.findById(id)
                .orElseThrow(() -> new EntityNotFoundException("Porodica proizvoda nije pronađena: " + id));
    }

    private void requireNameFree(String name, Long excludeId) {
        if (name != null && repository.nameTakenByAnother(name, excludeId)) {
            throw new ConflictException("Porodica sa tim nazivom već postoji.");
        }
    }

    private static String blankToNull(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
