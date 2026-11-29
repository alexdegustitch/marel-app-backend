package com.aleksandarparipovic.marel_app.user.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class UserCreateRequest {

    @NotBlank(message = "Korisničko ime je obavezno.")
    private String username;

    @Size(min = 4, message = "Lozinka mora imati bar 4 znaka.")
    private String password;

    @NotBlank(message = "Ime je obavezno.")
    private String firstName;

    @NotBlank(message = "Prezime je obavezno.")
    private String lastName;

    private String mobilePhone;

    @Email(message = "Invalid email format")
    private String emailAddress;

    @NotBlank(message = "Uloga je obavezna.")
    private String role;
}
