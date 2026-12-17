package com.aleksandarparipovic.marel_app.department;

import com.aleksandarparipovic.marel_app.auth.PasswordConfirmationService;
import com.aleksandarparipovic.marel_app.department.dto.DepartmentCreateRequest;
import com.aleksandarparipovic.marel_app.department.dto.DepartmentDto;
import com.aleksandarparipovic.marel_app.department.dto.DepartmentOptionDto;
import com.aleksandarparipovic.marel_app.department.dto.DepartmentUpdateRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.*;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class DepartmentService {

    private final DepartmentRepository departmentRepository;
    private final DepartmentMapper mapper;
    private final PasswordConfirmationService passwordConfirmation;

    /**
     * V99 — the palette families a department pill may be drawn in. The client
     * derives tint and text shade from the family, so only names it knows are
     * accepted. Keep in sync with DEPARTMENT_COLOR_OPTIONS on the frontend.
     */
    static final Set<String> ALLOWED_COLORS = Set.of(
            "blue", "indigo", "violet", "grape", "pink", "red", "orange",
            "yellow", "lime", "green", "teal", "cyan", "gray", "dark",
            // 2026-12-18: six more, drawn by the client from its own shades.
            "sky", "navy", "brown", "maroon", "olive", "sand");

    /** Blank → null (neutral); otherwise must be one of {@link #ALLOWED_COLORS}. */
    static String normalizeColor(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String color = raw.trim().toLowerCase(Locale.ROOT);
        if (!ALLOWED_COLORS.contains(color)) {
            throw new IllegalArgumentException("Nepoznata boja sektora: " + raw.trim() + ".");
        }
        return color;
    }

    @Transactional
    public DepartmentDto createDepartment(DepartmentCreateRequest request) {

        if (departmentRepository.existsByNameIgnoreCase(request.getName().trim())) {
            throw new IllegalArgumentException("Odeljenje sa ovim nazivom već postoji.");
        }

        Department department = Department.builder()
                .name(request.getName().trim())
                .description(request.getDescription())
                .color(normalizeColor(request.getColor()))
                .active(true)
                .build();

        Department saved = departmentRepository.save(department);

        return mapper.toDto(saved); // ✅
    }

    @Transactional(readOnly = true)
    public List<DepartmentDto> getAllDepartments() {
        return departmentRepository.findAll()
                .stream()
                .map(mapper::toDto)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<DepartmentOptionDto> getAllActiveDepartments(){
        return departmentRepository.findByActiveTrueOrderByNameAsc()
                .stream()
                .map(mapper::toOptionDto)
                .toList();
    }

    @Transactional(readOnly = true)
    public Page<DepartmentDto> getDepartments(
            String name,
            Boolean active,
            int page,
            int size,
            Sort.Direction direction,
            String sortBy
    ) {
        Pageable pageable = PageRequest.of(page, size, Sort.by(direction, sortBy));

        Specification<Department> spec = Specification.allOf();

        if (name != null && !name.isBlank()) {
            spec = spec.and(DepartmentSpecifications.nameContains(name));
        }
        if (active != null) {
            spec = spec.and(DepartmentSpecifications.isActive(active));
        }


        return departmentRepository.findAll(spec, pageable).map(mapper::toDto);
    }

    @Transactional(readOnly = true)
    public DepartmentDto getDepartment(Long id) {
        Department department = departmentRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Odeljenje nije pronađeno."));
        return mapper.toDto(department);
    }

    @Transactional
    public DepartmentDto updateDepartment(Long id, DepartmentUpdateRequest request) {

        Department department = departmentRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Odeljenje nije pronađeno."));

        if (request.getName() != null) {
            String newName = request.getName().trim();
            if (!newName.equalsIgnoreCase(department.getName())
                    && departmentRepository.existsByNameIgnoreCase(newName)) {
                throw new IllegalArgumentException("Odeljenje sa ovim nazivom već postoji.");
            }
            department.setName(newName);
        }

        if (request.getDescription() != null) {
            department.setDescription(request.getDescription());
        }

        if (request.getColor() != null) {
            department.setColor(normalizeColor(request.getColor()));
        }

        if (request.getActive() != null) {
            department.setActive(request.getActive());
            // archived_at will be handled by DB trigger if you configured it
        }

        departmentRepository.save(department);

        return mapper.toDto(department);
    }

    @Transactional
    public void softDelete(Long id) {
        Department department = departmentRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Odeljenje nije pronađeno."));

        department.setActive(false);
        departmentRepository.save(department);
    }

    /** Archive signed with the caller's re-typed password — the catalogue screen's route. */
    @Transactional
    public void softDelete(Long id, String password, org.springframework.security.core.Authentication authentication) {
        passwordConfirmation.confirm(authentication, password);
        softDelete(id);
    }

    @Transactional
    public void restore(Long id) {
        Department department = departmentRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Odeljenje nije pronađeno."));

        department.setActive(true);
        // archived_at can be cleared via trigger or here if you want:
        // department.setArchivedAt(null);

        departmentRepository.save(department);
    }
}
