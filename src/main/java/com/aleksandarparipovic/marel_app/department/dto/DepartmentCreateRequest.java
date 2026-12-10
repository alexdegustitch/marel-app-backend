package com.aleksandarparipovic.marel_app.department.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class DepartmentCreateRequest {

    @NotBlank(message = "Naziv je obavezan.")
    private String name;

    private String description;

    /** V99 — palette family; null/blank = neutral. */
    private String color;
}
