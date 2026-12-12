package com.aleksandarparipovic.marel_app;

import com.aleksandarparipovic.marel_app.department.Department;
import com.aleksandarparipovic.marel_app.department.DepartmentRepository;
import com.aleksandarparipovic.marel_app.employee.Employee;
import com.aleksandarparipovic.marel_app.employee.repository.EmployeeRepository;
import com.aleksandarparipovic.marel_app.file.FileMetadata;
import com.aleksandarparipovic.marel_app.file.FileRepository;
import com.aleksandarparipovic.marel_app.image.ImageOwnerType;
import com.aleksandarparipovic.marel_app.image.ImageService;
import com.aleksandarparipovic.marel_app.image.dto.ImageAttachRequest;
import com.aleksandarparipovic.marel_app.image.dto.ImageDto;
import com.aleksandarparipovic.marel_app.support.AbstractIntegrationTest;
import jakarta.persistence.EntityNotFoundException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** V101 — an employee carries one profile photo; a new one replaces it, file and all. */
@Transactional
class EmployeeProfilePhotoIT extends AbstractIntegrationTest {

    @Autowired private ImageService imageService;
    @Autowired private FileRepository fileRepository;
    @Autowired private EmployeeRepository employeeRepository;
    @Autowired private DepartmentRepository departmentRepository;
    @Autowired private com.aleksandarparipovic.marel_app.department_head.EmployeeRowEnricher rowEnricher;

    private Employee employee() {
        long n = System.nanoTime();
        Department department = departmentRepository.findAll().stream().findFirst()
                .orElseGet(() -> departmentRepository.saveAndFlush(Department.builder().name("IT-Foto-" + n).active(true).build()));
        return employeeRepository.saveAndFlush(Employee.builder()
                .department(department).firstName("Foto").lastName("Radnik " + n).employeeNo("IT-FOTO-" + n)
                .employmentStartDate(LocalDate.of(2020, 1, 1)).active(true)
                .normGraceDays(30).transportAllowanceMode("AUTO")
                .preferredLocale("sr-Latn").build());
    }

    private FileMetadata file() {
        return fileRepository.saveAndFlush(FileMetadata.builder()
                .storageKey("it/radnik-" + System.nanoTime()).contentType("image/jpeg").build());
    }

    private ImageAttachRequest request(FileMetadata file) {
        ImageAttachRequest request = new ImageAttachRequest();
        request.setFileId(file.getId());
        return request;
    }

    @Test
    @DisplayName("the first photo is the employee's primary one")
    void firstIsPrimary() {
        Employee employee = employee();
        ImageDto attached = imageService.attach(ImageOwnerType.EMPLOYEE, employee.getId(), request(file()));
        assertThat(attached.getPrimary()).isTrue();
        assertThat(imageService.list(ImageOwnerType.EMPLOYEE, employee.getId())).hasSize(1);
    }

    @Test
    @DisplayName("a second photo replaces the first and drops its file")
    void secondReplacesFirst() {
        Employee employee = employee();
        FileMetadata first = file();
        FileMetadata second = file();

        imageService.attach(ImageOwnerType.EMPLOYEE, employee.getId(), request(first));
        imageService.attach(ImageOwnerType.EMPLOYEE, employee.getId(), request(second));

        assertThat(imageService.list(ImageOwnerType.EMPLOYEE, employee.getId()))
                .singleElement().satisfies(image -> assertThat(image.getFileId()).isEqualTo(second.getId()));
        assertThat(fileRepository.existsById(first.getId())).isFalse();
    }

    @Test
    @DisplayName("an unknown employee is refused")
    void unknownEmployee() {
        assertThatThrownBy(() -> imageService.list(ImageOwnerType.EMPLOYEE, -1L))
                .isInstanceOf(EntityNotFoundException.class);
    }

    private static com.aleksandarparipovic.marel_app.employee.view.EmployeeWithBonusView rowOf(Long id) {
        return new com.aleksandarparipovic.marel_app.employee.view.EmployeeWithBonusView(
                id, null, null, null, null, null, null, null, null, null, null, null, null,
                null, null, null, null, null, null, null, null, null, null, null, null, null, null);
    }

    @Test
    @DisplayName("the directory row carries the photo's file, and nothing for an employee without one")
    void directoryRowCarriesPhoto() {
        Employee withPhoto = employee();
        Employee without = employee();
        FileMetadata file = file();
        imageService.attach(ImageOwnerType.EMPLOYEE, withPhoto.getId(), request(file));

        var rows = java.util.List.of(rowOf(withPhoto.getId()), rowOf(without.getId()));
        rowEnricher.enrich(rows);

        assertThat(rows.get(0).getPhotoFileId()).isEqualTo(file.getId());
        assertThat(rows.get(1).getPhotoFileId()).isNull();
    }
}
