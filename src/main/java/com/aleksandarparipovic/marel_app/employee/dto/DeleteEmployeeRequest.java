package com.aleksandarparipovic.marel_app.employee.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Body of {@code POST /api/employees/{id}/delete} — the caller's own password. */
@Getter
@Setter
@NoArgsConstructor
public class DeleteEmployeeRequest {

    @NotBlank
    private String password;
}
